import pt.rmartins.battleships.shared.model.game._
import pt.rmartins.battleships.shared.model.utils.BoardUtils
import java.nio.file.{Files, Paths}

object CheckPuzzle extends App {
  val size = Coordinate(1, 1)
  val expected = Puzzle(
    1.0,
    PlayerPuzzle(
      size,
      Fleet(List(Ship.Submarine.shipId -> (1, Rotation.Rotation0))),
      BoardUtils.createEmptyBoardMarks(size),
      Nil,
      PuzzleObjective.CorrectShipBoardMarks
    ),
    PuzzleSolution.CorrectShipBoardMarksSolution(
      Board(size, List(ShipInBoard(Ship.Submarine, Coordinate(0, 0))))
    )
  )
  val json = Files.readString(Paths.get("submarine.json"))
  val encoded = Puzzle.puzzleEncoder.encodeJson(expected, None).toString
  println(encoded)
  assert(Puzzle.puzzleDecoder.decodeJson(json) == Right(expected))
  assert(Puzzle.puzzleDecoder.decodeJson(encoded) == Right(expected))
  assert(Puzzle.puzzleDecoder.decodeJson("{}").isLeft)
  println("Legacy puzzle checks passed")
}
