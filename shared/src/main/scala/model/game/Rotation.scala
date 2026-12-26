package pt.rmartins.battleships.shared.model.game

import zio.json.*

enum Rotation:
  case Rotation0, Rotation1, Rotation2, Rotation3

  def rIndex: Int = ordinal
  def next: Rotation = rotateBy(1)
  def rotateBy(delta: Int): Rotation = Rotation.all(Math.floorMod(ordinal + delta, 4))

object Rotation:
  val all: List[Rotation] = values.toList
  given JsonCodec[Rotation] = JsonCodec[Int].transformOrFail(
    index => all.lift(index).toRight("Invalid rotation"),
    _.ordinal
  )
