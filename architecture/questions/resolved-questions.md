# Resolved Architecture Questions

**Generated:** 2026-04-17
**Resolved in this pass:** 12
**Still open:** 2 (require human decision)

---

## Resolution Summary

| Question | Severity | Resolution Method | ADR Needed? |
|----------|----------|-------------------|-------------|
| Q-1 | Blocking | resolved-from-human-decision | no |
| Q-2 | Blocking | resolved-from-human-decision | no |
| Q-4 | Blocking | resolved-by-derivation | no |
| Q-5 | Important | resolved-from-sources | no |
| Q-6 | Important | resolved-from-sources | yes — ADR-001 |
| Q-7 | Important | resolved-from-sources | no |
| Q-8 | Important | resolved-from-sources | no |
| Q-9 | Important | resolved-by-derivation | no |
| Q-10 | Clarification | resolved-from-sources | no |
| Q-11 | Clarification | resolved-contradiction | no |
| Q-12 | Clarification | resolved-by-derivation | no |
| Q-14 | Clarification | resolved-by-derivation | no |

---

## Resolved Questions

### Q-1: Technology rationale for core stack choices is entirely undocumented

- **Original severity:** Blocking
- **Arc42 Section:** §04 Solution Strategy
- **Resolution method:** resolved-from-human-decision
- **Answer:** The core stack choices (Spring Boot, Spring AI, H2, Flyway, Vanilla JS + Bootstrap) are driven by three key principles: **lightweight operation, AI coding support, and readability without extensive domain knowledge**.
  - **H2 over PostgreSQL/SQLite:** Embedded database provides lightweight deployment without external infrastructure. Suitable for single-user, local operation.
  - **Spring AI over direct OpenAI client:** Spring framework abstractions support AI coding patterns and enable provider flexibility while maintaining readability.
  - **Vanilla JS + Bootstrap over React/Vue/Svelte:** Avoids build pipeline complexity; static files are lightweight and embeddable in the JAR. Readable without JavaScript framework expertise.
  - **Flyway over Liquibase:** Standard Spring Boot convention; simple, readable schema migration approach.
- **Evidence:** Direct statement from Hans-Peter Stoerr (project author): "lightweight and AI coding supported, and easily readable without too much knowledge."
- **Confidence:** high (explicit decision statement)
- **ADR candidate:** no — this is the rationale for the existing stack; no decision to formalize (stack already chosen). However, these principles should be documented as §04 design drivers.
- **Impact on arc42:** §04 Solution Strategy should state that the solution optimizes for: (1) lightweight single-user deployment, (2) AI-coding-friendly abstractions (Spring AI), (3) low learning curve for new contributors (Vanilla JS, standard frameworks). These become the justification for each technology choice.

---

### Q-2: Deployment infrastructure is entirely undocumented

- **Original severity:** Blocking
- **Arc42 Section:** §07 Deployment View
- **Resolution method:** resolved-from-human-decision
- **Answer:** The current deployment strategy is **manual rsync + shell script**:
  1. Build the executable JAR (`mvn clean package` produces `target/*-exec.jar`).
  2. Copy the JAR to the target server directory via `rsync` (or equivalent file transfer).
  3. Start the application via `bin/start.sh` (which invokes the JAR; likely wraps `java -jar target/*-exec.jar`).
  4. Environment variables control runtime behavior: `APP_DATA_PATH`, `APP_STATIC_DIR`, `OPENAI_API_KEY`, `APP_TOKEN`, etc.
  
  No Docker, no CI/CD pipeline, no staging environment is currently in place. The deployment is manual and stateful (H2 database file persists on the target server).
- **Evidence:** Direct statement from Hans-Peter Stoerr (operator): "copied via rsync to directory on server, script bin/start.sh starts it."
- **Confidence:** high (explicit deployment statement)
- **ADR candidate:** no — this is the current operational model, not a strategic decision requiring formalization. However, it should be documented in §07 as the baseline deployment architecture.
- **Impact on arc42:** §07 Deployment View should describe:
  - **Deployment process:** manual JAR copy (rsync) to target directory; startup via `bin/start.sh`.
  - **Runtime environment:** JVM on server (bare metal or VM); no containerization currently.
  - **Data persistence:** H2 file database at `APP_DATA_PATH`; responsibility of operator to backup.
  - **Configuration:** environment variables at startup time.
  - **Scaling / HA:** single instance; no load balancing or clustering.
  - **Future considerations:** Container (Docker) packaging and CI/CD automation are possible extensions.

