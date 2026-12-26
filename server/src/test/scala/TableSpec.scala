package pt.rmartins.battleships.server

import pt.rmartins.battleships.protocol.*
import pt.rmartins.battleships.shared.model.game.*
import zio.*
import zio.test.*

object TableSpec extends ZIOSpecDefault:
  import MatchSpec.{ready, rules, shot}
  def spec = suite("match queues")(
    test("duplicate revisions, isolation and finalization") {
      for
        replies <- Queue.unbounded[Reply]
        first <- ZIO.scoped {
          val game = ready.copy(sides = ready.sides.updated(1, Side("Ben", ready.enemy.ships)))
          for
            a <- Table.start(game, _ => ZIO.unit, (_, r) => replies.offer(r).unit)
            b <- Table.start(game, _ => ZIO.unit, (_, _) => ZIO.unit)
            cmd = Command(1, "a", shot(1, 1), revision = Some(game.revision))
            _ <- a.submit(0, cmd).zipPar(a.submit(0, cmd.copy(id = "b")))
            results <- replies.takeN(2)
            untouched <- b.snapshot
            _ <- ZIO
              .fail("isolation")
              .unless(
                untouched == game &&
                  results.map(_.event).toList == List(Event.Ack, Event.Failed(Failure.Stale))
              )
          yield a
        }
        closed <- first.closed
      yield assertTrue(closed)
    },
    test("bot replies through its queue") {
      for
        updates <- Queue.unbounded[Match]
        start = ready.act(0, shot(1, 1)).toOption.get
        _ <- Table.start(start, m => updates.offer(m).unit, (_, _) => ZIO.unit)
        _ <- TestClock.adjust(1.second)
        played <- updates.take
      yield assertTrue(
        played.sides(1).plays.size == 1,
        played.active == 0 || played.winner.nonEmpty
      )
    },
    test("timeout wins at the deadline even with a pending action") {
      val timed = ready.copy(
        rules = rules.copy(timeLimit = RuleTimeLimit.WithRuleTimeLimit(1, None)),
        sides = ready.sides.map(_.copy(timer = Some(Timer(1000000000L, 0))))
      )
      for
        updates <- Queue.unbounded[Match]
        table <- Table.start(timed, m => updates.offer(m).unit, (_, _) => ZIO.unit)
        _ <- TestClock.adjust(1.second)
        _ <- table.submit(0, Command(1, "late", shot(1, 5), revision = Some(timed.revision)))
        result <- updates.take
      yield assertTrue(result.winner.contains(1), result.sides(0).plays.isEmpty)
    }
  ) @@ TestAspect.timeout(20.seconds)
