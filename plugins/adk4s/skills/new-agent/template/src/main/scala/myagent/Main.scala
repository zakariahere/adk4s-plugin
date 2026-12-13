package myagent

import adk4s.openai.{OpenAiConfig, OpenAiLlm}
import adk4s.runner.{InMemoryRunner, Runner}
import adk4s.types.Content
import cats.effect.{IO, IOApp}

/**
 * A console chat. The model comes from the environment:
 *   OPENAI_BASE_URL  an OpenAI-compatible server (http://localhost:11434/v1 for Ollama); OpenAI when unset
 *   OPENAI_API_KEY   its key, if it needs one
 *   OPENAI_MODEL     the model name (default: gpt-5-mini)
 */
object Main extends IOApp.Simple:

  def run: IO[Unit] =
    for
      config <- OpenAiConfig.fromEnv
      model  <- IO(sys.env.getOrElse("OPENAI_MODEL", "gpt-5-mini"))
      _ <- OpenAiLlm.resource(config, model).use { llm =>
        for
          runner  <- InMemoryRunner(Agent(llm), appName = "my-agent")
          session <- runner.sessionService.createSession(runner.appName, "user")
          _       <- IO.println(s"Chatting with $model. An empty line quits.")
          _       <- loop(runner, session.id)
        yield ()
      }
    yield ()

  private def loop(runner: Runner, sessionId: String): IO[Unit] =
    IO.print("> ") *> IO.readLine.attempt.flatMap {
      case Right(line) if line.trim.nonEmpty =>
        runner
          .runAsync("user", sessionId, Content.user(line))
          .evalMap(e => IO.whenA(e.isFinalResponse && e.text.nonEmpty)(IO.println(e.text)))
          .compile
          .drain
          .handleErrorWith(e => IO.println(s"[error] ${e.getMessage}")) *> loop(runner, sessionId)
      case _ => IO.unit // an empty line, or the end of input
    }
