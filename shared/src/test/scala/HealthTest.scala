package pt.rmartins.battleships

import zio.json.*

class HealthTest extends munit.FunSuite:
  test("health wire format"):
    val json = """{"status":"ready"}"""
    assertEquals(Health("ready").toJson, json)
    assertEquals(json.fromJson[Health], Right(Health("ready")))
  test("reject missing status"):
    assert("{}".fromJson[Health].isLeft)
