package pt.rmartins.battleships.server

import pt.rmartins.battleships.protocol.*
import pt.rmartins.battleships.shared.model.game.*
import pt.rmartins.battleships.shared.model.utils.BoardUtils

case class Timer(total: Long, allowance: Long):
  def view = ClockView(total / 1000000, allowance / 1000000)
  def tick(nanos: Long): Timer =
    val elapsed = nanos.max(0L)
    Timer((total - (elapsed - allowance).max(0L)).max(0L), (allowance - elapsed).max(0L))

case class Side(
    name: String,
    ships: List[Placement] = Nil,
    turn: Turn = Turn(1, None),
    plays: List[TurnPlay] = Nil,
    marks: Map[Coordinate, BoardMark] = Map.empty,
    extras: List[List[AttackType]] = Nil,
    timer: Option[Timer] = None
):
  lazy val hits = plays
    .flatMap(_.turnAttacks.collect { case Attack(AttackType.Simple, Some(c)) =>
      c
    })
    .toSet
  lazy val fleet = ships.map(p => ShipInBoard(Ship.getShip(p.id, p.rotation), p.at))
  def ready = ships.nonEmpty
  def free(c: Coordinate) = !hits(c) && !marks.get(c).contains(BoardMark.Water)

case class Match(
    rules: Rules,
    sides: Vector[Side],
    active: Int = 0,
    winner: Option[Int] = None,
    revision: Long = 0,
    confirmations: Option[Set[Int]] = None,
    request: Option[Int] = None,
    round: Int = 0,
    starter: Int = 0
):
  def playing = sides.forall(_.ready) && winner.isEmpty
  def current = sides(active)
  def enemy = sides(1 - active)
  def attacks = current.extras.headOption.getOrElse(rules.defaultTurnAttacks)
  def targets = Coordinate.fill(rules.boardSize).filter(current.free)
  def view(i: Int): View =
    val p = sides(i)
    val other = sides(1 - i)
    val myTurn = playing && active == i
    View(
      p.ships,
      other.name,
      p.ready,
      other.ready,
      p.plays,
      other.plays,
      p.marks.toList,
      Option.when(myTurn)(p.turn),
      if myTurn then attacks else Nil,
      winner.map(sides(_).name),
      p.timer.map(_.view),
      other.timer.map(_.view),
      request.map(sides(_).name),
      round
    )

  def event(i: Int): Event = confirmations match
    case Some(confirmed) => Event.Lobby(sides(1 - i).name, rules, confirmed(i), confirmed(1 - i))
    case None            => Event.Snapshot(rules, view(i))

  private def propose(patch: PreGameRulesPatch): Option[Match] =
    val fleet = patch.gameFleetPatch match
      case None              => patch.fleetReplacement.getOrElse(rules.gameFleet)
      case Some((id, count)) =>
        val rotation = rules.gameFleet.shipCounterMap.get(id).fold(Rotation.Rotation0)(_._2)
        Fleet(rules.gameFleet.updateCounter(id, count, rotation))
    val updated = Rules(
      patch.boardSizePatch.getOrElse(rules.boardSize),
      fleet,
      patch.defaultTurnAttacksPatch.getOrElse(rules.defaultTurnAttacks),
      patch.gameBonusesPatch.getOrElse(rules.gameBonuses),
      patch.timeLimitPatch.getOrElse(rules.timeLimit)
    )
    Option.when(patch.containsPatch && Match.validRules(updated))(
      copy(rules = updated, confirmations = Some(Set.empty))
    )

  private def fresh =
    val first = if winner.isDefined then 1 - starter else starter
    Match
      .start(rules, sides(0).name, sides(1).name)
      .copy(round = round + 1, active = first, starter = first)

  private def put(i: Int, side: Side) = copy(sides = sides.updated(i, side))
  def tick(elapsed: Long): Match =
    if !playing then this
    else
      current.timer.fold(this) { clock =>
        val left = clock.tick(elapsed)
        put(active, current.copy(timer = Some(left)))
          .copy(winner = Option.when(left.total == 0)(1 - active))
      }

  def act(i: Int, action: Action): Either[Failure, Match] =
    val p = sides(i)
    val next = action match
      case Action.RulesChange(patch) if confirmations.isDefined => propose(patch)
      case Action.ConfirmRules(yes) if confirmations.isDefined  =>
        val confirmed = if yes then confirmations.get + i else confirmations.get - i
        Some(if confirmed.size == 2 then fresh else copy(confirmations = Some(confirmed)))
      case _ if confirmations.isDefined => None
      case Action.EditRequest if !playing && request.isEmpty && !sides.exists(_.name == "Bot") =>
        Some(copy(request = Some(i)))
      case Action.EditAnswer(yes) if request.contains(1 - i) =>
        if !yes then Some(copy(request = None))
        else if winner.isDefined then Some(fresh)
        else Some(copy(confirmations = Some(Set.empty), request = None))
      case _ if request.isDefined => None
      case Action.GiveTime(seconds)
          if playing && seconds > 0 && seconds <= 60 && !sides.exists(_.name == "Bot") =>
        val peer = sides(1 - i)
        peer.timer.filter(_.total <= (86400L - seconds) * 1000000000L).map { clock =>
          val increased = clock.copy(total = clock.total + seconds * 1000000000L)
          put(1 - i, peer.copy(timer = Some(increased)))
        }
      case Action.Place(ps) if !p.ready && Match.validPlacement(rules, ps) =>
        Some(put(i, p.copy(ships = ps)))
      case Action.CancelPlacement if p.ready && !playing && winner.isEmpty =>
        Some(put(i, p.copy(ships = Nil)))
      case Action.Mark(changes)
          if playing && active == i && changes.nonEmpty && changes.size <= 32 &&
            changes.map(_._1).distinct.size == changes.size && changes.forall { (c, mark) =>
              c.isInsideBoard(rules.boardSize) && p
                .free(c) && !mark.isPermanent && !p.marks.get(c).exists(_.isPermanent)
            } =>
        Some(put(i, p.copy(marks = p.marks ++ changes)))
      case Action.Fire(turn, shots) if playing && i == active && turn == p.turn =>
        val coords = shots.flatMap(_.coordinateOpt)
        Option.when(
          shots.nonEmpty && shots.map(_.attackType) == attacks.take(targets.size) &&
            coords.distinct.size == shots.size && coords.forall(targets)
        )(fire(shots))
      case Action.Quit if winner.isEmpty => Some(copy(winner = Some(1 - i)))
      case _                             => None
    next.map(_.copy(revision = revision + 1)).toRight(Failure.InvalidAction)

  private def fire(shots: List[Attack]): Match =
    val simple = shots.collect { case Attack(AttackType.Simple, Some(c)) => c }
    def at(c: Coordinate) = enemy.fleet.find(_.contains(c))
    val all = current.hits ++ simple
    val hints = simple
      .groupBy(at)
      .toList
      .flatMap {
        case (None, water)      => water.map(_ => HitHint.Water)
        case (Some(ship), hits) =>
          val destroyed = ship.shipActualPieces.forall(all)
          hits.indices.map(i => HitHint.ShipHit(ship.ship.shipId, i == 0 && destroyed))
      }
      .sortBy(h => (h.isDestroyed || h.isWater, h.shipIdOpt.fold(Int.MaxValue)(_.id)))
    val radar = shots.collect { case Attack(AttackType.Radar, Some(c)) =>
      c -> (if at(c).isDefined then BoardMark.ShipHit else BoardMark.Water)
    }
    val marks = current.marks ++ radar
    val inferred =
      if hints.forall(_.isWater) then marks ++ simple.map(_ -> BoardMark.Water)
      else if hints.forall(_.isShip) then
        val hits = marks ++ simple.map(_ -> BoardMark.ShipHit)
        if hints.forall(_.shipIdOpt.contains(Ship.Submarine.shipId)) then
          hits ++ simple
            .flatMap(_.get8CoorAround)
            .filter(_.isInsideBoard(rules.boardSize))
            .map(_ -> BoardMark.Water)
        else hits
      else marks
    val played =
      current.copy(plays = TurnPlay(current.turn, shots, hints) :: current.plays, marks = inferred)
    if enemy.fleet.forall(_.shipActualPieces.forall(all)) then
      put(active, played).copy(winner = Some(active))
    else advance(played, hints.count(_.isDestroyed))

  private def advance(p: Side, kills: Int): Match =
    val earned = rules.gameBonuses
      .filter { b =>
        b.bonusType match
          case BonusType.FirstBlood =>
            kills > 0 && !sides.exists(_.plays.exists(_.hitHints.exists(_.isDestroyed)))
          case BonusType.DoubleKill => kills == 2
          case BonusType.TripleKill => kills == 3
          case BonusType.UltraKill  => kills == 4
      }
      .flatMap(_.bonusRewardList.collect { case BonusReward.ExtraTurn(types) => types })
    val queue = p.extras.drop(1) ++ earned
    val nextTurn = if queue.isEmpty then Turn(p.turn.currentTurn + 1, None)
    else Turn(p.turn.currentTurn, Some(p.turn.extraTurn.getOrElse(0) + 1))
    val next = put(active, p.copy(turn = nextTurn, extras = queue))
      .copy(active = if queue.isEmpty then 1 - active else active)
    next.put(
      next.active,
      next.current.copy(timer = next.current.timer.map { clock =>
        clock.copy(allowance = Match.timer(rules).fold(0L)(_.allowance))
      })
    )

