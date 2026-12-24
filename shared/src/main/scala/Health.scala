package pt.rmartins.battleships

import zio.json.*

case class Health(status: String) derives JsonCodec
