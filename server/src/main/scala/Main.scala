package pt.rmartins.battleships.server

import pt.rmartins.battleships.Health
import pt.rmartins.battleships.protocol.*
import zio.*
import zio.http.*
import zio.json.*

object Main extends ZIOAppDefault:
  private val origin =
    val value = sys.env.getOrElse("BATTLESHIPS_ORIGIN", "http://localhost:5173")
    val uri = java.net.URI.create(value)
    require(
      Set("https", "http")(uri.getScheme) && uri.getHost != null && uri.getUserInfo == null &&
        value == s"${uri.getScheme}://${uri.getRawAuthority}",
      "Expected an exact HTTP(S) origin without a path"
    )
    value
  private val local = sys.env.get("BATTLESHIPS_LOCAL").contains("1")
  private val host =
    if local then "127.0.0.1" else sys.env.getOrElse("BATTLESHIPS_HOST", "127.0.0.1")
  private def server(port: Int) = Server.defaultWith(
    _.binding(host, port)
      .disableRequestStreaming(65536)
      .webSocketConfig(
        WebSocketConfig.default.decoderConfig(SocketDecoder(maxFramePayloadLength = 16384))
      )
  )

  private[server] def protect(response: Response, publicOrigin: String): Response =
    val socket = publicOrigin.replaceFirst("^http", "ws")
    val headers = response
      .addHeader("X-Content-Type-Options", "nosniff")
      .addHeader("X-Frame-Options", "DENY")
      .addHeader("Referrer-Policy", "no-referrer")
      .addHeader("Permissions-Policy", "camera=(), microphone=(), geolocation=()")
      .addHeader(
        "Content-Security-Policy",
        s"default-src 'none'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; connect-src 'self' $socket; base-uri 'none'; frame-ancestors 'none'; form-action 'self'"
      )
    val cached = if headers.rawHeader("Cache-Control").isDefined then headers
    else headers.addHeader("Cache-Control", "no-store")
    if publicOrigin.startsWith("https://") then
      cached.addHeader("Strict-Transport-Security", "max-age=31536000")
    else cached

  private def token(req: Request) = req.cookie("battle").fold("")(_.content)
  private def allowed(req: Request) = req.rawHeader("Origin").contains(origin)
  private def cookie(id: String, ttl: Long) =
    val secure = if origin.startsWith("https://") then "; Secure" else ""
    s"battle=$id; Path=/; Max-Age=$ttl; HttpOnly; SameSite=Strict$secure"

  private def limited = Response.status(Status.TooManyRequests).addHeader("Retry-After", "2")
  def routes(hub: Gateway, catalog: Puzzles, assets: Map[String, Response]) = Routes(
    Method.GET / Root -> handler(assets.getOrElse("index.html", Response.status(Status.NotFound))),
    Method.GET / "assets" / string("name") -> handler { (name: String, _: Request) =>
      assets.getOrElse(name, Response.status(Status.NotFound))
    },
    Method.POST / "api" / "puzzles" -> handler { (req: Request) =>
      if !allowed(req) then ZIO.succeed(Response.status(Status.Forbidden))
      else
        hub.access(token(req), _.puzzles).flatMap {
          case None        => ZIO.succeed(Response.status(Status.Unauthorized))
          case Some(false) => ZIO.succeed(limited)
          case Some(true)  =>
            req.body.asString.orDie.flatMap { raw =>
              raw.fromJson[PuzzleRequest] match
                case Left(_)       => ZIO.succeed(Response.status(Status.BadRequest))
                case Right(action) =>
                  hub.puzzle(token(req), catalog, action).map {
                    case None       => Response.status(Status.NotFound)
                    case Some(page) =>
                      Response.json(page.toJson).addHeader("Cache-Control", "no-store")
                  }
            }
        }
    },
    Method.GET / "health" -> handler(Response.json(Health("ready").toJson)),
    Method.POST / "api" / "session" -> handler { (req: Request) =>
      if !allowed(req) then ZIO.succeed(Response.status(Status.Forbidden))
      else
        ZIO.ifZIO(hub.registrations.allow)(
          req.body.asString.orDie.flatMap { raw =>
            raw.fromJson[Login] match
              case Left(_)      => ZIO.succeed(Response.status(Status.BadRequest))
              case Right(login) =>
                hub
                  .create(login.name, token(req))
                  .fold(
                    err =>
                      if err == Failure.Busy then limited
                      else Response.json(err.toJson).status(Status.BadRequest),
                    (key, session) =>
                      Response
                        .json(session.toJson)
                        .addHeader("Set-Cookie", cookie(key, Gateway.ttl))
                  )
          },
          ZIO.succeed(limited)
        )
    },
    Method.GET / "api" / "session" -> handler { (req: Request) =>
      hub
        .find(token(req))
        .map(
          _.fold(Response.status(Status.Unauthorized))(session =>
            Response.json(session.toJson).addHeader("Cache-Control", "no-store")
          )
        )
    },
    Method.DELETE / "api" / "session" -> handler { (req: Request) =>
      if !allowed(req) then ZIO.succeed(Response.status(Status.Forbidden))
      else
        hub
          .remove(token(req))
          .as(Response.status(Status.NoContent).addHeader("Set-Cookie", cookie("", 0)))
    },
    Method.GET / "ws" -> handler { (req: Request) =>
      val id = token(req)
      if !allowed(req) then ZIO.succeed(Response.status(Status.Forbidden))
      else
        hub.access(id, _.upgrades).flatMap {
          case None        => ZIO.succeed(Response.status(Status.Unauthorized))
          case Some(false) => ZIO.succeed(limited)
          case Some(true)  =>
            Handler
              .webSocket[Any](channel =>
                hub.connect(id, channel, req.url.queryParams.getAll("updates").contains("1"))
              )
              .toResponse
        }
    }
  ).transform[Any](_.map(protect(_, origin)))

  private def localGame(app: Routes[Any, Response], port: Int) =
    val url = s"http://127.0.0.1:$port"
    val launch = for
      _ <- Server.install(app)
      _ <- Console.printLine(s"Battleships is ready at $url")
      _ <- ZIO
        .attemptBlocking {
          new ProcessBuilder("rundll32.exe", "url.dll,FileProtocolHandler", url).start()
        }
        .catchAll(_ => ZIO.logWarning(s"Open $url in your browser."))
        .unless(sys.env.contains("BATTLESHIPS_NO_BROWSER"))
      _ <- ZIO.never
    yield ()
    launch.provide(server(port))

  def run = for
    assets <- Assets.load
    port <- ZIO.attempt(sys.env.getOrElse("BATTLESHIPS_PORT", "8080").toInt)
    catalog <- ZIO.attemptBlocking(
      Puzzles.load(java.nio.file.Path.of(sys.env.getOrElse("BATTLESHIPS_PUZZLES", "puzzles")))
    )
    hub <- Gateway.make
    _ <- hub.expire.repeat(Schedule.spaced(1.minute)).forkScoped
    app = routes(hub, catalog, assets)
    _ <-
      if local then localGame(app, port)
      else Server.serve(app).provide(server(port))
  yield ()
