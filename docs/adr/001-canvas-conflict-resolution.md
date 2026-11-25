# ADR-001: Canvas Conflict Resolution Strategy

**Status:** Partially Superseded
**Date:** 2026-04-17
**Triggered by:** Q-6 (Canvas edit conflict resolution when user and AI edit simultaneously)
**Superseded (user-PUT path):** 2026-11-24 — see update below.

---

## Context

The application supports concurrent editing of the Canvas (a per-conversation Markdown document) by both the user and the AI model. The user can edit the canvas in the UI, and the AI can invoke the `update_canvas` tool during a chat response. This creates a potential race condition.

**Documentation vs. Implementation Discrepancy:**
- `docs/features/Canvas.md` describes a conflict prevention mechanism: _"AI edits only on latest state, with fallback to suggestions."_
- The source code (`ConversationService.updateCanvas()`, `ToolExecutionService.update_canvas()`) implements **unconditional last-write-wins** semantics with no version checking or optimistic locking.

**Current Behavior (from source analysis):**
1. When the user sends a chat message, `ChatService.prepareChatContext()` syncs the user's canvas state to the database if `request.canvasMarkdown() != null`.
2. During the AI response, if the model calls `update_canvas`, it overwrites the canvas unconditionally with no version comparison.
3. The frontend saves user edits via a 600ms debounced HTTP PUT to `/conversations/{id}/canvas`. If this races with the AI's tool call, the later HTTP request wins (both write unconditionally).
4. The server has no mechanism to reject stale canvas writes or detect conflicts.

**Evidence:**
- `ConversationService.java:166-174` — `updateCanvas()` performs direct overwrite, no version/timestamp checking.
- `ToolExecutionService.java:107-117` — `update_canvas` tool calls `updateCanvas()` unconditionally.
- `canvas.js:296-307` — Frontend saves canvas via debounced 600ms timer.

This last-write-wins behavior is implicit in the code but not formally acknowledged as an architectural decision. The documented "fallback to suggestions" is not implemented.

---

## Decision

**Accept last-write-wins as the conflict resolution strategy for canvas edits.**

The Canvas uses unconditional last-write-wins semantics:
- When the user edits the canvas, the new state is saved to the database (via frontend HTTP PUT with 600ms debounce).
- When the AI calls `update_canvas`, the new state is saved unconditionally.
- If concurrent edits race, the last HTTP request (whichever arrives last) overwrites all previous changes.

**Rationale:**
- Simplicity: no version tracking, lock contention, or conflict detection logic required.
- Suitable for single-user deployment: concurrent canvas edits are rare (only when the user edits while an AI response is in-flight).
- Acceptable risk in single-user context: data loss is possible but occurs only on genuine concurrency, which is infrequent.

---

## Consequences

### Positive
- **Simple implementation:** no version field, no optimistic locking, no conflict detection overhead.
- **Low latency:** writes are immediate, no server-side locking waits.
- **Suitable for single-user:** in a single-user session, simultaneous canvas edits are rare (only possible if user edits while AI response is in-flight).

### Negative
- **Potential silent data loss:** if the user edits the canvas while an AI response with `update_canvas` is in-flight, one edit's changes will be lost without warning. The frontend undo mechanism (ADR-006) does not mitigate this after page reload, as undo state is session-local.
- **No multi-device support:** if the same conversation is opened on multiple devices, edits from one device will silently overwrite the other.
- **No undo for conflicts:** the user cannot recover a lost canvas state after page reload (unless they had backed it up or remember the content).

### Neutral
- **Documented behavior contradicts implementation:** the source documentation (`docs/features/Canvas.md`) describes a "fallback to suggestions" mechanism that is not implemented. This must be corrected.

---

## Arc42 Impact

| Section | Impact |
|---------|--------|
| §06 Runtime View | Canvas-update scenario should document last-write-wins behavior and note that concurrent edits may result in data loss. |
| §08 Crosscutting Concepts | Concurrency/conflict resolution section should note the accepted last-write-wins strategy and its constraints. |
| §05 Building Block View | `ConversationService` building block should note that `updateCanvas()` has no version checking. |

