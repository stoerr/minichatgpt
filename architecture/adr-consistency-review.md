# ADR Consistency Review

> **Date:** 2026-04-17
> **ADRs reviewed:** 6 — ADR-001 through ADR-006 (located in `docs/adr/`)
> **Findings:** 5 critical, 10 important, 11 advisory
> **Review method:** 4 parallel specialist agents (contradiction detector, source alignment checker, library validator via context7, completeness checker)

---

## Executive Summary

The minichatgpt project has 6 well-structured ADRs covering all five decisions identified in Q-3 plus the canvas conflict decision (Q-6). The library validation confirms all technology claims against current documentation (H2 PostgreSQL mode, ACID transactions, embedded concurrency, Spring AI @Tool synchronous execution). However, the review uncovered **two new critical protocol and schema misdescriptions** not flagged in the prior review: ADR-005 inverts the direction of the sync protocol's MD5 comparison (the client fetches server metadata and diffs locally — the ADR states the opposite), and ADR-003 calls parent_id and active_child_id "foreign keys" when the source explicitly states they are not declared as FK constraints. Three prior critical issues remain unresolved: ADR-001 and ADR-006 jointly create an unmitigated data-loss path after page reload, ADR-001's "Related ADRs: None" is factually wrong, and ADR-004's "transaction safety ensures consistency" claim misleads in the context of ADR-001's cross-request conflict model. The §04 Solution Strategy and §07 Deployment View arc42 sections remain critically uncovered.

---

## Critical Findings

### CRITICAL-1: ADR-005 Protocol Direction Is Inverted
- **Agents:** Agent 2 (Source Alignment)
- **Affected ADRs:** ADR-005
- **Description:** ADR-005 consistently describes the sync protocol as the client sending metadata to the server for server-side comparison. Both the Context section and the Decision section contain this inversion.
  - Context section: *"Client sends file metadata (name, MD5) to the server via REST API. Server compares client-provided MD5 against stored state."*
  - Decision section: *"The client sends the list of files (name, size, MD5) to the server. The server compares the provided MD5 against the last known MD5 for each file."*
  
  The actual protocol documented in `docs/features/Sync.md` is the **reverse**: the client issues `GET /api/projects/{projectId}/files` to fetch the server's stored metadata, performs the diff locally (Step 5: *"Diff: New/changed → POST (new) or PUT (known id); Missing locally → DELETE"*), and then sends only changed files to the server. The server never receives a bulk metadata list to compare; it only receives individual file operations.
  
- **Evidence:**
  - ADR-005 Context: *"Client sends file metadata (name, MD5) to the server via REST API. Server compares client-provided MD5."*
  - `docs/features/Sync.md` Steps 4–5: *"Fetch remote metadata via GET /files. Diff: New/changed → POST/PUT; Missing locally → DELETE."*
  - The Decision section's title correctly says "stateless pull-diffing" — but the explanatory text contradicts that label by describing a push.

- **Recommended action:** Rewrite the Context and Decision sections of ADR-005 to correctly describe the protocol:
  1. Client fetches server file metadata via `GET /files`.
  2. Client computes local MD5 hashes.
  3. Client performs diff locally (local files vs. server-reported MD5s).
  4. Client uploads only new/changed files (`POST`/`PUT`); deletes removed files (`DELETE`).
  The server is passive — it stores what it receives and returns its state on request.

---

### CRITICAL-2: ADR-003 Misdescribes parent_id and active_child_id as "Foreign Keys"
- **Agents:** Agent 2 (Source Alignment)
- **Affected ADRs:** ADR-003
- **Description:** ADR-003 states: *"MessageEntity has two key fields: parent_id (Long): **foreign key** to the parent message; active_child_id (Long): **foreign key** to the currently-active child message."*

  The authoritative source `docs/DataModel.md` explicitly contradicts this: *"messages.parent_id and messages.active_child_id are logical self-references used for branching and branch selection. **They are stored as IDs but are not declared as foreign-key constraints** in the current schema."*

  This is a direct factual contradiction. Anyone relying on ADR-003 to understand the data model would assume FK constraint enforcement exists when it does not. This has concrete implications: cascade delete behavior, referential integrity enforcement, and database-level consistency guarantees are absent. ADR-003's own Follow-Up Action #3 says *"Add validation: ensure active_child_id points to a valid child message; add referential integrity checks if not already present in Flyway migrations"* — which implicitly acknowledges the absence of FK constraints but the misdescription persists in the Decision section.

