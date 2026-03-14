# Model Actions

Diese Datei dokumentiert alle Actions bzw. Function-Tools, die dem Modell aktuell zur Verfuegung stehen.

## Prompt-Einbindung

Wenn mindestens ein Tool registriert ist, wird dem Modell dieses System-Prompt-Fragment vorangestellt:

```text
You have access to additional tools via function calls. Call the relevant tool(s) before responding whenever they could improve accuracy:
- ...
Always prefer tool results over speculation.
```

Location:

- `PromptAssemblyService.java:36`

Bei vorhandenem Canvas kommt zusaetzlich dieses Prompt-Fragment dazu:

```text
Canvas (markdown). You can reference this document and update it via update_canvas if allowed. Do not repeat the canvas content unless the user asks for it:
```

Location:

- `PromptAssemblyService.java:43`

## Verfuegbare Actions

| Action | Prompt-Fragment | Wann verfuegbar | Implementierung | Registrierung |
|---|---|---|---|---|
| `current_datetime()` | `current_datetime(): fetch the current date and time in ISO 8601 format (system timezone).` | Immer | `ToolExecutionService.java:50` | `ChatService.java:84` |
| `search_documentstore(query, top_k?)` | `search_documentstore(query, top_k?): retrieve supporting evidence from the project's uploaded documents before answering questions that refer to them.` | Nur wenn das Projekt Dokumente hat | `ToolExecutionService.java:58` | `ChatService.java:85` |
| `update_canvas(markdown, summary?)` | `update_canvas(markdown, summary?): update the shared markdown canvas if the user asks you to edit or restructure it.` | Nur wenn `canvasEnabled != false` und `canvasAiEditEnabled == true` | `ToolExecutionService.java:77` | `ChatService.java:89` |
| `ask_search_agent(search_task)` | `ask_search_agent(search_task): run a live web search. The search_task should be a clear instruction for the subagent, specifying the topic, required data points, constraints, and preferred source types.` | Nur wenn `conversation.searchAgentEnabled == true` und der Search-Agent konfiguriert ist | `ToolExecutionService.java:102` | `ChatService.java:93` |

## Details pro Action

### `current_datetime()`

- Zweck: Liefert das aktuelle Datum und die aktuelle Uhrzeit im ISO-8601-Format in der System-Zeitzone.
- Tool-Annotation: `@Tool(name = "current_datetime", description = "Return the current date and time in ISO 8601 format using the system timezone.")`
- Implementierungs-Location: `ToolExecutionService.java:52`
- Registrierungs-Location: `ToolExecutionService.java:20`
- Aktivierungs-Location: `ChatService.java:84`

Hinweis:

- Bei neuen Conversations wird ein initialer `current_datetime`-Tool-Call in die Historie eingespeist.
- Seed-Location: `ConversationService.java:243`

### `search_documentstore(query, top_k?)`

- Zweck: Sucht im Dokument-Store des Projekts und liefert JSON mit Treffern zur weiteren Verwendung im Modell.
- Parameter:
- `query`: natuerlichsprachige Beschreibung der gesuchten Information
- `top_k`: Anzahl Treffer, intern auf `1..10` begrenzt, Default `5`
- Tool-Annotation: `@Tool(name = "search_documentstore", description = "Search the project document store for background knowledge and return JSON results.")`
-- Implementierungs-Location: `ToolExecutionService.java:67`
-- Registrierungs-Location: `ToolExecutionService.java:25`
-- Aktivierungs-Location: `ChatService.java:85`

### `update_canvas(markdown, summary?)`

- Zweck: Aktualisiert den gemeinsamen Markdown-Canvas der aktuellen Conversation.
- Parameter:
- `markdown`: kompletter neuer Canvas-Inhalt
- `summary`: optionale Kurzbeschreibung der Aenderung
- Tool-Annotation: `@Tool(name = "update_canvas", description = "Update the shared markdown canvas for this conversation.")`
-- Implementierungs-Location: `ToolExecutionService.java:88`
-- Registrierungs-Location: `ToolExecutionService.java:30`
-- Aktivierungs-Location: `ChatService.java:89`

### `ask_search_agent(search_task)`

- Zweck: Stoesst eine Live-Websuche ueber den Search-Agent an und gibt die Antwort als String zurueck.
- Parameter:
- `search_task`: klare Anweisung fuer den Subagenten mit Thema, benoetigten Datenpunkten, Constraints und bevorzugten Quellentypen
- Tool-Annotation: `@Tool(name = "ask_search_agent", description = "Run a live web search for current information and return the answer.")`
-- Implementierungs-Location: `ToolExecutionService.java:111`
-- Registrierungs-Location: `ToolExecutionService.java:35`
-- Aktivierungs-Location: `ChatService.java:93`

## Quelle der Wahrheit

Massgeblich fuer die aktuell verfuegbaren Actions sind diese Stellen:

-- Registrierung und Tool-Instruktionen: `ToolExecutionService.java`
-- Bedingte Aktivierung pro Request: `ChatService.java`
-- Einbau der Prompt-Fragmente: `PromptAssemblyService.java`
