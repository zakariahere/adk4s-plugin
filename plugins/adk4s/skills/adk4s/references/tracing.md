# Tracing with OpenTelemetry

Imports used here: `adk4s.agents.BaseAgent`, `adk4s.runner.{InMemoryRunner, Runner}`,
`adk4s.telemetry.Telemetry`, `cats.effect.{IO, Resource}`, `org.typelevel.otel4s.oteljava.OtelJava`.

Tracing is part of `adk4s-core` (otel4s API) and records nothing until a `Telemetry` is passed to the runner.

<!-- snip: Tracing.scala#setup -->
```scala
// OTEL_* variables pick the exporter: OTEL_TRACES_EXPORTER=otlp, OTEL_EXPORTER_OTLP_ENDPOINT=..., OTEL_SERVICE_NAME=...
def traced(agent: BaseAgent): Resource[IO, Runner] =
  for {
    otel      <- OtelJava.autoConfigured[IO]()
    telemetry <- Resource.eval(Telemetry.create(otel.tracerProvider, otel.meterProvider))
    runner    <- Resource.eval(InMemoryRunner(agent, appName = "shop", telemetry = telemetry))
  } yield runner
```

Dependencies for that setup: `"org.typelevel" %% "otel4s-oteljava" % "1.2.0"`,
`"io.opentelemetry" % "opentelemetry-sdk-extension-autoconfigure" % "1.68.0"`, and an exporter
(`opentelemetry-exporter-otlp`, or `opentelemetry-exporter-logging` for the console).

## What is recorded

```
invocation
└─ invoke_agent <root>
   ├─ call_llm                       model, token usage, finish reason
   ├─ execute_tool <tool>            tool name and type, call id, error type
   └─ invoke_agent <sub-agent>       transfers, parallel branches and agents used as tools nest where they ran
```

- Span and attribute names are ADK's: OpenTelemetry GenAI conventions (`gen_ai.*`) plus `gcp.vertex.agent.*`
  (invocation, session and event ids).
- Histograms: `gen_ai.agent.invocation.duration` and `gen_ai.tool.execution.duration`, in milliseconds.
- Prompts, replies, tool arguments and tool results are recorded only with
  `ADK_CAPTURE_MESSAGE_CONTENT_IN_SPANS=true` (or `Telemetry.create(..., captureContent = true)`). Keep it off for
  real user data. Without it, a failure records its error type but not its message.
- `call_llm` ends at the complete response, so tool spans sit beside it under the agent's span.

In tests, `OtelJavaTestkit.inMemory[IO]()` (`otel4s-oteljava-testkit`) gives providers whose spans can be read
back.
