package agents

import org.llm4s.config.Llm4sConfig
import org.llm4s.llmconnect.{LLMClient, LLMConnect}
import org.llm4s.model.ModelRegistryService

/** Baut den llm4s-`LLMClient` aus `resources/application.conf` (Abschnitt `llm4s.providers.requesty`: Requesty-Router, EU, OpenAI-kompatible API). */
object Llm:

  val client: LLMClient = (for
      providerConfig            <- Llm4sConfig.defaultProvider()
      registry                  <- Llm4sConfig.modelRegistryService()
      given ModelRegistryService = registry
      client                    <- LLMConnect.getClient(providerConfig)
    yield client).orThrow("LLM-Client konnte nicht erstellt werden")
