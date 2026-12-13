package snippets

// snip:start imports
import adk4s.agents.{LlmAgent, RunConfig, StreamingMode}
import adk4s.openai.{OpenAiConfig, OpenAiLlm}
import adk4s.runner.{InMemoryRunner, Runner}
import adk4s.tools.FunctionTool
import adk4s.types.{Content, Schema}
import cats.effect.{IO, IOApp}
import io.circe.{Decoder, Json}
// snip:end

object Basics {

  // snip:start tool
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
  // snip:end

  // snip:start hello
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
  // snip:end

  // snip:start streaming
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
  // snip:end
}
