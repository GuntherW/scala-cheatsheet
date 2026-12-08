package rag

import rag.observability.Observability
import com.typesafe.config.ConfigFactory
import munit.FunSuite
import org.llm4s.trace.{NoOpTracing, OpenTelemetryTracing}

/** Testet die Tracer-Auswahl aus der Konfiguration - ohne Netz, LLM oder DB. */
class ObservabilityTest extends FunSuite:

  private def config(mode: String) =
    ConfigFactory.parseString(s"""llm4s.tracing.mode = "$mode"""").withFallback(ConfigFactory.load()).resolve()

  test("noop: NoOp-Tracer") {
    val tracer = Observability.build(config("noop")).fold(e => fail(e.formatted), identity)
    assert(tracer.isInstanceOf[NoOpTracing])
    assert(tracer.traceEvent("noop").isRight)
  }

  test("opentelemetry: OTel-Tracer mit Endpoint und Headern aus der Konfiguration") {
    val tracer = Observability.build(config("opentelemetry")).fold(e => fail(e.formatted), identity)
    assert(tracer.isInstanceOf[OpenTelemetryTracing])
    tracer.close()
  }
