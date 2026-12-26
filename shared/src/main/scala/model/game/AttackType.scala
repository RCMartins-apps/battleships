package pt.rmartins.battleships.shared.model.game

import zio.json.{DeriveJsonDecoder, DeriveJsonEncoder, JsonDecoder, JsonEncoder}

sealed trait AttackType

object AttackType {
  // ZIO JSON 0.1.5 stored singleton cases as tagged objects in legacy files.
  private given zio.json.JsonCodecConfiguration =
    zio.json.JsonCodecConfiguration(enumValuesAsStrings = false)

  implicit val attackTypeEncoder: JsonEncoder[AttackType] =
    DeriveJsonEncoder.gen[AttackType]

  implicit val attackTypeDecoder: JsonDecoder[AttackType] =
    DeriveJsonDecoder.gen[AttackType]

  case object Simple extends AttackType

  case object Radar extends AttackType

  val all: List[AttackType] =
    List(Simple, Radar)

}
