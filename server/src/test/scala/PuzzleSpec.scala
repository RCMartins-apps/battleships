package pt.rmartins.battleships.server

import java.nio.file.{Files, Path}
import scala.util.Random
import scala.jdk.CollectionConverters.*
import pt.rmartins.battleships.shared.model.game.*
import pt.rmartins.battleships.shared.model.utils.BoardUtils
import pt.rmartins.battleships.protocol.*
import zio.*
import zio.json.*
import zio.test.*

object PuzzleSpec extends ZIOSpecDefault:
  import PuzzleRequest.*
  def spec = suite("puzzles")(
    test("imported shots must point to a cell on the puzzle grid") {
      val puzzle = Puzzles.generate(new Random(5))
      val clues = puzzle.playerPuzzle
      def withShot(at: Option[Coordinate]) =
        val play = TurnPlay(Turn(3, None), List(Attack(AttackType.Simple, at)), List(HitHint.Water))
        Puzzles.entry(puzzle.copy(playerPuzzle = clues.copy(turnPlayHistory = List(play))))
      val water = BoardUtils
        .toList(clues.boardSize, clues.initialBoardMarks)
        .collectFirst { case (at, BoardMark.Water) => at }
      assertTrue(
        withShot(water).isDefined,
        withShot(None).isEmpty,
        withShot(Some(Coordinate(clues.boardSize.x, 0))).isEmpty
      )
    },
    test("water clues leave exactly one possible occupied set") {
      val rng = new Random(7)
      assertTrue(List.fill(12)(Puzzles.generate(rng)).forall { puzzle =>
        val e = Puzzles.entry(puzzle).get
        val water = BoardUtils
          .toList(e.clues.boardSize, e.clues.initialBoardMarks)
          .collect { case (at, BoardMark.Water) => at }
          .toSet
        val layouts = new Puzzles.Layouts(e.clues.boardSize, e.clues.gameFleet.shipsList)
        e.clues.gameFleet.shipAmount == 3 &&
        layouts.possible(water).map(_.ships.flatMap(_.shipActualPieces).toSet).toSet == Set(
          e.answer
        )
      })
    },
    test("legacy and generated files survive reload and malformed files are skipped") {
      ZIO.attemptBlocking {
        val dir = Files.createTempDirectory("puzzle-test")
        try
          Files.copy(Path.of("docs/migration/fixtures/submarine.json"), dir.resolve("legacy.json"))
          Files.writeString(dir.resolve("invalid.json"), "{}")
          val first = Puzzles.load(dir, 2)
          val again = Puzzles.load(dir, 2)
          assertTrue(
            first.entries.size == 2,
            first.entries("legacy").answer == Set(Coordinate(0, 0)),
            first.entries == again.entries
          )
        finally
          scala.util.Using.resource(Files.list(dir))(
            _.iterator.asScala.foreach(p => Files.delete(p))
          )
          Files.delete(dir)
      }
    },
    test("checks are private, atomic and session scoped, reveals earn no credit") {
      val entry = Puzzles.entry(Puzzles.generate(new Random(5))).get
      val catalog = new Puzzles(Map("one" -> entry))
      val correct = Check("one", entry.answer.toList)
      for
        hub <- Gateway.make
        a <- hub.create(Some("Ada"), "").map(_._1)
        b <- hub.create(Some("Ben"), "").map(_._1)
        bad <- hub.puzzle(a, catalog, Check("one", Nil))
        missing <- hub.puzzle(a, catalog, Reveal("unknown"))
        pages <- ZIO.collectAllPar(List.fill(10)(hub.puzzle(a, catalog, correct)))
        next <- hub.puzzle(b, catalog, Next(None))
        shown <- hub.puzzle(b, catalog, Reveal("one"))
        retry <- hub.puzzle(b, catalog, correct)
      yield assertTrue(
        bad.exists(_.correct.contains(false)),
        missing.isEmpty,
        pages.forall(_.exists(p => p.solved == 1 && p.completed && p.solution.isEmpty)),
        next.exists(p => p.solved == 0 && !p.toJson.contains("solution")),
        shown.flatMap(_.solution).exists(_.toSet == entry.answer),
        retry.exists(_.solved == 0)
      )
    }
  )
