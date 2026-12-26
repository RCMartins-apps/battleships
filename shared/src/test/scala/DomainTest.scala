package pt.rmartins.battleships

import shared.model.game.*
import shared.model.utils.BoardUtils
import zio.json.*

class DomainTest extends munit.FunSuite:
  test("legacy submarine puzzle decodes with nested tuples and numeric rotations"):
    val size = Coordinate(1, 1)
    val expected = Puzzle(
      1.0,
      PlayerPuzzle(
        size,
        Fleet(List(ShipId(0) -> (1, Rotation.Rotation0))),
        BoardUtils.createEmptyBoardMarks(size),
        Nil,
        PuzzleObjective.CorrectShipBoardMarks
      ),
      PuzzleSolution.CorrectShipBoardMarksSolution(
        Board(size, List(ShipInBoard(Ship.Submarine, Coordinate(0, 0))))
      )
    )
    assertEquals(Fixtures.puzzle.fromJson[Puzzle], Right(expected))
    assertEquals(expected.toJson.fromJson[Puzzle], Right(expected))
    assert("4".fromJson[Rotation].isLeft)

  test("fleet rotations preserve shape and normalize coordinates"):
    Ship.allShipsList.foreach { ship =>
      assertEquals(ship.rotateBy(4), ship)
      assertEquals(ship.rotateBy(-1).rotateBy(1), ship)
    }

  test("edges, overlap and diagonal contact"):
    val board = Board(Coordinate(6, 6), List(ShipInBoard(Ship.Submarine, Coordinate(0, 0))))
    def fits(x: Int, y: Int) = BoardUtils.canPlaceInBoard(board, Ship.Skeeter, Coordinate(x, y))
    assert(fits(5, 4))
    assert(!fits(5, 5))
    assert(!fits(-1, 2))
    assert(!fits(0, 0))
    assert(!fits(1, 1))