- **Evidence:**
  - ADR-003, Context section: *"parent_id (Long): foreign key to the parent message; active_child_id (Long): foreign key to the currently-active child message"*
  - `docs/DataModel.md` Notes: *"They are stored as IDs but are not declared as foreign-key constraints in the current schema."*

- **Recommended action:** Replace "foreign key" with "logical reference (application-enforced; no database FK constraint declared)" in ADR-003's Context section. Update the description to match the DataModel.md note.

---

### CRITICAL-3: ADR-001 and ADR-006 Create an Unmitigated Data-Loss Path
- **Agents:** Agent 1 (Contradictions), Agent 4 (Completeness)
- **Affected ADRs:** ADR-001, ADR-006
- **Description:** ADR-001 accepts last-write-wins conflict resolution and documents: *"Potential silent data loss: if the user edits the canvas while an AI response with update_canvas is in-flight, one edit's changes will be lost without warning."*

  ADR-006 decides that canvas undo is session-local only: *"Undo state is lost on page refresh or browser navigation."*

  The two decisions combine to produce an unmitigated failure mode: when the user's canvas edit is silently overwritten by the AI (ADR-001), the only recovery path — the in-browser undo state — is lost if the user reloads the page before noticing. Neither ADR acknowledges this interaction. ADR-001's Related ADRs says "None yet." ADR-006 references ADR-001 but its Consequences section does not analyze whether the undo mechanism provides recovery for ADR-001's conflict scenario.

- **Evidence:**
  - ADR-001 Negative Consequences: *"Potential silent data loss: if the user edits the canvas while an AI response with update_canvas is in-flight, one edit's changes will be lost without warning."*
  - ADR-006 Negative Consequences: *"No persistence: undo state is lost on page refresh, browser close, or navigation to a different page."*
  - ADR-006 Related ADRs references ADR-001, but Consequences section makes no analysis of joint failure mode.

- **Recommended action:**
  - Add to ADR-001's Negative Consequences: *"The frontend undo mechanism (see ADR-006) does not provide recovery if the page is reloaded after a silent conflict: undo state is session-local and lost on refresh."*
  - Add to ADR-006's Consequences: *"When combined with ADR-001 (last-write-wins), a user whose canvas edit is silently overwritten during AI response has no recovery path after page reload."*

---

### CRITICAL-4: ADR-001 "Related ADRs: None Yet" Is Factually Wrong
- **Agents:** Agent 1 (Contradictions), Agent 2 (Source Alignment), Agent 4 (Completeness)
- **Affected ADRs:** ADR-001, ADR-004, ADR-006
- **Description:** ADR-001's Related ADRs section states: *"None yet — this is the first ADR in the minichatgpt project."*

  All six ADRs share date 2026-04-17. ADR-004 explicitly references ADR-001: *"ADR-001: Canvas Conflict Resolution — update_canvas is an in-process tool."* ADR-006 explicitly references ADR-001: *"ADR-001: Canvas Conflict Resolution — covers concurrent canvas edits."* ADR-001 is referenced by two other ADRs but does not reciprocate.

- **Evidence:**
  - ADR-001:102–104: *"Related ADRs: None yet — this is the first ADR in the minichatgpt project."*
  - ADR-004 Related ADRs: references ADR-001.
  - ADR-006 Related ADRs: references ADR-001.

- **Recommended action:** Replace ADR-001's Related ADRs section with:
  ```
  - ADR-004: In-Process Tool Execution — documents the execution model of the `update_canvas` tool referenced in this ADR.
  - ADR-006: Frontend-Only Canvas Undo — the undo mechanism is the only recovery path for last-write-wins conflicts; see CRITICAL-3 for the combined failure mode.
  ```

---

