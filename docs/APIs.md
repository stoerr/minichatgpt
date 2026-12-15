# MiniChatGPT API Quick Reference

Unless noted, all endpoints require the `X-APP-TOKEN` header set to the configured access token. Sync endpoints use `X-Sync-Token` instead. Base URL defaults to `http://localhost:3010`.

## Health
- `GET /api/health` — simple `{ "status": "ok" }`, no auth.

## Config
- `GET /api/config` — read-only info about the active AI chat provider for UI display: `{ provider: "openai"|"anthropic", chat_model, chat_api: "chat-completions"|"responses", base_url }`. Never includes API keys or secrets.

## Conversations & Chat
- `GET /api/conversations?project_id={optional}` — list conversations (id, title, project, timestamps, search_agent_enabled, provider).
- `GET /api/conversations/{conversation_id}` — full conversation detail with messages (includes `provider`).
- Message payloads include `id` plus optional `branch_index`/`branch_count`/`branch_prev_id`/`branch_next_id` for user-message versioning.
- `POST /api/chat` — body: `{ conversation_id?, project_id?, message, edit_from_index?, edit_message_id?, search_agent_enabled? }`; creates or continues a conversation, returns conversation detail + reply (plus `canvas_markdown`, `canvas_updated_by`, `canvas_updated_at` — the timestamp is what the client should treat as its new base after an AI `update_canvas` write). `edit_message_id`/`edit_from_index` edit a selected user **or assistant** message: editing a user message branches from the message preceding it and regenerates the assistant reply; editing an **assistant** message branches to a new assistant message with the edited text (role preserved, no regeneration) and reattaches the messages that followed it, so the edited assistant message is followed by the rest of the conversation unchanged. Reply includes an optional `usage` object with the OpenAI token counts: `{ prompt_tokens, completion_tokens, total_tokens }` (present when the model reports them).
- `POST /api/conversations/{conversation_id}/rename` — body: `{ title }`.
- `POST /api/conversations/{conversation_id}/regenerate-title` — KI-Titel neu erzeugen; response: `{ title }`.
- `POST /api/conversations/{conversation_id}/move` — body: `{ project_id }`; reassigns conversation.
- `POST /api/conversations/{conversation_id}/provider` — body: `{ provider }`; sets per-conversation chat provider override. `provider` is `"openai"`, `"anthropic"`, or empty (`""`/`null`) to fall back to the global/server default. The override applies to the main chat and takes precedence over the browser's global override.
- `POST /api/conversations/{conversation_id}/search-agent` — body: `{ enabled }`; toggles search agent flag.
- `POST /api/conversations/{conversation_id}/compact` — compacts history, returns refreshed conversation detail.
- `POST /api/conversations/{conversation_id}/interrupt` — body: `{ spoken_text }`; truncate or remove the last assistant message based on spoken portion.
- `POST /api/conversations/{conversation_id}/select-message` — body: `{ message_id }`; switches the active branch to the chosen user message version.
- `PUT /api/conversations/{conversation_id}/canvas` — body: `{ canvas_markdown, base_canvas_updated_at? }`; saves the canvas. `base_canvas_updated_at` is the ISO-8601 `canvas_updated_at` the client's edit is based on. If present and the server's canvas is newer (another session saved in the meantime), returns `409 Conflict` with the server's current `CanvasStateDto` (`canvas_markdown`, `canvas_updated_at`, `canvas_updated_by`, `linked_document`) instead of overwriting. Omit `base_canvas_updated_at` (e.g. AI `update_canvas`) to keep last-write-wins. A successful save returns the updated `CanvasStateDto`.
- `GET /api/conversations/{conversation_id}/canvas/versions` — list recorded canvas versions (history/restore).
- `PUT /api/conversations/{conversation_id}/canvas/versions/{version}/label` — body: `{ label }` (max 200 chars; trimmed, blank clears); sets the user label of a history entry. Returns the `CanvasVersionDto` (`version`, `updated_by`, `updated_at`, `canvas_markdown`, `label`).
- `POST /api/conversations/{conversation_id}/canvas/versions/{version}/restore` — restore a recorded canvas version. `DELETE .../canvas/versions` clears the history.
- `DELETE /api/conversations/{conversation_id}` — remove conversation.
- `GET /api/conversations/{conversation_id}/export` — exports the conversation as a valid OpenAI Chat Completions request body: `{ model, messages: [{role, content, ...}], reasoning_effort?, metadata?: {...} }`. `messages` reproduces the project system prompt plus the active message path (user/assistant/tool; user metadata and assistant `tool_calls` preserved). `metadata` carries the conversation settings (title, project, provider, search agent, memory, favorite, canvas markdown) so the export is self-contained and replayable against an OpenAI-compatible API.

