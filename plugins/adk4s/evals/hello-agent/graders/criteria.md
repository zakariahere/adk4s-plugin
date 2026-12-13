---
type: llm
focus: { source: file, path: Main.scala }
---

PASS if Main.scala is plausible adk4s code: imports from `adk4s.*`; a `FunctionTool` named `add` whose schema
(`Schema.obj(...)`) has integer properties `a` and `b`, with a circe `Decoder` for the arguments (or
`FunctionTool.raw`); `OpenAiLlm.resource(OpenAiConfig.ollama, "<model>")` opened once with `.use`;
`LlmAgent("calculator", model = Some(llm), ..., tools = List(...))`; `InMemoryRunner`, a session created through
`sessionService.createSession`, and `runAsync` or `run` with `Content.user(...)`, printing `isFinalResponse` events
or the last event's text; all inside an `IOApp`.
FAIL if it uses ADK for Java or Python APIs (builders, `Agent(model="gemini...")`, RxJava), invents methods, puts an
API key in the code, or calls `unsafeRunSync`.
