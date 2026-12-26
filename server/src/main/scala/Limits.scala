package pt.rmartins.battleships.server

import zio.*

// All users of a bucket share the same monotonic clock, even across socket replacement.
final class Budget(capacity: Int, perSecond: Double):
  private var last = Option.empty[Long]
  private var tokens = capacity.toDouble
  def allow: UIO[Boolean] = Clock.nanoTime.map { t =>
    synchronized {
      val elapsed = last.fold(0L)(prev => (t - prev).max(0L))
      if last.forall(_ <= t) then last = Some(t)
      tokens = (tokens + elapsed * perSecond / 1e9).min(capacity.toDouble)
      if tokens < 1 then false
      else
        tokens -= 1
        true
    }
  }

class Limits:
  val frames = Budget(40, 12)
  val messages = Budget(8, 2)
  val bots = Budget(4, 0.2)
  val puzzles = Budget(15, 5)
  val upgrades = Budget(8, 1)
