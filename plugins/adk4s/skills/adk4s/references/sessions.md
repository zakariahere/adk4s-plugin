# Runner, sessions, state, artifacts and memory

Imports used here: `adk4s.agents.{BaseAgent, LlmAgent, RunConfig, StreamingMode}`,
`adk4s.artifacts.BaseArtifactService`, `adk4s.events.Event`, `adk4s.memory.BaseMemoryService`,
`adk4s.runner.Runner`, `adk4s.sessions.BaseSessionService`, `adk4s.tools.{FunctionTool, LoadMemoryTool}`,
`adk4s.types.{Content, Part, Schema}`, `cats.effect.IO`, `cats.syntax.all._`, `io.circe.syntax._`,
`io.circe.{Json, JsonObject}`.

## The runner

`InMemoryRunner(agent, appName, plugins, telemetry)` (an `IO[Runner]`) has in-memory session, artifact and memory
services: right for tests, demos and single-process apps. For your own storage, implement the service traits and
build the runner yourself:

<!-- snip: Sessions.scala#runner -->
```scala
def runner(agent: BaseAgent, sessions: BaseSessionService, artifacts: BaseArtifactService, memory: BaseMemoryService): Runner =
  new Runner("shop", agent, sessions, Some(artifacts), Some(memory), plugins = Nil)
```

One `runAsync` call is one **invocation**: the user's message is stored, the agent that should answer is chosen
(the one that answered last, if it may keep the conversation, else the root), and every non-partial event is
stored as the stream is pulled.

## Sessions and state

<!-- snip: Sessions.scala#state-delta -->
```scala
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
```

| Key | Lives | Example |
|---|---|---|
| `name` | in this session | `topic`, `draft` |
| `user:name` | in every session of this user and app | preferences, a cart |
| `app:name` | in every session of the app | a feature flag |
| `temp:name` | in this invocation only, never stored | scratch values between tools |

State changes travel in events (`event.actions.stateDelta`); tools and callbacks write them through
`ctx.state`. Read the current state with `sessionService.getSession(...)` or, in a tool, `ctx.state.get`.

## Streaming

<!-- snip: Basics.scala#streaming -->
```scala
def chat(runner: Runner, sessionId: String, text: String): IO[Unit] =
  runner
    .runAsync("user-1", sessionId, Content.user(text), RunConfig(streamingMode = StreamingMode.Sse))
    .evalMap { e =>
      if (e.isPartial) IO.print(e.text) // text as it arrives; partial events are never persisted
      else if (e.functionCalls.nonEmpty) IO.println(s"\n[${e.author} calls ${e.functionCalls.map(_.name).mkString(", ")}]")
      else IO.unit
    }
    .compile
    .drain
```

With `StreamingMode.Sse` text arrives in partial events, followed by one complete event that is stored. Without
it (the default), each model reply is one event.

## Artifacts

<!-- snip: Sessions.scala#artifacts -->
```scala
val saveReport: FunctionTool =
  FunctionTool.raw("save_report", "Saves the report as report.md for the user to download.", Schema.obj("text" -> Schema.string)("text")) {
    (args, ctx) =>
      val text = args("text").flatMap(_.asString).getOrElse("")
      ctx
        .saveArtifact("report.md", Part.bytes(text.getBytes("UTF-8"), "text/markdown"))
        .map(version => JsonObject("version" -> version.asJson))
  }
```

Artifacts are versioned files of a session (`user:`-prefixed names belong to the user). The runner needs an
artifact service; `InMemoryRunner` has one.

## Memory

<!-- snip: Sessions.scala#memory -->
```scala
// After a conversation, keep it for later sessions; load_memory lets the model search it.
def remember(runner: Runner, sessionId: String): IO[Unit] =
  for {
    session <- runner.sessionService
      .getSession(runner.appName, "user-1", sessionId)
      .flatMap(IO.fromOption(_)(new NoSuchElementException(sessionId)))
    _ <- runner.memoryService.traverse_(_.addSessionToMemory(session))
  } yield ()

val assistant: LlmAgent = LlmAgent("assistant", tools = List(LoadMemoryTool.tool))
```

`InMemoryMemoryService` searches by keywords. A tool can also search directly with `ctx.searchMemory(query)`.
