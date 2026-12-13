---
name: adk4s
description: How to build AI agents in Scala with adk4s (io.github.zakariahere %% adk4s-core, a Cats Effect + fs2 port of Google's Agent Development Kit for Java). Use it whenever Scala code defines an LlmAgent, a FunctionTool, a multi-agent system (sub-agents and transfers, agents as tools, Sequential, Parallel or Loop agents), runs agents with a Runner, wires OpenAI-compatible or Claude models into agents, gives agents MCP tools, traces agents with OpenTelemetry, or tests agents with ScriptedLlm, and whenever a build or code mentions adk4s, LlmAgent, InMemoryRunner, FunctionTool, McpToolset or ScriptedLlm. adk4s appeared in December 2026, and it is neither ADK Java nor ADK Python, so recall alone produces APIs it does not have. Read this skill first.
---

# adk4s: Google's Agent Development Kit, in Scala

adk4s is a **community** port (not affiliated with Google) of ADK for Java to Scala 2.13 and 3, on Cats Effect 3
and fs2. It keeps ADK's model of agents, tools, callbacks, sessions, state and the runner, but its API is Scala:
`IO` and `fs2.Stream` instead of RxJava, immutable case classes instead of builders, circe `Json` instead of
`Map<String, Object>`. Nothing from `com.google.adk.*` or Python's `google.adk` applies as is.

Repository and docs: https://github.com/zakariahere/adk4s (`README.md`, and `PORTING.md` for what changed and what
is not ported).

## Install

adk4s is **not on Maven Central** yet. Build it once, then depend on the snapshot:

```
git clone https://github.com/zakariahere/adk4s && cd adk4s && sbt +publishLocal
```

```scala
libraryDependencies ++= Seq(
  "io.github.zakariahere" %% "adk4s-core"    % "0.1.0-SNAPSHOT",
  "io.github.zakariahere" %% "adk4s-openai"  % "0.1.0-SNAPSHOT", // OpenAI and compatible servers
  "io.github.zakariahere" %% "adk4s-mcp"     % "0.1.0-SNAPSHOT", // optional: MCP tools
  "io.github.zakariahere" %% "adk4s-testkit" % "0.1.0-SNAPSHOT" % Test
)
// adk4s-anthropic (Claude through anthropic4s) exists for Scala 2.13 only.
```

## The smallest agent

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

<!-- snip: Basics.scala#hello -->
```scala
object Hello extends IOApp.Simple {
  def run: IO[Unit] =
    OpenAiLlm.resource(OpenAiConfig.ollama, "qwen3:8b").use { llm => // one HTTP client for the app's life
      val agent = LlmAgent(
        "assistant",
        model = Some(llm),
        description = "Answers weather questions.",
        instruction = "Answer in one sentence. Use get_weather for the weather.",
        tools = List(weather)
      )
      for {
        runner  <- InMemoryRunner(agent, appName = "hello")
        session <- runner.sessionService.createSession(runner.appName, "user-1")
        _ <- runner
          .runAsync("user-1", session.id, Content.user("Weather in Lisbon?"))
          .evalMap(e => IO.whenA(e.isFinalResponse)(IO.println(s"${e.author}: ${e.text}")))
          .compile
          .drain
      } yield ()
    }
}
```

Imports for it:

<!-- snip: Basics.scala#imports -->
```scala
import adk4s.agents.{LlmAgent, RunConfig, StreamingMode}
import adk4s.openai.{OpenAiConfig, OpenAiLlm}
import adk4s.runner.{InMemoryRunner, Runner}
import adk4s.tools.FunctionTool
import adk4s.types.{Content, Schema}
import cats.effect.{IO, IOApp}
import io.circe.{Decoder, Json}
```

## Rules that recall gets wrong

1. **Agents are case classes**: `LlmAgent("name", model = Some(llm), instruction = ..., tools = ...)`. There is no
   `LlmAgent.builder()`, no `Agent(...)` with `model="gemini-..."` strings, and no Gemini model. A model is a
   `BaseLlm` value: `OpenAiLlm` (from `OpenAiLlm.resource(config, model)`, a `Resource`: open it once) or
   `AnthropicLlm` (Scala 2.13).
