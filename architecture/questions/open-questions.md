# Architecture Open Questions

**Generated:** 2026-04-17
**Scope:** All arc42 sections §01–§12
**Source inventory:** `docs/arc42/00-source-inventory.md`

---

## Summary

| Severity | Count |
|----------|-------|
| Blocking (must resolve before drafting) | 3 |
| Important (should resolve before drafting) | 1 |
| Clarification (can resolve during drafting) | 0 |
| Auto-resolved (answered by library docs) | 1 |
| Resolved 2026-04-17 | 10 |
| **Total** | **15** |

---

## Auto-Resolved Questions

### Q-AR-1: Spring AI @Tool annotation mechanism works as documented

- **Arc42 Section:** §05, §06, §08
- **Source assumption:** `docs/Actions.md` describes tools (`current_datetime`, `search_documentstore`, `update_canvas`, `ask_search_agent`, `search_memory`, `save_memory`) as registered via Spring AI `@Tool`-annotated methods inside inner classes in `ToolExecutionService`, with in-process execution managed by the Spring AI framework.
- **Library:** Spring AI 1.1.2
- **context7 finding:** Spring AI docs confirm that methods annotated with `@Tool` (with a `description` attribute) are automatically callable by AI models. The framework handles tool invocation and result injection back into the conversation history automatically. `@ToolParam` can annotate parameters with descriptions. The `ChatClient` / `ChatModel` integration forwards tool callbacks to the model and executes returned tool calls in the same JVM process.
- **Resolution:** Confirmed — the in-process tool execution pattern in `ToolExecutionService` is a standard Spring AI pattern that matches library behavior. No architectural risk from the library side.
- **Evidence:** context7 query `/spring-projects/spring-ai` for `@Tool annotation function calling tool execution parallel tool calls Spring AI 1.1.2` returned: _"Spring AI greatly simplifies the code you need to write to support tool invocation by handling the tool invocation conversation automatically. You can provide your tool as a @Tool-annotated method and include it in your prompt options to make it available to the model."_ The `@Tool` and `@ToolParam` annotations are directly supported in the target version (1.1.2 appears in available versions).

---

## Blocking Questions

Must be resolved before the affected arc42 section(s) can be drafted.

---

### Q-1: Technology rationale for core stack choices is entirely undocumented

- **Arc42 Section:** §04 Solution Strategy
- **Category:** architectural-decision
- **What sources say:** `README.md` states the stack (Spring Boot 3.5.11, Spring AI 1.1.2, H2 database, Flyway, Vanilla JS + Bootstrap). It notes the project was previously SQLite-based and migrated to H2. No document explains the *why* behind any of these choices.
- **What's missing:** §04 requires the rationale behind principal technology decisions — not just what was chosen but why it was chosen over alternatives. Without this, §04 cannot be written with confidence; it would consist entirely of unverifiable assumptions.
  - **H2 over PostgreSQL (or back to PostgreSQL):** H2 runs embedded without external infrastructure, which suits a single-user local deployment, but it has constraints (limited concurrency, proprietary backup model). The migration note from SQLite to H2 (not to PostgreSQL) suggests a deliberate preference for embedded operation, but the reasoning is not stated.
  - **Spring AI over direct OpenAI Java client:** Spring AI introduces an abstraction layer that enables provider substitution but also adds a dependency on the Spring AI release cycle and its interpretation of the OpenAI API. No document states whether provider flexibility or developer ergonomics was the deciding factor.
  - **Vanilla JS + Bootstrap over React/Vue/Svelte:** The choice avoids a build pipeline and keeps the frontend as static files, simplifying deployment and embedding the UI in the Spring Boot JAR. No document confirms this reasoning.
  - **Flyway over Liquibase or schema generation:** Flyway is the standard Spring Boot migration choice, but no rationale is stated.
- **Suggested resolution:** Author a brief §04 section or a set of ADRs (one per decision) capturing: context at time of decision, alternatives considered, reasons for choice, and known trade-offs.
- **Who should answer:** Developer / architect who made these choices (Hans-Peter Stoerr, the project author).
- **Blocks:** §04 Solution Strategy cannot be drafted without this information.

---

### Q-2: Deployment infrastructure is entirely undocumented

