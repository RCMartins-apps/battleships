package pt.rmartins.battleships.shared.model.game


case class Username(username: String) {

  def trim: Username = Username(username.trim)

  def toLowerCase: Username = Username(username.toLowerCase)

  override def toString: String = username

}

object Username {

  val MaximumUserNameLength: Int = 25

}