### CRITICAL-5: ADR-004 "Transaction Safety" Claim Misleads in Context of ADR-001
- **Agents:** Agent 1 (Contradictions), Agent 4 (Completeness)
- **Affected ADRs:** ADR-004, ADR-001
- **Description:** ADR-004 Positive Consequences states: *"Transaction safety: tools execute within the same database transaction as the chat request, ensuring consistency."*

  This claim is true within a single HTTP request but is misleading given ADR-001's documented reality: canvas conflicts arise between two separate HTTP requests (user PUT and AI `update_canvas` tool call). Transactions only provide ACID guarantees within a single transaction; they do not prevent the cross-request race condition that ADR-001 explicitly accepts. The phrase "ensuring consistency" implies a stronger guarantee than exists.

- **Evidence:**
  - ADR-004 Positive: *"ensuring consistency"*
  - ADR-001 Negative: *"Potential silent data loss: if the user edits the canvas while an AI response with update_canvas is in-flight, one edit's changes will be lost."*
  - Canvas conflicts occur across separate HTTP requests and thus separate transactions.

- **Recommended action:** Update ADR-004's transaction safety bullet to:
  > *"Transaction safety: tools execute within the same database transaction as the chat request, ensuring ACID properties within that transaction. Note: this does not prevent cross-request conflicts — see ADR-001 for the canvas-specific conflict resolution strategy."*

---

## Important Findings

### IMPORTANT-1: ADR-004 Lists Two Undocumented Tools Not in Cited Source
- **Agents:** Agent 2 (Source Alignment)
- **Affected ADRs:** ADR-004
- **Description:** ADR-004 Context states: *"The application provides AI-callable tools to the chat model: current_datetime, search_documentstore, update_canvas, ask_search_agent, **search_memory, save_memory**."* The cited source `docs/Actions.md` documents exactly four tools: `current_datetime`, `search_documentstore`, `update_canvas`, `ask_search_agent`. `search_memory` and `save_memory` are entirely absent from `docs/Actions.md`.

  These memory tools may exist in `ToolExecutionService.java` (gated behind `MemoryScope != NONE` per Q-4 resolution), but they are not documented in the source that ADR-004 cites.

- **Evidence:**
  - ADR-004: *"search_memory, save_memory"* in tool list.
  - `docs/Actions.md` table: lists only four tools; no `search_memory` or `save_memory`.
  - Resolved-questions.md Q-4: memory tools are a *"Planned feature; implementation exists in the memories table but is gated."*

- **Recommended action:** Either (a) update `docs/Actions.md` to document the memory tools with their conditional registration logic, or (b) revise ADR-004 to note that `search_memory` and `save_memory` are conditionally available (planned/gated) and not included in the core tool documentation.

---

### IMPORTANT-2: ADR-002 Does Not Specify H2 Major Version (v2.0 Has Breaking Change)
- **Agents:** Agent 3 (Library Validation)
- **Affected ADRs:** ADR-002
- **Description:** ADR-002 makes no reference to H2 version. context7 documentation confirms that H2 v2.0 introduced a breaking change to the MVStore file format: *a full export and re-import is required when upgrading from v1.x to v2.x*. The `*.mv.db` file from v1.x is not directly compatible with v2.x. If the application was originally developed against H2 v1.x and a major upgrade occurs, existing data files would be inaccessible without migration.

- **Evidence:** H2 v2.0 migration docs via context7: MVStore format changed; full export/re-import required for v1→v2 upgrade.

- **Recommended action:** Add to ADR-002: the assumed H2 major version (e.g., H2 2.x), and a note that upgrading between H2 major versions requires a database export and re-import. Reference this in the §07 backup/operational documentation.

---

### IMPORTANT-3: ADR-001 Cites Wrong File for prepareChatContext Logic
- **Agents:** Agent 2 (Source Alignment)
- **Affected ADRs:** ADR-001
- **Description:** ADR-001 Context states: *"When the user sends a chat message, ChatService.prepareChatContext() syncs the user's canvas state to the database if request.canvasMarkdown() != null."* The evidence cited is `ConversationService.java:166-174`. These lines contain the `updateCanvas()` method itself (the callee). The conditional logic that calls `updateCanvas()` from `prepareChatContext` lives in `ChatService.java:135-140` (the caller). The line reference points to the wrong file and location.

