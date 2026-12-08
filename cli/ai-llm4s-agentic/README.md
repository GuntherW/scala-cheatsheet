# Multi-Agenten-System mit llm4s (Scala 3 / scala-cli)

Gleiche Aufgabe wie `../ai-sttpai-manual`: zu einer technischen Entscheidung wird ein ausgewogener Bericht erstellt -
diesmal mit [llm4s](https://github.com/llm4s/llm4s) (1.0.0) statt `sttp-ai`.

## Agenten

| Agent               | Rolle                                | Läuft...              | Tool                                            |
|---------------------|--------------------------------------|-----------------------|-------------------------------------------------|
| **Fact-Researcher** | Fakten, Argumente, Quellen           | parallel zu Risk      | `duckduckgo_search` (llm4s built-in)            |
| **Risk-Analyst**    | Risiken, Kosten, Nachteile           | parallel zu Fact      | `calculate_tco` (eigenes Tool, `ToolBuilder`)   |
| **Synthesis**       | Fasst beide Berichte zusammen        | nach beiden Workern   | -                                               |

Der `Orchestrator` ist reiner Code (kein LLM-Call): Fan-out/Fan-in mit `ox.par`.

## Was llm4s hier übernimmt (vs. sttp-ai-manual)

| Thema                  | sttp-ai-manual                                  | llm4s                                                                  |
|------------------------|-------------------------------------------------|------------------------------------------------------------------------|
| Tool-Use-Loop          | selbst geschrieben (`AnthropicClient.chat`)     | `Agent.builder(id, client).withTools(...).build()`, dann `run(query)` iteriert und führt Tool-Handler aus |
| Tool-Schema            | `ToolInputSchema` + circe-Codec                 | `Schema.object...` + `ToolBuilder(...).withHandler(...)` (upickle)    |
| Tool-Fehler            | Handler gibt JSON-Fehlerobjekt zurück           | Handler gibt `Left(ToolHandlerError)` zurück - wird dem Modell als Fehler gezeigt |
| Web-Suche              | server-seitig (Anthropic `web_search`)          | client-seitig `DuckDuckGoSearchTool` (nur Kurzantworten/Definitionen)  |
| Provider-Konfiguration | `ClaudeConfig` im Code                          | `resources/application.conf` + `LLMConnect.getClient` (siehe Stolpersteine) |
| Fehlerbehandlung       | Exceptions                                      | `Result[A] = Either[LLMError, A]`, im `for` verkettet                  |
| Max. Schritte          | -                                               | `maxSteps` (Standard hier: 10) begrenzt den Tool-Loop                   |

## Dateien

```
project.scala           scala-cli Direktiven (llm4s-core/-agent/-agent-tools/-openai-compatible, ox, logback)
logback.xml             Logging auf WARN (sonst flutet llm4s die Konsole mit DEBUG)
resources/application.conf  Provider-Abschnitt `requesty` (openai-compatible)
Llm.scala               LLMClient aus der Konfiguration (Standard-Bootstrap)
ResultSyntax.scala      `orThrow`: llm4s-`Result` -> Exception (Direct Style)
Agent.scala             Basisklasse: Rolle (System-Prompt) + Tools -> llm4s Agent
CalculateTcoTool.scala  Custom-Tool
AgentFactResearcher / AgentRiskAnalyst / AgentSynthesis.scala
Orchestrator.scala      ox.par Fan-out/Fan-in
Main.scala              schreibt output/*.md
```

## Ausführen

Voraussetzung: JDK 21+, Umgebungsvariable `ANTHROPIC_API_KEY` (Requesty-Key), z. B. `export ANTHROPIC_API_KEY=...`.

```bash
cd cli/ai-llm4s-agentic
scala-cli run . -- "Sollten wir Kubernetes für unser 5-Personen-Startup einführen?"
```

Ergebnisse: `output/01_fact_researcher.md`, `02_risk_analyst.md`, `03_final_report.md`.

## Stolpersteine

- **Provider-Wahl in llm4s (Requesty-Router, OpenAI-kompatibel):**
  - `anthropic` (aus `llm4s-anthropic`): verwirft laut früherem Befund (0.5.1) Assistant-Nachrichten mit Tool-Calls und
    schickt Tool-Ergebnisse als Text -> das Modell ruft das Tool **endlos erneut auf** ("Maximum step limit reached").
    Mit 1.0.0 nicht erneut geprüft.
  - Lösung: generischer Provider `openai-compatible` (aus `llm4s-openai-compatible`), konfiguriert in
    `resources/application.conf` (`baseUrl`, `model`, `apiKey`). Er postet an `${baseUrl}/chat/completions` im
    OpenAI-Format. Das Kontextfenster ist bei einem beliebigen Endpunkt nicht ableitbar (Default 8192) und steht daher
    explizit in der Konfiguration (`contextWindow`). `Llm.scala` ist nur noch der Standard-Bootstrap.
- **Prompt vs. Tool-Aufrufe:** Bei Vergleichsfragen ("A oder B") ruft das Modell `calculate_tco` pro Option auf. Der
  Prompt erlaubt deshalb einen Aufruf je Option, `maxSteps` liegt bei 10.
- **API-Key:** per `${?ANTHROPIC_API_KEY}` in `application.conf` (kein `.env`-Support). Ohne Variable scheitert der Client-Bau mit einer `ConfigurationError`.
- **Versionen:** llm4s 1.0.0 (Scala 3.10, JDK 27). `llm4s-core` enthält keinen Provider und keine Agent-Runtime. Der Agent
  wird über `ToolRegistry.of(tools)` und `Agent.builder(id, client)....build()` gebaut, Ergebnis ist ein `AgentResult`
  mit `status` (`Completed`, `Truncated`, `Blocked`, ...), `messages` und `answer`.
- **`duckduckgo_search`** nutzt die Instant-Answer-API: gut für Definitionen, keine echte Websuche.
- **Mix aus Tools:** llm4s führt alle Tools client-seitig aus, daher entfällt die Einschränkung "server-seitig vs.
  client-seitig" aus dem sttp-ai-Projekt.