## Search
- `GET /api/search?q={query}&project_id={optional}` — full-text search across all projects and conversations by message content. Matching is case-insensitive. Whitespace (spaces, tabs, newlines) is normalized to a single space in both the query and the message before matching. `project_id` (optional) restricts results to a single project; when omitted, all projects are searched. Returns a list of result objects with `message_id`, `role`, `content`, `created_at`, `conversation_id`, `conversation_title`, `conversation_created_at`, `conversation_updated_at`, `conversation_size` (total character size of the conversation including its canvas), `project_id`, `project_name`. Sorting of conversation groups is applied client-side via the search dialog's Sort dropdown.

## Advisors
Advisors are scoped per project: every endpoint is under `/api/projects/{projectId}/advisors`.
- `GET /api/projects/{projectId}/advisors` — list the project's advisors (id, icon, name, system_prompt, enabled). Seeds the default advisors for that project on first access.
- `GET /api/projects/{projectId}/advisors/defaults` — read-only list of the default advisors (id, icon, name, system_prompt, enabled); never writes to the database.
- `POST /api/advisor` — body: `{ messages: [{ role, content }], system_prompt, project_system_prompt?, canvas_markdown? }`; runs a configurable analysis advisor over the given messages. `system_prompt` is the advisor's own prompt, sent as the final user message after the conversation; `project_system_prompt` (optional) is the first system message so advisors share the main chat's context; `canvas_markdown` (optional) is a system message after it (before the history), mirroring the main chat. Returns `{ reply }`.
- `POST /api/projects/{projectId}/advisors` — body: `{ id, icon, name, system_prompt, enabled }`; creates an advisor for the project.
- `PUT /api/projects/{projectId}/advisors/{id}` — body: `{ id, icon, name, system_prompt, enabled }`; updates an advisor (including its `enabled` flag).
- `DELETE /api/projects/{projectId}/advisors/{id}` — removes an advisor.
- `POST /api/projects/{projectId}/advisors/reset-to-defaults` — resets the project's advisors to defaults (disabled by default).

## Projects
- `GET /api/projects` — list projects.
- `POST /api/projects` — body: `{ name, description?, system_prompt? }`; creates project.
- `GET /api/projects/{project_id}` — project detail.
- `PUT /api/projects/{project_id}` — body: `{ name, description?, system_prompt? }`; update project.
- `DELETE /api/projects/{project_id}` — delete (fails on default project).

## Documents (per project)
All require `X-APP-TOKEN`.
- `GET /api/projects/{project_id}/documents` — list documents.
- `GET /api/projects/{project_id}/documents/{document_id}` — document detail (includes content).
- `GET /api/projects/{project_id}/documents/{document_id}/chunks` — chunk metadata/content.
- `POST /api/projects/{project_id}/documents` — multipart form with `file` upload; ingests into knowledge base.
- `DELETE /api/projects/{project_id}/documents/{document_id}` — delete document (and linked KB file).

## Knowledge Base Sync (per project)
All require `X-Sync-Token`.
- `GET /api/projects/{project_id}/files` — list KB files (`id`, `path`, `md5`, `size`, `updated_at`).
- `GET /api/projects/{project_id}/files/{file_id}?content=true|false` — file metadata plus optional base64 content.
- `POST /api/projects/{project_id}/files` — body: `{ path, md5, content_base64 }`; creates KB file and ingests into documents.
- `PUT /api/projects/{project_id}/files/{file_id}` — body: `{ path?, md5?, content_base64? }`; update/rename and re-ingest if content changes.
- `DELETE /api/projects/{project_id}/files/{file_id}` — delete KB file (and linked document).

## Speech
- `POST /api/transcribe` — multipart form with `file` (audio, e.g., WebM/Opus); optional `conversation_id` for context and `prompt_context` for extra hint text. Returns `{ transcript }`.
- `POST /api/tts` — body: `{ text }`; returns audio bytes (`audio/mpeg` or configured format). Requires `X-APP-TOKEN`.

## Auth Headers
- UI/API access: `X-APP-TOKEN: <password>` (must match server config).
- Sync client: `X-Sync-Token: <sync_token>` (see `minichatgpt.conf` or environment for value).

## Error Responses
- Non-success responses use a JSON envelope `{ "detail": "<message>" }` with an appropriate HTTP status.
- Validation failures (400) and handled status errors (404, 409, ...) return a user-friendly `detail` string.
- Unexpected internal errors (500) return the thrown exception's `toString()` (class name + message) as `detail`, so the calling model can see the actual error instead of a generic message. The full stack trace is only written to the server log, never exposed.
- Error bodies are always served as `application/json` regardless of the failing request's negotiated/produces media type (e.g. a static `.css`/`.js` resource), and a client that aborts the connection (`ClientAbortException`, e.g. a cancelled static download) is answered with `204 No Content` instead of a 500.