- **Arc42 Section:** §07 Deployment View
- **Category:** stakeholder-input
- **What sources say:** `README.md` describes `bin/run.sh` and `bin/start.sh` as the launch mechanism, `APP_DATA_PATH` for the H2 data directory, and port 3010. It mentions the executable JAR (`target/*-exec.jar`). No other deployment information exists in any source document.
- **What's missing:** §07 requires a deployment view that describes where the system runs and how it is operated. The following are entirely undocumented:
  - **Containerisation:** Is there a `Dockerfile`? Is the system expected to run in Docker, Podman, or directly as a JVM process on bare metal/VM?
  - **CI/CD pipeline:** Is there automated building, testing, or deployment? What triggers it? Where does it run (GitHub Actions, Jenkins, local script)?
  - **Environment topology:** Is there a staging environment separate from production? Are there environment-specific configuration profiles?
  - **Reverse proxy / TLS:** Does the application terminate TLS itself, or is it fronted by nginx, Caddy, or a cloud load balancer?
  - **H2 database backup:** H2's file-based database (`minichatgpt.mv.db`) has no built-in backup mechanism. What is the backup strategy?
  - **Update/upgrade process:** How is the JAR updated in place? Is there a zero-downtime deployment strategy?
- **Suggested resolution:** Author a `docs/deployment.md` or a §07 arc42 section. Even a brief description (e.g., "runs as a systemd service on a Linux VPS behind nginx") would unblock drafting.
- **Who should answer:** Operator / developer responsible for running the system.
- **Blocks:** §07 Deployment View cannot be drafted without this information.

---

### Q-3: No Architecture Decision Records exist for five key decisions

- **Arc42 Section:** §09 Architecture Decisions
- **Category:** architectural-decision
- **What sources say:** The source inventory confirms "no ADRs found." No `docs/adr/` directory or equivalent exists. Five decisions are load-bearing for the architecture but have no formal record:

  1. **H2 as the persistence store** — embedded file database chosen over PostgreSQL, SQLite, or others. Implications: no concurrent multi-user access, proprietary backup, H2 PostgreSQL compatibility mode in use (`MODE=PostgreSQL`), which constrains supported SQL syntax.

  2. **Message-tree branching model** — `messages.parent_id` / `messages.active_child_id` form a DAG. This was chosen over linear append-only history, a separate "branches" table, or a JSONB document approach. The choice affects query complexity, conversation reconstruction, and undo semantics.

  3. **In-process tool execution via Spring AI @Tool** — tools (document search, canvas update, memory read/write, web search) run in the Spring application process rather than as separate services or via an external tool-call proxy. This couples tool latency to request latency and limits horizontal scaling.

  4. **md5-based sync diffing for KB file sync** — the client computes md5 of each file and compares against server state, with no server-side change log. This is a stateless pull-diffing strategy; alternatives include event-driven webhooks, rsync-style rolling hash, or git-based sync.

  5. **Canvas undo held in frontend only (not persisted)** — `Undo last AI action` is a transient browser-side operation; the previous canvas state is not stored in the database or in a separate undo stack. This constrains multi-device undo and means a page refresh destroys undo history.

- **What's missing:** Each decision needs: context, alternatives considered, rationale, and consequences. Without these, §09 cannot be drafted.
- **Suggested resolution:** Create `docs/adr/` with one ADR per decision above (MADR format or similar). Even brief records suffice.
- **Who should answer:** Developer / architect who made the original decisions.
- **Blocks:** §09 Architecture Decisions cannot be drafted without at least minimal decision records.

---

---

## Resolved Questions (2026-04-17)

The following 10 questions have been resolved via source code analysis and context7 library documentation. Detailed resolutions are in `architecture/questions/resolved-questions.md`.

- Q-4 → resolved, see resolved-questions.md (glossary terms defined from code & docs)
- Q-5 → resolved, see resolved-questions.md (canvas update timing: explicit-only)
- Q-6 → resolved, see resolved-questions.md (canvas conflict: last-write-wins; ADR-001 candidate)
- Q-7 → resolved, see resolved-questions.md (compaction: text concatenation, not AI)
- Q-8 → resolved, see resolved-questions.md (search agent: OpenAI gpt-4o-search-preview)
- Q-9 → resolved, see resolved-questions.md (Go rules: streb project, not minichatgpt)
- Q-10 → resolved, see resolved-questions.md (Talk Mode fallback: interruption guard, not transcription fallback)
- Q-11 → resolved, see resolved-questions.md (prompt_context: API docs wrong, backend uses last message)
- Q-12 → resolved, see resolved-questions.md (conversation memory: not on roadmap)
- Q-14 → resolved, see resolved-questions.md (risk register: implicit risks identified)
