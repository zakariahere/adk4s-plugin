package snippets

import adk4s.models.{BaseLlm, LlmRequest, LlmResponse}
import adk4s.openai.{OpenAiConfig, OpenAiLlm}
import cats.effect.{IO, Resource}
import fs2.Stream

object Models {

  // snip:start openai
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
  // snip:end

  // snip:start custom-model
  // Any model is a BaseLlm. With stream = false: one complete response. With stream = true: partial responses
  // (partial = Some(true)), then the complete one.
  final class Echo extends BaseLlm {
    val model = "echo"
    def generateContent(request: LlmRequest, stream: Boolean): Stream[IO, LlmResponse] =
      Stream.emit(LlmResponse.text(request.contents.lastOption.map(_.text).getOrElse("")))
  }
  // snip:end
}
