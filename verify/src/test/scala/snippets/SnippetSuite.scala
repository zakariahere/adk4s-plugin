package snippets

import adk4s.agents.{LlmAgent, LlmCallsLimitExceeded, RunConfig, StreamingMode}
import adk4s.runner.InMemoryRunner
import adk4s.telemetry.Telemetry
import adk4s.testkit.{Replies, ScriptedLlm}
import adk4s.types.Content
import cats.effect.{IO, Ref}
import io.circe.syntax._
import io.circe.{Json, JsonObject}
import munit.CatsEffectSuite
import org.typelevel.otel4s.oteljava.testkit.OtelJavaTestkit
import whiskers.server.{McpServer, ServerTool}
import whiskers.{CallToolResult, Implementation, Tool}

/** Runs the snippets the skills quote, with scripted models: they must behave as the skills say. */
class SnippetSuite extends CatsEffectSuite {

  private def session(agent: adk4s.agents.BaseAgent, state: Map[String, Json] = Map.empty) =
    for {
      runner <- InMemoryRunner(agent)
      s      <- runner.sessionService.createSession(runner.appName, "user-1", state)
    } yield (runner, s.id)

  // snip:start scripted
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
  // snip:end

  // snip:start transfer-test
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
  // snip:end

  // snip:start streaming-test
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
  // snip:end

  // snip:start failure-test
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
  // snip:end

  test("a sequential pipeline passes the draft through state, with templates filled") {
    for {
      llm <- ScriptedLlm.of(Replies.text("An old silent pond"), Replies.text("Lovely."))
      runnerPair <- session(Agents.pipeline(llm), Map("topic" -> "frogs".asJson))
      (runner, id) = runnerPair
      events <- runner.run("user-1", id, Content.user("go"))
      sent   <- llm.requests
    } yield {
      assertEquals(events.map(_.text), List("An old silent pond", "Lovely."))
      assert(sent.head.config.systemInstruction.exists(_.contains("haiku about frogs")))
      assert(sent(1).config.systemInstruction.exists(_.contains("An old silent pond")))
    }
  }

  test("an output schema stores JSON that decodes") {
    for {
      llm <- ScriptedLlm.of(Replies.text("""{"score": 8, "reason": "vivid"}"""))
      runnerPair <- session(Agents.judge(llm), Map("draft" -> "x".asJson))
      (runner, id) = runnerPair
      _     <- runner.run("user-1", id, Content.user("judge"))
      state <- runner.sessionService.getSession(runner.appName, "user-1", id).map(_.get.state)
    } yield assertEquals(Agents.verdict(state), Some(Agents.Verdict(8, "vivid")))
  }

  test("callbacks: the guard answers without the model, state counts turns, tool results are tagged") {
    for {
      llm <- ScriptedLlm.of(Replies.call("get_weather", JsonObject("city" -> "Oslo".asJson)), Replies.text("Cold."))
      runnerPair <- session(Agents.guarded(llm))
      (runner, id) = runnerPair
      blocked <- runner.run("user-1", id, Content.user("What is my password?"))
      weather <- runner.run("user-1", id, Content.user("Weather in Oslo?"))
      state   <- runner.sessionService.getSession(runner.appName, "user-1", id).map(_.get.state)
      left    <- llm.remaining
    } yield {
      assertEquals(blocked.last.text, "I can't help with passwords.")
      assertEquals(weather.flatMap(_.functionResponses).head.response("source"), Some("demo".asJson))
      assertEquals(state.get("turns"), Some(2.asJson))
      assertEquals(left, 0)
    }
  }

  test("the audit plugin sees tool calls") {
    for {
      log <- Ref.of[IO, Vector[String]](Vector.empty)
      llm <- ScriptedLlm.of(Replies.call("get_weather", JsonObject("city" -> "Rome".asJson)), Replies.text("Warm."))
      runner <- InMemoryRunner(LlmAgent("a", model = Some(llm), tools = List(Basics.weather)), plugins = List(new Agents.Audit(log)))
      s      <- runner.sessionService.createSession(runner.appName, "user-1")
      _      <- runner.run("user-1", s.id, Content.user("Rome?"))
      seen   <- log.get
    } yield assertEquals(seen, Vector("a -> get_weather"))
  }

  test("a tool writes user: state that the next session sees") {
    for {
      llm <- ScriptedLlm.of(Replies.call("add_to_cart", JsonObject("item" -> "tea".asJson)), Replies.text("Added."))
      runner <- InMemoryRunner(LlmAgent("shop", model = Some(llm), tools = List(Tools.addToCart)))
      s1     <- runner.sessionService.createSession(runner.appName, "user-1")
      _      <- runner.run("user-1", s1.id, Content.user("Buy tea"))
      s2     <- runner.sessionService.createSession(runner.appName, "user-1")
    } yield assertEquals(s2.state.get("user:cart"), Some(List("tea").asJson))
  }

