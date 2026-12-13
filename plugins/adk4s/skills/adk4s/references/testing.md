# Testing agents

```scala
libraryDependencies ++= Seq(
  "io.github.zakariahere" %% "adk4s-testkit"     % "0.1.0-SNAPSHOT" % Test,
  "org.typelevel"         %% "munit-cats-effect" % "2.2.1"          % Test
)
```

Imports used here: `adk4s.agents.{LlmAgent, RunConfig, StreamingMode}`, `adk4s.runner.InMemoryRunner`,
`adk4s.testkit.{Replies, ScriptedLlm}`, `adk4s.types.Content`, `cats.effect.IO`, `io.circe.syntax._`,
`io.circe.{Json, JsonObject}`, `munit.CatsEffectSuite`.

`ScriptedLlm` is a `BaseLlm` that answers each model call with the next scripted reply and records the requests.
No network, no key, the real runner and flow.

## Tools

<!-- snip: SnippetSuite.scala#scripted -->
```scala
test("the assistant answers with the weather tool") {
  for {
    llm <- ScriptedLlm.of(
      Replies.call("get_weather", JsonObject("city" -> "Lisbon".asJson)), // the first model call asks for the tool
      Replies.text("Sunny in Lisbon.")                                     // the second sees its result
    )
    agent = LlmAgent("assistant", model = Some(llm), tools = List(Basics.weather))
    runner  <- InMemoryRunner(agent)
    session <- runner.sessionService.createSession(runner.appName, "user-1")
    events  <- runner.run("user-1", session.id, Content.user("Weather in Lisbon?"))
    sent    <- llm.requests // what the agent sent, request by request
  } yield {
    assertEquals(events.map(_.author), List("assistant", "assistant", "assistant"))
    assertEquals(events(1).functionResponses.head.response("forecast"), Some(Json.fromString("sunny, 24 °C")))
    assertEquals(events.last.text, "Sunny in Lisbon.")
    assert(sent.head.config.functionDeclarations.exists(_.name == "get_weather"))
  }
}
```

A model call is: the user's message (or a tool result) in, one scripted reply out. A tool call takes two
replies: the call, then the answer after the tool's result. When the script runs out, the call fails with
"ScriptedLlm has no reply left": count the model calls again.

## Transfers

<!-- snip: SnippetSuite.scala#transfer-test -->
```scala
test("the help desk hands billing questions to billing, which keeps the next message") {
  for {
    llm <- ScriptedLlm.of(
      Replies.transfer("billing"),       // help_desk routes
      Replies.text("Your invoice is paid."), // billing answers (sub-agents share help_desk's model here)
      Replies.text("It was paid on May 2.")  // the follow-up goes straight to billing
    )
    runner  <- InMemoryRunner(MultiAgent.helpDesk(llm))
    session <- runner.sessionService.createSession(runner.appName, "user-1")
    first   <- runner.run("user-1", session.id, Content.user("Is my invoice paid?"))
    second  <- runner.run("user-1", session.id, Content.user("When?"))
  } yield {
    assertEquals(first.flatMap(_.actions.transferToAgent), List("billing"))
    assertEquals(first.last.author, "billing")
    assertEquals(second.map(_.author), List("billing"))
  }
}
```

Give each agent its own `ScriptedLlm` when you want to assert on what each one was sent.

## Streaming

<!-- snip: SnippetSuite.scala#streaming-test -->
```scala
test("streamed replies arrive as partial events, then one complete event") {
  for {
    llm    <- ScriptedLlm.streamed(Replies.chunks("Hel", "lo"))
    agent   = LlmAgent("greeter", model = Some(llm))
    runner <- InMemoryRunner(agent)
    s      <- runner.sessionService.createSession(runner.appName, "user-1")
    events <- runner.run("user-1", s.id, Content.user("hi"), RunConfig(streamingMode = StreamingMode.Sse))
    stored <- runner.sessionService.getSession(runner.appName, "user-1", s.id)
  } yield {
    assertEquals(events.map(e => (e.isPartial, e.text)), List((true, "Hel"), (true, "lo"), (false, "Hello")))
    assertEquals(stored.map(_.events.size), Some(2)) // the user's message and the complete reply
  }
}
```

## Failures

<!-- snip: SnippetSuite.scala#failure-test -->
```scala
test("a model failure reaches the caller unless onModelError answers") {
  val boom = new RuntimeException("overloaded")
  for {
    llm    <- ScriptedLlm.scripted(Left(boom), Left(boom))
    plain   = LlmAgent("plain", model = Some(llm))
    safe    = plain.copy(name = "safe", onModelErrorCallbacks = List((_, _, _) => IO.pure(Some(Replies.text("Try again later.")))))
    r1     <- session(plain).flatMap { case (runner, id) => runner.run("user-1", id, Content.user("hi")).attempt }
    r2     <- session(safe).flatMap { case (runner, id) => runner.run("user-1", id, Content.user("hi")) }
  } yield {
    assertEquals(r1.left.map(_.getMessage), Left("overloaded"))
    assertEquals(r2.last.text, "Try again later.")
  }
}
```

## What to cover

- each tool's happy path, asserting the events **and** the state it changed (`sessionService.getSession`);
- what the model was sent (`llm.requests`): instructions with templates filled, the tools it was offered;
- transfers: who answered, and who answers the next message;
- failures: a failing tool or model, with and without the error callbacks;
- workflows: the state each step leaves for the next, and that loops stop.
