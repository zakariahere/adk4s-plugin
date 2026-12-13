# Tools

Imports used here: `adk4s.agents.ReadonlyContext`, `adk4s.events.Event`, `adk4s.runner.Runner`,
`adk4s.tools.{BaseTool, BaseToolset, FunctionTool}`, `adk4s.types.{Content, Part, Role, Schema}`,
`cats.effect.IO`, `io.circe.syntax._`, `io.circe.{Decoder, Json, JsonObject}`.

## A typed tool

<!-- snip: Basics.scala#tool -->
```scala
final case class City(city: String)
object City {
  implicit val decoder: Decoder[City] = Decoder.forProduct1("city")(City.apply)
}

val weather: FunctionTool =
  FunctionTool[City, Json](
    "get_weather",
    "Returns today's weather in a city. Use it for any weather question.",
    Schema.obj("city" -> Schema.string("The city, e.g. Lisbon"))("city")
  ) { c =>
    IO.pure(Json.obj("city" -> Json.fromString(c.city), "forecast" -> Json.fromString("sunny, 24 °C")))
  }
```

- The arguments decode with circe. Arguments that do not decode come back to the model as `{"error": ...}`, and
  so does a call to a tool that does not exist: the model can correct itself.
- A result that is not a JSON object reaches the model as `{"result": ...}`.
- `Schema` builds the JSON Schema: `obj(props*)(required*)` (or `.allRequired`), `string`, `integer`, `number`,
  `boolean`, `array(items)`, `enumOf(values*)`, each with an optional description. Describe every field whose
  format is not obvious: units, ids, dates.
- `FunctionTool.raw(name, description, schema)((args: JsonObject, ctx) => IO[JsonObject])` works on raw JSON.

## State and the tool context

<!-- snip: Tools.scala#context -->
```scala
final case class Add(item: String)
implicit val addDecoder: Decoder[Add] = Decoder.forProduct1("item")(Add.apply)

// withContext: the tool reads and writes session state; its writes land in the tool's event.
val addToCart: FunctionTool =
  FunctionTool.withContext[Add, Json](
    "add_to_cart",
    "Adds an item to the user's cart. Use it when the user asks to buy something.",
    Schema.obj("item" -> Schema.string("The item's name"))("item")
  ) { (a, ctx) =>
    for {
      cart <- ctx.state.getAs[List[String]]("user:cart") // user: keys follow the user across sessions
      next = cart.getOrElse(Nil) :+ a.item
      _ <- ctx.state.set("user:cart", next)
    } yield Json.obj("cart" -> next.asJson)
  }
```

`ToolContext` is a `CallbackContext`: `state`, `saveArtifact`/`loadArtifact`/`listArtifacts`, `functionCallId`,
`searchMemory(query)`, and the session's ids.

## Steering the flow from a tool

<!-- snip: Tools.scala#steering -->
```scala
val handOff: FunctionTool =
  FunctionTool.raw("escalate_to_human", "Hands the conversation to a human. Use it when the user is upset.") { (_, ctx) =>
    ctx.transferToAgent("human_desk").as(JsonObject("status" -> "handed over".asJson))
  }

val approve: FunctionTool =
  FunctionTool.raw("approve", "Approves the draft. Use it when the draft needs no more changes.") { (_, ctx) =>
    ctx.escalate.as(JsonObject.empty) // stops the enclosing LoopAgent, as ExitLoopTool.tool does
  }

val report: FunctionTool =
  FunctionTool.raw("show_report", "Shows the monthly report to the user as is.") { (_, ctx) =>
    ctx.skipSummarization.as(JsonObject("report" -> "...".asJson)) // the turn ends on this result
  }
```

`transferToAgent` hands over once the tool returns (the target must exist in the tree). `escalate` stops the
enclosing `LoopAgent`. `skipSummarization` ends the turn with the tool's result instead of another model call.
`endInvocation` ends the whole invocation.

## Long-running tools

<!-- snip: Tools.scala#long-running -->
```scala
// Returns at once with "pending"; the real answer comes later, as a function response the app sends.
val askManager: FunctionTool =
  FunctionTool
    .raw("ask_manager", "Asks a manager to approve a refund. The answer arrives later.", Schema.obj("amount" -> Schema.number("Euros"))("amount")) {
      (_, _) => IO.pure(JsonObject("status" -> "pending".asJson))
    }
    .asLongRunning

def managerAnswered(runner: Runner, sessionId: String, callId: String, approved: Boolean): IO[List[Event]] =
  runner.run(
    "user-1",
    sessionId,
    Content(Role.User, Part.functionResponse("ask_manager", JsonObject("approved" -> approved.asJson), Some(callId)))
  )
```

The model sees `pending` and tells the user. When the real answer arrives (a person, a job, a webhook), the app
sends it as a function response with the **same call id**; the agent that made the call answers it. A
long-running tool that returns an empty object sends no response at all, and the turn ends on the call.

## Toolsets

<!-- snip: Tools.scala#toolset -->
```scala
// A toolset picks its tools for each model call, here from the session's state.
final class AdminTools(admin: List[BaseTool]) extends BaseToolset {
  def getTools(ctx: ReadonlyContext): IO[List[BaseTool]] =
    ctx.currentState.map(state => if (state.get("user:role").contains(Json.fromString("admin"))) admin else Nil)
}
```

`LlmAgent(toolsets = List(...))`. Toolsets are resolved for each model call. `McpToolset` is one
(`mcp.md`).
