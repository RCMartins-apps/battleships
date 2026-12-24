package pt.rmartins.battleships.shared.model.game


sealed trait UserError

object UserError {

  case object InviteItself extends UserError

  case class UsernameNotFound(username: Username) extends UserError

}
