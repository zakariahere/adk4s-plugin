# Models

Imports used here: `adk4s.models.{BaseLlm, LlmRequest, LlmResponse}`, `adk4s.openai.{OpenAiConfig, OpenAiLlm}`,
`cats.effect.{IO, Resource}`, `fs2.Stream`.

An agent's `model` is a `BaseLlm` value. There is no model-name registry to configure and no Gemini model.

## OpenAI and compatible servers (`adk4s-openai`, Scala 2.13 and 3)

<!-- snip: Models.scala#openai -->
```scala
// OPENAI_BASE_URL (OpenAI when unset) and OPENAI_API_KEY; the model name is whatever the server serves.
def fromEnv(model: String): Resource[IO, OpenAiLlm] =
  Resource.eval(OpenAiConfig.fromEnv).flatMap(OpenAiLlm.resource(_, model))

val local: List[OpenAiConfig] = List(
  OpenAiConfig.ollama,                             // http://localhost:11434/v1
  OpenAiConfig.lmStudio,                           // http://localhost:1234/v1
  OpenAiConfig.llamaServer,                        // http://localhost:8080/v1
  OpenAiConfig.compatible("http://gpu-box:8000/v1") // vLLM, or any Chat Completions server
)

// For servers that reject response_format: json_schema, the schema goes into the system message instead.
val lenient: OpenAiConfig = OpenAiConfig.llamaServer.copy(jsonSchemaOutput = false)
```

- `OpenAiLlm.resource(config, model)` opens one HTTP client: open it once and share it between agents.
- `OpenAiConfig.openai(key)` talks to api.openai.com with its parameter names (`developer` role,
  `max_completion_tokens`); `.compatible(url, key)` and the local presets use `system` and `max_tokens`.
  `.openRouter(key)` is a preset too.
- Tool calling, streaming (`StreamingMode.Sse`), reasoning text (`reasoning_content`, shown as thoughts and never
  sent back), token usage and `response_format: json_schema` are supported. Small local models may call tools
  poorly: try a larger one before blaming the agent.
- A non-2xx answer fails the call with `OpenAiError(status, body)`.

## Claude (`adk4s-anthropic`, Scala 2.13 only)

<!-- snip: Claude.scala#claude -->
```scala
// Scala 2.13 only, as anthropic4s is. Reads ANTHROPIC_API_KEY.
val claude: Resource[IO, AnthropicLlm] =
  Anthropic4s.fromEnv[IO].map(client => AnthropicLlm(client.messages, Model.ClaudeOpus5_5))
```

It goes through anthropic4s (`io.github.zakariahere %% anthropic4s`), which brings its own retries. Model ids are
anthropic4s constants (`Model.ClaudeOpus5_5`, `Model.ClaudeSonnet5_5`, `Model.ClaudeHaiku5_5`).

## Your own model

<!-- snip: Models.scala#custom-model -->
```scala
// Any model is a BaseLlm. With stream = false: one complete response. With stream = true: partial responses
// (partial = Some(true)), then the complete one.
final class Echo extends BaseLlm {
  val model = "echo"
  def generateContent(request: LlmRequest, stream: Boolean): Stream[IO, LlmResponse] =
    Stream.emit(LlmResponse.text(request.contents.lastOption.map(_.text).getOrElse("")))
}
```

`LlmRequest` carries `contents`, `config` (system instruction, temperature, function declarations, response
schema, `extra`) and `tools`. A response's `content` holds text parts and `functionCall` parts; set
`errorCode`/`errorMessage` for a failure the agent should show, `usageMetadata` for token counts.
