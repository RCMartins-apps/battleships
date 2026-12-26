package pt.rmartins.battleships.client

import com.raquo.laminar.api.L.*
import org.scalajs.dom
import pt.rmartins.battleships.protocol.*
import pt.rmartins.battleships.shared.model.game.*
import scala.scalajs.js.timers.*

class GameScreen(conn: Connection):
  private var deployment = Option.empty[(String, Deployment)]
  private case class Aim(game: String, turn: Turn):
    val chosen = Var(List.empty[Coordinate])
    val marking = Var(false)
  private var selection = Option.empty[Aim]

  def panel(t: Texts, r: Room, rules: Rules, v: View, leave: () => Unit): HtmlElement =
    val size = rules.boardSize
    val unitName =
      if rules.gameFleet.shipAmount == 1 then t("ship", "navio") else t("ships", "navios")
    val titleText = v.winner match
      case Some(winner) =>
        if conn.user.now().contains(winner) then t("Victory", "Vitória") else t("Defeat", "Derrota")
      case None if !v.ready         => t("Fleet placement", "Posicionamento da frota")
      case None if !v.opponentReady => t("Waiting for opponent", "À espera do adversário")
      case None                     =>
        v.turn.fold(t("Opponent’s turn", "Turno do adversário"))(turn =>
          t("Your turn", "O teu turno") + " · " + turn.toTurnString
        )
    val key = s"${r.id}-${v.round}"
    val human = r.peer != "Bot"
    val content = if !v.ready then
      val editor = deployment.filter(_._1 == key).fold(new Deployment(rules))(_._2)
      deployment = Some(key -> editor)
      editor.panel(t, conn)
    else battle(t, r, v, rules)
    div(
      cls := "match",
      div(
        cls := "spread matchhead",
        div(
          h1(role := "status", titleText),
          p(s"${size.x} × ${size.y} · ${rules.gameFleet.shipAmount} $unitName")
        ),
        div(
          cls := "row",
          if human then multiplayer(t, v)
          else
            v.winner.fold(span(): HtmlElement)(_ =>
              button(
                cls := "primary",
                t("Rematch", "Revanche"),
                disabled <-- conn.online.signal.map(!_),
                onClick --> (_ => conn.again(rules))
              )
            )
          ,
          button(t("Leave", "Sair"), onClick --> (_ => leave()))
        )
      ),
      if v.requestedBy.isDefined && !v.ready then span() else content
    )

  private def multiplayer(t: Texts, v: View): HtmlElement =
    def command(label: String, action: Action) =
      button(label, disabled <-- conn.online.signal.map(!_), onClick --> (_ => conn.send(action)))
    v.requestedBy match
      case Some(name) if conn.user.now().contains(name) =>
        span(cls := "chip", t("Request sent", "Pedido enviado"))
      case Some(name) =>
        div(
          cls := "row tools",
          role := "dialog",
          strong(name + (if v.winner.isDefined then t(" wants a rematch", " quer uma revanche")
                         else t(" wants to change the rules", " quer alterar as regras"))),
          command(t("Decline", "Recusar"), Action.EditAnswer(false)),
          command(t("Accept", "Aceitar"), Action.EditAnswer(true))
        )
      case None if v.winner.isDefined =>
        command(t("Rematch", "Revanche"), Action.EditRequest)
      case None if !v.ready || !v.opponentReady =>
        div(
          cls := "row tools",
          command(t("Request rule change", "Pedir alteração de regras"), Action.EditRequest),
          if v.ready then
            command(t("Cancel placement", "Cancelar posicionamento"), Action.CancelPlacement)
          else span()
        )
      case None if v.opponentClock.isDefined =>
        command(t("Give opponent 30s", "Dar 30s ao adversário"), Action.GiveTime(30))
      case _ => span()

  private def clock(c: Option[ClockView], running: Boolean, start: Double): HtmlElement =
    c match
      case None        => span()
      case Some(value) =>
        def remaining(): String =
          val elapsed = if running then (dom.window.performance.now() - start).toLong else 0L
          val allowance = (value.allowanceMillis - elapsed).max(0L)
          val total = (value.totalMillis - (elapsed - value.allowanceMillis).max(0L)).max(0L)
          val seconds = (total + 999) / 1000
          val extra = if allowance == 0 then "" else s" +${(allowance + 999) / 1000}s"
          f"${seconds / 60}%02d:${seconds % 60}%02d" + extra
        val time = Var(remaining())
        var timer = Option.empty[SetIntervalHandle]
        span(
          cls := "clock",
          child.text <-- time.signal,
          onMountCallback(_ =>
            if running then timer = Some(setInterval(200)(time.set(remaining())))
          ),
          onUnmountCallback(_ => timer.foreach(clearInterval))
        )

  private def battle(t: Texts, r: Room, v: View, rules: Rules): HtmlElement =
    val size = rules.boardSize
    val own = v.own.map(p => ShipInBoard(Ship.getShip(p.id, p.rotation), p.at))
    val occupied = own.flatMap(_.shipActualPieces).toSet
    val mine = new TurnReport(t, v.mine)
    val theirs = new TurnReport(t, v.incoming, ownBoard = true)
    val incoming = theirs.fired
    val damage =
      incoming.map(c => c -> (if occupied(c) then BoardMark.ShipHit else BoardMark.Water)).toMap
    val fired = mine.fired
    val marks = v.marks.toMap
    val free =
      Coordinate.fill(size).filter(c => !fired(c) && !marks.get(c).contains(BoardMark.Water))
    val types = v.attacks.take(free.size)
    val active = v.turn.isDefined && v.winner.isEmpty
    val over = v.winner.isDefined
    // Keep an unfinished salvo across mark acknowledgements, language changes and resyncs.
    selection = v.turn.map { turn =>
      selection.filter(a => a.game == r.id && a.turn == turn).getOrElse(Aim(r.id, turn))
    }
    val chosen = selection.fold(Var(List.empty[Coordinate]))(_.chosen)
    val markMode = selection.fold(Var(false))(_.marking)
    def tap(c: Coordinate): Unit =
      if active && free(c) then
        if markMode.now() && !marks.get(c).exists(_.isPermanent) then
          val next = marks.get(c) match
            case Some(BoardMark.ManualShip)  => BoardMark.ManualWater
            case Some(BoardMark.ManualWater) => BoardMark.Empty
            case _                           => BoardMark.ManualShip
          conn.send(Action.Mark(List(c -> next)))
        else if !markMode.now() then
          chosen.update(cs =>
            if cs.contains(c) then cs.filterNot(_ == c)
            else if types.size == 1 then List(c)
            else if cs.size < types.size then cs :+ c
            else cs
          )
    def fleet(plays: List[TurnPlay]) =
      val sunk = plays.flatMap(_.hitHints.flatMap(_.shipIdDestroyedOpt))
      div(
        cls := "damage",
        rules.gameFleet.shipsList.zipWithIndex.map { (s, i) =>
          val gone = sunk
            .count(_ == s.shipId) > rules.gameFleet.shipsList.take(i).count(_.shipId == s.shipId)
          ShipBadge(t, Ship.allShipsMap(s.shipId), gone)
        }
      )
    val radar = types.headOption.contains(AttackType.Radar)
    val enemyGrid = chosen.signal
      .combineWith(mine.highlighted)
      .map((cs, turn) =>
        GridState(
          marks = marks,
          fired = fired,
          targets = cs,
          highlighted = turn,
          legal = c => active && free(c)
        )
      )
    val ownGrid =
      theirs.highlighted.map(turn => GridState(ships = own, marks = damage, highlighted = turn))
    div(
      cls := "boards",
      div(
        cls := "card chart enemy",
        div(
          cls := "spread",
          h2(t("Enemy waters", "Águas inimigas")),
          clock(v.opponentClock, !over && !active && v.opponentReady, r.received)
        ),
        fleet(v.mine),
        SeaGrid(size, t("Target grid", "Grelha de ataque"), enemyGrid, tap),
        if over then span()
        else
          div(
            cls := "controls",
            div(
              cls := "row",
              button(
                cls("picked") <-- markMode.signal.map(!_),
                disabled := !active,
                t("Target", "Mirar"),
                onClick --> (_ => markMode.set(false))
              ),
              button(
                cls("picked") <-- markMode.signal,
                disabled := !active,
                t("Mark", "Marcar"),
                onClick --> (_ => markMode.set(true))
              ),
              button(
                cls := "primary",
                disabled <-- chosen.signal
                  .combineWith(conn.online.signal, markMode.signal)
                  .map((cs, on, mark) => !on || mark || !active || cs.size != types.size),
                child.text <-- chosen.signal.map(cs =>
                  if !active then t("Waiting…", "A aguardar…")
                  else
                    (if radar then "Radar"
                     else t("Fire", "Disparar")) + s" ${cs.size}/${types.size}"
                ),
                onClick --> { _ =>
                  v.turn.foreach { turn =>
                    conn.send(
                      Action.Fire(
                        turn,
                        types.zip(chosen.now()).map((kind, c) => Attack(kind, Some(c)))
                      )
                    )
                  }
                }
              )
            ),
            p(child.text <-- chosen.signal.combineWith(markMode.signal).map { (cs, mark) =>
              if mark then
                t(
                  "Tap to cycle through ship, water and clear.",
                  "Toca para alternar entre navio, água e limpar."
                )
              else if cs.isEmpty then t("Select targets on the grid.", "Seleciona alvos na grelha.")
              else cs.map(SeaGrid.name).mkString(" · ")
            })
          )
        ,
        mine.panel()
      ),
      div(
        cls := "card chart home",
        div(
          cls := "spread",
          h2(t("Your fleet", "A tua frota")),
          clock(v.clock, active, r.received)
        ),
        fleet(v.incoming),
        SeaGrid(size, t("Home grid", "Grelha da frota"), ownGrid, _ => ()),
        theirs.panel(),
        p(
          cls := "key",
          t(
            "× Hit   • Miss   ? Mixed salvo   ◆ Ship note   ≈ Water note",
            "× Acerto   • Água   ? Salva mista   ◆ Navio marcado   ≈ Água marcada"
          )
        )
      )
    )
