package pt.rmartins.battleships.server

import pt.rmartins.battleships.protocol.*
import pt.rmartins.battleships.shared.model.game.*
import zio.*
import zio.http.Response
import zio.json.*
import zio.test.*

object ProtectionSpec extends ZIOSpecDefault:
  import MatchSpec.{ready, rules, shot, sub}
  def spec = suite("public game safeguards")(
    test("atomic bursts refill and remain isolated per session") {
      for
        hub <- Gateway.make
        a <- hub.create(Some("Alice"), "")
        b <- hub.create(Some("Ben"), "")
        burst <- ZIO.collectAllPar(List.fill(12)(hub.access(a._1, _.upgrades)))
        other <- hub.access(b._1, _.upgrades)
        _ <- TestClock.adjust(1.second)
        refill <- hub.access(a._1, _.upgrades)
        empty <- hub.access(a._1, _.upgrades)
      yield assertTrue(
        burst.count(_.contains(true)) == 8,
        other.contains(true),
        refill.contains(true),
        empty.contains(false)
      )
    },
    test("presentation and transport headers respect public HTTPS") {
      val https = Main.protect(Response.ok, "https://game.example")
      val http = Main.protect(Response.ok, "http://localhost:8080")
      assertTrue(
        https.rawHeader("Content-Security-Policy").exists(_.contains("wss://game.example")),
        https.rawHeader("Strict-Transport-Security").isDefined,
        http.rawHeader("Strict-Transport-Security").isEmpty,
        http.rawHeader("Cache-Control").contains("no-store")
      )
    },
    test("invalid fleets and forged marks cannot advance a game") {
      val note = Coordinate.origin -> BoardMark.ManualShip
      val dense = rules.copy(gameFleet = Fleet.fromShips(List(Ship.Ranger -> 20)))
      assertTrue(
        !Match.validRules(dense),
        !Match.validRules(rules.copy(boardSize = Coordinate.square(21))),
        !Match.validPlacement(rules, List(sub(1).copy(id = ShipId(999)))),
        ready.act(1, Action.Mark(List(note))).isLeft,
        ready.act(0, Action.Mark(List(note, note))).isLeft,
        ready.act(0, Action.Mark(List(Coordinate.origin -> BoardMark.ShipHit))).isLeft,
        ready.act(0, Action.Mark(Nil)).isLeft
      )
    },
    test("only consecutive private projections compact and sync stays complete") {
      def snapshot(m: Match) = Reply(m.event(0), game = Some("room"), revision = Some(m.revision))
      val last = snapshot(ready)
      val current = snapshot(ready.act(0, shot(1, 2)).toOption.get)
      val compact = Updates.compact(Some(last), current)
      val sync = current.copy(request = Some("sync"))
      val gap = current.copy(revision = Some(99L))
      val other = current.copy(game = Some("second"))
      val restored = compact.event match
        case Event.Update(_, v) => Event.Snapshot(rules, Updates.expand(ready.view(0), v))
        case _                  => Event.Closed
      assertTrue(
        restored == current.event,
        compact.toJson.length < current.toJson.length,
        !compact.toJson.contains(sub(5).toJson),
        Updates.compact(Some(last), gap) == gap,
        Updates.compact(Some(last), sync) == sync,
        Updates.compact(Some(last), other) == other
      )
    }
  )
