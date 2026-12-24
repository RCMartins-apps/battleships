package pt.rmartins.battleships.shared.model.game


sealed trait PlayerRequestType

object PlayerRequestType {

  case object EditRules extends PlayerRequestType

}
