package rag.observability

import org.llm4s.config.Llm4sConfig
import org.llm4s.trace.Tracing
import org.llm4s.types.Result

import com.typesafe.config.{Config, ConfigFactory}

/** Baut den Tracer vollständig aus der Konfiguration (`llm4s.tracing` in `resources/application.conf`).
  *
  * {{{
  *   RAG (withTracing) --> OpenTelemetryTracing --> OTLP/gRPC :5081 --> OpenObserve  http://localhost:5080
  * }}}
  *
  * `RAG` meldet mit `withTracing` jeden LLM-/Embedding-Call und die Stages jeder Query (Embedding, Suche, Antwort) selbst. Der Exporter sendet gebündelt (Batch): erst `Tracing.close()` sendet den Rest -
  * sonst gehen bei kurzen CLI-Läufen Spans verloren.
  *
  * Schalter: `TRACING_MODE` (`opentelemetry` = Standard, `noop` = aus). OpenObserve erwartet am gRPC-Port (5081) Basic-Auth (`OTEL_AUTHORIZATION`) sowie die Header `organization` und `stream-name`. Jeder
  * OTLP-fähige Dienst (Jaeger, SigNoz, Tempo, ...) könnte hier stehen, nur Endpoint und Header ändern sich. Ansehen: http://localhost:5080 (Login: OPENOBSERVE_ROOT_EMAIL / _PASSWORD aus
  * docker/.env.observability) -> Traces.
  */
object Observability:

  def build(config: Config = ConfigFactory.load()): Result[Tracing] =
    for
      settings <- Llm4sConfig.from(config)
      tracing  <- settings.tracing()
      tracer   <- Tracing.fromSettings(tracing)
    yield tracer
