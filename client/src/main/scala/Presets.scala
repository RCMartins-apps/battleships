package pt.rmartins.battleships.client

import org.scalajs.dom
import pt.rmartins.battleships.shared.model.game.*
import zio.json.*
import scala.util.Try

case class Preset(name: String, rules: Rules) derives JsonCodec

object Presets:
  val default = Rules(
    Coordinate.square(10),
    Fleet(
      List(Ship.Ranger, Ship.Skeeter, Ship.Submarine).map(s => s.shipId -> (1, Rotation.Rotation0))
    ),
    List(AttackType.Simple),
    Nil,
    RuleTimeLimit.WithoutRuleTimeLimit
  )
  private val key = "battleships.fleets.v1"
  def read(key: String) = Try(Option(dom.window.localStorage.getItem(key))).toOption.flatten
  def write(key: String, value: String) = Try(dom.window.localStorage.setItem(key, value)).isSuccess
  def save(ps: List[Preset]) = write(key, ps.toJson)

  def load(): List[Preset] =
    val legacy = dom.document.cookie
      .split(";")
      .iterator
      .map(_.trim.split("=", 2))
      .collect {
        case Array(k, v) if k.matches("fleets-[0-9]+") => v.fromJson[Preset].toOption
      }
      .flatten
      .toList
    read(key)
      .flatMap(_.fromJson[List[Preset]].toOption)
      .getOrElse(legacy)
      .filter(p => p.rules.gameFleet.shipCounterList.forall((id, _) => Ship.allShipIdsSet(id)))
