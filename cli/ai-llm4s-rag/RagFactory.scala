package rag

import org.llm4s.chunking.ChunkerFactory
import org.llm4s.config.Llm4sConfig
import org.llm4s.llmconnect.LLMConnect
import org.llm4s.model.ModelRegistryService
import org.llm4s.rag.RAG
import org.llm4s.rag.RAG.RAGConfigOps
import org.llm4s.security.Secret
import org.llm4s.trace.Tracing
import org.llm4s.types.Result

object RagFactory:

  val systemPrompt: String =
    """Du bist ein hilfreicher Assistent, der Fragen ausschließlich auf Basis der bereitgestellten Dokumentauszüge beantwortet.
      |Wenn die Antwort nicht eindeutig aus den Auszügen hervorgeht, sage das ehrlich, statt zu raten oder dein allgemeines Weltwissen zu nutzen.
      |Antworte knapp und auf Deutsch.""".stripMargin

  val chunkSize    = 500
  val chunkOverlap = 50
  val topK         = 3

  val embeddingDimensions = 1536 // text-embedding-3-small; das Modell selbst steht in resources/application.conf (`llm4s.embeddings.model`)

  def build(tracer: Tracing): Result[RAG] =
    for
      providerConfig <- Llm4sConfig.defaultProvider()
      registry       <- Llm4sConfig.modelRegistryService()
      given ModelRegistryService = registry
      client     <- LLMConnect.getClient(providerConfig)
      embeddingConfig <- Llm4sConfig.embeddings()
      rag <- RAG
        .builder()
        .withEmbeddings("openai")
        .withEmbeddingDimensions(embeddingDimensions)
        .withChunking(ChunkerFactory.Strategy.Sentence, chunkSize, chunkOverlap)
        .withPgVector(PgConfig.jdbcUrl, PgConfig.user, Secret(PgConfig.password), PgConfig.table)
        .withTopK(topK)
        .withLLM(client)
        .withSystemPrompt(systemPrompt)
        .withTracing(tracer)
        .build(_ => Right(embeddingConfig))
    yield rag
