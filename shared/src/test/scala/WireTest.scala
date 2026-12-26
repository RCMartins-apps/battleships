package pt.rmartins.battleships.protocol

import pt.rmartins.battleships.shared.model.game.*
import zio.json.*

class WireTest extends munit.FunSuite:
  test("identical command and event fixtures on both targets"):
    val json = """{"version":1,"id":"a","action":{"type":"Say","text":"Olá"}}"""
    val cmd = Command(1, "a", Action.Say("Olá"))
    assertEquals(Command.decode(json), Right(cmd))
    assertEquals(cmd.toJson, json)
    val ack = """{"event":{"type":"Ack"},"request":"a","version":1}"""
    assertEquals(Reply(Event.Ack, Some("a")).toJson, ack)
    assertEquals(ack.fromJson[Reply], Right(Reply(Event.Ack, Some("a"))))

  test("reject unknown versions, oversized messages and broken frames"):
    List(
      "{}",
      "{",
      "a" * 65537,
      Command(2, "a", Action.History).toJson,
      Command(1, "", Action.Sync).toJson
    ).foreach { raw =>
      assertEquals(Command.decode(raw), Left(Failure.Malformed))
    }

  test("live views serialize only the player's fleet"):
    val own = Placement(ShipId(0), Rotation.Rotation0, Coordinate(0, 0))
    val rules = Rules(
      Coordinate(6, 6),
      Fleet(List(ShipId(0) -> (1, Rotation.Rotation0))),
      List(AttackType.Simple),
      Nil,
      RuleTimeLimit.WithoutRuleTimeLimit
    )
    val view = View(List(own), "Ben", true, true, Nil, Nil, Nil, None, Nil, None)
    val reply = Reply(Event.Snapshot(rules, view))
    val raw = reply.toJson
    assertEquals(raw.fromJson[Reply], Right(reply))
    assertEquals(raw.split("\"at\"").length, 2)
    assert(!raw.contains("enemyRealBoard"))
    assert(!raw.contains("puzzleSolution"))
