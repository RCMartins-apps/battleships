package pt.rmartins.battleships.shared.model.game

import zio.json.{DeriveJsonDecoder, DeriveJsonEncoder, JsonDecoder, JsonEncoder}

sealed trait PuzzleObjective

object PuzzleObjective {

  implicit val puzzleObjectiveEncoder: JsonEncoder[PuzzleObjective] =
    DeriveJsonEncoder.gen[PuzzleObjective]

  implicit val puzzleObjectiveDecoder: JsonDecoder[PuzzleObjective] =
    DeriveJsonDecoder.gen[PuzzleObjective]

  case object CorrectShipBoardMarks extends PuzzleObjective

  case class WinInXTurns(maximumTurns: Int) extends PuzzleObjective

}