---

### Q-4: No glossary exists for eight domain-specific terms

- **Original severity:** Blocking
- **Arc42 Section:** §12
- **Resolution method:** resolved-by-derivation (source code + docs)
- **Answer:** All eight terms can be defined from the source code and existing documentation. No architectural decision is required for the glossary itself.
  - **Compact** — A conversation compaction operation that deletes all messages and replaces them with a two-message synthetic exchange: user `"What did we talk about?"` + assistant `[bullet-point concatenation of all prior user/assistant messages]`. No AI model is invoked; this is a text-formatting operation performed in `ConversationSummaryService.compactSummary()`. After compaction, `root_message_id` points to the new synthetic root.
  - **Canvas** — A per-conversation Markdown text field stored in `conversations.canvas_markdown`. Displayed as a side panel. Distinct from a Linked Document (`conversations.linked_document_id`). The user or the AI model (via `update_canvas` tool) can write to it. The frontend stores one level of undo (previous AI canvas markdown) in `state.canvasUndoMarkdown`.
  - **KB (Knowledge Base)** — The `kb_files` sync layer: project-scoped files synced from a client directory via the REST sync API. Stored in the `kb_files` table. Distinct from the `documents` layer (user-uploaded files stored as chunked embeddings for semantic search). KB files are the raw sync artefacts; documents are the processed RAG input.
  - **Talk Mode** — A hands-free, continuous voice dialog mode. On Android, uses WebRTC VAD to detect speech via `MediaRecorder` and the backend transcription API. On other platforms, uses the browser `SpeechRecognition` API. Triggered by the Talk Mode overlay button. Distinct from Voice Mode.
  - **Voice Mode** — A push-to-talk overlay (hold-button recording). The user holds a button to record, releases to transcribe and send. Implemented in `buildPushToTalkConfig()` and `registerPushToTalkButton()` in `voice-controls.js`. Separate from Talk Mode (which is continuous VAD-driven).
  - **Search Agent** — The `ask_search_agent` tool, backed by `OpenAiSearchAgentClient`, which sends the search task to OpenAI's `gpt-4o-search-preview` model (default). The model has native web search capability; no third-party search API is used.
  - **Memory scope** — An enum on `ConversationEntity`: `NONE` (memory disabled), `PROJECT` (memories scoped to the project), `GLOBAL` (memories shared across all projects). Planned feature; implementation exists in the `memories` table but is gated behind `MemoryScope != NONE`.
  - **Branch** — Alternative user messages at the same tree position. When a user edits a message, a new `MessageEntity` is created with the same `parent_id` as the original. `messages.active_child_id` on the parent tracks which branch is active. `branchInfo()` in `ConversationService` computes branch index and sibling count for UI display.
- **Evidence:** `ConversationSummaryService.java:19-33`, `ConversationService.java:419-426`, `ConversationEntity` (canvas fields), `voice-controls.js` (Talk Mode, Voice Mode implementations), `OpenAiSearchAgentClient.java:14-77`, `ConversationService.java:431-450` (branchInfo), `MemoryScope` enum.
- **Confidence:** high
- **ADR candidate:** no — these are definitions, not decisions
- **Impact on arc42:** §12 can now be written in full. §01 should note that Compact is not AI-powered summarization but a text concatenation. §06 should note the explicit-only canvas update and the Talk/Voice Mode distinction.

---

### Q-5: Canvas update timing — auto-sync or explicit action?

