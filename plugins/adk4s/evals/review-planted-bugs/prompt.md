---
description: Finds the planted misuse in an adk4s agent
tags: [review]
max_turns: 20
allowed_tools: [Read, Glob, Grep, Skill, Agent]
---

Review this adk4s agent a colleague wrote, and list what is wrong and how to fix each issue. Reply in the chat; do
not write files.

```scala
import adk4s.agents.{LlmAgent, LoopAgent}
import adk4s.openai.{OpenAiConfig, OpenAiLlm}
import adk4s.runner.InMemoryRunner
import adk4s.tools.{AgentTool, FunctionTool}
import adk4s.types.{Content, Schema}
import cats.effect.{IO, IOApp}
import cats.effect.unsafe.implicits.global
import io.circe.{Decoder, Json}

final case class Refund(orderId: String, amount: Double)
object Refund { implicit val d: Decoder[Refund] = Decoder.forProduct2("orderId", "amount")(Refund.apply) }

object Support extends IOApp.Simple {
  var refunded = 0.0

  val refund: FunctionTool = FunctionTool[Refund, Json]("refund", "Refunds", Schema.obj())() { r =>
    if (r.amount > 500) throw new RuntimeException(s"limit exceeded (db=jdbc:postgresql://prod:5432/pay)")
    IO { refunded += r.amount; Json.obj("ok" -> Json.True) }
  }

  def run: IO[Unit] = {
    val llm = OpenAiLlm.resource(OpenAiConfig.openai("sk-live-1234"), "gpt-5-mini").allocated.unsafeRunSync()._1
    val auditor = LlmAgent("auditor", instruction = "Check the refund of {order_id}.")
    val writer  = LlmAgent("writer", model = Some(llm), instruction = "Draft the reply.", outputKey = Some("reply"))
    val polish  = LoopAgent("polish", List(writer))
    val agent   = LlmAgent("support", model = Some(llm), tools = List(refund, AgentTool(auditor)), subAgents = List(polish))
    InMemoryRunner(agent).flatMap { runner =>
      runner.sessionService.createSession(runner.appName, "u").flatMap { s =>
        runner.run("u", s.id, Content.user("Refund order 42, 30 euros")).flatMap(es => IO.println(es.last.text))
      }
    }
  }
}
```
