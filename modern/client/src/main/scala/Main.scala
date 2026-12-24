package pt.rmartins.battleships.client

import com.raquo.laminar.api.L.*
import org.scalajs.dom
import pt.rmartins.battleships.Health
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import zio.json.*

object Main:
  def main(args: Array[String]): Unit =
    val status = Var("Connecting…")
    render(dom.document.getElementById("app"), div(
      h1("Battleships"), outputTag(child.text <-- status.signal)
    ))
    dom.fetch("/health").toFuture.flatMap(_.text().toFuture)
      .map(_.fromJson[Health].fold(_ => "Invalid response", h => s"Server ${h.status}"))
      .recover { case _ => "Offline" }.foreach(status.set)
