package pt.rmartins.battleships.client

import com.raquo.laminar.api.L.*
import pt.rmartins.battleships.protocol.*
import pt.rmartins.battleships.shared.model.game.*
import pt.rmartins.battleships.shared.model.utils.BoardUtils
import org.scalajs.dom
import scala.util.Random

case class Draft(left: List[Ship], placed: List[ShipInBoard] = Nil):
  def water(size: Coordinate): Map[Coordinate, BoardMark] =
    val occupied = placed.flatMap(_.shipActualPieces).toSet
    occupied.iterator
      .flatMap(_.get8CoorAround)
      .filter(c => c.isInsideBoard(size) && !occupied(c))
      .map(_ -> BoardMark.Water)
      .toMap

  def legal(size: Coordinate, at: Coordinate): Boolean =
    left.headOption.exists(BoardUtils.canPlaceInBoard(Board(size, placed), _, at))

  def place(size: Coordinate, at: Coordinate): Draft =
    if legal(size, at) then Draft(left.tail, ShipInBoard(left.head, at) :: placed)
    else this

  def undo: Draft = placed match
    case h :: rest => Draft(h.ship :: left, rest)
    case Nil       => this

class Deployment(rules: Rules):
  val size = rules.boardSize
  private val initial = Draft(rules.gameFleet.shipsList.sortBy(_.shipBiggestToSmallestOrder))
  private val draft = Var(initial)

  private def shuffle(): Option[Draft] =
    val cells = Coordinate.fill(size).toVector
    (1 to 12).iterator
      .map { _ =>
        initial.left.foldLeft(initial) { (d, _) =>
          d.left.headOption
            .flatMap { ship =>
              val rotations = Random.shuffle(Ship.allShipsUniqueRotations(ship.shipId))
              Random
                .shuffle(cells)
                .iterator
                .flatMap { at =>
                  rotations
                    .find(BoardUtils.canPlaceInBoard(Board(size, d.placed), _, at))
                    .map(s => Draft(d.left.tail, ShipInBoard(s, at) :: d.placed))
                }
                .nextOption()
            }
            .getOrElse(d)
        }
      }
      .find(_.left.isEmpty)

  def panel(t: Texts, conn: Connection): HtmlElement =
    val grid = draft.signal.map(d =>
      GridState(
        ships = d.placed,
        marks = d.water(size),
        preview = d.left.headOption,
        legal = d.legal(size, _)
      )
    )
    def rotate(delta: Int): Unit = draft.update(d =>
      d.copy(left = d.left match
        case h :: tail => h.rotateBy(delta) :: tail
        case Nil       => Nil)
    )
    div(
      cls := "deployment",
      windowEvents(_.onKeyDown) --> { e =>
        if e.key.equalsIgnoreCase("r") && !e.ctrlKey && !e.metaKey && !e.altKey &&
          !e.repeat && !e.defaultPrevented && draft.now().left.nonEmpty &&
          dom.document.querySelector("[role=dialog],dialog[open]") == null &&
          dom.document.querySelector(
            "input:focus,textarea:focus,select:focus,[contenteditable]:focus-within"
          ) == null
        then
          e.preventDefault()
          rotate(if e.shiftKey then -1 else 1)
      },
      div(
        cls := "card chart",
        SeaGrid(
          size,
          t("Placement grid", "Grelha de posicionamento"),
          grid,
          c => draft.update(_.place(size, c))
        ),
        div(
          cls := "legend",
          t(
            "• Water around ships · Only blank cells can hold ship pieces",
            "• Água à volta dos navios · Só as casas vazias podem conter peças"
          )
        )
      ),
      div(
        cls := "card kit",
        div(
          cls := "spread",
          h3(t("Your fleet", "A tua frota")),
          span(
            cls := "chip",
            child.text <-- draft.signal.map(d => s"${d.placed.size} / ${initial.left.size}")
          )
        ),
        p(child.text <-- draft.signal.map { d =>
          if d.left.isEmpty then
            t(
              "Fleet ready. Confirm to start the match.",
              "Frota pronta. Confirma para iniciar o jogo."
            )
          else
            t(
              "Select a ship, then tap its top-left position. Leave one cell between ships.",
              "Seleciona um navio e toca no canto superior esquerdo. Deixa uma casa livre entre navios."
            )
        }),
        div(
          cls := "fleet",
          children <-- draft.signal.map { d =>
            d.left.zipWithIndex.map { (s, i) =>
              button(
                cls("picked") := (i == 0),
                div(
                  cls := "shape",
                  s.pieces.map(c =>
                    span(styleAttr := s"grid-column:${c.x + 1};grid-row:${c.y + 1}")
                  )
                ),
                t.ship(s.name),
                onClick --> (_ => draft.set(d.copy(left = s :: d.left.patch(i, Nil, 1))))
              )
            }
          }
        ),
        div(
          cls := "row tools",
          button(
            t("Rotate", "Rodar"),
            span(cls := "rotate-key", aria.hidden := true, " R"),
            title := t(
              "R clockwise · Shift+R counterclockwise",
              "R para a direita · Shift+R para a esquerda"
            ),
            disabled <-- draft.signal.map(_.left.isEmpty),
            onClick --> (_ => rotate(1))
          ),
          button(
            t("Undo", "Desfazer"),
            disabled <-- draft.signal.map(_.placed.isEmpty),
            onClick --> (_ => draft.update(_.undo))
          ),
          button(t("Clear", "Limpar"), onClick --> (_ => draft.set(initial)))
        ),
        button(
          cls := "wide",
          t("Auto-place", "Posicionar automaticamente"),
          onClick --> (_ => shuffle().fold(conn.notice.set("fleet"))(draft.set))
        ),
        button(
          cls := "primary wide",
          t("Confirm fleet", "Confirmar frota"),
          disabled <-- draft.signal
            .combineWith(conn.online.signal)
            .map((d, on) => !on || d.left.nonEmpty),
          onClick --> { _ =>
            val ships =
              draft.now().placed.map(s => Placement(s.ship.shipId, s.ship.rotation, s.position))
            conn.send(Action.Place(ships))
          }
        )
      )
    )
