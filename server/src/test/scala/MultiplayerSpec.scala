package pt.rmartins.battleships.server

import pt.rmartins.battleships.protocol.*
import pt.rmartins.battleships.shared.model.game.*
import zio.test.*

object MultiplayerSpec extends ZIOSpecDefault:
  import MatchSpec.{rules, shot, sub}
  val timed = rules.copy(timeLimit = RuleTimeLimit.WithRuleTimeLimit(120, None))
  val lobby = Match.start(timed, "Ada", "Ben").copy(confirmations = Some(Set.empty))
  val yes = Action.ConfirmRules(true)
  val placeA = Action.Place(List(sub(0)))
  val placeB = Action.Place(List(sub(5)))
  def applyAction(m: Match, i: Int, a: Action) = m.act(i, a).toOption.get
  val placing = applyAction(applyAction(lobby, 0, yes), 1, yes)
  val live = applyAction(applyAction(placing, 0, placeA), 1, placeB)

  def spec = suite("multiplayer")(
    test("only the agreed rules start a game") {
      val first = applyAction(lobby, 0, yes)
      val patch = PreGameRulesPatch(gameFleetPatch = Some(ShipId(0) -> 2))
      val revised = applyAction(first, 1, Action.RulesChange(patch))
      val second = applyAction(revised, 1, yes)
      val invalid = patch.copy(boardSizePatch = Some(Coordinate.square(-1)))
      assertTrue(
        first.act(0, placeA).isLeft,
        first.act(1, Action.RulesChange(invalid)).isLeft,
        revised.confirmations.contains(Set.empty[Int]),
        revised.rules.gameFleet.shipAmount == 2,
        second.event(0) == Event.Lobby("Ben", revised.rules, false, true),
        second.act(1, yes).exists(_.confirmations.isDefined),
        placing.confirmations.isEmpty
      )
    },
    test("editing needs consent and clears both placements") {
      val half = applyAction(placing, 0, placeA)
      val asked = applyAction(half, 1, Action.EditRequest)
      val accepted = applyAction(asked, 0, Action.EditAnswer(true))
      val restarted = applyAction(applyAction(accepted, 0, yes), 1, yes)
      assertTrue(
        asked.act(1, Action.EditAnswer(true)).isLeft,
        asked.act(1, placeB).isLeft,
        asked.act(0, Action.EditRequest).isLeft,
        asked.act(0, Action.EditAnswer(false)).exists(_.sides == half.sides),
        restarted.sides.forall(!_.ready),
        live.act(0, Action.EditRequest).isLeft,
        live.act(0, Action.CancelPlacement).isLeft
      )
    },
    test("time gifts only credit the other player in a running match") {
      val updated = applyAction(live, 0, Action.GiveTime(30))
      assertTrue(
        placing.act(0, Action.GiveTime(30)).isLeft,
        live.act(0, Action.GiveTime(-1)).isLeft,
        live.act(0, Action.GiveTime(61)).isLeft,
        updated.view(0).clock == live.view(0).clock,
        updated.view(1).clock.contains(ClockView(150000L, 0L))
      )
    },
    test("rematch requires the other player and clears private history") {
      val won = applyAction(live, 0, shot(1, 5))
      val asked = applyAction(won, 1, Action.EditRequest)
      val next = applyAction(asked, 0, Action.EditAnswer(true))
      assertTrue(
        won.winner.contains(0),
        asked.act(1, Action.EditAnswer(true)).isLeft,
        next.winner.isEmpty,
        next.active == 1,
        next.revision > won.revision,
        next.sides.forall(p => !p.ready && p.plays.isEmpty && p.marks.isEmpty)
      )
    }
  )
