package myagent

import adk4s.runner.InMemoryRunner
import adk4s.models.LlmResponse
import adk4s.testkit.{Replies, ScriptedLlm}
import adk4s.types.Content
import cats.effect.IO
import io.circe.syntax.*
import io.circe.{Json, JsonObject}
import munit.CatsEffectSuite

import java.time.Instant

/** The agent with a scripted model: no network, no key, the real runner. */
class AgentSuite extends CatsEffectSuite:

  private val noon = IO.pure(Instant.parse("2026-12-13T12:00:00Z"))

  private def chat(replies: LlmResponse*)(message: String) =
    for
      llm     <- ScriptedLlm.of(replies*)
      runner  <- InMemoryRunner(Agent(llm, noon))
      session <- runner.sessionService.createSession(runner.appName, "user")
      events  <- runner.run("user", session.id, Content.user(message))
      sent    <- llm.requests
    yield (events, sent)

  test("the agent offers its tools to the model, with its instruction"):
    chat(Replies.text("Hi!"))("hello").map { (events, sent) =>
      assertEquals(events.map(_.text), List("Hi!"))
      assertEquals(sent.head.config.functionDeclarations.map(_.name), List("current_time"))
      assert(sent.head.config.systemInstruction.exists(_.contains("never guess")))
    }

  test("current_time answers in the requested zone"):
    chat(
      Replies.call("current_time", JsonObject("timezone" -> "Europe/Paris".asJson)),
      Replies.text("It is 13:00 in Paris.")
    )("What time is it in Paris?").map { (events, _) =>
      val result = events.flatMap(_.functionResponses).head.response
      assertEquals(result("local_time"), Some(Json.fromString("2026-12-13T13:00")))
      assertEquals(events.last.text, "It is 13:00 in Paris.")
    }

  test("an unknown zone comes back to the model as an error it can fix"):
    chat(
      Replies.call("current_time", JsonObject("timezone" -> "Paris".asJson)),
      Replies.call("current_time", JsonObject("timezone" -> "Europe/Paris".asJson)),
      Replies.text("13:00.")
    )("Time in Paris?").map { (events, sent) =>
      val first = events.flatMap(_.functionResponses).head.response
      assert(first("error").flatMap(_.asString).exists(_.contains("Unknown time zone")))
      assertEquals(sent.size, 3)
      assertEquals(events.last.text, "13:00.")
    }

  test("missing arguments are reported to the model, not thrown"):
    chat(Replies.call("current_time"), Replies.text("Which city?"))("time?").map { (events, _) =>
      assert(events.flatMap(_.functionResponses).head.response.contains("error"))
      assertEquals(events.last.text, "Which city?")
    }
