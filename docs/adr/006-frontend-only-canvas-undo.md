# ADR-006: Frontend-Only Canvas Undo (Not Persisted)

**Status:** Proposed (Pending Confirmation)
**Date:** 2026-04-17
**Triggered by:** Q-3 (No Architecture Decision Records exist for five key decisions) — Decision #5: Canvas undo held in frontend only (not persisted)

---

## Context

The application provides an "Undo last AI action" feature for the Canvas. When the AI invokes the `update_canvas` tool, the previous canvas state is saved in the frontend so the user can revert to it. Currently, this undo state is stored only in the browser's JavaScript state (`state.canvasUndoMarkdown`) and is lost on page refresh or browser navigation.

**Current Implementation:**
- `canvas.js` maintains `state.canvasUndoMarkdown` (string) to store the prior canvas markdown.
- When the AI updates the canvas (via `update_canvas` tool), the frontend sets `state.canvasUndoMarkdown = state.canvasMarkdown` (saves the old state).
- User clicks the "Undo" button → frontend restores `state.canvasUndoMarkdown` and saves it to the server.
- Page refresh or navigation → `state.canvasUndoMarkdown` is lost (browser state is not persisted).

**Why This Matters:**
Undo strategy affects user experience for editing workflows. Alternatives include:
1. Persist undo state to the server (database undo stack).
2. Use browser localStorage for client-side persistence across page reloads.
3. Implement a full undo/redo stack (not just one level).

---

## Decision

**Store canvas undo state in frontend JavaScript memory only; do not persist to the server.**

When the AI updates the canvas, the previous state is saved in `state.canvasUndoMarkdown`. The user can invoke "Undo last AI action" within the same page session. Undo state is lost on page refresh or browser navigation.

---

## Consequences

### Positive
- **Simple implementation:** no server-side schema changes; undo is a client-side feature.
- **Low latency:** undo is instant (no server round-trip).
- **No storage overhead:** undo state is not persisted to the database.
- **Sufficient for typical workflows:** users typically undo within a session, not after a page reload.

### Negative
- **No persistence:** undo state is lost on page refresh, browser close, or navigation to a different page. Users cannot undo after reloading the page. Combined with ADR-001 (last-write-wins), this means a user whose canvas edit is silently overwritten by the AI has no recovery path if they reload the page before noticing the loss.
- **No multi-device undo:** if the user opens the same conversation on a different device, the undo state from the first device is not available.
- **Single-level undo:** only one previous state is retained. Multiple undo steps are not supported.
- **No redo:** there is no "Redo" feature to re-apply an undone change.

### Neutral
- **Browser compatibility:** all modern browsers support JavaScript state; no compatibility issues.

---

## Arc42 Impact

| Section | Impact |
|---------|--------|
| §05 Building Block View | Canvas undo is a frontend-only feature; no backend service component is needed. |
| §06 Runtime View | Canvas undo scenario: AI updates canvas → frontend saves prior state → user clicks Undo → frontend restores state and syncs to server. |
| §08 Crosscutting Concepts | State management: undo state is ephemeral; persistent conversation state is managed on the server. |

---

## Alternatives Considered

### Alternative 1: Persist Undo Stack to Server
- **Description:** Add a `canvas_undo_stack` table to persist previous canvas states. On each AI `update_canvas` invocation, save the prior state to the stack. User can undo to any prior state, even after page reload.
- **Rejected because:** Adds schema complexity and storage overhead. Undo is not critical functionality; users typically use undo immediately. Benefit does not justify the added complexity.

### Alternative 2: localStorage for Client-Side Persistence
- **Description:** Persist `state.canvasUndoMarkdown` to browser localStorage. Undo state survives page refresh and browser close.
- **Rejected because:** localStorage is device-local; undo state is still lost on multi-device scenarios. Adds complexity (localStorage serialization, size limits). Minimal benefit over in-memory state.

### Alternative 3: Full Undo/Redo Stack
- **Description:** Maintain a full history of canvas states (on server or client). User can undo/redo multiple times.
- **Rejected because:** Significantly more complex to implement. Undo/redo is not a core feature; single-level undo is sufficient for typical workflows.

---

## References

- **Source:** Q-3 (No Architecture Decision Records exist for five key decisions) — Decision #5: Canvas undo held in frontend only (not persisted)
- **Source documents:**
  - `docs/features/Canvas.md` — describes Canvas feature and undo behavior
  - `canvas.js` — frontend Canvas implementation; see `state.canvasUndoMarkdown` and `handleCanvasUndo()` function

---

## Related ADRs

- ADR-001: Canvas Conflict Resolution — covers concurrent canvas edits; undo is the only recovery path but does not protect against data loss after page reload (see Consequences section).
- Future ADR candidates: multi-device canvas synchronization strategy, persistent undo stack for recovery across page reloads.

---

## Follow-Up Actions

1. **Document undo limitations:** update `docs/features/Canvas.md` to clarify that undo is single-level and session-local (lost on page refresh).
2. **Consider browser localStorage:** if multi-device canvas sync is implemented, evaluate localStorage for persisting undo state across page reloads (on the same device).
3. **If full undo/redo is needed:** create an ADR to supersede this decision, evaluate server-side undo stack architecture.
