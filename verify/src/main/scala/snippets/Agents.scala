package snippets

import adk4s.agents.{Callbacks, LlmAgent, ModelCall, SequentialAgent}
import adk4s.models.{BaseLlm, LlmResponse}
import adk4s.plugins.BasePlugin
import adk4s.tools.{BaseTool, ToolContext}
import adk4s.types.{GenerateContentConfig, Schema}
import cats.effect.{IO, Ref}
import io.circe.syntax._
import io.circe.{Decoder, Json, JsonObject}

object Agents {

  // snip:start state-and-instructions
  def pipeline(llm: BaseLlm): SequentialAgent = {
    val writer = LlmAgent(
      "writer",
      model = Some(llm),
      instruction = "Write a haiku about {topic}. The reader's name, if known: {user:name?}.",
      outputKey = Some("draft") // the final reply is saved in state("draft")
    )
    val reviewer = LlmAgent(
      "reviewer",
      model = Some(llm),
      instruction = "Review this draft in one line: {draft}"
    )
    SequentialAgent("haiku", List(writer, reviewer))
  }
  // snip:end

  // snip:start instruction-provider
  // Computed per call from the context, when a template is not enough.
  def dated(llm: BaseLlm): LlmAgent =
    LlmAgent(
      "planner",
      model = Some(llm),
      instructionProvider = Some { ctx =>
        ctx.currentState.map(state => s"Plan the week of ${state.get("week").flatMap(_.asString).getOrElse("this week")}.")
      },
      globalInstruction = "You work for Acme. Never promise refunds.", // applies to every agent in the tree
      generateContentConfig = GenerateContentConfig(
        temperature = Some(0.2),
        maxOutputTokens = Some(2048),
        extra = JsonObject("reasoning_effort" -> "low".asJson) // sent as is by the OpenAI adapter
      )
    )
  // snip:end

  // snip:start output-schema
  final case class Verdict(score: Int, reason: String)
  implicit val verdictDecoder: Decoder[Verdict] = Decoder.forProduct2("score", "reason")(Verdict.apply)

  def judge(llm: BaseLlm): LlmAgent =
    LlmAgent(
      "judge",
      model = Some(llm),
      instruction = "Score this draft from 1 to 10: {draft}",
      outputSchema = Some(Schema.obj("score" -> Schema.integer, "reason" -> Schema.string)("score", "reason")),
      outputKey = Some("verdict") // saved as JSON, not as text
    )

  def verdict(state: Map[String, Json]): Option[Verdict] = state.get("verdict").flatMap(_.as[Verdict].toOption)
  // snip:end

  // snip:start callbacks
  // Respond skips the model; Proceed lets the (possibly changed) request through.
  val guard: Callbacks.BeforeModel = (_, request) =>
    if (request.contents.lastOption.exists(_.text.toLowerCase.contains("password")))
      ModelCall.respond(LlmResponse.text("I can't help with passwords."))
    else ModelCall.proceed(request)

  // Changes a tool's result before the model sees it. None keeps it.
  val tagSource: Callbacks.AfterTool = (tool, _, _, result) =>
    IO.pure(if (tool.name == "get_weather") Some(result.add("source", "demo".asJson)) else None)

  // State written here lands in the event that follows. None lets the agent run.
  val countTurns: Callbacks.BeforeAgent = ctx =>
    ctx.state.getAs[Int]("turns").flatMap(n => ctx.state.set("turns", n.getOrElse(0) + 1)).as(None)

  def guarded(llm: BaseLlm): LlmAgent =
    LlmAgent(
      "guarded",
      model = Some(llm),
      tools = List(Basics.weather),
      beforeAgentCallbacks = List(countTurns),
      beforeModelCallbacks = List(guard),
      afterToolCallbacks = List(tagSource)
    )
  // snip:end

  // snip:start plugin
  // A plugin sees every agent, model call and tool of the runner, before the agents' own callbacks.
  final class Audit(log: Ref[IO, Vector[String]]) extends BasePlugin {
    val name = "audit"
    override def beforeTool(tool: BaseTool, args: JsonObject, ctx: ToolContext): IO[Option[JsonObject]] =
      log.update(_ :+ s"${ctx.agentName} -> ${tool.name}").as(None)
  }
  // InMemoryRunner(agent, plugins = List(new Audit(log)))
  // snip:end
}
