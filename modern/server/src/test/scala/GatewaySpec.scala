package pt.rmartins.battleships.server

import pt.rmartins.battleships.protocol.*
import zio.*
import zio.test.*

object GatewaySpec extends ZIOSpecDefault:
  def spec = suite("Gateway")(
    test("restore, expire and release the old name") {
      for
        hub <- Gateway.make
        first <- hub.create(Some("Ada"), "")
        restored <- hub.find(first._1)
        _ <- TestClock.adjust(Gateway.ttl.seconds)
        expired <- hub.find(first._1)
        _ <- hub.expire
        second <- hub.create(Some("Ada"), "")
      yield assertTrue(restored.contains(first._2), expired.isEmpty, second._1 != first._1)
    },
    test("only one concurrent registration wins") {
      for
        hub <- Gateway.make
        results <- ZIO.foreachPar(List("Ada", "ada"))(name => hub.create(Some(name), "").either)
      yield assertTrue(results.count(_.isRight) == 1, results.contains(Left(Failure.NameTaken)))
    },
    test("slow recipient is disconnected instead of blocking the sender") {
      for
        hub <- Gateway.make
        out <- Queue.dropping[Reply](1)
        _ <- hub.send(out, Reply(Event.Ack))
        _ <- hub.send(out, Reply(Event.Ack))
        closed <- out.isShutdown
      yield assertTrue(closed)
    }
  )
