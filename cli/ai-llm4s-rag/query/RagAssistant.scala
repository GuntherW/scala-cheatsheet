package rag.query

import rag.RagFactory

import org.llm4s.trace.Tracing
import org.llm4s.types.Result

object RagAssistant:

  def ask(question: String, tracer: Tracing): Result[String] =
    for
      rag    <- RagFactory.build(tracer)
      result <- rag.queryWithAnswer(question)
    yield result.answer
