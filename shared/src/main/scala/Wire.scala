package pt.rmartins.battleships.protocol

import pt.rmartins.battleships.shared.model.game.*
import zio.json.*

case class Session(name: String) derives JsonCodec
case class Login(name: Option[String]) derives JsonCodec
case class Message(author: String, text: String) derives JsonCodec
case class Placement(id: ShipId, rotation: Rotation, at: Coordinate) derives JsonCodec

case class ClockView(totalMillis: Long, allowanceMillis: Long) derives JsonCodec

// A live snapshot can carry only the recipient's placements.
case class View(
    own: List[Placement],
    opponent: String,
    ready: Boolean,
    opponentReady: Boolean,
    mine: List[TurnPlay],
    incoming: List[TurnPlay],
    marks: List[(Coordinate, BoardMark)],
    turn: Option[Turn],
    attacks: List[AttackType],
    winner: Option[String],
    clock: Option[ClockView] = None,
    opponentClock: Option[ClockView] = None,
    requestedBy: Option[String] = None,
    round: Int = 0
) derives JsonCodec

@jsonDiscriminator("type")
enum Action derives JsonCodec:
  case History
  case Say(text: String)
  case Bot(rules: Rules)
  case Invite(name: String, rematch: Boolean)
  case Accept(name: String, answer: Boolean)
  case Start(name: String, rules: Rules)
  case RulesChange(patch: PreGameRulesPatch)
  case ConfirmRules(accepted: Boolean)
  case EditRequest
  case EditAnswer(accepted: Boolean)
  case Place(ships: List[Placement])
  case CancelPlacement
  case Fire(turn: Turn, shots: List[Attack])
  case Mark(changes: List[(Coordinate, BoardMark)])
  case GiveTime(seconds: Int)
  case Quit
  case Sync

case class Command(
    version: Int,
    id: String,
    action: Action,
    game: Option[String] = None,
    revision: Option[Long] = None
) derives JsonCodec

object Command:
  def decode(raw: String): Either[Failure, Command] =
    if raw.length > 16384 then Left(Failure.Malformed)
    else
      raw.fromJson[Command].left.map(_ => Failure.Malformed).flatMap { cmd =>
        Either.cond(
          cmd.version == 1 && cmd.game.forall(_.length <= 64) && cmd.id
            .matches("[a-zA-Z0-9_-]{1,64}"),
          cmd,
          Failure.Malformed
        )
      }

enum Failure derives JsonCodec:
  case Malformed, Unauthorized, NameTaken, InvalidName, InvalidAction, Stale, Missing, Busy

@jsonDiscriminator("type")
enum Event derives JsonCodec:
  case Joined(session: Session)
  case Ack
  case Failed(reason: Failure)
  case Chat(messages: List[Message])
  case Invitation(from: String, rematch: Boolean)
  case Answer(from: String, accepted: Boolean)
  case Lobby(opponent: String, rules: Rules, confirmed: Boolean, opponentConfirmed: Boolean)
  case EditRequested
  case EditAnswered(accepted: Boolean)
  case Snapshot(rules: Rules, view: View)
  case Update(base: Long, view: View)
  case Closed

case class Reply(
    event: Event,
    request: Option[String] = None,
    game: Option[String] = None,
    revision: Option[Long] = None,
    version: Int = 1
) derives JsonCodec

// A delta always refers to a single recipient's immediately preceding snapshot.
object Updates:
  def compact(previous: Option[Reply], current: Reply): Reply =
    val delta = for
      last <- previous if last.game == current.game && current.request.isEmpty
      base <- last.revision if current.revision.contains(base + 1)
      case Event.Snapshot(rules, old) <- Some(last.event)
      case Event.Snapshot(next, v) <- Some(current.event)
      if old.round == v.round && rules == next && old.own == v.own
      if v.mine.endsWith(old.mine) && v.incoming.endsWith(old.incoming)
    yield
      val marks = old.marks.toMap
      val changes = v.copy(
        own = Nil,
        mine = v.mine.take(v.mine.size - old.mine.size),
        incoming = v.incoming.take(v.incoming.size - old.incoming.size),
        marks = v.marks.filterNot((c, m) => marks.get(c).contains(m))
      )
      current.copy(event = Event.Update(base, changes))
    delta.getOrElse(current)

  def expand(old: View, changes: View): View =
    changes.copy(
      own = old.own,
      mine = changes.mine ::: old.mine,
      incoming = changes.incoming ::: old.incoming,
      marks = (old.marks.toMap ++ changes.marks).toList
    )

@jsonDiscriminator("type")
enum PuzzleRequest derives JsonCodec:
  case Next(previous: Option[String])
  case Check(id: String, ships: List[Coordinate])
  case Reveal(id: String)

case class PuzzlePage(
    id: String,
    clues: PlayerPuzzle,
    solved: Int,
    total: Int,
    completed: Boolean,
    correct: Option[Boolean],
    solution: Option[List[Coordinate]]
) derives JsonCodec