2. **A sub-agent without a model uses its closest ancestor's.** An agent wrapped in `AgentTool` runs outside the
   tree, so it needs its own model. Agent names are unique identifiers in the tree, and never `user`.
3. **Tools have written schemas**: `FunctionTool[A: Decoder, B: Encoder](name, description, schema)(a => IO[B])`,
   with `Schema.obj(...)(required*)`. Nothing is derived or reflected. The description says what the tool does
   **and when to use it**. `FunctionTool.withContext` gives the `ToolContext` (state, artifacts, transfer, escalate).
4. **State is `Map[String, Json]`**, written through `ctx.state.set/update/remove` in tools and callbacks. Keys
   prefixed `user:` follow the user across sessions, `app:` are shared by the app, `temp:` live for one
   invocation. `Json.Null` in a delta removes a key.
5. **Instructions are templates**: `{key}` is replaced by the state value and **fails the run when it is
   missing**; write `{key?}` when it may be absent. `outputKey = Some("k")` saves the agent's final reply in
   state for the next agent.
6. **Running is a stream**: `runner.runAsync(userId, sessionId, Content.user(text))` is an
   `fs2.Stream[IO, Event]` that does nothing until compiled. Events are persisted as you pull them. Show
   `isFinalResponse` events to users; `isPartial` ones (with `StreamingMode.Sse`) are never stored.
   `runner.run(...)` collects a whole turn into a `List[Event]`.
7. **Callbacks return `None` to continue**, `Some(x)` to replace: the agent's run, the model's response or the
   tool's result. A before-model callback returns `ModelCall.proceed(request)` or `ModelCall.respond(response)`.
   Plugins (`BasePlugin`, passed to the runner) run before the agents' own callbacks.
8. **Failures**: an unknown tool, invalid arguments and `transfer_to_agent` to an agent the caller may not reach
   come back to the model as `{"error": ...}`. An exception from a tool or a model fails the run unless an
   `onToolErrorCallbacks` / `onModelErrorCallbacks` entry returns `Some`. `RunConfig(maxLlmCalls = n)` (500 by
   default) caps model calls per invocation, agents called as tools included.
9. **Test with `ScriptedLlm`** from `adk4s-testkit`: scripted replies (`Replies.text`, `Replies.call`,
   `Replies.transfer`, `Replies.chunks`), no network, and `llm.requests` to assert on what the agent sent.
10. **MCP tools** come from `McpToolset.stdio(...)` or `McpToolset.http(uri)` (both `Resource`s), passed in
    `toolsets`. **Tracing** is built in and off by default: `Telemetry.create(tracerProvider, meterProvider)`,
    passed to the runner.
11. **Stay in the effect.** Tools, callbacks and instruction providers return `IO`. No `unsafeRunSync` or
    `Await` inside them. Secrets (API keys, tokens) come from the environment, never from code.

## Where to look next

Read only the reference the task needs. Each one is short, and all of its code compiles and runs against adk4s
0.1.0-SNAPSHOT on Scala 2.13 and 3.

| Task | Reference |
|---|---|
| Instructions and templates, output schemas, generation settings, callbacks, plugins | `references/agents.md` |
| Function tools, tool context, state from tools, steering the flow, long-running tools, toolsets | `references/tools.md` |
| Sub-agents and transfers, agents as tools, Sequential, Parallel and Loop agents | `references/multi-agent.md` |
| OpenAI, local servers (Ollama, LM Studio, llama-server, vLLM), Claude, a custom model | `references/models.md` |
| Runner and services, sessions and state, streaming, artifacts, memory, run limits | `references/sessions.md` |
| MCP servers as toolsets: stdio, HTTP, filters, prefixes, result mappers | `references/mcp.md` |
| OpenTelemetry traces and metrics | `references/tracing.md` |
| Tests with `ScriptedLlm`: tools, transfers, streaming, failures | `references/testing.md` |

To start a new agent project from nothing, use the `new-agent` skill (`/adk4s:new-agent`). To review existing
adk4s code, the `adk4s-reviewer` agent checks it against these rules.

## Not covered by adk4s 0.1.0

Gemini and Vertex AI, live (bidirectional) streaming, the workflow graph engine, tool confirmation and auth,
event compaction, code executors and planners, YAML agent config, the dev UI and A2A. Say so instead of
improvising, and point to `PORTING.md`.
