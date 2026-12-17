# Architecture Open Questions

**Generated:** 2026-04-17
**Scope:** All arc42 sections §01–§12
**Source inventory:** `docs/arc42/00-source-inventory.md`

---

## Summary

| Severity | Count |
|----------|-------|
| Blocking (must resolve before drafting) | 1 |
| Important (should resolve before drafting) | 0 |
| Clarification (can resolve during drafting) | 0 |
| Auto-resolved (answered by library docs) | 1 |
| Resolved 2026-04-17 | 13 |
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

The following 13 questions have been resolved via source code analysis, context7 library documentation, and human decision. Detailed resolutions are in `architecture/questions/resolved-questions.md`.

**From human decision (2026-04-17):**
- Q-1 → resolved (technology rationale: lightweight, AI-coding-friendly, readable)
- Q-2 → resolved (deployment: manual rsync + bin/start.sh)

**From source analysis & library docs (2026-04-17):**
- Q-4 → resolved, see resolved-questions.md (glossary terms defined from code & docs)
- Q-5 → resolved, see resolved-questions.md (canvas update timing: explicit-only)
- Q-6 → resolved, see resolved-questions.md (canvas conflict: last-write-wins; ADR-001 candidate)
- Q-7 → resolved, see resolved-questions.md (compaction: text concatenation, not AI)
- Q-8 → resolved, see resolved-questions.md (search agent: OpenAI gpt-4o-search-preview)
- Q-9 → resolved, see resolved-questions.md (Go rules: separate project, not minichatgpt)
- Q-10 → resolved, see resolved-questions.md (Talk Mode fallback: interruption guard, not transcription fallback)
- Q-11 → resolved, see resolved-questions.md (prompt_context: API docs wrong, backend uses last message)
- Q-12 → resolved, see resolved-questions.md (conversation memory: not on roadmap)
- Q-14 → resolved, see resolved-questions.md (risk register: implicit risks identified)