- **Evidence:** ADR-001 Evidence section: *"ConversationService.java:166-174 — updateCanvas() performs direct overwrite."* The prepareChatContext logic is in ChatService.java, not ConversationService.java.

- **Recommended action:** Add `ChatService.java:135-140` as the evidence reference for the conditional canvas-sync trigger; keep `ConversationService.java:166-174` as evidence for the unconditional overwrite implementation.

---

### IMPORTANT-4: ADR-005 Wrong Directory for Sync Client
- **Agents:** Agent 2 (Source Alignment)
- **Affected ADRs:** ADR-005
- **Description:** ADR-005 References section states: *"package/ directory — Node.js sync client implementation."* `docs/features/Sync.md` names the sync client: *"Client sync tool (tools/synctool)"*. The directory is `tools/`, not `package/`.

- **Evidence:**
  - ADR-005 References: *"package/ directory"*
  - `docs/features/Sync.md`: *"Client sync tool (tools/synctool)"*

- **Recommended action:** Replace `package/` with `tools/synctool` in ADR-005's References and Context sections.

---

### IMPORTANT-5: ADR-001 Uses Quote Marks on a Paraphrase (Not a Direct Quote)
- **Agents:** Agent 2 (Source Alignment)
- **Affected ADRs:** ADR-001
- **Description:** ADR-001 Context states (with quotation marks): *"AI edits only on latest state, with fallback to suggestions."* This is presented as a direct quote from `docs/features/Canvas.md`. The actual source text is German: *"KI darf nur auf den aktuellsten Stand editieren. Bei veraltetem Stand wird der Nutzer gefragt oder ein Vorschlag (nicht direktes Ueberschreiben) erzeugt."* The paraphrase condenses two distinct options ("user is asked" OR "a suggestion is generated") into one phrase and presents them in English as a direct quote. The meaning is directionally similar but the form is misleading.

- **Recommended action:** Change the presentation to a paraphrase without quotation marks, or add the original German source and note it is a translation.

---

