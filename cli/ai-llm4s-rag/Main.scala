package rag

import org.llm4s.error.LLMError
import org.llm4s.trace.Tracing
import rag.ingestion.{GenerateSampleDocs, Ingestion}
import rag.observability.Observability
import rag.query.RagAssistant

import scala.util.CommandLineParser

/** Subcommands: `generate-docs`, `ingest`, `ask "<Frage>"`. Traces gehen per OpenTelemetry an OpenObserve (siehe observability/). */
@main def main(command: Command, rest: String*): Unit =
  val docsDir = os.pwd / "docs"

  command match
    case Command.GenerateDocs => GenerateSampleDocs.run(docsDir)
    case Command.Ingest       => withTracer(tracer => Ingestion.run(docsDir, tracer).left.foreach(reportError))
    case Command.Ask          => rest.headOption match
        case Some(question) => withTracer(tracer => RagAssistant.ask(question, tracer).fold(reportError, println))
        case None           => println("""Bitte eine Frage angeben:
                                         |  scala-cli run . -- ask "<Frage>"""".stripMargin)

private def reportError(error: LLMError): Unit = println(s"Fehler: ${ErrorReport.describe(error)}")

private def withTracer(body: Tracing => Unit): Unit =
  Observability.build().fold(
    reportError,
    tracer =>
      println(s"[Observability] Tracer: ${tracer.getClass.getSimpleName}")
      try body(tracer)
      finally tracer.close(),
  )

enum Command:
  case GenerateDocs, Ingest, Ask

object Command:
  given CommandLineParser.FromString[Command] with
    def fromString(value: String): Command = value match
      case "generate-docs" => Command.GenerateDocs
      case "ingest"        => Command.Ingest
      case "ask"           => Command.Ask
      case other           => throw IllegalArgumentException(s"Unbekannter Befehl: '$other' (erwartet: generate-docs | ingest | ask)")
