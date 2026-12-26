package pt.rmartins.battleships.server

import pt.rmartins.battleships.protocol.*
import pt.rmartins.battleships.shared.model.game.*
import zio.test.*
import zio.json.*

object MatchSpec extends ZIOSpecDefault:
  val rules = Rules(
    Coordinate.square(6),
    Fleet(List(ShipId(0) -> (1, Rotation.Rotation0))),
    List(AttackType.Simple),
    Nil,
    RuleTimeLimit.WithoutRuleTimeLimit
  )
  def sub(n: Int) = Placement(ShipId(0), Rotation.Rotation0, Coordinate.square(n))
  def shot(turn: Int, n: Int) =
    Action.Fire(Turn(turn, None), List(Attack(AttackType.Simple, Some(Coordinate.square(n)))))
  val start = Match.start(rules, "Ada", "Bot")
  val half = start.act(0, Action.Place(List(sub(0)))).toOption.get
  val ready = half.act(1, Action.Place(List(sub(5)))).toOption.get

  def spec = suite("match")(
    test("phase 0 bot transcript and private snapshots") {
      val a = ready.act(0, shot(1, 1)).toOption.get
      val b = a.act(1, shot(1, 2)).toOption.get
      val c = b.act(0, shot(2, 5)).toOption.get
      assertTrue(
        ready.act(1, shot(1, 0)).isLeft,
        a.active == 1,
        b.active == 0,
        a.sides(0).marks(Coordinate.square(1)) == BoardMark.Water,
        b.act(0, shot(1, 5)).isLeft,
        b.act(0, shot(2, 1)).isLeft,
        b.act(0, shot(2, 6)).isLeft,
        c.winner.contains(0),
        c.sides(0).plays.head.hitHints.exists(_.isDestroyed),
        !b.view(0).toJson.contains(sub(5).toJson),
        b.view(1).own == List(sub(5))
      )
    },
    test("cancel, reject illegal fleets, quit and mark") {
      val mark = Action.Mark(List(Coordinate.square(4) -> BoardMark.ManualShip))
      assertTrue(
        half.act(0, Action.CancelPlacement).exists(!_.sides(0).ready),
        start.act(0, Action.Place(List(sub(-1)))).isLeft,
        start.act(0, Action.Place(List(sub(1), sub(2)))).isLeft,
        ready.act(0, Action.CancelPlacement).isLeft,
        ready.act(0, Action.Quit).exists(_.winner.contains(1)),
        ready.act(0, mark).exists(_.view(1).marks.isEmpty)
      )
    },
    test("phase 0 allowance, last nanosecond and timeout") {
      val timed =
        ready.copy(sides = ready.sides.map(_.copy(timer = Some(Timer(3000000000L, 1000000000L)))))
      assertTrue(
        timed.tick(1500000000L).view(0).clock.contains(ClockView(2500, 0)),
        timed.tick(1500000000L).view(1).opponentClock.contains(ClockView(2500, 0)),
        timed.tick(1500000000L).view(1).clock.contains(ClockView(3000, 1000)),
        timed.tick(1000000000L).current.timer.contains(Timer(3000000000L, 0)),
        timed.tick(3999999999L).current.timer.contains(Timer(1, 0)),
        timed.tick(4000000000L).winner.contains(1),
        timed.tick(5000000000L).current.timer.contains(Timer(0, 0))
      )
    },
    test("first blood grants radar without spending a simple shot") {
      val r = rules.copy(
        gameFleet = Fleet(List(ShipId(0) -> (2, Rotation.Rotation0))),
        gameBonuses =
          List(GameBonus(BonusType.FirstBlood, List(BonusReward.ExtraTurn(List(AttackType.Radar)))))
      )
      val place = Action.Place(List(sub(0), sub(5)))
      val first = Match
        .start(r, "Ada", "Ben")
        .act(0, place)
        .flatMap(_.act(1, place))
        .flatMap(_.act(0, shot(1, 0)))
        .toOption
        .get
      val radar =
        Action.Fire(Turn(1, Some(1)), List(Attack(AttackType.Radar, Some(Coordinate.square(5)))))
      val next = first.act(0, radar).toOption.get
      assertTrue(
        first.active == 0,
        next.active == 1,
        next.winner.isEmpty,
        next.sides(0).marks(Coordinate.square(5)) == BoardMark.ShipHit
      )
    }
  )
