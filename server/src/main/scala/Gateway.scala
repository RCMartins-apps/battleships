package pt.rmartins.battleships.server

import java.util.UUID
import java.util.concurrent.TimeUnit
import pt.rmartins.battleships.protocol.*
import pt.rmartins.battleships.shared.model.game.Username
import zio.*
import zio.http.*
import zio.json.*

object Gateway:
  val maxUsers = 512
  val maxRooms = 128
  val grace = 900L
  val ttl = 86400L
  case class Member(
      session: Session,
      until: Long,
      out: Option[Queue[Reply]] = None,
      limits: Limits = new Limits,
      offlineSince: Option[Long] = None,
      seen: Vector[Reply] = Vector.empty,
      puzzles: Puzzles.Progress = Puzzles.Progress()
  )
  case class Running(keys: Vector[String], table: Table, scope: Scope.Closeable)
  case class Room(
      players: Set[String],
      history: Vector[Message] = Vector.empty,
      running: Option[Running] = None
  )
  case class State(
      users: Map[String, Member] = Map.empty,
      invites: Map[(String, String), Boolean] = Map.empty,
      rooms: Map[String, Room] = Map.empty
  )
  def make = for
    ref <- Ref.Synchronized.make(State())
    slots <- Semaphore.make(2)
  yield new Gateway(ref, slots)

