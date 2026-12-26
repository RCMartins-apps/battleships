package pt.rmartins.battleships.client

import com.raquo.laminar.api.L.*
import pt.rmartins.battleships.protocol.{Action, Event}
import pt.rmartins.battleships.shared.model.game.*

class Editor(conn: Connection, lobby: Option[Event.Lobby] = None):
  val draft = Var(lobby.fold(Presets.default)(_.rules))
  val presets = Var(Presets.load())

  private def count(r: Rules, s: Ship) = r.gameFleet.shipCounterMap.get(s.shipId).fold(0)(_._1)
  private def adjust(s: Ship, delta: Int): Unit =
    draft.update { r =>
      val n = count(r, s) + delta
      val others = r.gameFleet.shipCounterList.filterNot(_._1 == s.shipId)
      val ships = if n == 0 then others else (s.shipId -> (n, Rotation.Rotation0)) :: others
      r.copy(gameFleet = Fleet(ships))
    }

  private def store(ps: List[Preset]): Unit =
    if Presets.save(ps) then
      presets.set(ps)
      conn.notice.set("saved")
    else conn.notice.set("storage")

  private def number(
      title: String,
      choices: List[Int],
      get: Rules => Int,
      set: (Rules, Int) => Rules,
      zero: String = ""
  ) =
    label(
      title,
      select(
        children <-- draft.signal
          .map(r => (choices :+ get(r)).distinct.sorted)
          .distinct
          .map(_.map(n => option(value := n.toString, if n == 0 then zero else n.toString))),
        value <-- draft.signal.map(r => get(r).toString),
        onChange.mapToValue --> (v => draft.update(r => set(r, v.toInt)))
      )
    )

  private def row(s: Ship, t: Texts): HtmlElement =
    val amount = draft.signal.map(count(_, s))
    val title = t.ship(s.name)
    val shape = if s.size.y > s.size.x then s.rotateBy(1) else s
    div(
      cls := "ship",
      cls("chosen") <-- amount.map(_ > 0),
      div(
        cls := "shape",
        shape.pieces.map(c => span(styleAttr := s"grid-column:${c.x + 1};grid-row:${c.y + 1}"))
      ),
      span(title),
      div(
        cls := "row",
        button(
          "−",
          aria.label := t("Remove ", "Remover ") + title,
          disabled <-- amount.map(_ == 0),
          onClick --> (_ => adjust(s, -1))
        ),
        strong(child.text <-- amount.map(_.toString)),
        button(
          "+",
          aria.label := t("Add ", "Adicionar ") + title,
          disabled <-- amount.map(_ >= 20),
          onClick --> (_ => adjust(s, 1))
        )
      )
    )

  def panel(t: Texts): HtmlElement =
    val off = t("Off", "Sem limite")
    val name = input(placeholder := t("Preset name", "Nome da predefinição"), maxLength := 20)
    val ships = Ship.allShipsList
    val disabledStart = draft.signal.combineWith(conn.online.signal).map { (r, connected) =>
      !connected || r.gameFleet.shipAmount < 1 || r.gameFleet.shipAmount > 100
    }
    div(
      cls := "setup",
      div(
        cls := "card",
        div(
          cls := "spread",
          h2(t("Your fleet", "A tua frota")),
          span(
            cls := "chip",
            child.text <-- draft.signal.map(r =>
              s"${r.gameFleet.shipAmount} " + t("ships", "navios")
            )
          )
        ),
        ships.take(5).map(row(_, t)),
        detailsTag(
          summaryTag(t("More ship types", "Mais tipos de navios")),
          ships.drop(5).map(row(_, t))
        ),
        h3(t("Fleet presets", "Predefinições de frota")),
        form(
          cls := "row",
          name,
          button(t("Save", "Guardar")),
          onSubmit.preventDefault --> { _ =>
            val key = name.ref.value.trim
            if key.nonEmpty && draft.now().gameFleet.shipAmount > 0 then
              store(Preset(key, draft.now()) :: presets.now().filterNot(_.name == key))
              name.ref.value = ""
            else conn.notice.set("invalid")
          }
        ),
        children <-- presets.signal.map(_.map { p =>
          div(
            cls := "spread preset",
            button(p.name, onClick --> (_ => draft.set(p.rules))),
            button(
              t("Delete", "Eliminar"),
              onClick --> (_ => store(presets.now().filterNot(_.name == p.name)))
            )
          )
        })
      ),
      div(
        cls := "card settings",
        div(
          cls := "spread",
          h2(t("Match rules", "Regras")),
          button(cls := "link", t("Reset", "Repor"), onClick --> (_ => draft.set(Presets.default)))
        ),
        number(
          t("Board size", "Tamanho do tabuleiro"),
          (4 to 20).toList,
          _.boardSize.x,
          (r, n) => r.copy(boardSize = Coordinate.square(n))
        ),
        number(
          t("Shots per turn", "Tiros por turno"),
          (1 to 5).toList,
          _.defaultTurnAttacks.size,
          (r, n) => r.copy(defaultTurnAttacks = List.fill(n)(AttackType.Simple))
        ),
        number(
          t("Time per player (min)", "Tempo por jogador (min)"),
          List(0, 1, 3, 5, 10, 15, 30),
          _.timeLimit.toOption.fold(0)(_.initialTotalTimeSeconds / 60),
          (r, n) =>
            r.copy(timeLimit = if n == 0 then RuleTimeLimit.WithoutRuleTimeLimit
            else RuleTimeLimit.WithRuleTimeLimit(n * 60, None)),
          off
        ),
        child <-- draft.signal.map(_.timeLimit.toOption.isDefined).distinct.map { timed =>
          if !timed then span()
          else
            number(
              t("Turn allowance (sec)", "Tempo extra por turno (s)"),
              List(0, 5, 10, 15, 30, 60),
              _.timeLimit.toOption.flatMap(_.additionalTurnTimeSeconds).fold(0)(_._1),
              (r, n) =>
                r.timeLimit.toOption.fold(r)(limit =>
                  r.copy(timeLimit =
                    limit.copy(additionalTurnTimeSeconds = Option.when(n > 0)((n, false)))
                  )
                ),
              off
            )
        },
        label(
          cls := "row",
          input(
            typ := "checkbox",
            checked <-- draft.signal.map(_.gameBonuses.nonEmpty),
            onChange.mapToChecked --> (enabled =>
              draft.update(
                _.copy(gameBonuses =
                  if enabled then
                    List(
                      GameBonus(
                        BonusType.FirstBlood,
                        List(BonusReward.ExtraTurn(List(AttackType.Radar)))
                      )
                    )
                  else Nil
                )
              )
            )
          ),
          t("Radar on first kill", "Radar ao destruir o primeiro navio")
        ),
        p(
          cls := "summary",
          child.text <-- draft.signal.map { r =>
            val total = r.gameFleet.shipsList.map(_.piecesSize).sum
            s"$total / ${r.boardSize.x * r.boardSize.y} " + t("cells occupied", "casas ocupadas")
          }
        ),
        lobby match
          case None =>
            button(
              cls := "primary wide",
              disabled <-- disabledStart,
              t("Start bot game", "Iniciar jogo"),
              onClick --> (_ => conn.send(Action.Bot(draft.now())))
            )
          case Some(state) =>
            div(
              p(
                cls := "chip",
                if state.opponentConfirmed then t("Opponent confirmed", "Adversário confirmou")
                else t("Waiting for opponent", "À espera do adversário")
              ),
              child <-- draft.signal.map(_ == state.rules).distinct.map { unchanged =>
                if unchanged then
                  button(
                    cls := "primary wide",
                    disabled <-- disabledStart,
                    if state.confirmed then t("Withdraw confirmation", "Retirar confirmação")
                    else t("Confirm rules", "Confirmar regras"),
                    onClick --> (_ => conn.send(Action.ConfirmRules(!state.confirmed)))
                  )
                else
                  button(
                    cls := "primary wide",
                    disabled <-- disabledStart,
                    t("Propose changes", "Propor alterações"),
                    onClick --> { _ =>
                      val r = draft.now()
                      conn.send(
                        Action.RulesChange(
                          PreGameRulesPatch(
                            boardSizePatch = Some(r.boardSize),
                            fleetReplacement = Some(r.gameFleet),
                            defaultTurnAttacksPatch = Some(r.defaultTurnAttacks),
                            gameBonusesPatch = Some(r.gameBonuses),
                            timeLimitPatch = Some(r.timeLimit)
                          )
                        )
                      )
                    }
                  )
              }
            )
      )
    )
