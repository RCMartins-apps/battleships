package pt.rmartins.battleships.client

import com.raquo.laminar.api.L.*
import org.scalajs.dom
import pt.rmartins.battleships.protocol.*
import pt.rmartins.battleships.shared.model.game.*
import pt.rmartins.battleships.shared.model.utils.BoardUtils
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import zio.json.*

object PuzzleScreen:
  def apply(t: Texts): HtmlElement =
    val page = Var(Option.empty[PuzzlePage])
    val busy = Var(false)
    val status = Var("")
    val marks = Var(Map.empty[Coordinate, BoardMark])
    def send(action: PuzzleRequest): Unit =
      busy.set(true)
      val opts = new dom.RequestInit {}
      opts.method = dom.HttpMethod.POST
      opts.body = action.toJson
      dom
        .fetch("/api/puzzles", opts)
        .toFuture
        .flatMap(_.text().toFuture)
        .map(_.fromJson[PuzzlePage])
        .onComplete { response =>
          busy.set(false)
          response.toOption.flatMap(_.toOption) match
            case None =>
              status.set(
                t("Unable to load puzzle. Try again.", "Erro ao carregar. Tenta novamente.")
              )
            case Some(p) =>
              val initial = BoardUtils.toList(p.clues.boardSize, p.clues.initialBoardMarks).toMap
              if p.correct.isEmpty then
                marks.set(
                  p.solution.fold(initial)(cells =>
                    initial.filter(_._2.isPermanent) ++ cells.map(_ -> BoardMark.ShipHit)
                  )
                )
              page.set(Some(p))
              status.set(if p.solution.isDefined then t("Solution", "Solução")
              else if p.correct.contains(false) then t("Try again", "Tenta novamente")
              else if p.correct.contains(true) then t("Correct!", "Correto!")
              else if p.completed then t("Already solved", "Já resolvido")
              else "")
        }
    def board(current: PuzzlePage): HtmlElement =
      val c = current.clues
      val report = new TurnReport(t, c.turnPlayHistory)
      val shown = current.solution.isDefined
      val fleet = c.gameFleet.shipsList
      def toggle(at: Coordinate): Unit =
        if !busy.now() && !shown then
          val old = marks.now().getOrElse(at, BoardMark.Empty)
          if !old.isPermanent then
            val next = old match
              case BoardMark.Empty      => BoardMark.ManualShip
              case BoardMark.ManualShip => BoardMark.ManualWater
              case _                    => BoardMark.Empty
            marks.update(_.updated(at, next))
            status.set("")
      div(
        cls := "boards",
        div(
          cls := "card",
          SeaGrid(
            c.boardSize,
            t("Puzzle grid", "Grelha do desafio"),
            marks.signal.combineWith(report.highlighted).map { (m, highlighted) =>
              GridState(
                marks = m,
                fired = if shown then Set.empty else report.fired,
                highlighted = highlighted
              )
            },
            toggle
          ),
          div(
            cls := "legend",
            span(t("× Confirmed ship", "× Navio confirmado")),
            span(t("• Water", "• Água")),
            if report.fired.nonEmpty then span(t("? Unresolved shot", "? Tiro por resolver"))
            else span()
          ),
          report.panel(expanded = true)
        ),
        div(
          cls := "card",
          h2(t("Solved", "Resolvidos") + s" · ${current.solved}/${current.total}"),
          p(
            t(
              "Find all ships. Ships can rotate and cannot touch, even diagonally.",
              "Encontra todos os navios. Podem rodar e não podem tocar-se, nem na diagonal."
            )
          ),
          div(
            cls := "fleet",
            fleet.map(s =>
              div(
                cls := "row",
                div(
                  cls := "shape",
                  s.pieces.map(at =>
                    span(styleAttr := s"grid-column:${at.x + 1};grid-row:${at.y + 1}")
                  )
                ),
                t.ship(s.name)
              )
            )
          ),
          p(
            t(
              "Tap a blank or ? cell to cycle through ship ◆, water ≈ and clear. Confirmed cells are locked.",
              "Toca numa casa vazia ou com ? para alternar entre navio ◆, água ≈ e limpar. As casas confirmadas estão bloqueadas."
            )
          ),
          p(
            child.text <-- marks.signal.map(m =>
              t("Ship cells", "Casas de navios") +
                s" · ${m.values.count(_.isShip)}/${fleet.map(_.piecesSize).sum}"
            )
          ),
          div(
            cls := "row",
            button(
              cls := "primary",
              t("Check answer", "Verificar"),
              disabled <-- busy.signal.map(_ || shown),
              onClick --> (_ =>
                send(
                  PuzzleRequest.Check(
                    current.id,
                    marks
                      .now()
                      .collect {
                        case (at, m) if m.isShip => at
                      }
                      .toList
                  )
                )
              )
            ),
            button(
              t("Reveal", "Revelar"),
              disabled <-- busy.signal.map(_ || shown),
              onClick --> (_ =>
                if dom.window.confirm(
                    t(
                      "Show the solution? This puzzle will no longer earn credit.",
                      "Mostrar a solução? Este desafio deixará de contar para o progresso."
                    )
                  )
                then send(PuzzleRequest.Reveal(current.id))
              )
            )
          )
        )
      )
    div(
      cls := "puzzle",
      onMountCallback(_ => send(PuzzleRequest.Next(None))),
      div(
        cls := "spread",
        strong(role := "status", child.text <-- status.signal),
        button(
          t("Next puzzle", "Próximo desafio"),
          disabled <-- busy.signal,
          onClick --> (_ => send(PuzzleRequest.Next(page.now().map(_.id))))
        )
      ),
      child <-- page.signal.map(_.fold[HtmlElement](span())(board))
    )
