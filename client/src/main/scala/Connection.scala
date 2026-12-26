package pt.rmartins.battleships.client

import com.raquo.laminar.api.L.*
import org.scalajs.dom
import pt.rmartins.battleships.protocol.*
import pt.rmartins.battleships.shared.model.game.Rules
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js.timers.*
import zio.json.*

case class Room(
    id: String,
    peer: String,
    setup: Option[(Rules, View)],
    revision: Option[Long],
    received: Double,
    lobby: Option[Event.Lobby] = None
)

class Connection:
  val user = Var(Option.empty[String])
  val online = Var(false)
  val busy = Var(true)
  val room = Var(Option.empty[Room])
  val messages = Var(List.empty[Message])
  val invite = Var(Option.empty[String])
  val notice = Var("")
  private var socket = Option.empty[dom.WebSocket]
  private var retry = Option.empty[SetTimeoutHandle]
  private var generation = 0
  private var pending = Map.empty[String, Action]

  private var restoring = false
  private var rematch = Option.empty[Rules]

  def again(rules: Rules): Unit =
    rematch = Some(rules)
    send(Action.Quit)

  def stop(): Unit =
    rematch = None
    generation += 1
    retry.foreach(clearTimeout)
    retry = None
    socket.foreach(_.close())
    socket = None
    online.set(false)
    pending = Map.empty

  private def leave(): Unit =
    room.set(None)
    messages.set(Nil)
    invite.set(None)

  def logout(): Unit = session(dom.HttpMethod.DELETE)
  def login(name: Option[String]): Unit = session(dom.HttpMethod.POST, name)
  def restore(): Unit = session(dom.HttpMethod.GET)

  private def session(methodName: dom.HttpMethod, name: Option[String] = None): Unit =
    stop()
    busy.set(true)
    notice.set("")
    val gen = generation
    val opts = new dom.RequestInit {}
    opts.method = methodName
    if methodName == dom.HttpMethod.POST then opts.body = Login(name).toJson
    dom
      .fetch("/api/session", opts)
      .toFuture
      .flatMap { res =>
        res.text().toFuture.map(text => (res.status.toInt, text))
      }
      .onComplete {
        case scala.util.Success((status, raw)) =>
          if gen == generation then
            busy.set(false)
            if methodName == dom.HttpMethod.DELETE && status == 204 then
              leave()
              user.set(None)
            else if status == 401 then
              leave()
              user.set(None)
            else if status == 200 then
              raw.fromJson[Session] match
                case Right(s) =>
                  user.set(Some(s.name))
                  connect(gen)
                case Left(_) => notice.set("invalid")
            else
              notice.set(if status == 429 then "busy"
              else if raw.contains("NameTaken") then "taken"
              else "invalid")
              if user.now().nonEmpty then connect(gen)
        case scala.util.Failure(_) =>
          if gen == generation then
            busy.set(false)
            notice.set("offline")
            retry = Some(setTimeout(2000)(restore()))
      }

  private def connect(gen: Int): Unit =
    val loc = dom.window.location
    val scheme = if loc.protocol == "https:" then "wss:" else "ws:"
    val ws = new dom.WebSocket(s"$scheme//${loc.host}/ws?updates=1")
    socket = Some(ws)
    ws.onmessage = (e: dom.MessageEvent) =>
      if gen == generation then
        e.data.toString.fromJson[Reply] match
          case Right(r) if r.version == 1 => receive(r)
          case _                          => notice.set("invalid")
    ws.onclose = (_: dom.CloseEvent) =>
      if gen == generation then
        online.set(false)
        retry = Some(setTimeout(1500)(restore()))

  def send(action: Action): Unit =
    if !online.now() || !socket.exists(_.readyState == dom.WebSocket.OPEN) then
      notice.set("offline")
    else
      val id =
        scala.scalajs.js.Date.now().toLong.toString + "-" + scala.util.Random.nextInt().toString
      val game = if action == Action.Sync then None else room.now().map(_.id)
      pending += id -> action
      socket.foreach(_.send(Command(1, id, action, game, room.now().flatMap(_.revision)).toJson))

  private def receive(r: Reply): Unit =
    val sent = r.request.flatMap(pending.get)
    r.request.foreach(id => pending -= id)
    def enter(peer: String, setup: Option[(Rules, View)], lobby: Option[Event.Lobby] = None): Unit =
      r.game.foreach { game =>
        val previous = room.now()
        val loadChat = peer != "Bot" && (restoring || !previous.exists(_.id == game))
        val declined = previous
          .flatMap(_.setup)
          .exists(_._2.requestedBy.exists(connName => user.now().contains(connName))) && setup
          .exists { (_, v) =>
            v.requestedBy.isEmpty && previous.flatMap(_.setup).exists(_._2.round == v.round)
          }
        restoring = false
        room.set(Some(Room(game, peer, setup, r.revision, dom.window.performance.now(), lobby)))
        invite.set(None)
        notice.set(if declined then "declined" else "")
        if loadChat then send(Action.History)
      }
    r.event match
      case Event.Joined(s) =>
        restoring = true
        online.set(true)
        send(Action.Sync)
      case Event.Closed =>
        leave()
        val next = rematch
        rematch = None
        next.foreach(rules => send(Action.Bot(rules)))
      case Event.Invitation(from, _) => invite.set(Some(from))
      case Event.Answer(from, true)  => enter(from, None)
      case Event.Answer(_, false)    => notice.set("declined")
      case Event.Ack                 =>
        sent.foreach {
          case Action.Accept(name, true) => enter(name, None)
          case Action.Invite(_, _)       => notice.set("sent")
          case _                         => ()
        }
      case lobby: Event.Lobby          => enter(lobby.opponent, None, Some(lobby))
      case Event.Snapshot(rules, view) => enter(view.opponent, Some(rules -> view))
      case Event.Update(base, changes) =>
        room
          .now()
          .filter(current =>
            r.game.contains(current.id) && current.revision.contains(base) &&
              r.revision.contains(base + 1)
          )
          .flatMap(_.setup) match
          case Some((rules, old)) if old.round == changes.round =>
            enter(old.opponent, Some(rules -> Updates.expand(old, changes)))
          case _ => send(Action.Sync)
      case Event.Chat(ms) if r.game == room.now().map(_.id) =>
        if sent.contains(Action.History) then messages.set(ms)
        else messages.update(old => (old ++ ms).takeRight(100))
      case Event.Failed(Failure.Busy)  => notice.set("busy")
      case Event.Failed(Failure.Stale) => send(Action.Sync)
      case Event.Failed(_)             =>
        notice.set(sent match
          case Some(Action.Bot(_))       => "fleet"
          case Some(Action.Invite(_, _)) => "missing"
          case _                         => "invalid")
      case _ => ()
