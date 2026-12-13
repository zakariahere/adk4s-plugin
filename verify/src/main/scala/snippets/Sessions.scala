package snippets

import adk4s.agents.{BaseAgent, LlmAgent, RunConfig}
import adk4s.artifacts.BaseArtifactService
import adk4s.events.Event
import adk4s.memory.BaseMemoryService
import adk4s.runner.Runner
import adk4s.sessions.BaseSessionService
import adk4s.tools.{FunctionTool, LoadMemoryTool}
import adk4s.types.{Content, Part, Schema}
import cats.effect.IO
import cats.syntax.all._
import io.circe.syntax._
import io.circe.{Json, JsonObject}

object Sessions {

  // snip:start runner
  def runner(agent: BaseAgent, sessions: BaseSessionService, artifacts: BaseArtifactService, memory: BaseMemoryService): Runner =
    new Runner("shop", agent, sessions, Some(artifacts), Some(memory), plugins = Nil)
  // snip:end

  // snip:start state-delta
  def start(runner: Runner): IO[List[Event]] =
    for {
      session <- runner.sessionService.createSession(runner.appName, "user-1", Map("user:name" -> Json.fromString("Ada")))
      events <- runner
        .runAsync(
          "user-1",
          session.id,
          Content.user("Analyse remote work"),
          RunConfig(maxLlmCalls = 20),                    // a run that loops longer fails with LlmCallsLimitExceeded
          stateDelta = Map("topic" -> "remote work".asJson) // recorded with the user's message
        )
        .compile
        .toList
    } yield events
  // snip:end

  // snip:start artifacts
  val saveReport: FunctionTool =
    FunctionTool.raw("save_report", "Saves the report as report.md for the user to download.", Schema.obj("text" -> Schema.string)("text")) {
      (args, ctx) =>
        val text = args("text").flatMap(_.asString).getOrElse("")
        ctx
          .saveArtifact("report.md", Part.bytes(text.getBytes("UTF-8"), "text/markdown"))
          .map(version => JsonObject("version" -> version.asJson))
    }
  // snip:end

  // snip:start memory
  // After a conversation, keep it for later sessions; load_memory lets the model search it.
  def remember(runner: Runner, sessionId: String): IO[Unit] =
    for {
      session <- runner.sessionService
        .getSession(runner.appName, "user-1", sessionId)
        .flatMap(IO.fromOption(_)(new NoSuchElementException(sessionId)))
      _ <- runner.memoryService.traverse_(_.addSessionToMemory(session))
    } yield ()

  val assistant: LlmAgent = LlmAgent("assistant", tools = List(LoadMemoryTool.tool))
  // snip:end
}