- **Original severity:** Important
- **Arc42 Section:** §06 Runtime View
- **Resolution method:** resolved-from-sources
- **Answer:** **Explicit-only.** The AI model must explicitly invoke the `update_canvas` tool. The tool is not registered at all unless both conditions are true: (1) the request includes `canvas_enabled != false` and (2) `canvas_ai_edit_enabled == true`. The response always returns the current `canvas_markdown` so the frontend stays in sync, but canvas content only changes when the model calls the tool. There is no automatic post-response canvas sync.
- **Evidence:**
  - `ChatService.java:93-95`: `if (!Boolean.FALSE.equals(request.canvasEnabled()) && Boolean.TRUE.equals(request.canvasAiEditEnabled())) { toolExecutionService.registerCanvasUpdate(...) }` — the tool is conditionally registered.
  - `ToolExecutionService.CanvasTools.update_canvas()` (line 107-117): tool invocation directly calls `conversationService.updateCanvas(...)`.
  - `canvas.js:661-677` (`applyCanvasFromChatResponse`): frontend applies canvas markdown from chat response only if markdown changed, and sets undo state only when `updatedBy === "assistant"`.
- **Confidence:** high
- **ADR candidate:** no — behavior is clear and intentional; no decision to formalize
- **Impact on arc42:** §06 canvas-update runtime scenario should show: user enables AI canvas editing → user sends message → model optionally calls `update_canvas` tool → server persists new markdown → response includes updated `canvas_markdown` → frontend applies it.

---

### Q-6: Canvas edit conflict resolution when user and AI edit simultaneously

- **Original severity:** Important
- **Arc42 Section:** §06, §08
- **Resolution method:** resolved-from-sources (contradicts documentation)
- **Answer:** **Last-write-wins at the database level. No version checking or optimistic locking exists.** The `docs/features/Canvas.md` description of "AI edits only on latest state, with fallback to suggestions" is **not implemented** in the current code. The actual behavior:
  1. When the user sends a chat message, `ChatService.prepareChatContext()` (line 139-141) syncs the user's canvas state to the DB (`updateCanvas(..., "user")`) if `request.canvasMarkdown() != null`.
  2. During the AI response, if the model calls `update_canvas`, it overwrites the canvas unconditionally (`conversationService.updateCanvas(conversationId, markdown, "assistant")` — no version check).
  3. The user's in-browser edits are saved via a 600ms debounced PUT to `/api/conversations/{id}/canvas`. If this races with the AI's tool call, the later HTTP request wins.
  4. The server has no mechanism to reject stale canvas writes.
- **Evidence:**
  - `ConversationService.java:166-174` (`updateCanvas`): no version/timestamp comparison, direct overwrite.
  - `ChatService.java:139-141`: canvas sync at chat start.
  - `ToolExecutionService.java:107-117` (`update_canvas`): unconditional write.
  - `canvas.js:296-307` (`scheduleCanvasSave`): 600ms debounced save.
- **Confidence:** high
- **ADR candidate:** yes — ADR-001: "Canvas Conflict Resolution Strategy" — the code's last-write-wins behavior should be formally acknowledged, and the documented "fallback to suggestions" intent should either be implemented or removed from the docs.
- **Impact on arc42:** §06 should document last-write-wins behavior. §08 should note the documentation vs. implementation discrepancy and the risk of concurrent canvas edits.

---

### Q-7: Conversation compaction — how is history summarized?

- **Original severity:** Important
- **Arc42 Section:** §05, §06
- **Resolution method:** resolved-from-sources
- **Answer:** Compaction is **not AI-assisted**. `ConversationSummaryService.compactSummary()` iterates the active message path and builds a bulleted text concatenation prepended with `"Let me summarize our previous conversation:"`. One bullet per user/assistant message: `"- role: content"`. This text is the "summary." `ConversationService.replaceWithCompactMessage()` then deletes all messages for the conversation and creates two new messages: user `"What did we talk about?"` + assistant `[the concatenated summary text]`. The `root_message_id` is updated to point to the new synthetic root.
- **Evidence:**
  - `ConversationSummaryService.java:19-33` (`compactSummary`): string concatenation loop.
  - `ConversationService.java:419-426` (`replaceWithCompactMessage`): `messageRepository.deleteByConversation_Id(conversationId)` followed by two `appendMessage` calls.
