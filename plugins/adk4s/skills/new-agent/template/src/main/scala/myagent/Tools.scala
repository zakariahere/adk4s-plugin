package myagent

import adk4s.tools.FunctionTool
import adk4s.types.Schema
import cats.effect.IO
import io.circe.{Decoder, Json}

import java.time.{Instant, ZoneId}
import scala.util.Try

/** The agent's tools. Each says what it does and when to use it; the model reads nothing else. */
object Tools:

  final case class TimeIn(timezone: String) derives Decoder

  /** `now` is passed in so that tests control the clock. */
  def currentTime(now: IO[Instant]): FunctionTool =
    FunctionTool[TimeIn, Json](
      "current_time",
      "Returns the current date and time in a time zone. Use it whenever the user asks what time or day it is.",
      Schema.obj("timezone" -> Schema.string("An IANA time zone, e.g. Europe/Paris or America/New_York"))("timezone")
    ) { args =>
      Try(ZoneId.of(args.timezone)).toOption match
        case None => IO.pure(Json.obj("error" -> Json.fromString(s"Unknown time zone '${args.timezone}'. Use an IANA name such as Europe/Paris.")))
        case Some(zone) =>
          now.map(instant => Json.obj("timezone" -> Json.fromString(zone.getId), "local_time" -> Json.fromString(instant.atZone(zone).toLocalDateTime.toString)))
    }

  def all(now: IO[Instant]): List[FunctionTool] = List(currentTime(now))
