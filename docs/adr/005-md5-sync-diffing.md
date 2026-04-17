# ADR-005: MD5-Based Sync Diffing for Knowledge Base File Synchronization

**Status:** Proposed (Pending Confirmation)
**Date:** 2026-04-17
**Triggered by:** Q-3 (No Architecture Decision Records exist for five key decisions) — Decision #4: md5-based sync diffing for KB file sync

---

## Context

The application supports syncing a local Knowledge Base directory with the server. Users configure a sync path (e.g., `~/myproject/.minichatgpt.sync`), and the client periodically uploads new/changed files and deletes removed files on the server.

**Current Implementation:**
- Client (Node.js script in `package/` directory) computes MD5 hash of each local file.
- Client sends file metadata (name, MD5) to the server via REST API.
- Server compares client-provided MD5 against stored state.
- If client MD5 differs from server MD5, the file is considered changed and is re-uploaded.
- No server-side change log; state is determined by comparing MD5 hashes.

**Why This Matters:**
The sync strategy affects reliability, efficiency, and conflict resolution. Alternatives include:
1. Event-driven webhooks (file system watchers, webhook notifications).
2. rsync-style rolling hash (block-level diff).
3. Git-based sync (using Git as the sync protocol).
4. Timestamp-based detection (last-modified time instead of content hash).

---

## Decision

**Use client-computed MD5 hashes with stateless pull-diffing to determine file changes.**

The client computes the MD5 hash of each file in the sync directory. The client sends the list of files (name, size, MD5) to the server. The server compares the provided MD5 against the last known MD5 for each file. If the MD5 differs, the file is considered changed. The server stores the latest MD5 for each file; the client is the source of truth for the current state.

---

## Consequences

### Positive
- **Stateless server:** the server does not need to maintain a change log. Sync state is computed on-demand from MD5 comparisons.
- **Simple protocol:** client sends a flat list of (name, MD5) tuples; server compares them. Easy to implement and debug.
- **No server-side file system watchers:** server does not need to monitor file changes; all diffing happens at sync time.
- **Bandwidth efficient for large files:** only metadata (name, MD5) is sent; full files are uploaded only when MD5 differs.

### Negative
- **No real-time sync:** changes are detected only when the client next sends the sync request (typically on a schedule or manual trigger). Implies eventual consistency.
- **MD5 collisions (theoretical):** MD5 has known collision vulnerabilities (though practical file collision is rare). If two different files have the same MD5, one will incorrectly overwrite the other.
- **No incremental updates:** if a large file changes slightly, the entire file must be re-uploaded (not just the changed bytes). rsync-style rolling hash would be more efficient.
- **No conflict detection:** if the server file is modified outside of the sync mechanism (e.g., directly by the application), the client's MD5 comparison will not detect it.
- **No delete confirmation:** if a client file is deleted, the corresponding server file is deleted automatically. No confirmation or dry-run mode.

### Neutral
- **Performance:** MD5 computation is fast for typical file sizes; not a bottleneck in practice.

---

## Arc42 Impact

| Section | Impact |
|---------|--------|
| §03 Context and Scope | KB sync is an external interaction point; the sync protocol is stateless pull-based. |
| §05 Building Block View | `KnowledgeBaseFileService` implements the sync logic; `KnowledgeBaseFileRepository` persists the file metadata and MD5 state. |
| §06 Runtime View | KB sync runtime scenario describes client MD5 computation and server diff checking. |

---

## Alternatives Considered

### Alternative 1: Event-Driven Webhooks
- **Description:** Client registers a file system watcher (e.g., `chokidar` in Node.js) that monitors the sync directory. On each change, the client immediately sends a webhook to the server.
- **Rejected because:** Requires the client to be always-on (not suitable for scheduled or one-time sync runs). More complex to implement and debug. Network latency can cause missed notifications.

### Alternative 2: rsync-Style Rolling Hash (Block-Level Diff)
- **Description:** Use rsync-compatible rolling hash to identify which blocks of a file have changed. Only changed blocks are uploaded.
- **Rejected because:** Significantly more complex to implement (requires rsync library or custom implementation). Benefit is only for large files with small changes; not worth the added complexity for knowledge base file sync (typically < 100MB total).

### Alternative 3: Git-Based Sync
- **Description:** Client and server both maintain a Git repository of the sync directory. Sync is performed via Git push/pull.
- **Rejected because:** Adds Git as a dependency (not currently used in the stack) and increases operational complexity. Overkill for simple file sync; Git branching and merging features are not needed.

### Alternative 4: Timestamp-Based Detection
- **Description:** Compare file last-modified timestamps instead of MD5 hashes.
- **Rejected because:** Timestamp-based detection is fragile (timestamps can be manipulated or lost across file systems). MD5 is more reliable for detecting actual content changes.

---

## References

- **Source:** Q-3 (No Architecture Decision Records exist for five key decisions) — Decision #4: md5-based sync diffing for KB file sync
- **Source documents:**
  - `docs/features/Sync.md` — describes the KB sync protocol and client/server interaction
  - `KnowledgeBaseFileService.java` — sync logic implementation
  - `package/` directory — Node.js sync client implementation
  - `docs/APIs.md` — KB sync API endpoints

---

## Related ADRs

- *None yet* — covers KB sync strategy only.
- Future ADR candidates: conflict resolution policy for server-side file modifications, large-file sync optimization.

---

## Follow-Up Actions

1. **Consider SHA256 instead of MD5:** MD5 is fast but has known collision vulnerabilities. Evaluate switching to SHA256 for better security (though collision risk is low in practice).
2. **Document sync limitations:** add to `docs/features/Sync.md` a note about eventual consistency, no conflict detection, and the automatic delete behavior.
3. **If real-time sync is needed:** create an ADR to supersede this decision, evaluating event-driven or Git-based alternatives.
