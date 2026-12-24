package pt.rmartins.battleships.backend.services

import pt.rmartins.battleships.backend.services.BotHelper.BotBoardMark._
import pt.rmartins.battleships.backend.services.BotHelper.BotBoardMarks
import pt.rmartins.battleships.shared.model.game._

trait BotHelperLogger {

  def logLine(any: => Any): Unit

  def logBotBoardMarks(boardSize: Coordinate, botBoardMarks: BotBoardMarks): Unit

  def logBotGame(gameId: GameId, rules: Rules, turnHistory: List[TurnPlay]): Unit

}

object BotHelperLogger {

  object EmptyLogger extends BotHelperLogger {
    override def logLine(any: => Any): Unit = ()

    override def logBotBoardMarks(boardSize: Coordinate, botBoardMarks: BotBoardMarks): Unit = ()

    override def logBotGame(gameId: GameId, rules: Rules, turnHistory: List[TurnPlay]): Unit = ()
  }
}
