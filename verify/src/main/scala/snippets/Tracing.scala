package snippets

import adk4s.agents.BaseAgent
import adk4s.runner.{InMemoryRunner, Runner}
import adk4s.telemetry.Telemetry
import cats.effect.{IO, Resource}
import org.typelevel.otel4s.oteljava.OtelJava

object Tracing {

  // snip:start setup
  // OTEL_* variables pick the exporter: OTEL_TRACES_EXPORTER=otlp, OTEL_EXPORTER_OTLP_ENDPOINT=..., OTEL_SERVICE_NAME=...
  def traced(agent: BaseAgent): Resource[IO, Runner] =
    for {
      otel      <- OtelJava.autoConfigured[IO]()
      telemetry <- Resource.eval(Telemetry.create(otel.tracerProvider, otel.meterProvider))
      runner    <- Resource.eval(InMemoryRunner(agent, appName = "shop", telemetry = telemetry))
    } yield runner
  // snip:end
}
