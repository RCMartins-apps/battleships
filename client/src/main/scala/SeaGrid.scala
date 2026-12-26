package pt.rmartins.battleships.client

import com.raquo.laminar.api.L.*
import org.scalajs.dom
import pt.rmartins.battleships.shared.model.game.*
import scala.scalajs.js

case class GridState(
    ships: List[ShipInBoard] = Nil,
    marks: Map[Coordinate, BoardMark] = Map.empty,
    fired: Set[Coordinate] = Set.empty,
    targets: List[Coordinate] = Nil,
    preview: Option[Ship] = None,
    legal: Coordinate => Boolean = _ => true,
    highlighted: Set[Coordinate] = Set.empty
)

object SeaGrid:
  def name(c: Coordinate): String = s"${('A' + c.x).toChar}${c.y + 1}"

  // Leave one cell at the top and left for coordinate labels.
  def apply(
      size: Coordinate,
      titleText: String,
      data: Signal[GridState],
      selectCell: Coordinate => Unit
  ): HtmlElement =
    val node = canvasTag(cls := "sea", aria.label := titleText, tabIndex := 0)
    val canvas = node.ref
    val ctx = canvas.getContext("2d").asInstanceOf[dom.CanvasRenderingContext2D]
    // Cache the board between input events. Hover only composites a preview.
    val layer = dom.document.createElement("canvas").asInstanceOf[dom.HTMLCanvasElement]
    val base = layer.getContext("2d").asInstanceOf[dom.CanvasRenderingContext2D]
    var dirty = true
    var current = GridState()
    var hover = Option.empty[Coordinate]
    var frame = Option.empty[Int]
    def draw(): Unit =
      val rect = canvas.getBoundingClientRect()
      val dpr = dom.window.devicePixelRatio.min(2.0)
      val width = (rect.width * dpr).round.toInt
      val height = (rect.height * dpr).round.toInt
      if width <= 0 || height <= 0 then return
      if canvas.width != width || canvas.height != height then
        canvas.width = width
        canvas.height = height
        layer.width = width
        layer.height = height
        dirty = true
      val sx = width.toDouble / (size.x + 1)
      val sy = height.toDouble / (size.y + 1)
      if dirty then
        base.setTransform(sx, 0, 0, sy, 0, 0)
        paint(base, size, current)
        dirty = false
      ctx.setTransform(1, 0, 0, 1, 0, 0)
      ctx.clearRect(0, 0, width, height)
      ctx.drawImage(layer, 0, 0)
      hover.foreach { h =>
        ctx.setTransform(sx, 0, 0, sy, 0, 0)
        ctx.fillStyle = if current.legal(h) then "#00917e66" else "#df543b66"
        val cells = current.preview.fold(List(h))(_.pieces.map(_ + h))
        cells
          .filter(_.isInsideBoard(size))
          .foreach(c => ctx.fillRect(c.x + 1.02, c.y + 1.02, .96, .96))
      }
    def refresh(): Unit =
      if frame.isEmpty then
        frame = Some(dom.window.requestAnimationFrame { _ =>
          frame = None
          draw()
        })
    def point(e: dom.MouseEvent) =
      val box = canvas.getBoundingClientRect()
      val c = Coordinate(
        ((e.clientX - box.left) * (size.x + 1) / box.width).toInt - 1,
        ((e.clientY - box.top) * (size.y + 1) / box.height).toInt - 1
      )
      Option.when(c.isInsideBoard(size))(c)
    def move(to: Option[Coordinate]): Unit =
      if hover != to then
        hover = to
        refresh()
    var observer = Option.empty[js.Dynamic]
    node.amend(
      styleAttr := s"aspect-ratio:${size.x + 1}/${size.y + 1}",
      data --> { s => current = s; dirty = true; refresh() },
      onPointerMove --> (e => move(point(e))),
      onPointerLeave --> (_ => move(None)),
      onClick --> (e => point(e).foreach(selectCell)),
      onKeyDown --> { e =>
        val c = hover.getOrElse(Coordinate.origin)
        val delta = Map(
          "ArrowLeft" -> Coordinate(-1, 0),
          "ArrowRight" -> Coordinate(1, 0),
          "ArrowUp" -> Coordinate(0, -1),
          "ArrowDown" -> Coordinate(0, 1)
        )
        if e.key == "Enter" || e.key == " " then
          e.preventDefault()
          selectCell(c)
        delta.get(e.key).foreach { step =>
          e.preventDefault()
          move(Some(if (c + step).isInsideBoard(size) then c + step else c))
        }
      },
      onMountCallback { _ =>
        val cb: js.Function0[Unit] = () => refresh()
        val ro = js.Dynamic.newInstance(js.Dynamic.global.ResizeObserver)(cb)
        ro.observe(canvas)
        observer = Some(ro)
        refresh()
      },
      onUnmountCallback { _ =>
        observer.foreach(_.disconnect())
        observer = None
        frame.foreach(dom.window.cancelAnimationFrame(_))
        frame = None
        layer.width = 0
        dirty = true
      }
    )

  private def paint(g: dom.CanvasRenderingContext2D, size: Coordinate, s: GridState): Unit =
    def box(x: Double, y: Double, w: Double, h: Double, color: String): Unit =
      g.fillStyle = color
      g.fillRect(x, y, w, h)
    def dot(x: Double, y: Double, r: Double, color: String): Unit =
      g.fillStyle = color
      g.beginPath()
      g.arc(x, y, r, 0, Math.PI * 2)
      g.fill()
    def text(x: Double, y: Double, str: String, color: String): Unit =
      g.save()
      g.translate(x, y)
      g.scale(.01, .01)
      g.textAlign = "center"
      g.textBaseline = "middle"
      g.font = "bold 40px monospace"
      g.fillStyle = color
      g.fillText(str, 0, 1)
      g.restore()
    g.clearRect(0, 0, size.x + 1, size.y + 1)
    val ink = "#143d50"
    for x <- 0 until size.x do text(x + 1.5, .5, ('A' + x).toChar.toString, ink)
    for y <- 0 until size.y do text(.5, y + 1.5, (y + 1).toString, ink)
    box(1, 1, size.x, size.y, "#a4c6ce")
    for x <- 0 until size.x; y <- 0 until size.y do
      box(x + 1.015, y + 1.015, .97, .97, if (x + y) % 2 == 0 then "#e3f2f4" else "#dbedef")
    for ship <- s.ships; c <- ship.shipActualPieces do
      val x = c.x + 1
      val y = c.y + 1
      box(x + .065, y + .065, .87, .87, ink)
      if ship.contains(c + Coordinate(1, 0)) then box(x + .8, y + .065, .4, .87, ink)
      if ship.contains(c + Coordinate(0, 1)) then box(x + .065, y + .8, .87, .4, ink)
      box(x + .13, y + .13, .74, .72, "#39677a")
      dot(x + .5, y + .5, .21, ink)
      dot(x + .5, y + .5, .105, "#7da1aa")
    for c <- s.fired ++ s.marks.keySet do
      val x = c.x + 1.5
      val y = c.y + 1.5
      s.marks.getOrElse(c, BoardMark.Empty) match
        case BoardMark.Water   => dot(x, y, .12, "#547d92")
        case BoardMark.ShipHit =>
          dot(x, y, .34, "#c5422c")
          text(x, y, "×", "white")
        case BoardMark.ManualShip  => text(x, y, "◆", "#965300")
        case BoardMark.ManualWater => text(x, y, "≈", "#126489")
        case _ if s.fired(c)       =>
          dot(x, y, .31, "#ffdd9c")
          text(x, y, "?", "#633b00")
        case _ => ()
    for (c, i) <- s.targets.zipWithIndex do
      val x = c.x + 1.5
      val y = c.y + 1.5
      dot(x, y, .42, ink)
      dot(x, y, .35, "#ffbe62")
      text(x, y, (i + 1).toString, ink)
    g.strokeStyle = "#00766c"
    g.lineWidth = .075
    for c <- s.highlighted do g.strokeRect(c.x + 1.06, c.y + 1.06, .88, .88)