  test("a long-running tool pends, and the app's later answer resumes the agent") {
    for {
      llm <- ScriptedLlm.of(
        Replies.call("ask_manager", JsonObject("amount" -> 40.asJson), Some("call-1")),
        Replies.text("I asked your manager."), // the model sees "pending" and tells the user
        Replies.text("Refund approved.")       // later, after the app sends the real answer
      )
      runnerPair <- session(LlmAgent("refunds", model = Some(llm), tools = List(Tools.askManager)))
      (runner, id) = runnerPair
      first  <- runner.run("user-1", id, Content.user("Refund 40 euros"))
      second <- Tools.managerAnswered(runner, id, "call-1", approved = true)
    } yield {
      assert(first.exists(_.functionCalls.exists(_.name == "ask_manager")))
      assertEquals(first.last.text, "I asked your manager.")
      assertEquals(second.last.text, "Refund approved.")
    }
  }

  test("the workflow fans out, then loops until exit_loop") {
    for {
      llm <- ScriptedLlm.of(Replies.text("pro"), Replies.text("con"), Replies.text("summary v1"), Replies.call("exit_loop"))
      runnerPair <- session(MultiAgent.analysis(llm), Map("topic" -> "remote work".asJson))
      (runner, id) = runnerPair
      events <- runner.run("user-1", id, Content.user("go"))
      state  <- runner.sessionService.getSession(runner.appName, "user-1", id).map(_.get.state)
    } yield {
      assertEquals(Set(state.get("pros"), state.get("cons")).flatten.flatMap(_.asString), Set("pro", "con"))
      assertEquals(state.get("summary"), Some("summary v1".asJson))
      assert(events.last.actions.escalate.contains(true))
    }
  }

  test("an agent tool runs inside the caller's LLM budget") {
    for {
      llm <- ScriptedLlm.of(Replies.call("translator", JsonObject("request" -> "hello".asJson)), Replies.text("bonjour"), Replies.text("In French: bonjour."))
      runnerPair <- session(MultiAgent.desk(llm))
      (runner, id) = runnerPair
      ok   <- runner.run("user-1", id, Content.user("hello in French?"))
      llm2 <- ScriptedLlm.of(Replies.call("translator", JsonObject("request" -> "hello".asJson)), Replies.text("bonjour"), Replies.text("x"))
      runner2Pair <- session(MultiAgent.desk(llm2))
      (runner2, id2) = runner2Pair
      capped <- runner2.run("user-1", id2, Content.user("hello?"), RunConfig(maxLlmCalls = 2)).attempt
    } yield {
      assertEquals(ok.last.text, "In French: bonjour.")
      assert(capped.left.exists(_.isInstanceOf[LlmCallsLimitExceeded]), capped.toString)
    }
  }

  test("an MCP toolset over an in-memory whiskers server") {
    val add = Tool("add", "Adds two integers.", JsonObject("type" -> "object".asJson))
    val server = McpServer
      .builder[IO](Implementation("calc", "1.0.0"))
      .withTool(ServerTool.simple[IO, JsonObject](add)(args => IO.pure(CallToolResult.text(s"""{"sum": ${args("a").flatMap(_.asNumber).flatMap(_.toInt).getOrElse(0) + 2}}"""))))
      .build
    for {
      tools <- Mcp.inMemory(server)
      llm   <- ScriptedLlm.of(Replies.call("calc_add", JsonObject("a" -> 1.asJson)), Replies.text("3"))
      runnerPair <- session(LlmAgent("math", model = Some(llm), toolsets = List(tools.withToolNamePrefix("calc"))))
      (runner, id) = runnerPair
      events <- runner.run("user-1", id, Content.user("1 + 2?"))
    } yield assertEquals(events(1).functionResponses.head.response("text_output"), Some(Json.arr(Json.obj("sum" -> 3.asJson))))
  }

  test("telemetry records the run as one trace") {
    OtelJavaTestkit.inMemory[IO]().use { kit =>
      for {
        telemetry <- Telemetry.create(kit.tracerProvider, kit.meterProvider)
        llm       <- ScriptedLlm.of(Replies.text("hi"))
        runner    <- InMemoryRunner(LlmAgent("a", model = Some(llm)), telemetry = telemetry)
        s         <- runner.sessionService.createSession(runner.appName, "user-1")
        _         <- runner.run("user-1", s.id, Content.user("hello"))
        spans     <- kit.finishedSpans
      } yield assertEquals(spans.map(_.getName).toSet, Set("invocation", "invoke_agent a", "call_llm"))
    }
  }
}