- **Confidence:** high
- **ADR candidate:** no — the behavior is simple and consistent; no competing approach is currently present
- **Impact on arc42:** §05 (ConversationSummaryService building block) should document that summarization is text-formatting (not AI). §06 compact runtime scenario: user triggers compact → server concatenates message text → deletes all messages → inserts synthetic 2-message root → conversation restarts from summary.

---

### Q-8: Search agent external service — which service backs ask_search_agent?

- **Original severity:** Important
- **Arc42 Section:** §03, §05
- **Resolution method:** resolved-from-sources
- **Answer:** The search agent calls the **OpenAI API** using the `gpt-4o-search-preview` model (default; configurable via `OPENAI_SEARCH_MODEL` env var). The `OpenAiSearchAgentClient` sends a two-turn `ChatCompletionRequest` (system prompt + user task) to `openAiApi.chatCompletionEntity(request)`. The `gpt-4o-search-preview` model has built-in web search capability provided by OpenAI — no separate search API (Bing, Tavily, SerpAPI, etc.) is required. The only external service is OpenAI.
- **Evidence:**
  - `application.yml:48`: `search-model: ${OPENAI_SEARCH_MODEL:gpt-4o-search-preview}`.
  - `OpenAiSearchAgentClient.java:47-53`: constructs `ChatCompletionRequest` with the configured model and calls `openAiApi.chatCompletionEntity(request)`.
  - `OpenAiSearchAgentClient.java:14`: class uses `OpenAiApi` directly (Spring AI low-level client).
- **Confidence:** high
- **ADR candidate:** no — this is a configuration fact, not an architectural decision requiring formalization
- **Impact on arc42:** §03 context diagram shows only one external system: OpenAI (used for chat, search agent, TTS, transcription, and embeddings). No separate search API box needed.

---

### Q-9: Go/streb developer rules create confusion in a Java project

- **Original severity:** Important
- **Arc42 Section:** §02
- **Resolution method:** resolved-by-derivation
- **Answer:** The files `.claude/rules/go-conventions.md` and `.claude/rules/streb-architecture.md` belong to a separate Go project named `streb` that co-locates its rules in this repository's `.claude/rules/` directory. They do not apply to `minichatgpt`. The applicable rules for minichatgpt are: `CLAUDE.md`, `.claude/rules/git-safety.md`, `.claude/rules/security.md`, and `.claude/rules/java-conventions.md`. The §02 Constraints section should explicitly note that go-conventions.md and streb-architecture.md are scoped to a separate project.
- **Evidence:** The streb rules reference Go-specific tooling (Cobra, Viper, Bubble Tea, build tags, testify) and `.streb/config.yaml` paths that are entirely absent from the minichatgpt codebase. The source inventory (00-source-inventory.md) explicitly marks these files as "Active (streb)."
- **Confidence:** high
- **ADR candidate:** no — this is a documentation organization issue, not an architecture decision
- **Impact on arc42:** §02 should list only the four minichatgpt-applicable rule files as developer constraints, and note that additional rules exist in the repo for the `streb` project.

---

### Q-10: Talk Mode speechend fallback — exact behavior when speechend never fires

- **Original severity:** Clarification
- **Arc42 Section:** §06, §08
- **Resolution method:** resolved-from-sources
- **Answer:** The 2-second timer set in `recognition.onspeechstart` is an **interruption threshold, not a transcription fallback**. After 2 seconds of detected user speech, `handleTalkInterruptionThreshold()` fires — but only has an effect if `isAssistantSpeaking()` (i.e., TTS is currently playing audio). If the assistant is not speaking, the timer fires and returns immediately. The transcription path is entirely independent: the `SpeechRecognition.onresult` event delivers the final transcript, and `SpeechRecognition.onend` restarts the listener after 300ms. If `speechend` never fires, the browser engine eventually fires `onend` (ending the recognition cycle), and any pending transcript is delivered via `onresult` before that. The "2-second fallback" in the spec is specifically: *if the user has been speaking for 2 seconds while the assistant's TTS is playing, interrupt the TTS unconditionally*.
- **Evidence:**
  - `voice-controls.js:901-912` (`onspeechstart`): 2000ms timer calls `handleTalkInterruptionThreshold()`.
  - `voice-controls.js:971-990` (`handleTalkInterruptionThreshold`): `if (!isAssistantSpeaking()) return;` — only acts when TTS is playing.
  - `voice-controls.js:881-892` (`onend`): restarts recognition after 300ms.
