package pt.rmartins.battleships.server

import java.util.UUID
import java.util.concurrent.TimeUnit
import pt.rmartins.battleships.protocol.*
import pt.rmartins.battleships.shared.model.game.Username
import zio.*
import zio.http.*
import zio.json.*

object Gateway:
  val ttl = 86400L
  case class Member(session: Session, until: Long, out: Option[Queue[Reply]] = None,
                    seen: Vector[Reply] = Vector.empty, puzzles: Puzzles.Progress = Puzzles.Progress())
  case class Running(keys: Vector[String], table: Table, scope: Scope.Closeable)
  case class Room(players: Set[String], history: Vector[Message] = Vector.empty,
                  running: Option[Running] = None)
  case class State(users: Map[String, Member] = Map.empty,
                   invites: Map[(String, String), Boolean] = Map.empty,
                   rooms: Map[String, Room] = Map.empty)
  def make = Ref.Synchronized.make(State()).map(new Gateway(_))

class Gateway(ref: Ref.Synchronized[Gateway.State]):
  import Gateway.*

  private def now = Clock.currentTime(TimeUnit.SECONDS)

  def find(key: String) = now.flatMap(t => ref.get.map(_.users.get(key).filter(_.until > t).map(_.session)))

  def puzzle(key: String, catalog: Puzzles, request: PuzzleRequest) =
    now.flatMap(t => ref.modify { s =>
      s.users.get(key).filter(_.until > t).flatMap { user =>
        catalog.respond(user.puzzles,request).map { (progress,page) =>
          Some(page) -> s.copy(users = s.users.updated(key,user.copy(puzzles = progress)))
        }
      }.getOrElse(None -> s)
    })

  def create(name: Option[String], existing: String): IO[Failure, (String, Session)] =
    for
      id <- ZIO.succeed(UUID.randomUUID().toString)
      t <- now
      value = name.fold("player" + id.take(8))(_.trim)
      _ <- ZIO.fail(Failure.InvalidName).unless(
        value.length <= Username.MaximumUserNameLength && value.exists(_.isLetterOrDigit) &&
        value.forall(c => c.isLetterOrDigit || " -+*=_!@#$%&<>.\"'".contains(c)) &&
        !value.equalsIgnoreCase("Bot"))
      session = Session(value)
      _ <- ref.updateZIO { s =>
        if s.users.contains(existing) || s.users.values.exists(_.session.name.equalsIgnoreCase(value))
        then ZIO.fail(Failure.NameTaken)
        else ZIO.succeed(s.copy(users = s.users.updated(id, Member(session, t + ttl))))
      }
    yield id -> session

  def expire = now.flatMap(t => ref.get.flatMap(s =>
    ZIO.foreachDiscard(s.users.filter(_._2.until <= t).keys)(remove)))

  private[server] def send(q: Queue[Reply], r: Reply): UIO[Unit] =
    q.offer(r).flatMap(ok => if ok then ZIO.unit else q.shutdown).fork.flatMap(_.await.unit)

  def remove(id: String) = ref.updateZIO { s =>
    val closed = s.rooms.filter(_._2.players(id))
    for
      _ <- ZIO.foreachDiscard(s.users.get(id).flatMap(_.out))(_.shutdown)
      _ <- ZIO.foreachDiscard(closed.values.flatMap(_.running))(_.scope.close(Exit.unit))
      _ <- ZIO.foreachDiscard(closed) { case (game, room) =>
        ZIO.foreachDiscard(room.players - id)(other =>
          ZIO.foreachDiscard(s.users(other).out)(send(_, Reply(Event.Closed, game = Some(game)))))
      }
    yield s.copy(users = s.users - id, rooms = s.rooms -- closed.keys,
      invites = s.invites.filterNot { case ((a,b),_) => a == id || b == id })
  }

  private def detach(id: String, q: Queue[Reply]) = ref.update { s =>
    s.copy(users = s.users.updatedWith(id)(_.map(u => if u.out.contains(q) then u.copy(out = None) else u)))
  } *> q.shutdown

  def connect(id: String, channel: WebSocketChannel): Task[Unit] =
    ZIO.scoped {
      for
        q <- ZIO.acquireRelease(Queue.dropping[Reply](32))(detach(id, _))
        _ <- channel.receiveAll {
          case ChannelEvent.UserEventTriggered(ChannelEvent.UserEvent.HandshakeComplete) =>
            ref.updateZIO { s =>
              s.users.get(id) match
                case None => q.shutdown.as(s)
                case Some(u) =>
                  ZIO.foreachDiscard(u.out)(_.shutdown) *>
                    send(q, Reply(Event.Joined(u.session))).as(
                      s.copy(users = s.users.updated(id, u.copy(out = Some(q)))))
            }
          case ChannelEvent.Read(WebSocketFrame.Text(raw)) =>
            Command.decode(raw) match
              case Left(e) => send(q, Reply(Event.Failed(e)))
              case Right(cmd) => process(id, q, cmd)
          case _ => ZIO.unit
        }.raceFirst(q.take.flatMap(r =>
          channel.send(ChannelEvent.Read(WebSocketFrame.Text(r.toJson)))).forever)
          .raceFirst(q.awaitShutdown).ensuring(channel.shutdown)
      yield ()
    }

  private def snapshot(game: String, m: Match, i: Int) =
    Reply(m.event(i), game = Some(game), revision = Some(m.revision))

  private def launch(game: String, keys: Vector[String], m: Match) =
    def reply(i: Int, r: Reply) = ref.get.flatMap { s =>
      ZIO.foreachDiscard(s.users.get(keys(i)).flatMap(_.out))(send(_,r))
    }
    def publish(next: Match) = ZIO.foreachDiscard(keys.indices)(i => reply(i,snapshot(game,next,i)))
    for
      scope <- Scope.make
      table <- scope.extend(Table.start(m,publish,reply))
      _ <- publish(m)
    yield Running(keys,table,scope)

  private def process(id: String, q: Queue[Reply], cmd: Command): UIO[Unit] =
    val prepare = cmd.action match
      case Action.Bot(rules) => find(id).flatMap {
        case Some(u) => ZIO.attemptBlocking(Table.botGame(rules,u.name,UUID.randomUUID().getLeastSignificantBits)).orElseSucceed(None)
        case None => ZIO.none
      }
      case _ => ZIO.none
    prepare.flatMap(prepared => dispatch(id,q,cmd,prepared))

  private def dispatch(id: String, q: Queue[Reply], cmd: Command, prepared: Option[Match]) = now.flatMap { t =>
    ref.updateZIO { s =>
      s.users.get(id).filter(u => u.until > t && u.out.contains(q)) match
        case None => q.shutdown.as(s)
        case Some(u) =>
          val me = u.session.name
          def answer(next: State, e: Event, game: Option[String] = cmd.game) =
            val reply = Reply(e, Some(cmd.id), game)
            val updated = u.copy(seen = (u.seen :+ reply).takeRight(64))
            send(q, reply).as(next.copy(users = next.users.updated(id, updated)))
          def invalid = answer(s, Event.Failed(Failure.InvalidAction))
          def lookup(name: String) = s.users.collectFirst {
            case (k, m) if k != id && m.session.name.equalsIgnoreCase(name) && m.until > t => k
          }
          def notifyUser(k: String, reply: Reply) = ZIO.foreachDiscard(s.users(k).out)(send(_, reply))
          val room = cmd.game.flatMap(s.rooms.get).filter(_.players(id))
          u.seen.find(_.request.contains(cmd.id)) match
            case Some(reply) => send(q, reply).as(s)
            case None => cmd.action match
              case Action.Start(name,rules) if room.exists(r => r.running.isEmpty && r.players.size == 2) =>
                val r = room.get
                val peer = (r.players - id).head
                val game = cmd.game.get
                if s.users(peer).session.name != name || !Match.validRules(rules) then invalid
                else
                  val lobby = Match.start(rules,me,name).copy(confirmations = Some(Set.empty))
                  launch(game,Vector(id,peer),lobby).flatMap { running =>
                    answer(s.copy(rooms = s.rooms.updated(game,r.copy(running = Some(running)))), Event.Ack)
                  }
              case Action.Bot(_) if prepared.isDefined && !s.rooms.values.exists(_.players(id)) =>
                val game = UUID.randomUUID().toString
                launch(game,Vector(id),prepared.get).flatMap { running =>
                  val r = Room(Set(id),running = Some(running))
                  answer(s.copy(rooms = s.rooms.updated(game,r)),Event.Ack,Some(game))
                }
              case Action.Sync if s.rooms.values.exists(r => r.players(id) && r.running.isDefined) =>
                val (game,r) = s.rooms.find((_,r) => r.players(id) && r.running.isDefined).get
                val run = r.running.get
                run.table.snapshot.flatMap(m => send(q,snapshot(game,m,run.keys.indexOf(id)))).as(s)
              case Action.Sync if cmd.game.isEmpty =>
                s.rooms.find((_, r) => r.players(id)) match
                  case Some((game, r)) =>
                    val peer = (r.players - id).head
                    answer(s, Event.Answer(s.users(peer).session.name, true), Some(game))
                  case None => answer(s, Event.Closed)
              case Action.Quit if room.isDefined =>
                val r = room.get
                ZIO.foreachDiscard(r.running)(_.scope.close(Exit.unit)) *>
                  ZIO.foreachDiscard(r.players)(key => notifyUser(key,Reply(Event.Closed,game=cmd.game))) *>
                  answer(s.copy(rooms=s.rooms - cmd.game.get),Event.Ack)
              case Action.Invite(name, rematch) =>
                lookup(name) match
                  case Some(k) if s.users(k).out.nonEmpty &&
                    !s.rooms.values.exists(r => r.players(k) || r.players(id)) =>
                    notifyUser(k, Reply(Event.Invitation(me, rematch))) *>
                      answer(s.copy(invites = s.invites.updated(id -> k, rematch)), Event.Ack)
                  case _ => invalid
              case Action.Accept(name, accepted) =>
                lookup(name) match
                  case Some(k) if s.invites.contains(k -> id) &&
                    (!accepted || !s.rooms.values.exists(r => r.players(k) || r.players(id))) =>
                    val next = s.copy(invites = s.invites - (k -> id))
                    val game = Option.when(accepted)(UUID.randomUUID().toString)
                    val joined = game.fold(next)(g => next.copy(rooms = next.rooms.updated(g, Room(Set(k,id)))))
                    notifyUser(k, Reply(Event.Answer(me, accepted), game = game)) *>
                      answer(joined, Event.Ack, game)
                  case _ => invalid
              case Action.History | Action.Sync =>
                room.fold(invalid)(r => answer(s, Event.Chat(r.history.toList)))
              case Action.Say(text) if text.trim.nonEmpty && text.length <= 512 =>
                room.fold(invalid) { r =>
                  val msg = Message(me, text.trim)
                  val updated = r.copy(history = (r.history :+ msg).takeRight(100))
                  ZIO.foreachDiscard(r.players)(k => notifyUser(k, Reply(Event.Chat(List(msg)), game = cmd.game))) *>
                    answer(s.copy(rooms = s.rooms.updated(cmd.game.get, updated)), Event.Ack)
                }
              case action if room.flatMap(_.running).isDefined =>
                val run = room.get.running.get
                run.table.submit(run.keys.indexOf(id),cmd).flatMap(ok => if ok then ZIO.succeed(s) else invalid)
              case _ => invalid
    }
  }
