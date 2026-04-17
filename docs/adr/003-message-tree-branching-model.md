# ADR-003: Message Tree Branching Model

**Status:** Proposed (Pending Confirmation)
**Date:** 2026-04-17
**Triggered by:** Q-3 (No Architecture Decision Records exist for five key decisions) — Decision #2: Message-tree branching model

---

## Context

The application supports conversation branching: users can edit a message at any point in the conversation, creating an alternative response branch without deleting the original path. This requires a data model that can represent multiple conversation paths (a DAG, not a linear history).

**Current Implementation:**
- `MessageEntity` has two key fields:
  - `parent_id` (Long): logical reference to the parent message (application-enforced; no database FK constraint declared)
  - `active_child_id` (Long): logical reference to the currently-active child message (application-enforced; no database FK constraint declared)
- `ConversationEntity` has `root_message_id` to identify the tree root.
- `ConversationService.activePath()` traverses the tree from root to leaf, following `active_child_id` links.
- `ConversationService.branchInfo()` computes the branch index and sibling count for UI display.

**Why This Matters:**
The data model choice affects query complexity, conversation reconstruction logic, and undo semantics. Alternatives include:
1. Linear append-only history (simpler but no branching).
2. Separate "branches" table with explicit branch tracking.
3. JSONB document approach (schema-less).

---

## Decision

**Use a parent-child tree structure with active-child tracking to support conversation branching.**

Messages form a DAG where each message has at most one active child. Non-active children represent alternative branches. The conversation's active path is the sequence of messages following `active_child_id` from the root to the current leaf.

---

## Consequences

### Positive
- **Flexible branching:** users can explore alternative conversation paths without losing previous branches.
- **Undo/revision support:** users can switch between branches or revise earlier messages.
- **Efficient active-path queries:** retrieving the current conversation path is a single O(depth) traversal, not a full table scan.
- **Simple schema:** only two foreign keys per message; no additional tables needed.

### Negative
- **Complex tree traversal:** reconstructing the conversation tree requires in-memory assembly from flat message rows (not a SQL JOIN-friendly operation).
- **Orphaned branches:** when a user edits a message and creates a new branch, the old branch becomes inactive but is never deleted. Over time, conversations accumulate orphaned messages.
- **No efficient query for "all branches":** listing all conversation paths requires application-level tree traversal.
- **Potential data anomalies:** if `parent_id` or `active_child_id` pointers become inconsistent (due to bugs), the tree structure can break. No database-level referential integrity enforcement (constraints are not declared).

### Neutral
- **Schema versioning:** future changes to the tree structure (e.g., adding branch metadata) would require schema migrations.

---

## Arc42 Impact

| Section | Impact |
|---------|--------|
| §05 Building Block View | Data model and repository layer implement the message-tree structure. `ConversationService` provides tree traversal logic. |
| §06 Runtime View | Branching, editing, and undo scenarios depend on this tree structure. |
| §08 Crosscutting Concepts | Message retrieval and conversation reconstruction use tree traversal logic. |

---

## Alternatives Considered

### Alternative 1: Linear Append-Only History
- **Description:** Each conversation has a single, ordered sequence of messages. No branching; edits replace or delete messages.
- **Rejected because:** Does not support conversation branching, which is a desired feature for exploring alternative responses.

### Alternative 2: Separate "Branches" Table
- **Description:** Add a `ConversationBranch` entity to explicitly track each branch (branch ID, name, root message). Messages reference a branch_id.
- **Rejected because:** Adds schema complexity and requires explicit branch management. The parent-child tree model is simpler and sufficient.

### Alternative 3: JSONB Document Approach
- **Description:** Store the entire conversation as a JSON document (array of messages). H2 supports JSON functions.
- **Rejected because:** Loses relational structure; makes it harder to query individual messages, search across conversations, or compute statistics. Not suitable for the relational data model used elsewhere in the application.

### Alternative 4: Graph Database (Neo4j)
- **Description:** Use a graph database to naturally represent the message DAG.
- **Rejected because:** Adds operational complexity (separate service) and is overkill for a single-user application. The parent-child tree model is sufficient.

---

## References

- **Source:** Q-3 (No Architecture Decision Records exist for five key decisions) — Decision #2: Message-tree branching model
- **Source documents:**
  - `docs/DataModel.md` — describes `messages` table structure
  - `ConversationService.java` — `activePath()` and `branchInfo()` methods
  - `MessageEntity.java` — JPA entity with `parent_id` and `active_child_id` fields

---

## Related ADRs

- *None yet* — covers branching model only.
- Future ADR candidates: conversation compaction strategy, orphaned message cleanup policy.

---

## Follow-Up Actions

1. **Add database-level validation:** ensure `parent_id` and `active_child_id` point to valid messages; consider adding explicit referential integrity checks in Flyway migrations (currently missing).
2. **Document tree invariants:** add comments to `MessageEntity` explaining the parent-child relationship and active-child semantics and noting the absence of database FK constraints.
3. **Consider cleanup policy:** decide whether to permanently delete orphaned branches or archive them (e.g., after N days of inactivity).
