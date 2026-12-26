package pt.rmartins.battleships.server

import java.nio.file.{Files, Path, StandardOpenOption}
import java.util.UUID
import scala.util.{Random, Try, Using}
import scala.jdk.CollectionConverters.*
import pt.rmartins.battleships.shared.model.game.*
import pt.rmartins.battleships.shared.model.utils.BoardUtils
import pt.rmartins.battleships.protocol.*
import zio.json.*

object Puzzles:
  case class Progress(solved: Set[String] = Set.empty, revealed: Set[String] = Set.empty)
  case class Entry(clues: PlayerPuzzle, answer: Set[Coordinate])

  def entry(p: Puzzle): Option[Entry] =
    val c = p.playerPuzzle
    val size = c.boardSize
    p.puzzleSolution match
      case PuzzleSolution.CorrectShipBoardMarksSolution(board)
          if p.puzzleVersion == 1.0 && c.puzzleObjective == PuzzleObjective.CorrectShipBoardMarks &&
            size.min > 0 && size.max <= 50 && size == board.boardSize &&
            c.initialBoardMarks.size == size.x && c.initialBoardMarks.forall(_.size == size.y) &&
            c.turnPlayHistory.forall(play =>
              play.turnAttacks.forall(_.coordinateOpt.exists(_.isInsideBoard(size))) &&
                play.hitHints.flatMap(_.shipIdOpt).forall(Ship.allShipIdsSet)
            ) &&
            c.gameFleet.shipCounterList.forall { case (id, (n, _)) =>
              Ship.allShipIdsSet(id) && n >= 0 && n <= 100
            } &&
            board.ships.nonEmpty && board.ships.size <= 100 &&
            board.ships
              .map(_.ship.shipId.id)
              .sorted == c.gameFleet.shipsList.map(_.shipId.id).sorted &&
            board.ships.forall(s =>
              s.ship == Ship.getShip(s.ship.shipId, s.ship.rotation) &&
                BoardUtils.canPlaceInBoard(
                  board.copy(ships = board.ships.diff(List(s))),
                  s.ship,
                  s.position
                )
            ) =>
        val answer = board.ships.flatMap(_.shipActualPieces).toSet
        Option.when(BoardUtils.toList(size, c.initialBoardMarks).forall { (at, m) =>
          !m.isPermanent || m.isShip == answer(at)
        })(Entry(c, answer))
      case _ => None

  // Precompute rotations once per puzzle, then search the most constrained ship first.
  class Layouts(size: Coordinate, fleet: List[Ship]):
    private val placements = fleet.map { base =>
      (for
        ship <- Ship.allShipsUniqueRotations(base.shipId)
        x <- 0 to size.x - ship.size.x
        y <- 0 to size.y - ship.size.y
      yield ShipInBoard(ship, Coordinate(x, y))).toVector
    }

    def possible(water: Set[Coordinate], random: Option[Random] = None): Iterator[Board] =
      val options = placements.map(_.filterNot(_.shipActualPieces.exists(water))).sortBy(_.size)
      def search(board: Board, rest: List[Vector[ShipInBoard]]): Iterator[Board] = rest match
        case Nil             => Iterator.single(board)
        case choices :: tail =>
          random
            .fold(choices)(_.shuffle(choices))
            .iterator
            .filter(s => BoardUtils.canPlaceInBoard(board, s.ship, s.position))
            .flatMap(s => search(board.addShip(s), tail))
      search(Board(size, Nil), options)

  def generate(random: Random): Puzzle =
    val size = Coordinate.square(6 + random.nextInt(3))
    val small = Ship.allShipsList.filter(_.piecesSize <= 5)
    val (layouts, board) = random
      .shuffle(small)
      .combinations(3)
      .flatMap { ships =>
        val layouts = new Layouts(size, ships)
        layouts.possible(Set.empty, Some(random)).take(1).map(layouts -> _)
      }
      .next()
    val answer = board.ships.flatMap(_.shipActualPieces).toSet
    val cells =
      BoardUtils.toList(size, BoardUtils.createEmptyBoardMarks(size)).map(_._1).filterNot(answer)
    // Start with all water known. Remove a clue only if every legal layout
    // still occupies exactly the same cells, regardless of ship orientation.
    val water = random.shuffle(cells).foldLeft(cells.toSet) { (kept, at) =>
      val fewer = kept - at
      if layouts.possible(fewer).exists(_.ships.exists(_.shipActualPieces.exists(c => !answer(c))))
      then kept
      else fewer
    }
    val marks = Vector.tabulate(size.x, size.y)((x, y) =>
      (None, if water(Coordinate(x, y)) then BoardMark.Water else BoardMark.Empty)
    )
    val fleet = Fleet.fromShipsList(board.getSimpleShipsList)
    Puzzle(
      1.0,
      PlayerPuzzle(size, fleet, marks, Nil, PuzzleObjective.CorrectShipBoardMarks),
      PuzzleSolution.CorrectShipBoardMarksSolution(board)
    )

  def load(dir: Path, minimum: Int = 12): Puzzles =
    Files.createDirectories(dir)
    val loaded = Using.resource(Files.list(dir)) { files =>
      files.iterator.asScala
        .filter(_.toString.endsWith(".json"))
        .flatMap { path =>
          Try(Files.readString(path).fromJson[Puzzle].toOption.flatMap(entry)).toOption.flatten
            .map(path.getFileName.toString.stripSuffix(".json") -> _)
        }
        .toMap
    }
    val added = Iterator
      .continually(generate(Random))
      .distinct
      .take((minimum - loaded.size).max(0))
      .map { puzzle =>
        val id = UUID.randomUUID().toString
        Files.writeString(dir.resolve(id + ".json"), puzzle.toJson, StandardOpenOption.CREATE_NEW)
        id -> entry(puzzle).get
      }
      .toMap
    new Puzzles(loaded ++ added)

class Puzzles(val entries: Map[String, Puzzles.Entry]):
  import Puzzles.*
  def respond(progress: Progress, request: PuzzleRequest): Option[(Progress, PuzzlePage)] =
    val id = request match
      case PuzzleRequest.Next(previous) =>
        val others = entries.keySet -- previous
        val unseen = others -- progress.solved -- progress.revealed
        Random
          .shuffle(
            (if unseen.nonEmpty then unseen else if others.nonEmpty then others else entries.keySet)
            .toList
          )
          .headOption
      case PuzzleRequest.Check(key, _) => Some(key)
      case PuzzleRequest.Reveal(key)   => Some(key)
    id.flatMap(key =>
      entries.get(key).map { e =>
        val (updated, result, solution) = request match
          case PuzzleRequest.Check(_, cells) =>
            val ok = cells.size == e.answer.size && cells.toSet == e.answer
            val credit = ok && !progress.revealed(key)
            (
              if credit then progress.copy(solved = progress.solved + key) else progress,
              Some(ok),
              None
            )
          case PuzzleRequest.Reveal(_) =>
            (progress.copy(revealed = progress.revealed + key), None, Some(e.answer.toList))
          case _ => (progress, None, None)
        updated -> PuzzlePage(
          key,
          e.clues,
          updated.solved.size,
          entries.size,
          updated.solved(key),
          result,
          solution
        )
      }
    )
