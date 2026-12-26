package pt.rmartins.battleships.shared.model.game

import zio.json.{DeriveJsonDecoder, DeriveJsonEncoder, JsonDecoder, JsonEncoder}

sealed trait BonusType

object BonusType {
  // ZIO JSON 0.1.5 stored singleton cases as tagged objects in legacy files.
  private given zio.json.JsonCodecConfiguration =
    zio.json.JsonCodecConfiguration(enumValuesAsStrings = false)

  implicit val bonusTypeEncoder: JsonEncoder[BonusType] =
    DeriveJsonEncoder.gen[BonusType]

  implicit val bonusTypeDecoder: JsonDecoder[BonusType] =
    DeriveJsonDecoder.gen[BonusType]

  case object FirstBlood extends BonusType

  case object DoubleKill extends BonusType

  case object TripleKill extends BonusType

  case object UltraKill extends BonusType

  val AllBonusType: List[BonusType] =
    List(FirstBlood, DoubleKill, TripleKill, UltraKill)

}