object Match:
  def timer(r: Rules) = r.timeLimit.toOption.map { limit =>
    Timer(
      limit.initialTotalTimeSeconds * 1000000000L,
      limit.additionalTurnTimeSeconds.fold(0L)(_._1 * 1000000000L)
    )
  }

  def validRules(r: Rules): Boolean =
    def validAttacks(xs: List[AttackType]) =
      xs.nonEmpty && xs.size <= 10
    r.boardSize.min > 0 && r.boardSize.max <= 20 &&
    r.gameFleet.shipCounterList.forall { case (id, (n, _)) =>
      Ship.allShipIdsSet(id) && n >= 0 && n <= 100
    } && r.gameFleet.shipCounterMap.size == r.gameFleet.shipCounterList.size &&
    r.gameFleet.shipAmount > 0 && r.gameFleet.shipAmount <= 100 &&
    r.gameFleet.shipsList.map(_.piecesSize).sum <= r.boardSize.x * r.boardSize.y &&
    r.gameFleet.shipsList.forall(ship =>
      Ship
        .allShipsUniqueRotations(ship.shipId)
        .exists(_.size <= r.boardSize)
    ) &&
    r.gameBonuses.map(_.bonusType).distinct.size == r.gameBonuses.size &&
    r.defaultTurnAttacks.headOption.contains(AttackType.Simple) && validAttacks(
      r.defaultTurnAttacks
    ) && r.gameBonuses.size <= 4 &&
    r.gameBonuses.forall(b =>
      b.bonusRewardList.size <= 10 && b.bonusRewardList.forall { case BonusReward.ExtraTurn(xs) =>
        validAttacks(xs)
      }
    ) && r.timeLimit.toOption.forall(t =>
      t.initialTotalTimeSeconds > 0 &&
        t.initialTotalTimeSeconds <= 86400 && t.additionalTurnTimeSeconds.forall((s, _) =>
          s >= 0 && s <= 86400
        )
    )

  def validPlacement(r: Rules, ps: List[Placement]): Boolean =
    if ps.size != r.gameFleet.shipAmount then return false
    val counts = ps.groupMapReduce(_.id)(_ => 1)(_ + _)
    counts == r.gameFleet.shipCounterMap.collect { case (id, (n, _)) if n > 0 => id -> n } &&
    ps.foldLeft(Option(Board(r.boardSize, Nil))) { (acc, p) =>
      val ship = Ship.getShip(p.id, p.rotation)
      acc.filter(BoardUtils.canPlaceInBoard(_, ship, p.at)).map(_.addShip(ShipInBoard(ship, p.at)))
    }.isDefined

  def start(r: Rules, a: String, b: String) =
    Match(r, Vector(a, b).map(n => Side(n, timer = timer(r))))
