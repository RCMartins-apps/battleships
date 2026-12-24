package pt.rmartins.battleships.server

import java.nio.file.{Files, Path}
import scala.jdk.CollectionConverters.*
import scala.util.Using
import zio.*
import zio.http.*

object Assets:
  // Index only the built files at startup. Request paths never reach the filesystem.
  def load = ZIO.attemptBlocking {
    sys.env.get("BATTLESHIPS_WEB").fold(Map.empty[String,Response]) { folder =>
      val root = Path.of(folder)
      def read(file: Path, mime: String, cache: String) =
        Response(body = Body.fromChunk(Chunk.fromArray(Files.readAllBytes(file))))
          .addHeader("Content-Type",mime).addHeader("Cache-Control",cache)
          .addHeader("X-Content-Type-Options","nosniff")
      val types = Map("js" -> "text/javascript", "css" -> "text/css", "svg" -> "image/svg+xml")
      val assets = Using.resource(Files.list(root.resolve("assets"))) { files =>
        files.iterator.asScala.flatMap { file =>
          val name = file.getFileName.toString
          types.get(name.split('.').last).map { mime =>
            name -> read(file,mime,"public, max-age=31536000, immutable")
          }
        }.toMap
      }
      assets.updated("index.html",read(root.resolve("index.html"),"text/html; charset=utf-8","no-cache"))
    }
  }
