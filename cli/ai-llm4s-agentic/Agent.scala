package agents

import org.llm4s.agent.{Agent as Llm4sAgent, AgentStatus}
import org.llm4s.llmconnect.model.{AssistantMessage, CompletionOptions}
import org.llm4s.toolapi.{ToolFunction, ToolRegistry}

/** Basisklasse für alle Agenten: Rolle (System-Prompt) + Tools. llm4s' `Agent` übernimmt den Tool-Use-Loop (führt die Tool-Handler selbst aus und iteriert, bis das Modell ohne Tool-Aufruf antwortet).
  *
  * System-Prompt, Tools, `maxSteps` und `CompletionOptions` sind Builder-Einstellungen von `Agent.builder(id, client)` (nicht Argumente von `run`).
  */
abstract class Agent(
  name: String,
  systemPrompt: String,
  tools: Seq[ToolFunction[?]] = Nil,
  maxSteps: Int = 10,
  maxTokens: Int = 2000,
):

  private val llm4sAgent: Llm4sAgent =
    ToolRegistry
      .of(tools)
      .flatMap(registry =>
        Llm4sAgent
          .builder(id = name, client = Llm.client)
          .withSystemPrompt(systemPrompt)
          .withTools(registry)
          .withMaxSteps(maxSteps)
          .withCompletionOptions(CompletionOptions(maxTokens = Some(maxTokens)))
          .build(),
      )
      .orThrow(s"[$name] Agent konnte nicht gebaut werden")

  protected def run(userMessage: String): String =
    println(s"[$name] Start")
    val result = llm4sAgent.run(userMessage).orThrow(s"[$name] LLM-Fehler")

    val toolCalls = result.messages.collect { case a: AssistantMessage => a }.flatMap(_.toolCalls.map(_.name))
    println(s"[$name] Fertig. Tool-Aufrufe: ${toolCalls.mkString(", ")}")

    result.status match
      case AgentStatus.Completed(answer)       => answer
      case AgentStatus.Truncated(partial)      =>
        println(s"[$name] WARNUNG: Antwort am Token-Limit abgeschnitten (maxTokens = $maxTokens).")
        partial
      case AgentStatus.Blocked(guardrail, why) => throw RuntimeException(s"[$name] Agent durch Guardrail '$guardrail' blockiert: ${why.getOrElse("-")}")
      case other                               => throw RuntimeException(s"[$name] Keine finale Antwort erhalten (Status: $other).")