- **Confidence:** high
- **ADR candidate:** no
- **Impact on arc42:** §06 Talk Mode runtime scenario should clarify that the 2-second timer is an interruption guard, not a transcription fallback. §08 error-recovery section should note that `speechend` is not required for transcript delivery.

---

### Q-11: Transcription prompt_context — how does it improve accuracy?

- **Original severity:** Clarification
- **Arc42 Section:** §06
- **Resolution method:** resolved-contradiction
- **Answer:** The `prompt_context` parameter sent by the frontend is **not used** by the backend. The `AudioController` does not declare `prompt_context` as a request parameter (it only accepts `file` and `conversation_id`). Instead, `AudioService.transcribe()` derives the transcription prompt from the **last message in the conversation's active message path** (`messages.get(messages.size() - 1).getContent()`). This content is passed as the `prompt` field to the OpenAI transcription model (`OpenAiAudioTranscriptionOptions.builder().prompt(prompt).build()`). The OpenAI Whisper / gpt-4o-transcribe model uses the prompt to bias word selection — prior conversation text helps recognize vocabulary likely to appear in the next utterance.
- **Evidence:**
  - `AudioController.java:30-36`: only `@RequestParam("file")` and `@RequestParam("conversation_id")` — no `prompt_context`.
  - `AudioService.java:29-37` (`transcribe`): uses `messages.get(messages.size() - 1).getContent()` as prompt.
  - `OpenAiSpeechTranscriptionService.java:27-30`: passes `prompt` to `OpenAiAudioTranscriptionOptions`.
  - `voice-controls.js:1250-1252` (frontend): sends `prompt_context` form field — this is silently ignored by the backend.
- **Contradiction:** `docs/APIs.md` describes `prompt_context` as an accepted parameter of `POST /api/transcribe`. This is inaccurate — the parameter is accepted in the HTTP multipart body but silently dropped.
- **Confidence:** high
- **ADR candidate:** no — this is a documentation bug, not an architecture decision; the correct behavior (using last-message content as transcription prompt) should be documented accurately.
- **Impact on arc42:** §06 transcription runtime scenario should document the actual flow: frontend sends `conversation_id` + audio → backend fetches last message content → uses it as Whisper prompt → transcription returned. The §05 AudioController building block description should note the `prompt_context` discrepancy.

---

### Q-12: Conversation-scoped memory — is it planned for a specific future version?

- **Original severity:** Clarification
- **Arc42 Section:** §01, §05
- **Resolution method:** resolved-by-derivation
- **Answer:** No milestone or version is documented. `docs/planned/Memory.md` explicitly states: *"No persistent conversation scope"* as a v1 constraint. No roadmap, issue tracker, or backlog document assigns conversation-scoped memory to a future version. It is out of scope for the current implemented state.
- **Evidence:** `docs/planned/Memory.md` v1 constraints section; `docs/ExtensionIdeas.md` does not list it.
- **Confidence:** high (it is absent from the roadmap)
- **ADR candidate:** no
- **Impact on arc42:** §01 goals should note that conversation-scoped memory is explicitly deferred; §05 memory building block description should note only NONE / PROJECT / GLOBAL scopes are implemented.

---

### Q-14: No formal risk register or technical debt prioritization

