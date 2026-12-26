package pt.rmartins.battleships.client

import com.raquo.laminar.api.L.*
import org.scalajs.dom
import pt.rmartins.battleships.protocol.*
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import zio.json.*

object Main:
  def main(args: Array[String]): Unit =
    val app = new App
    render(dom.document.getElementById("app"), app.root)

class App:
  val conn = new Connection
  val game = new GameScreen(conn)
  val editor = new Editor(conn)
  val pt = Var(Presets.read("language").contains("pt"))
  val confirm = Var(false)
  val health = Var(false)
  def routeName = dom.window.location.hash.drop(1) match
    case "players" => "players"
    case "puzzles" => "puzzles"
    case _         => "bots"
  val route = Var(routeName)

  def root = div(
    onMountCallback { _ =>
      conn.restore()
      dom.fetch("/health").toFuture.flatMap(_.text().toFuture).foreach { raw =>
        health.set(raw.fromJson[_root_.pt.rmartins.battleships.Health].exists(_.status == "ready"))
      }
    },
    onUnmountCallback(_ => conn.stop()),
    conn.room.signal.changes.filter(_.isEmpty) --> (_ => confirm.set(false)),
    windowEvents(_.onHashChange) --> { _ => route.set(routeName); conn.notice.set("") },
    child <-- pt.signal.map { portuguese =>
      val lang = if portuguese then "pt" else "en"
      dom.document.documentElement.setAttribute("lang", lang)
      val text = new Texts(portuguese)
      shell(text)
    }
  )

  private def shell(t: Texts): HtmlElement =
    div(
      headerTag(
        div(
          cls := "bar",
          div(cls := "brand", "Battleships"),
          div(
            cls := "row",
            child <-- conn.user.signal.map {
              case Some(name) =>
                button(
                  cls := "quiet",
                  name,
                  " · ",
                  t("Log out", "Sair"),
                  onClick --> (_ => conn.logout())
                )
              case None => span()
            },
            button(
              cls := "lang",
              t("PT", "EN"),
              onClick --> { _ =>
                Presets.write("language", t("pt", "en"))
                pt.update(!_)
              }
            )
          )
        )
      ),
      div(
        cls := "wrap",
        child <-- conn.notice.signal.map(code =>
          if code.isEmpty then span()
          else
            div(
              cls := "notice",
              role := "status",
              t.notice(code),
              button(
                "×",
                aria.label := t("Dismiss", "Fechar"),
                onClick --> (_ => conn.notice.set(""))
              )
            )
        ),
        child <-- conn.user.signal.map {
          case None    => login(t)
          case Some(_) =>
            div(
              child <-- conn.room.signal.distinct.map {
                case None    => menu(t)
                case Some(r) =>
                  r.setup match
                    case Some((rules, view)) =>
                      game.panel(t, r, rules, view, () => confirm.set(true))
                    case None => lobby(t, r)
              },
              child <-- conn.room.signal.map(_.filter(_.peer != "Bot").map(_.peer)).distinct.map {
                case Some(peer) => chatRoom(t, peer)
                case None       => span()
              }
            )
        },
        footerTag(
          child.text <-- conn.online.signal.combineWith(health.signal, conn.user.signal).map {
            case (true, _, _)    => t("Connected", "Ligado")
            case (_, _, Some(_)) => t("Reconnecting…", "A restabelecer ligação…")
            case (_, true, _)    => t("Server ready", "Servidor disponível")
            case _               => t("Connecting…", "A ligar…")
          }
        )
      ),
      child <-- conn.invite.signal.map {
        case Some(name) =>
          def answer(ok: Boolean): Unit =
            conn.send(Action.Accept(name, ok))
            conn.invite.set(None)
          modal(
            name + t(" invited you to play", " convidou-te para jogar"),
            t("Accept", "Aceitar"),
            () => answer(true),
            () => answer(false),
            t
          )
        case None => span()
      },
      child <-- confirm.signal.map { open =>
        if !open then span()
        else
          modal(
            t("Leave this room?", "Sair desta sala?"),
            t("Leave", "Sair"),
            () => { confirm.set(false); conn.send(Action.Quit) },
            () => confirm.set(false),
            t
          )
      }
    )

  private def modal(
      titleText: String,
      yes: String,
      accept: () => Unit,
      cancel: () => Unit,
      t: Texts
  ) =
    div(
      cls := "overlay",
      div(
        cls := "card",
        role := "dialog",
        aria.label := titleText,
        h2(titleText),
        div(
          cls := "row",
          button(t("Cancel", "Cancelar"), onClick --> (_ => cancel())),
          button(cls := "primary", yes, onClick --> (_ => accept()))
        ),
        windowEvents(_.onKeyDown).filter(_.key == "Escape") --> (_ => cancel())
      )
    )

  private def login(t: Texts) =
    val name = input(placeholder := t("Player name", "Nome de jogador"), maxLength := 25)
    div(
      cls := "welcome",
      div(
        cls := "poster",
        small(t("NAVAL STRATEGY", "ESTRATÉGIA NAVAL")),
        h1(t("Battleships", "Batalha Naval")),
        p(
          t(
            "Build your fleet and outsmart your opponent.",
            "Prepara a tua frota e surpreende o adversário."
          )
        )
      ),
      div(
        cls := "card entry",
        h2(t("Join the game", "Entrar no jogo")),
        form(
          onSubmit.preventDefault --> { _ => conn.login(Some(name.ref.value.trim)) },
          label(t("Call sign", "Nome de jogador"), name),
          button(cls := "primary wide", disabled <-- conn.busy.signal, t("Play", "Jogar"))
        ),
        button(
          cls := "wide",
          disabled <-- conn.busy.signal,
          t("Play as guest", "Jogar como convidado"),
          onClick --> (_ => conn.login(None))
        ),
        p(
          t(
            "Use a unique name for this session. No password needed.",
            "Escolhe um nome único para esta sessão. Não precisas de palavra-passe."
          )
        )
      )
    )

  private def menu(t: Texts) =
    val peer = input(placeholder := t("Player name", "Nome de jogador"), maxLength := 25)
    div(
      h1(t("New game", "Novo jogo")),
      navTag(
        List(
          "bots" -> t("Against bots", "Contra o computador"),
          "players" -> t("Multiplayer", "Multijogador"),
          "puzzles" -> t("Puzzles", "Desafios")
        ).map { (key, title) =>
          a(href := "#" + key, cls("active") <-- route.signal.map(_ == key), title)
        }
      ),
      child <-- route.signal.map {
        case "players" =>
          div(
            cls := "card narrow",
            h2(t("Invite a player", "Convidar jogador")),
            p(
              t(
                "Enter the name of a connected player to open a private chat.",
                "Introduz o nome de um jogador ligado para conversar em privado."
              )
            ),
            form(
              onSubmit.preventDefault --> (_ =>
                conn.send(Action.Invite(peer.ref.value.trim, false))
              ),
              label(t("Opponent", "Adversário"), peer),
              button(
                cls := "primary",
                disabled <-- conn.online.signal.map(!_),
                t("Send invitation", "Enviar convite")
              )
            )
          )
        case "puzzles" => PuzzleScreen(t)
        case _         => editor.panel(t)
      }
    )

  private def lobby(t: Texts, r: Room): HtmlElement =
    div(
      div(
        cls := "spread matchhead",
        h1(t("Match with ", "Partida com ") + r.peer),
        button(t("Leave", "Sair"), onClick --> (_ => confirm.set(true)))
      ),
      r.lobby match
        case None =>
          div(
            cls := "card",
            p(
              t(
                "Set up a match and agree on the rules before placing your fleets.",
                "Prepara uma partida e combina as regras antes de posicionar as frotas."
              )
            ),
            button(
              cls := "primary wide",
              t("Set up match", "Preparar partida"),
              disabled <-- conn.online.signal.map(!_),
              onClick --> (_ => conn.send(Action.Start(r.peer, Presets.default)))
            )
          )
        case Some(state) => new Editor(conn, Some(state)).panel(t)
    )

  private def chatRoom(t: Texts, peer: String) =
    val msg = input(maxLength := 512, placeholder := t("Message", "Mensagem"))
    div(
      cls := "card chat",
      h2(t("Private chat", "Conversa privada") + " · " + peer),
      div(
        div(
          cls := "messages",
          role := "log",
          children <-- conn.messages.signal.map(_.map { m =>
            p(strong(m.author), " ", m.text)
          }),
          onMountBind { ctx =>
            conn.messages.signal.changes --> { _ =>
              dom.window.requestAnimationFrame(_ =>
                ctx.thisNode.ref.scrollTop = ctx.thisNode.ref.scrollHeight
              )
            }
          }
        ),
        form(
          cls := "row",
          msg,
          button(cls := "primary", t("Send", "Enviar"), disabled <-- conn.online.signal.map(!_)),
          onSubmit.preventDefault --> { _ =>
            if msg.ref.value.trim.nonEmpty then
              conn.send(Action.Say(msg.ref.value.trim))
              msg.ref.value = ""
          }
        )
      )
    )

