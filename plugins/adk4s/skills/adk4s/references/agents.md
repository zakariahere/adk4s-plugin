# Agents: instructions, output, callbacks, plugins

Imports used here: `adk4s.agents.{Callbacks, LlmAgent, ModelCall, SequentialAgent}`,
`adk4s.models.{BaseLlm, LlmResponse}`, `adk4s.plugins.BasePlugin`, `adk4s.tools.{BaseTool, ToolContext}`,
`adk4s.types.{GenerateContentConfig, Schema}`, `cats.effect.{IO, Ref}`, `io.circe.syntax._`,
`io.circe.{Decoder, Json, JsonObject}`.

## Instructions are templates over state

<!-- snip: Agents.scala#state-and-instructions -->
```scala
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
```

- `{topic}` is the state value (a string as is, other JSON as JSON text). A missing key **fails the run**:
  write `{key?}` when it may be absent. `{user:name?}`, `{app:...}` and `{temp:...}` read the prefixed keys.
- `{artifact.notes.txt}` inserts an artifact saved as text (`Part.text`); add `?` when it may be missing.
- The runner's caller usually sets the first values: `runAsync(..., stateDelta = Map("topic" -> ...))`.
- `outputKey` saves the agent's final text reply in state. With an `outputSchema`, the parsed JSON is saved.

## Computed instructions and generation settings

<!-- snip: Agents.scala#instruction-provider -->
```scala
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
```

`instructionProvider` replaces `instruction` when both are set. `GenerateContentConfig.extra` carries fields the
model adapter sends as is (for OpenAI-compatible servers: `reasoning_effort`, `seed`, ...).

## Structured output

<!-- snip: Agents.scala#output-schema -->
```scala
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
```

The model is asked for JSON matching the schema (`response_format` with OpenAI-compatible servers). Decode the
stored value with circe; never parse the reply's text yourself.

## Callbacks

<!-- snip: Agents.scala#callbacks -->
```scala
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
```

| Field | Type | `Some` means |
|---|---|---|
| `beforeAgentCallbacks` | `CallbackContext => IO[Option[Content]]` | answer with this content instead of running the agent |
| `afterAgentCallbacks` | `CallbackContext => IO[Option[Content]]` | add this content after the agent's run |
| `beforeModelCallbacks` | `(CallbackContext, LlmRequest) => IO[ModelCall]` | `ModelCall.respond(r)`: skip the model |
| `afterModelCallbacks` | `(CallbackContext, LlmResponse) => IO[Option[LlmResponse]]` | replace the response |
| `onModelErrorCallbacks` | `(CallbackContext, LlmRequest, Throwable) => IO[Option[LlmResponse]]` | recover with this response |
| `beforeToolCallbacks` | `(BaseTool, JsonObject, ToolContext) => IO[Option[JsonObject]]` | skip the tool, use this result |
| `afterToolCallbacks` | `(BaseTool, JsonObject, ToolContext, JsonObject) => IO[Option[JsonObject]]` | replace the result |
| `onToolErrorCallbacks` | `(BaseTool, JsonObject, ToolContext, Throwable) => IO[Option[JsonObject]]` | recover with this result |

Several callbacks of one kind run in order until one returns `Some`. State written through `ctx.state` and
artifacts saved through `ctx.saveArtifact` are recorded with the event that follows.

## Plugins

<!-- snip: Agents.scala#plugin -->
```scala
// A plugin sees every agent, model call and tool of the runner, before the agents' own callbacks.
final class Audit(log: Ref[IO, Vector[String]]) extends BasePlugin {
  val name = "audit"
  override def beforeTool(tool: BaseTool, args: JsonObject, ctx: ToolContext): IO[Option[JsonObject]] =
    log.update(_ :+ s"${ctx.agentName} -> ${tool.name}").as(None)
}
// InMemoryRunner(agent, plugins = List(new Audit(log)))
```

A plugin has the same hooks for every agent of the runner, plus `onUserMessage`, `beforeRun`, `onEvent` (changes
what the caller sees, not what is stored) and `afterRun`. Plugins run before the agents' callbacks, and the first
`Some` wins.
