package pt.rmartins.battleships.client

import com.raquo.laminar.api.L.*
import pt.rmartins.battleships.shared.model.game.*

object ShipBadge:
  def apply(t: Texts, ship: Ship, sunk: Boolean, hits: Int = 0): HtmlElement =
    val label = t.ship(ship.name) + (if sunk then t(" (sunk)", " (afundado)") else "")
    span(
      cls := "piece",
      cls("lost") := sunk,
      span(
        cls := "shape",
        role := "img",
        aria.label := label,
        title := label,
        ship.pieces.map(c => span(styleAttr := s"grid-column:${c.x + 1};grid-row:${c.y + 1}"))
      ),
      if hits > 1 then span(s"×$hits") else span(),
      if sunk then span(t("Sunk", "Afundado")) else span()
    )

/** Salvo results are aggregate clues. Never zip the sorted hints with the shots. */
class TurnReport(t: Texts, history: List[TurnPlay], ownBoard: Boolean = false):
  private val plays =
    history.sortBy(p => (p.turn.currentTurn, p.turn.extraTurn.getOrElse(0))).reverse
  private val selected = Var(plays.headOption)
  private def cells(play: TurnPlay) = play.turnAttacks.flatMap(_.coordinateOpt)
  private def title(play: TurnPlay) = t("Turn ", "Turno ") + play.turn.toTurnString
  private def positions(play: TurnPlay) = cells(play).map(SeaGrid.name).mkString(" · ")
  val highlighted = selected.signal.map(_.toList.flatMap(cells).toSet)
  val fired = plays
    .flatMap(_.turnAttacks.collect { case Attack(AttackType.Simple, Some(c)) =>
      c
    })
    .toSet

  private def summary(play: TurnPlay): String =
    val hits = play.hitHints.count(_.isShip)
    val misses = play.hitHints.count(_.isWater)
    val radar = play.turnAttacks.count(_.attackType == AttackType.Radar)
    List(
      Option.when(hits > 0)(if hits == 1 then t("1 hit", "1 acerto")
      else t(s"$hits hits", s"$hits acertos")),
      Option.when(misses > 0)(if misses == 1 then t("1 miss", "1 falha")
      else t(s"$misses misses", s"$misses falhas")),
      Option.when(radar > 0)(s"Radar ×$radar")
    ).flatten.mkString(" · ")

  private def ships(play: TurnPlay) =
    play.hitHints.flatMap(_.shipIdOpt).distinct.map { id =>
      val hits = play.hitHints.filter(_.shipIdOpt.contains(id))
      ShipBadge(t, Ship.allShipsMap(id), hits.exists(_.isDestroyed), hits.size)
    }

  def panel(expanded: Boolean = false): HtmlElement =
    if plays.isEmpty then if expanded then span() else p(t("No shots yet", "Ainda sem tiros"))
    else
      val list = div(
        cls := "turn-list",
        small(
          t("Select a turn to outline its shots.", "Seleciona um turno para destacar os tiros.")
        ),
        plays.map { play =>
          button(
            cls := "logline",
            aria.pressed <-- selected.signal.map(_.contains(play).toString),
            span(strong(title(play)), span(cls := "coords", positions(play))),
            span(cls := "outcome", summary(play)),
            onClick --> (_ => selected.set(Some(play)))
          )
        }
      )
      div(
        cls := "report",
        child <-- selected.signal.map {
          case None       => span()
          case Some(play) =>
            div(
              cls := "turn-focus",
              role := "status",
              div(
                cls := "spread",
                strong(title(play) + " · " + positions(play)),
                span(summary(play))
              ),
              div(cls := "hit-pieces", ships(play)),
              if !ownBoard && play.hitHints.exists(_.isShip) && play.hitHints.exists(_.isWater) then
                p(
                  t(
                    "The results apply to the outlined cells as a group. Which cells were hit is unknown.",
                    "Os resultados referem-se ao conjunto de casas destacadas. Não se sabe quais foram atingidas."
                  )
                )
              else span()
            )
        },
        if expanded then list
        else detailsTag(summaryTag(t("Turn history", "Histórico de turnos")), list)
      )
