package pt.rmartins.battleships.shared.model.game


case class TimeRemaining(
    totalTimeRemainingMillis: Int,
    turnTimeRemainingMillisOpt: Option[Int]
)

object TimeRemaining