---

## Alternatives Considered

### Alternative 1: Optimistic Locking (Version/Timestamp Check)
- **Description:** Add a `canvas_version` field to `ConversationEntity`. When updating the canvas, the server checks that the provided version matches the current version. If not, reject the write or return a conflict error. The client detects the conflict and either retries, discards the edit, or merges.
- **Rejected because:** Adds complexity (version field, conflict detection, client merge logic) for a rare scenario (single-user deployment). The added latency (server conflict check) and state management are not justified for the infrequent concurrent-edit case. Implementation cost: ~2 hours of work; benefit: very low (single-user context). The silent data-loss risk is accepted as low because: (1) concurrent edits require the user to type during a live AI response; (2) single-user deployment makes multi-device races absent; (3) the undo mechanism provides immediate recovery for the expected case where the user notices before page reload.

### Alternative 2: Soft Conflict (AI Suggests Instead of Overwrites)
- **Description:** When the AI calls `update_canvas`, check if the canvas has been modified since the request started. If yes, instead of overwriting, add a text suggestion to the chat message: _"I suggest updating the canvas to [markdown]. Please review and apply manually."_
- **Rejected because:** Requires detecting canvas state changes before/after the chat request (adds complexity) and creates a degraded UX (AI suggestions are less seamless than direct edits). Benefit is modest (rare scenario), and cost is moderate (~1.5 hours).

### Alternative 3: Canvas Undo Stack (Persist Undo History)
- **Description:** Store the previous canvas state in a `canvas_undo_stack` table. When a conflict is detected, the user can undo to a prior state. Requires adding undo support to the backend (currently frontend-only).
- **Rejected because:** Increases schema complexity and storage requirements. The root problem (last-write-wins) is not solved; undo is only a recovery mechanism. For single-user deployment, the accepted last-write-wins strategy is sufficient.

---

## References

- **Source:** Q-6 (Canvas edit conflict resolution) from `architecture/questions/resolved-questions.md`
- **Source documents:**
  - `docs/features/Canvas.md` — describes intended "fallback to suggestions" conflict mechanism
  - `ConversationService.java` — `updateCanvas()` method
  - `ToolExecutionService.java` — `update_canvas` tool implementation
  - `canvas.js` — frontend canvas save logic

---

## 2026-11-24 Update: User-save path superseded by optimistic locking

The **user-PUT path is no longer last-write-wins.** The client now sends
`base_canvas_updated_at` (the `canvas_updated_at` it based its edit on); if the
server's stored canvas is newer, the PUT returns `409 Conflict` with the server's
current canvas and the client shows a conflict dialog (keep mine / load theirs /
open history / cancel). The other session's work is never silently overwritten; it
remains recoverable in the `canvas_versions` history.

This decision remains **in force for the AI path**: `update_canvas` sends no base
timestamp and still overwrites unconditionally (last-write-wins), so an AI edit can
still race a user edit. If that race matters, extend optimistic locking to the AI
path too. The old rationale's "single-user deployment" assumption is weakened: the
multi-session case (same conversation open in two tabs/devices) is now handled.

See `docs/features/Canvas.md` (§ Kollisionserkennung bei parallelen Sitzungen) and
`docs/APIs.md` (canvas PUT) for the implemented design.

---

## Related ADRs

- ADR-004: In-Process Tool Execution — documents the execution model of the `update_canvas` tool that creates the conflict scenarios described in this ADR.
- ADR-006: Frontend-Only Canvas Undo — the frontend undo mechanism is a recovery path, but provides no protection if the page is reloaded after a silent conflict (see Consequences section).

---

## Follow-Up Actions

1. **Update `docs/features/Canvas.md`** to remove the "fallback to suggestions" description and replace it with: _"Canvas updates use last-write-wins semantics. Concurrent edits (user and AI editing simultaneously) may result in one edit being overwritten. This is rare in single-user deployments but should be noted as a known limitation."_

2. **Consider for future:** If multi-device or multi-user support is planned, revisit this decision and implement optimistic locking or a merge strategy.
