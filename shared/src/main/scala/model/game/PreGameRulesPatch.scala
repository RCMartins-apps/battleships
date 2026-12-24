package pt.rmartins.battleships.shared.model.game


case class PreGameRulesPatch(
    boardSizePatch: Option[Coordinate] = None,
    gameFleetPatch: Option[(ShipId, Int)] = None,
    defaultTurnAttacksPatch: Option[List[AttackType]] = None,
    gameBonusesPatch: Option[List[GameBonus]] = None,
    timeLimitPatch: Option[RuleTimeLimit] = None,
    fleetReplacement: Option[Fleet] = None
) {
  def containsPatch: Boolean =
    List(
      boardSizePatch,
      gameFleetPatch,
      defaultTurnAttacksPatch,
      gameBonusesPatch,
      timeLimitPatch,
      fleetReplacement
    ).exists(_.nonEmpty)

}

object PreGameRulesPatch:
  given zio.json.JsonCodec[PreGameRulesPatch] = zio.json.DeriveJsonCodec.gen[PreGameRulesPatch]
