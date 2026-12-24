package pt.rmartins.battleships.shared.model.game

import zio.json.{DeriveJsonDecoder, DeriveJsonEncoder, JsonDecoder, JsonEncoder}

case class GameBonus(
    bonusType: BonusType,
    bonusRewardList: List[BonusReward]
)

object GameBonus {

  implicit val gameBonusEncoder: JsonEncoder[GameBonus] =
    DeriveJsonEncoder.gen[GameBonus]

  implicit val gameBonusDecoder: JsonDecoder[GameBonus] =
    DeriveJsonDecoder.gen[GameBonus]

}