class Texts(portuguese: Boolean):
  def apply(en: String, pt: String) = if portuguese then pt else en
  private val shipNames = Map(
    "Submarine" -> "Submarino",
    "Skeeter" -> "Lancha",
    "Ranger" -> "Patrulha",
    "Conqueror" -> "Conquistador",
    "AircraftCarrier" -> "Porta-aviões",
    "TorpedoBoat" -> "Torpedeiro",
    "Cruiser" -> "Cruzador",
    "MiniCruiser" -> "Minicruzador",
    "Epoch" -> "Época",
    "Battleship" -> "Couraçado",
    "MotherShip" -> "Nave-mãe",
    "Atoll" -> "Atol",
    "HoleStar" -> "Estrela oca",
    "SmallStar" -> "Estrela pequena",
    "StarShip" -> "Nave espacial",
    "LShip" -> "Navio em L",
    "MissileShip" -> "Navio lança-mísseis",
    "HoledMissile" -> "Míssil oco",
    "WShip" -> "Navio em W",
    "ArrowShip" -> "Navio flecha",
    "LongShip" -> "Navio longo",
    "SmallSnake" -> "Serpente pequena",
    "LongArrow" -> "Flecha longa",
    "Plane" -> "Avião",
    "StaffShip" -> "Navio bastão",
    "Butterfly" -> "Borboleta",
    "HammerHead" -> "Tubarão-martelo",
    "CornerShip" -> "Navio de canto",
    "MiniCorner" -> "Canto pequeno",
    "SmallC" -> "C pequeno"
  )
  def ship(key: String) =
    apply(key.replaceAll("([a-z])([A-Z])", "$1 $2"), shipNames.getOrElse(key, key))
  def notice(code: String) = code match
    case "taken"   => apply("Name already in use.", "Este nome já está em uso.")
    case "offline" => apply("Connection interrupted.", "Ligação interrompida.")
    case "sent"    => apply("Invitation sent.", "Convite enviado.")
    case "missing" => apply("Player unavailable.", "Jogador indisponível.")
    case "busy"    =>
      apply("Please wait a moment and try again.", "Aguarda um momento e tenta novamente.")
    case "declined" => apply("Invitation declined.", "Convite recusado.")
    case "fleet"    =>
      apply("Try a larger board or fewer ships.", "Experimenta um tabuleiro maior ou menos navios.")
    case "saved"   => apply("Preset saved.", "Predefinição guardada.")
    case "storage" =>
      apply("Unable to save on this device.", "Não foi possível guardar neste dispositivo.")
    case _ => apply("Check your input and try again.", "Verifica os dados e tenta novamente.")