class Gateway(ref: Ref.Synchronized[Gateway.State], slots: Semaphore):
  import Gateway.*

  val registrations = Budget(32, 3)
  private val botStarts = Budget(8, 2)

  def access(key: String, budget: Limits => Budget) =
    now.flatMap(t =>
      ref.get.flatMap(s =>
        ZIO.foreach(s.users.get(key).filter(_.until > t))(u => budget(u.limits).allow)
      )
    )

  private def now = Clock.currentTime(TimeUnit.SECONDS)

  def find(key: String) =
    now.flatMap(t => ref.get.map(_.users.get(key).filter(_.until > t).map(_.session)))

  def puzzle(key: String, catalog: Puzzles, request: PuzzleRequest) =
    now.flatMap(t =>
      ref.modify { s =>
        s.users
          .get(key)
          .filter(_.until > t)
          .flatMap { user =>
            catalog.respond(user.puzzles, request).map { (progress, page) =>
              Some(page) -> s.copy(users = s.users.updated(key, user.copy(puzzles = progress)))
            }
          }
          .getOrElse(None -> s)
      }
    )

  def create(name: Option[String], existing: String): IO[Failure, (String, Session)] =
    for
      id <- ZIO.succeed(UUID.randomUUID().toString)
      t <- now
      value = name.fold("player" + id.take(8))(_.trim)
      _ <- ZIO
        .fail(Failure.InvalidName)
        .unless(
          value.length <= Username.MaximumUserNameLength && value.exists(_.isLetterOrDigit) &&
            value.forall(c => c.isLetterOrDigit || " -+*=_!@#$%&<>.\"'".contains(c)) &&
            !value.equalsIgnoreCase("Bot")
        )
      session = Session(value)
      _ <- ref.updateZIO { s =>
        if s.users.size >= maxUsers then ZIO.fail(Failure.Busy)
        else if s.users
            .contains(existing) || s.users.values.exists(_.session.name.equalsIgnoreCase(value))
        then ZIO.fail(Failure.NameTaken)
        else
          ZIO.succeed(
            s.copy(users = s.users.updated(id, Member(session, t + ttl, offlineSince = Some(t))))
          )
      }
    yield id -> session

  def expire = now.flatMap { t =>
    ref.get.flatMap(s => ZIO.foreachDiscard(s.users.filter(_._2.until <= t).keys)(remove)) *>
      ref.updateZIO { s =>
        val stale = s.rooms.filter { (_, room) =>
          room.players.forall(k => s.users(k).offlineSince.exists(_ <= t - grace))
        }
        ZIO
          .foreachDiscard(stale.values.flatMap(_.running))(_.scope.close(Exit.unit))
          .as(s.copy(rooms = s.rooms -- stale.keys))
      }
  }

  private[server] def send(q: Queue[Reply], r: Reply): UIO[Unit] =
    q.offer(r).flatMap(ok => if ok then ZIO.unit else q.shutdown).fork.flatMap(_.await.unit)

  def remove(id: String) = ref.updateZIO { s =>
    val closed = s.rooms.filter(_._2.players(id))
    for
      _ <- ZIO.foreachDiscard(s.users.get(id).flatMap(_.out))(_.shutdown)
      _ <- ZIO.foreachDiscard(closed.values.flatMap(_.running))(_.scope.close(Exit.unit))
      _ <- ZIO.foreachDiscard(closed) { case (game, room) =>
        ZIO.foreachDiscard(room.players - id)(other =>
          ZIO.foreachDiscard(s.users(other).out)(send(_, Reply(Event.Closed, game = Some(game))))
        )
      }
    yield s.copy(
      users = s.users - id,
      rooms = s.rooms -- closed.keys,
      invites = s.invites.filterNot { case ((a, b), _) => a == id || b == id }
    )
  }

  private def detach(id: String, q: Queue[Reply]) = now.flatMap(t =>
    ref.update { s =>
      s.copy(users =
        s.users.updatedWith(id)(
          _.map(u => if u.out.contains(q) then u.copy(out = None, offlineSince = Some(t)) else u)
        )
      )
    }
  ) *> q.shutdown

  def connect(id: String, channel: WebSocketChannel, updates: Boolean = false): Task[Unit] =
    ZIO.scoped {
      for
        q <- ZIO.acquireRelease(Queue.dropping[Reply](32))(detach(id, _))
        limits <- ref.get
          .map(_.users.get(id).map(_.limits))
          .someOrFail(new IllegalStateException("Expired session"))
        previous <- Ref.make(Option.empty[Reply])
        _ <- channel
          .receiveAll {
            case ChannelEvent.UserEventTriggered(ChannelEvent.UserEvent.HandshakeComplete) =>
              ref.updateZIO { s =>
                s.users.get(id) match
                  case None    => q.shutdown.as(s)
                  case Some(u) =>
                    ZIO.foreachDiscard(u.out)(_.shutdown) *>
                      send(q, Reply(Event.Joined(u.session))).as(
                        s.copy(users =
                          s.users.updated(id, u.copy(out = Some(q), offlineSince = None))
                        )
                      )
              }
            case ChannelEvent.Read(WebSocketFrame.Text(raw)) =>
              limits.frames.allow.flatMap {
                case false => q.shutdown
                case true  =>
                  Command.decode(raw) match
                    case Left(e)    => send(q, Reply(Event.Failed(e)))
                    case Right(cmd) =>
                      val permit = cmd.action match
                        case _: Action.Invite | _: Action.Say | Action.History | Action.Sync =>
                          limits.messages.allow
                        case _: Action.Bot =>
                          ZIO.ifZIO(limits.bots.allow)(botStarts.allow, ZIO.succeed(false))
                        case _ => ZIO.succeed(true)
                      ZIO.ifZIO(permit)(
                        process(id, q, cmd),
                        send(q, Reply(Event.Failed(Failure.Busy), Some(cmd.id)))
                      )
              }
            case ChannelEvent.Read(_) => q.shutdown
            case _                    => ZIO.unit
          }
          .raceFirst(q.take.flatMap { r =>
            val encoded = if !updates then ZIO.succeed(r)
            else
              r.event match
                case _: Event.Snapshot => previous.getAndSet(Some(r)).map(Updates.compact(_, r))
                case Event.Closed | _: Event.Lobby => previous.set(None).as(r)
                case _                             => ZIO.succeed(r)
            encoded.flatMap(msg => channel.send(ChannelEvent.Read(WebSocketFrame.Text(msg.toJson))))
          }.forever)
          .raceFirst(q.awaitShutdown)
          .ensuring(channel.shutdown)
      yield ()
    }

  private def snapshot(game: String, m: Match, i: Int) =
    Reply(m.event(i), game = Some(game), revision = Some(m.revision))

  private def launch(game: String, keys: Vector[String], m: Match) =
    def reply(i: Int, r: Reply) = ref.get.flatMap { s =>
      ZIO.foreachDiscard(s.users.get(keys(i)).flatMap(_.out))(send(_, r))
    }
    def publish(next: Match) =
      ZIO.foreachDiscard(keys.indices)(i => reply(i, snapshot(game, next, i)))
    for
      scope <- Scope.make
      table <- scope.extend(Table.start(m, publish, reply, Some(slots)))
      _ <- publish(m)
    yield Running(keys, table, scope)

  private def process(id: String, q: Queue[Reply], cmd: Command): UIO[Unit] =
    val prepare = cmd.action match
      case Action.Bot(rules) =>
        ref.get.flatMap { s =>
          s.users.get(id) match
            case Some(u)
                if u.out.contains(q) && !u.seen.exists(_.request.contains(cmd.id)) &&
                  s.rooms.size < maxRooms && !s.rooms.values.exists(_.players(id)) =>
              slots.withPermit(
                ZIO
                  .attemptBlocking(
                    Table.botGame(rules, u.session.name, UUID.randomUUID().getLeastSignificantBits)
                  )
                  .orElseSucceed(None)
              )
            case _ => ZIO.none
        }
      case _ => ZIO.none
    prepare.flatMap(prepared => dispatch(id, q, cmd, prepared))

  private def dispatch(id: String, q: Queue[Reply], cmd: Command, prepared: Option[Match]) =
    now.flatMap { t =>
      ref.updateZIO { s =>
        s.users.get(id).filter(u => u.until > t && u.out.contains(q)) match
          case None    => q.shutdown.as(s)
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
            def notifyUser(k: String, reply: Reply) =
              ZIO.foreachDiscard(s.users(k).out)(send(_, reply))
            val room = cmd.game.flatMap(s.rooms.get).filter(_.players(id))
            u.seen.find(_.request.contains(cmd.id)) match
              case Some(reply) => send(q, reply).as(s)
              case None        =>
                cmd.action match
                  case Action.Start(name, rules)
                      if room.exists(r => r.running.isEmpty && r.players.size == 2) =>
                    val r = room.get
                    val peer = (r.players - id).head
                    val game = cmd.game.get
                    if s.users(peer).session.name != name || !Match.validRules(rules) then invalid
                    else
                      val lobby = Match.start(rules, me, name).copy(confirmations = Some(Set.empty))
                      launch(game, Vector(id, peer), lobby).flatMap { running =>
                        answer(
                          s.copy(rooms = s.rooms.updated(game, r.copy(running = Some(running)))),
                          Event.Ack
                        )
                      }
                  case _: Action.Bot if s.rooms.size >= maxRooms =>
                    answer(s, Event.Failed(Failure.Busy))
                  case Action.Bot(_)
                      if prepared.isDefined && s.rooms.size < maxRooms && !s.rooms.values.exists(
                        _.players(id)
                      ) =>
                    val game = UUID.randomUUID().toString
                    launch(game, Vector(id), prepared.get).flatMap { running =>
                      val r = Room(Set(id), running = Some(running))
                      answer(s.copy(rooms = s.rooms.updated(game, r)), Event.Ack, Some(game))
                    }
                  case Action.Sync
                      if s.rooms.values.exists(r => r.players(id) && r.running.isDefined) =>
                    val (game, r) = s.rooms.find((_, r) => r.players(id) && r.running.isDefined).get
                    val run = r.running.get
                    run.table.snapshot
                      .flatMap(m =>
                        send(
                          q,
                          snapshot(game, m, run.keys.indexOf(id)).copy(request = Some(cmd.id))
                        )
                      )
                      .as(s)
                  case Action.Sync if cmd.game.isEmpty =>
                    s.rooms.find((_, r) => r.players(id)) match
                      case Some((game, r)) =>
                        val peer = (r.players - id).head
                        answer(s, Event.Answer(s.users(peer).session.name, true), Some(game))
                      case None => answer(s, Event.Closed)
                  case Action.Quit if room.isDefined =>
                    val r = room.get
                    ZIO.foreachDiscard(r.running)(_.scope.close(Exit.unit)) *>
                      ZIO.foreachDiscard(r.players)(key =>
                        notifyUser(key, Reply(Event.Closed, game = cmd.game))
                      ) *>
                      answer(s.copy(rooms = s.rooms - cmd.game.get), Event.Ack)
                  case Action.Invite(name, rematch) =>
                    lookup(name) match
                      case Some(k)
                          if s.users(k).out.nonEmpty && s.invites.keys.count(_._1 == id) < 16 &&
                            !s.rooms.values.exists(r => r.players(k) || r.players(id)) =>
                        notifyUser(k, Reply(Event.Invitation(me, rematch))) *>
                          answer(s.copy(invites = s.invites.updated(id -> k, rematch)), Event.Ack)
                      case _ => invalid
                  case Action.Accept(name, accepted) =>
                    lookup(name) match
                      case Some(k)
                          if s.invites.contains(k -> id) &&
                            (!accepted || (s.rooms.size < maxRooms && !s.rooms.values
                              .exists(r => r.players(k) || r.players(id)))) =>
                        val next = s.copy(invites = if !accepted then s.invites - (k -> id)
                        else
                          s.invites.filterNot { case ((a, b), _) =>
                            a == k || b == k || a == id || b == id
                          })
                        val game = Option.when(accepted)(UUID.randomUUID().toString)
                        val joined = game.fold(next)(g =>
                          next.copy(rooms = next.rooms.updated(g, Room(Set(k, id))))
                        )
                        notifyUser(k, Reply(Event.Answer(me, accepted), game = game)) *>
                          answer(joined, Event.Ack, game)
                      case _ => invalid
                  case Action.History | Action.Sync =>
                    room.fold(invalid)(r =>
                      send(q, Reply(Event.Chat(r.history.toList), Some(cmd.id), cmd.game)).as(s)
                    )
                  case Action.Say(text) if text.trim.nonEmpty && text.length <= 512 =>
                    room.fold(invalid) { r =>
                      val msg = Message(me, text.trim)
                      val updated = r.copy(history = (r.history :+ msg).takeRight(100))
                      ZIO.foreachDiscard(r.players)(k =>
                        notifyUser(k, Reply(Event.Chat(List(msg)), game = cmd.game))
                      ) *>
                        answer(s.copy(rooms = s.rooms.updated(cmd.game.get, updated)), Event.Ack)
                    }
                  case action if room.flatMap(_.running).isDefined =>
                    val run = room.get.running.get
                    run.table
                      .submit(run.keys.indexOf(id), cmd)
                      .flatMap(ok => if ok then ZIO.succeed(s) else invalid)
                  case _ => invalid
      }
    }