### IMPORTANT-6: ADR-001 and ADR-006 Scope Overlap: Undo Cannot Recover Conflict Victims
- **Agents:** Agent 1 (Contradictions)
- **Affected ADRs:** ADR-001, ADR-006
- **Description:** Both ADRs govern what happens when the AI's `update_canvas` call overwrites content. ADR-001 owns conflict resolution (last-write-wins), ADR-006 owns undo recovery. ADR-006 references ADR-001 but its Consequences section does not analyze whether the undo captures the user's lost edit. It does not: `state.canvasUndoMarkdown` captures the canvas state *before the AI call* (the AI's replaced content), not the user's concurrent edit. The undo does not restore a user edit that was overwritten by the AI when both edits raced.

- **Recommended action:** See CRITICAL-3 for the recommended Consequences additions.

---

### IMPORTANT-7: Status Terminology Inconsistency Across ADR Set
- **Agents:** Agent 4 (Completeness)
- **Affected ADRs:** ADR-001 vs. ADR-002 through ADR-006
- **Description:** ADR-001 header: `**Status:** Proposed`. ADR-002 through ADR-006: `**Status:** Proposed (Pending Confirmation)`. If all six are awaiting the same review/confirmation, the terminology should be uniform.

- **Recommended action:** Standardize all six to `Proposed (Pending Confirmation)` if they have the same review state. If ADR-001 has a different state, document the distinction.

---

### IMPORTANT-8: §04 Solution Strategy — Spring AI, Vanilla JS, Flyway Have No ADRs
- **Agents:** Agent 4 (Completeness)
- **Affected ADRs:** None (gap)
- **Description:** ADR-002 covers H2. The three other core technology choices documented in Q-1 have no ADRs:
  - **Spring AI** over direct OpenAI client — creates Spring AI version coupling risk (documented in Q-14 risk register)
  - **Vanilla JS + Bootstrap** over React/Vue/Svelte — drives no-build-pipeline decision, affects UI extensibility
  - **Flyway** over Liquibase — convention-based migration management
  Arc42 §04 remains sparse without these rationale ADRs.

- **Recommended action:** Create ADR-007: "Core Technology Stack Rationale" consolidating all three choices under the design drivers from Q-1 (lightweight operation, AI-coding-friendly abstractions, low learning curve).

---

### IMPORTANT-9: §07 Deployment View — No ADR for Manual rsync Deployment
- **Agents:** Agent 4 (Completeness)
- **Affected ADRs:** None (gap)
- **Description:** Q-2 resolution documents that deployment is manual rsync + `bin/start.sh` with no Docker, CI/CD, or staging. This operational model drives: single-instance-only scaling, manual backup responsibility, no rolling deployments, no automated restart. No ADR captures this decision and its constraints.

- **Recommended action:** Create ADR-010: "Manual rsync-Based Deployment Without Containerization" using Q-2 resolution as source material.

---

### IMPORTANT-10: Q-3 Remains Open in open-questions.md After All Its ADRs Were Created
- **Agents:** Agent 4 (Completeness)
- **Affected ADRs:** ADR-002 through ADR-006
- **Description:** Q-3 in `architecture/questions/open-questions.md` asks for ADRs for five decisions and is marked "Blocking." All five decisions now have ADRs (ADR-002 through ADR-006). Q-3 should be moved to resolved-questions.md as resolved.

- **Recommended action:** Move Q-3 from open-questions.md to resolved-questions.md with resolution method "author-adr" and link to ADR-002 through ADR-006.

---

## Advisory Findings

### ADVISORY-1: ADR-002 Does Not Mention AUTO_SERVER=TRUE as Embedded-Mode Workaround
- **Agents:** Agent 3 (Library Validation)
- **Affected ADRs:** ADR-002
- **Description:** ADR-002 correctly documents that H2 embedded mode allows only one process to write at a time. context7 docs confirm this but also document `AUTO_SERVER=TRUE` (Automatic Mixed Mode) as an available workaround that would allow multi-process access. ADR-002 does not mention this alternative, which could be relevant if the application is ever operated alongside other JVM processes.

- **Recommended action:** Add a note in ADR-002's Negative Consequences: *"Mitigation available: H2's AUTO_SERVER=TRUE mode enables multi-process access but converts embedded mode to client-server mode, adding network overhead."*

---

### ADVISORY-2: ADR-004 Does Not Address Streaming Tool Execution Path
- **Agents:** Agent 3 (Library Validation)
- **Affected ADRs:** ADR-004
- **Description:** ADR-004 describes synchronous in-process tool execution, which is confirmed by context7 as the non-streaming path. Spring AI also supports a streaming tool execution path via `ToolCallAdvisor`. If the application uses streaming responses, tool invocation behavior may differ from what ADR-004 describes. Additionally, Spring AI allows disabling automatic tool execution (`internalToolExecutionEnabled(false)`), making tool execution caller-controlled. ADR-004 does not mention this capability.

- **Recommended action:** Add a neutral note: *"ADR covers the synchronous (non-streaming) tool execution path. If streaming responses are introduced, verify tool execution behavior against the Spring AI streaming design."*

---

### ADVISORY-3: ADR-003 "H2 Supports JSON Functions" Claim Is Unverifiable
- **Agents:** Agent 3 (Library Validation)
- **Affected ADRs:** ADR-003
- **Description:** ADR-003 Alternative 3 (JSONB, rejected) states "H2 supports JSON functions" as context. context7 returned no explicit listing of JSON function support in H2's default or PostgreSQL compatibility mode. H2's lack of JSONB support (the actual rejection reason) is confirmed. The positive claim about JSON function support is not substantiated by available documentation.

- **Note:** This is a minor claim about a rejected alternative and does not affect the decision or implementation.

---

### ADVISORY-4: ADR-002 "Proprietary" Format Is Imprecise
- **Agents:** Agent 3 (Library Validation)
- **Affected ADRs:** ADR-002
- **Description:** ADR-002 refers to H2's file format as "proprietary." The H2 MVStore format is open-source and documented, but H2-specific (not interoperable with other databases). The term "proprietary" implies closed-source/commercial, which is inaccurate. "H2-specific open format" would be more precise.

---

### ADVISORY-5: ADR-001 Trade-off Reasoning Tension
- **Agents:** Agent 1 (Contradictions)
- **Affected ADRs:** ADR-001
- **Description:** ADR-001 accepts last-write-wins and documents "Potential silent data loss" as a negative consequence. The rejected Alternative 1 (optimistic locking) directly addresses that negative consequence. The ADR's justification for rejection ("adds complexity for a rare scenario, ~2 hours implementation cost") is stated but may appear insufficient given the acknowledged data-loss risk. No explicit acceptance criteria are stated for "acceptable" data-loss probability.

- **Recommended action:** Add a brief acceptance rationale to ADR-001: e.g., *"Data loss probability is accepted as low because: (1) concurrent edits require the user to type during a live AI response; (2) single-user deployment makes multi-device race absent; (3) the undo mechanism provides immediate recovery in the expected case."*

---

### ADVISORY-6: ADR-002 and ADR-003 Not Cross-Referenced Despite Shared Persistence Tier
- **Agents:** Agent 1 (Contradictions)
- **Affected ADRs:** ADR-002, ADR-003
- **Description:** ADR-002 governs the H2 persistence engine; ADR-003 governs the message tree stored in that engine. ADR-002's limitation ("limited concurrency") is directly relevant to ADR-003's data anomaly risk ("potential data anomalies if active_child_id pointers become inconsistent"). Neither ADR references the other.

- **Recommended action:** Add to ADR-002 Related ADRs: *"ADR-003: Message Tree Branching — uses H2 as its persistence tier; H2 concurrency limitations affect tree consistency guarantees."* Add reciprocal reference in ADR-003.

---

### ADVISORY-7: Five Cascading ADR Candidates Not Yet Created
- **Agents:** Agent 4 (Completeness)
- **Affected ADRs:** ADR-002, ADR-003, ADR-004, ADR-005, ADR-006 (triggers)
- **Description:** Each existing ADR documents consequences that imply follow-up decisions not yet formalized:

  | Triggered by | Implied Decision | Suggested ADR |
  |---|---|---|
  | ADR-002: no backup mechanism | H2 backup and disaster recovery policy | ADR-012 |
  | ADR-003: orphaned branches never deleted | Orphaned message retention/cleanup policy | ADR-013 |
  | ADR-004: tool exception fails entire request | Tool error handling and isolation strategy | ADR-014 |
  | ADR-005: no conflict detection for out-of-band server changes | KB sync conflict detection policy | ADR-015 |
  | ADR-006: no multi-device undo | Multi-device canvas state synchronization | ADR-016 |

- **Recommended action:** Track in backlog. Promote to active ADR when the corresponding consequence becomes operationally relevant. ADR-012 (H2 backup) is the most urgent due to catastrophic impact probability noted in Q-14 risk register.

---

### ADVISORY-8: §11 Risk Register and §12 Glossary Content Not Transferred to arc42 Sections
- **Agents:** Agent 4 (Completeness)
- **Description:** Q-4 resolution produced definitions for all eight domain terms (Canvas, KB, Talk Mode, etc.). Q-14 resolution produced a risk register with four risks and four technical debt items. Both exist only in `architecture/questions/resolved-questions.md`, not in arc42 §11 or §12 sections.

- **Recommended action:** Draft arc42 §11 (Risks and Technical Debt) and §12 (Glossary) from the Q-4 and Q-14 content in resolved-questions.md.

---

### ADVISORY-9: TTS Provider Not Documented in Any ADR
- **Agents:** Agent 4 (Completeness)
- **Description:** Talk Mode's text-to-speech provider is not documented in any ADR. The provider, model, and configuration approach are architectural integration decisions comparable to the search agent (Q-8). The prior review (IMPORTANT-5) recommended ADR-011: "TTS Provider Selection."

---

### ADVISORY-10: ADR Follow-Up Actions Tracking
- **Agents:** Agent 4 (Completeness)
- **Description:** Each ADR has a Follow-Up Actions section with pending tasks. Current status:

  | ADR | Follow-Up | Priority |
  |-----|-----------|----------|
  | ADR-001 | Update `docs/features/Canvas.md`: remove "fallback to suggestions" description | HIGH |
  | ADR-001 | Add cross-references to ADR-004 and ADR-006 | HIGH |
  | ADR-002 | Create `docs/deployment.md` with H2 backup strategy | HIGH |
  | ADR-003 | Add referential integrity checks or comments on lack of FK constraints | MEDIUM |
  | ADR-004 | Document `search_memory`/`save_memory` tools in `docs/Actions.md` | MEDIUM |
  | ADR-005 | Evaluate SHA256 instead of MD5 | MEDIUM |
  | ADR-005 | Correct protocol description and directory reference | HIGH |
  | ADR-006 | Update `docs/features/Canvas.md`: clarify undo is session-local | HIGH |

---

### ADVISORY-11: Asymmetric ADR Cross-References
- **Agents:** Agent 1 (Contradictions), Agent 4 (Completeness)
- **Description:** Current cross-reference state is asymmetric:

  | ADR | References others | Referenced by |
  |-----|-------------------|---------------|
  | ADR-001 | None (wrong) | ADR-004, ADR-006 |
  | ADR-002 | Mentions ADR-001 existence only | None |
  | ADR-003 | None | None |
  | ADR-004 | ADR-001 ✓ | None |
  | ADR-005 | None | None |
  | ADR-006 | ADR-001 ✓ | None |

  **Suggested bidirectional references:**
  - ADR-001 ↔ ADR-004 (canvas tool execution)
  - ADR-001 ↔ ADR-006 (canvas undo recovery / combined failure mode)
  - ADR-002 ↔ ADR-003 (shared persistence tier)

---

## Library Validation Matrix

| ADR | Library | Capability Claimed | context7 Finding | Status |
|-----|---------|-------------------|------------------|--------|
| ADR-002 | H2 Database | PostgreSQL compatibility mode (`MODE=PostgreSQL`) | Documented JDBC URL `jdbc:h2:~/test;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH`; extensive PostgreSQL-specific behavior confirmed | **confirmed** |
| ADR-002 | H2 Database | ACID transactions | Full ACID support confirmed; READ COMMITTED default, REPEATABLE READ, SNAPSHOT, SERIALIZABLE isolation levels; two-phase commit; savepoints | **confirmed** |
| ADR-002 | H2 Database | Embedded mode: only one process can write at a time | *"in embedded mode, a database file can only be accessed for reading and writing by a single process at any given time"*; `AUTO_SERVER=TRUE` workaround exists but not mentioned in ADR | **confirmed** (with omission — see ADVISORY-1) |
| ADR-002 | H2 Database | `*.mv.db` proprietary file format | MVStore single-file format confirmed; breaking change in v2.0 format (full export/re-import required for v1→v2 migration); term "proprietary" is imprecise — it is H2-specific open format | **confirmed** (with caveat — see IMPORTANT-2 and ADVISORY-4) |
| ADR-003 | H2 Database | "H2 supports JSON functions" (rejected-alternative context) | H2's lack of JSONB confirmed; standard JSON function support in PostgreSQL compatibility mode not explicitly confirmed in retrieved docs | **unverifiable** (rejection reason — JSONB absence — is confirmed) |
| ADR-004 | Spring AI | `@Tool` annotation for synchronous in-process tool registration | `@Tool` annotation is the documented declarative registration mechanism; tools passed as objects to `ChatClient`; `ToolCallingManager.executeToolCalls()` executes in-process | **confirmed** |
| ADR-004 | Spring AI | Tool execution is synchronous and in-process; result injected back into conversation | `ToolCallAdvisor` documented synchronous loop: `chatResponse.hasToolCalls()` → execute → inject results via `conversationHistory()` → next prompt | **confirmed** (streaming path exists but not covered — see ADVISORY-2) |

---

## ADR Coverage Matrix

| Arc42 Section | ADRs | Coverage |
|--------------|------|----------|
| §01 Introduction and Goals | (none needed) | adequate |
| §02 Constraints | (none needed — covered by .claude/rules/*) | adequate |
| §03 Context and Scope | ADR-005 (KB sync external interface) | sparse — TTS provider undocumented |
| §04 Solution Strategy | ADR-002 (H2 only) | **critical gap** — Spring AI, Vanilla JS, Flyway not in any ADR |
| §05 Building Block View | ADR-002, 003, 004, 005, 006 | adequate |
| §06 Runtime View | ADR-001, 004, 005, 006 | adequate |
| §07 Deployment View | (none) | **critical gap** — no deployment ADR |
| §08 Crosscutting Concepts | ADR-001, 003, 004, 005 | adequate |
| §09 Architecture Decisions | ADR-001 through ADR-006 | adequate — 6 ADRs; 8 backlog candidates identified |
| §10 Quality Requirements | (none needed — covered by planned docs) | adequate |
| §11 Risks and Technical Debt | (none) | sparse — content exists in Q-14 but not transferred to arc42 |
| §12 Glossary | (none) | sparse — content exists in Q-4 but not transferred to arc42 |

---

## Completeness Gaps

### Resolved Questions Without ADRs
None. All questions marked "ADR candidate: yes" have corresponding ADRs:
- Q-6 → ADR-001 ✓
- Q-3 (5 decisions) → ADR-002, ADR-003, ADR-004, ADR-005, ADR-006 ✓

### Administrative Gap
Q-3 remains listed as "Blocking" in `architecture/questions/open-questions.md` despite being resolved by ADR-002 through ADR-006. Should be moved to resolved.

### Missing ADRs by Priority

**Blocking arc42 completeness (recommend creating now):**
- ADR-007: Core Technology Stack Rationale (Spring AI, Vanilla JS + Bootstrap, Flyway) — covers §04
- ADR-010: Manual rsync-Based Deployment Without Containerization — covers §07

**Backlog (create when consequence becomes relevant):**
- ADR-011: TTS Provider Selection
- ADR-012: H2 Backup and Disaster Recovery Policy
- ADR-013: Orphaned Message Retention Policy
- ADR-014: Tool Error Handling and Isolation Strategy
- ADR-015: Knowledge Base Sync Conflict Detection Policy
- ADR-016: Multi-Device Canvas State Synchronization

---

## Recommended Action Plan

### Phase 1: Critical Fixes (Immediate)

1. **Fix ADR-005 Protocol Description** (CRITICAL-1)
   - Rewrite Context and Decision sections to correctly describe client-side diff.

2. **Fix ADR-003 "Foreign Key" Language** (CRITICAL-2)
   - Replace "foreign key" with "logical reference (no DB FK constraint)."

3. **Add Combined Data-Loss Warning** (CRITICAL-3)
   - Add interaction note to both ADR-001 and ADR-006 Consequences sections.

4. **Fix ADR-001 Related ADRs** (CRITICAL-4)
   - Add bidirectional references to ADR-004 and ADR-006.

5. **Clarify ADR-004 Transaction Safety** (CRITICAL-5)
   - Add cross-reference to ADR-001 with scope caveat.

### Phase 2: Important Fixes (This Sprint)

6. Update `docs/Actions.md` to include `search_memory`/`save_memory` tools (IMPORTANT-1)
7. Add H2 version specification and v2.0 migration note to ADR-002 (IMPORTANT-2)
8. Fix ADR-001 evidence line reference from ConversationService to ChatService (IMPORTANT-3)
9. Fix ADR-005 directory from `package/` to `tools/synctool` (IMPORTANT-4)
10. Convert ADR-001 quote marks to paraphrase citation (IMPORTANT-5)
11. Standardize status to `Proposed (Pending Confirmation)` across all six ADRs (IMPORTANT-7)
12. Create ADR-007 (tech stack rationale) and ADR-010 (deployment model) (IMPORTANT-8, 9)
13. Close Q-3 in open-questions.md (IMPORTANT-10)

### Phase 3: Documentation and Backlog (Next Sprint)

14. Draft arc42 §11 from Q-14 risk register content
15. Draft arc42 §12 from Q-4 glossary content
16. Add cross-references between ADR-002 and ADR-003
17. Add acceptance rationale to ADR-001 (ADVISORY-5)
18. Track cascading ADRs (ADR-011 through ADR-016) in backlog

---

**Generated by:** Architecture Review Service — 4 parallel specialist agents
**Review method:** Agent 1 (contradiction detection), Agent 2 (source alignment), Agent 3 (library validation via context7), Agent 4 (completeness checking)
**Supersedes:** Prior `architecture/adr-consistency-review.md` (2026-04-17 first pass)
**Next review:** After Phase 1 and Phase 2 actions are complete
