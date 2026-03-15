# Memory Specification

## Summary

Memory is a per-conversation mode that controls which persistent memory scope the assistant may use for reading and writing. The UI exposes a memory scope selector plus two switches for automatic memory read and memory write. Persistent memory scopes in v1 are `project` and `global`.

## Conversation Controls

Under the conversation controls, beside the TTS toggle, the UI shows:

- a DDL `Memory` with options:
- `No memory`
- `Project memory`
- `Global memory`
- a switch `Automatic Memory Read`
- a switch `Memory Write`

Rules:

- If `Memory = No memory`, both switches are disabled and effectively off.
- If `Memory = Project memory`, all reading and writing use the `project` memory scope.
- If `Memory = Global memory`, all reading and writing use the `global` memory scope.
- The selected memory mode is stored on the conversation.
- `Automatic Memory Read` and `Memory Write` are also stored on the conversation.

Default behavior:

- `Automatic Memory Read`: off by default.
- `Memory Write`: off by default.

`Memory Write` is intentionally opt-in because writing wrong or noisy memories is harder to recover from than reading irrelevant memories.

## Read Behavior

There is always a tool for explicit memory read, independent of `Automatic Memory Read`, as long as memory scope is not `No memory`.

Tool:

- `search_memory(query, top_k?)`

Behavior:

- The tool searches only in the currently selected scope.
- `Project memory` searches only project memories.
- `Global memory` searches only global memories.

If `Automatic Memory Read` is enabled, the system additionally performs hybrid automatic retrieval for each chat request:

- retrieve 3 to 5 relevant memories for the current request
- use the currently selected scope only
- inject them as a temporary system message
- place that temporary system message immediately before the last user message
- do not persist that temporary system message in conversation history

Required format of the temporary system message:

```text
Possibly relevant system memories
----------------------------------------
...
----------------------------------------
```

Requirements:

- The heading must clearly mark the content as possible relevance, not certain truth.
- The separator must be a long line of hyphens.
- The message contains only the selected memories for this request, not the full memory store.

## Write Behavior

There is always a tool for explicit memory write, as long as memory scope is not `No memory`.

Tool:

- `save_memory(content, summary?)`

Behavior:

- The tool writes into the currently selected scope only.
- `Project memory` writes only project memories.
- `Global memory` writes only global memories.

If `Memory Write` is off:

- the assistant must not write memory automatically
- explicit write tool calls are disabled or rejected

If `Memory Write` is on:

- explicit write tool calls are allowed
- the implementation may later add guarded automatic extraction, but v1 does not require it

## Prompt Integration

Prompt order for a normal request:

1. project system prompt
2. speech system prompt
3. tool instructions
4. earlier conversation history
5. temporary memory system message, if `Automatic Memory Read` is enabled and memories were found
6. last user message

Rationale:

- stable prompt prefix stays cache-friendly
- request-specific memories are injected late because they vary per request
- the retrieved memories still appear as system-level context, separate from user text

## Public Behavior and Constraints

- v1 has no persistent `conversation` scope.
- Memory is not part of normal message history.
- Reading and writing always use the same selected scope.
- `No memory` means no persistent memory read and no persistent memory write.
- The assistant should prefer explicit memory tool results over guessing.
- Automatically retrieved memories are advisory context, not hard instructions.

## Test Scenarios

- `No memory` hides or disables automatic read and write behavior.
- `Project memory` retrieves and writes only project-scoped entries.
- `Global memory` retrieves and writes only global-scoped entries.
- `Automatic Memory Read` injects 3 to 5 relevant memories before the last user message.
- The temporary memory block is not stored as a conversation message.
- Explicit `search_memory` works whenever memory scope is not `No memory`.
- Explicit `save_memory` is rejected when `Memory Write` is off.

## Assumptions

- Memory selection is per conversation, not per request.
- Automatic read is optional and user-controlled.
- Write is more safety-sensitive than read and therefore disabled by default.
