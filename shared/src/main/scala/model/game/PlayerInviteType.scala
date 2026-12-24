package pt.rmartins.battleships.shared.model.game


sealed trait PlayerInviteType

object PlayerInviteType {

  case object Play extends PlayerInviteType

  case object Rematch extends PlayerInviteType

}
