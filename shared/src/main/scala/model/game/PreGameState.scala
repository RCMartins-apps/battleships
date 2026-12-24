package pt.rmartins.battleships.shared.model.game


case class PreGameState(
    gameId: GameId,
    enemyUsername: Username,
    confirmRules: Boolean,
    enemyConfirmedRules: Boolean,
    rules: Rules
)

object PreGameState
