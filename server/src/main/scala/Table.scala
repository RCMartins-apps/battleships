package pt.rmartins.battleships.server

import pt.rmartins.battleships.backend.services.{BotHelper, BotHelperLogger}
import pt.rmartins.battleships.protocol.*
import pt.rmartins.battleships.shared.model.game.*
import zio.*

object Table:
  case class Input(index: Int, cmd: Command)
  private enum Work:
    case User(input: Input)
    case Computer(revision: Long, fire: Action)
    case Tick

  def botGame(rules: Rules, name: String, seed: Long): Option[Match] =
    Option.when(Match.validRules(rules))(()).flatMap { _ =>
      (0 until 8).iterator
        .flatMap { attempt =>
          BotHelper.placeShipsAtRandom(
            rules.boardSize,
            rules.gameFleet.shipsList,
            Some(seed + attempt)
          )
        }
        .nextOption()
        .flatMap { ships =>
          val ps = ships.map(s => Placement(s.ship.shipId, s.ship.rotation, s.position))
          Match.start(rules, name, "Bot").act(1, Action.Place(ps)).toOption
        }
    }

  def botAction(m: Match): UIO[Action] =
    val open = m.targets.toList.sortBy(c => (c.x, c.y))
    val types = m.attacks.take(open.size)
    val choose = ZIO
      .attemptBlocking {
        val helper = new BotHelper(GameId("bot"), m.rules, BotHelperLogger.EmptyLogger)
        m.current.plays.reverse.foreach(helper.updateBotBoardMarks)
        helper.placeAttacks(types, Some(m.revision)).flatMap(_.coordinateOpt).filter(m.targets)
      }
      .orElseSucceed(Nil)
    choose.map { preferred =>
      val shots = types.zip((preferred ++ open).distinct).map((kind, c) => Attack(kind, Some(c)))
      Action.Fire(m.current.turn, shots)
    }

  def start(
      initial: Match,
      publish: Match => UIO[Unit],
      respond: (Int, Reply) => UIO[Unit],
      workers: Option[Semaphore] = None
  ) =
    for
      queue <- ZIO.acquireRelease(Queue.dropping[Work](64))(_.shutdown)
      state <- Ref.make(initial)
      stamp <- Clock.nanoTime.flatMap(Ref.make(_))
      table = new Table(queue, state, stamp, publish, respond, workers)
      _ <- table.run.forkScoped
    yield table

final class Table private (
    queue: Queue[Table.Work],
    state: Ref[Match],
    stamp: Ref[Long],
    publish: Match => UIO[Unit],
    respond: (Int, Reply) => UIO[Unit],
    workers: Option[Semaphore]
):
  import Table.*
  def submit(index: Int, cmd: Command) = queue.offer(Work.User(Input(index, cmd)))
  def snapshot = state.get
  def closed = queue.isShutdown

  private def run = ZIO.scoped {
    def schedule(m: Match) =
      def choose = workers.fold(botAction(m))(_.withPermit(botAction(m)))
      (ZIO.sleep(300.millis) *> ZIO.suspendSucceed(choose).flatMap { a =>
        queue.offer(Work.Computer(m.revision, a)).repeatUntil(identity)
      }).forkScoped.unit.when(m.playing && m.current.name == "Bot").unit

    def change(m: Match) = state.set(m) *> publish(m) *> schedule(m)
    def handle(work: Work) = for
      now <- Clock.nanoTime
      before <- stamp.getAndSet(now)
      old <- state.get
      timed = old.tick(now - before)
      m = if old.winner != timed.winner then timed.copy(revision = old.revision + 1) else timed
      _ <- state.set(m)
      _ <- publish(m).when(m.winner != old.winner)
      _ <- work match
        case Work.Tick                  => ZIO.unit
        case Work.Computer(rev, action) =>
          if rev == m.revision && m.playing then
            ZIO.foreachDiscard(m.act(m.active, action).toOption)(change)
          else ZIO.unit
        case Work.User(Input(i, cmd)) =>
          val result = if !cmd.revision.contains(m.revision) then Left(Failure.Stale)
          else m.act(i, cmd.action)
          result match
            case Left(err) =>
              respond(i, Reply(Event.Failed(err), Some(cmd.id), cmd.game, Some(m.revision)))
            case Right(next) =>
              change(next) *> respond(
                i,
                Reply(Event.Ack, Some(cmd.id), cmd.game, Some(next.revision))
              )
    yield ()
    for
      initial <- state.get
      _ <- schedule(initial)
      _ <- (ZIO.sleep(200.millis) *> queue.offer(Work.Tick)).forever.forkScoped
        .when(initial.confirmations.isDefined || initial.rules.timeLimit.toOption.nonEmpty)
      _ <- queue.take.flatMap(handle).forever
    yield ()
  }