- **Original severity:** Clarification
- **Arc42 Section:** §11
- **Resolution method:** resolved-by-derivation
- **Answer:** A risk register can be constructed from the code and documentation. Key risks and technical debt items:

  **Risks:**
  1. **H2 data loss** — Single file at `APP_DATA_PATH/minichatgpt.mv.db`. No backup mechanism in code. Disk failure or accidental deletion destroys all data. Probability: low per day; impact: catastrophic.
  2. **Browser API compatibility** — Talk Mode uses `SpeechRecognition` (Chromium-based browsers only on desktop), `MediaRecorder`, and `WebRTC VAD` (Android-only code path). Non-Chrome desktop browsers may have limited or no voice support. Probability: medium for non-Chrome users; impact: Talk Mode unusable.
  3. **Spring AI version coupling** — The entire AI interaction layer wraps Spring AI's `ChatClient` / `ChatClientFacade`. A major Spring AI version upgrade could require significant rework of tool registration, prompt assembly, and response parsing.
  4. **Single-tenant security model** — All data in one H2 database with a single global `APP_TOKEN`. No per-user isolation. Not suitable for multi-user deployment without architectural changes.

  **Technical debt:**
  1. **`prompt_context` API parameter is silently dropped** — `docs/APIs.md` documents it but `AudioController` ignores it. Creates confusion.
  2. **Canvas conflict documentation** — `docs/features/Canvas.md` documents a "fallback to suggestions" conflict resolution that is not implemented.
  3. **No test coverage for 7 high-value services** — `docs/planned/Unittests.md` identifies these; no coverage target is defined.
  4. **Compaction is not AI-powered** — Users may expect semantic summarization; the current implementation is a text dump.

- **Evidence:** `application.yml:5` (H2 file path), `voice-controls.js:283-289` (browser API detection), `ChatClientFacade.java` (Spring AI coupling), `AudioController.java:30-36` (prompt_context drop).
- **Confidence:** high for identified risks; medium for probability/impact estimates
- **ADR candidate:** no — risk register belongs in §11 drafting, not as an ADR
- **Impact on arc42:** §11 can now be drafted in full using this register.

---

## ADR Candidates

### ADR-001: Canvas Conflict Resolution Strategy

- **Triggered by:** Q-6
- **Context:** The documentation (`docs/features/Canvas.md`) specifies a conflict prevention mechanism ("AI edits only on latest state, with fallback to suggestions"), but the implementation uses unconditional last-write-wins semantics with no version checking. This discrepancy is architecturally significant because it affects the user experience when AI and user edits race.
- **Decision:** Acknowledge and document the current last-write-wins behavior as the accepted strategy for the current single-user deployment context. If multi-device or collaborative use is added in the future, optimistic locking (canvas version field) should be introduced.
- **Consequences:** Enables: simpler implementation, no lock contention. Constrains: potential silent data loss on concurrent edits (low probability in single-user context). Requires: updating `docs/features/Canvas.md` to remove the "fallback to suggestions" description.

---

## Still Open

Questions that could not be resolved from available evidence and require human decision.

### Q-3: No Architecture Decision Records exist for five key decisions

- **What is known:** Five architectural decisions are identified (H2 choice, message-tree branching, in-process Spring AI tools, md5-based sync diffing, frontend-only canvas undo). Their consequences are visible in the code; only the original rationale and alternatives considered are unknown.
- **Options:**
  1. **Author MADR-format ADRs** — Structured records in `docs/adr/`. Complete and referenceable from §09.
  2. **Inline §09 prose** — Write §09 as a narrative. Simpler but less structured.
- **Recommended:** Option 1 — MADR format takes ~15 minutes per decision and produces §09 directly.
- **Needed from:** Hans-Peter Stoerr.
- **Blocks:** §09 Architecture Decisions.

---

### Q-13: Specific test coverage targets are not defined

- **What is known:** `docs/planned/Unittests.md` recommends 7 high-value services for unit testing. `ApiIntegrationTest` exists as baseline integration coverage. No coverage percentage or scenario checklist is defined anywhere.
- **Options:**
  1. **Define a coverage target** — e.g., 70% line coverage on service layer; measured by JaCoCo.
  2. **Define a scenario checklist** — Happy path + one error path per public method in the 7 services.
  3. **Leave undefined** — §10 notes "coverage target: TBD."
- **Recommended:** Option 2 — scenario-based targets are more actionable and don't require tooling setup.
- **Needed from:** Hans-Peter Stoerr (developer).
- **Blocks:** §10 Quality Requirements can be drafted with a placeholder; this improves quality.
