package pt.rmartins.battleships.shared.model.game


case class GameState(
    gameId: GameId,
    rules: Rules,
    me: Player,
    enemy: SimplePlayer,
    gameMode: GameMode
)

object GameState
