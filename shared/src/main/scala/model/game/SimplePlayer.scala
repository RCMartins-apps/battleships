package pt.rmartins.battleships.shared.model.game


case class SimplePlayer(
    username: Username,
    isHuman: Boolean,
    boardSize: Coordinate,
    turnPlayHistory: List[TurnPlay]
)

object SimplePlayer
