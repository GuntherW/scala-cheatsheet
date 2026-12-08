package rag.ingestion

import rag.{PgConfig, RagFactory}

import org.llm4s.rag.loader.{DirectoryLoader, LoadStats}
import org.llm4s.trace.Tracing
import org.llm4s.types.Result

object Ingestion:

  def run(docsDir: os.Path, tracer: Tracing): Result[LoadStats] =
    for
      rag   <- RagFactory.build(tracer)
      _     <- rag.clear()
      stats <- rag.ingest(DirectoryLoader.pdf(docsDir.toString))
      _      = println(s"[Ingestion] ${stats.successful}/${stats.totalAttempted} PDFs in Tabelle '${PgConfig.table}' geschrieben, ${stats.failed} fehlgeschlagen.")
      _      = stats.errors.foreach((source, error) => println(s"[Ingestion] Fehler bei $source: ${error.formatted}"))
      _      = if stats.totalAttempted == 0 then println(s"[Ingestion] Keine PDFs in $docsDir gefunden - zuerst 'generate-docs' ausführen.")
    yield stats
