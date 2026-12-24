package pt.rmartins.battleships.server

import pt.rmartins.battleships.Health
import pt.rmartins.battleships.protocol.*
import zio.*
import zio.http.*
import zio.json.*

object Main extends ZIOAppDefault:
  private val origin = sys.env.getOrElse("BATTLESHIPS_ORIGIN", "http://localhost:5173")
  private def token(req: Request) = req.cookie("battle").fold("")(_.content)
  private def allowed(req: Request) = req.rawHeader("Origin").contains(origin)
  private def cookie(id: String, ttl: Long) =
    val secure = if origin.startsWith("https://") then "; Secure" else ""
    s"battle=$id; Path=/; Max-Age=$ttl; HttpOnly; SameSite=Strict$secure"

  def routes(hub: Gateway, catalog: Puzzles, assets: Map[String,Response]) = Routes(
    Method.GET / Root -> handler(assets.getOrElse("index.html",Response.status(Status.NotFound))),
    Method.GET / "assets" / string("name") -> handler { (name: String, _: Request) =>
      assets.getOrElse(name,Response.status(Status.NotFound))
    },
    Method.POST / "api" / "puzzles" -> handler { (req: Request) =>
      if !allowed(req) then ZIO.succeed(Response.status(Status.Forbidden))
      else hub.find(token(req)).flatMap {
        case None => ZIO.succeed(Response.status(Status.Unauthorized))
        case Some(_) => req.body.asString.orDie.flatMap { raw =>
          raw.fromJson[PuzzleRequest] match
            case Left(_) => ZIO.succeed(Response.status(Status.BadRequest))
            case Right(action) => hub.puzzle(token(req),catalog,action).map {
              case None => Response.status(Status.NotFound)
              case Some(page) => Response.json(page.toJson).addHeader("Cache-Control", "no-store")
            }
        }
      }
    },
    Method.GET / "health" -> handler(Response.json(Health("ready").toJson)),
    Method.POST / "api" / "session" -> handler { (req: Request) =>
      if !allowed(req) then ZIO.succeed(Response.status(Status.Forbidden))
      else req.body.asString.orDie.flatMap { raw =>
        raw.fromJson[Login] match
          case Left(_) => ZIO.succeed(Response.status(Status.BadRequest))
          case Right(login) =>
            hub.create(login.name, token(req)).fold(
              err => Response.json(err.toJson).status(Status.BadRequest),
              (key, session) => Response.json(session.toJson).addHeader("Set-Cookie", cookie(key, Gateway.ttl))
            )
      }
    },
    Method.GET / "api" / "session" -> handler { (req: Request) =>
      hub.find(token(req)).map(_.fold(Response.status(Status.Unauthorized))(
        session => Response.json(session.toJson).addHeader("Cache-Control", "no-store")))
    },
    Method.DELETE / "api" / "session" -> handler { (req: Request) =>
      if !allowed(req) then ZIO.succeed(Response.status(Status.Forbidden))
      else hub.remove(token(req)).as(Response.status(Status.NoContent).addHeader("Set-Cookie", cookie("", 0)))
    },
    Method.GET / "ws" -> handler { (req: Request) =>
      val id = token(req)
      if !allowed(req) then ZIO.succeed(Response.status(Status.Forbidden))
      else hub.find(id).flatMap {
        case None => ZIO.succeed(Response.status(Status.Unauthorized))
        case Some(_) => Handler.webSocket[Any](channel => hub.connect(id, channel)).toResponse
      }
    }
  )

  private def localGame(app: Routes[Any, Response], port: Int) =
    val url = s"http://127.0.0.1:$port"
    val launch = for
      _ <- Server.install(app)
      _ <- Console.printLine(s"Battleships is ready at $url")
      _ <- ZIO.attemptBlocking {
        new ProcessBuilder("rundll32.exe","url.dll,FileProtocolHandler",url).start()
      }.catchAll(_ => ZIO.logWarning(s"Open $url in your browser."))
        .unless(sys.env.contains("BATTLESHIPS_NO_BROWSER"))
      _ <- ZIO.never
    yield ()
    launch.provide(Server.defaultWith(_.binding("127.0.0.1",port)))

  def run = for
    assets <- Assets.load
    port <- ZIO.attempt(sys.env.getOrElse("BATTLESHIPS_PORT","8080").toInt)
    catalog <- ZIO.attemptBlocking(Puzzles.load(java.nio.file.Path.of(
      sys.env.getOrElse("BATTLESHIPS_PUZZLES","puzzles"))))
    hub <- Gateway.make
    _ <- hub.expire.repeat(Schedule.spaced(1.minute)).forkScoped
    app = routes(hub,catalog,assets)
    _ <- if sys.env.get("BATTLESHIPS_LOCAL").contains("1") then localGame(app,port)
         else Server.serve(app).provide(Server.defaultWithPort(port))
  yield ()
