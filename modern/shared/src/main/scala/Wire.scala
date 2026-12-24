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
  own: List[Placement], opponent: String, ready: Boolean, opponentReady: Boolean,
  mine: List[TurnPlay], incoming: List[TurnPlay], marks: List[(Coordinate, BoardMark)],
  turn: Option[Turn], attacks: List[AttackType], winner: Option[String],
  clock: Option[ClockView] = None, opponentClock: Option[ClockView] = None,
  requestedBy: Option[String] = None, round: Int = 0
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

case class Command(version: Int, id: String, action: Action,
                   game: Option[String] = None, revision: Option[Long] = None) derives JsonCodec

object Command:
  def decode(raw: String): Either[Failure, Command] =
    if raw.length > 65536 then Left(Failure.Malformed)
    else raw.fromJson[Command].left.map(_ => Failure.Malformed).flatMap { cmd =>
      Either.cond(cmd.version == 1 && cmd.id.matches("[a-zA-Z0-9_-]{1,64}"), cmd, Failure.Malformed)
    }

enum Failure derives JsonCodec:
  case Malformed, Unauthorized, NameTaken, InvalidName, InvalidAction, Stale, Missing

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
  case Closed

case class Reply(event: Event, request: Option[String] = None, game: Option[String] = None,
                 revision: Option[Long] = None, version: Int = 1) derives JsonCodec

@jsonDiscriminator("type")
enum PuzzleRequest derives JsonCodec:
  case Next(previous: Option[String])
  case Check(id: String, ships: List[Coordinate])
  case Reveal(id: String)

case class PuzzlePage(id: String, clues: PlayerPuzzle, solved: Int, total: Int,
  completed: Boolean, correct: Option[Boolean], solution: Option[List[Coordinate]]) derives JsonCodec
