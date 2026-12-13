package snippets

import adk4s.anthropic.AnthropicLlm
import anthropic4s.{Anthropic4s, Model}
import cats.effect.{IO, Resource}

object Claude {

  // snip:start claude
  // Scala 2.13 only, as anthropic4s is. Reads ANTHROPIC_API_KEY.
  val claude: Resource[IO, AnthropicLlm] =
    Anthropic4s.fromEnv[IO].map(client => AnthropicLlm(client.messages, Model.ClaudeOpus5_5))
  // snip:end
}
