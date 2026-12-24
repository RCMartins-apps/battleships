package pt.rmartins.battleships.server

import pt.rmartins.battleships.Health
import zio.*
import zio.http.*
import zio.json.*

object Main extends ZIOAppDefault:
  val routes = Routes(
    Method.GET / "health" -> handler(Response.json(Health("ready").toJson))
  )
  def run = Server.serve(routes).provide(Server.default)
