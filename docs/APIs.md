# MiniChatGPT API Quick Reference

Unless noted, all endpoints require the `X-APP-TOKEN` header set to the configured access token. Sync endpoints use `X-Sync-Token` instead. Base URL defaults to `http://localhost:8000`.

## Health
- `GET /api/health` — simple `{ "status": "ok" }`, no auth.

## Conversations & Chat
- `GET /api/conversations?project_id={optional}` — list conversations (id, title, project, timestamps, search_agent_enabled).
- `GET /api/conversations/{conversation_id}` — full conversation detail with messages.
- `POST /api/chat` — body: `{ conversation_id?, project_id?, message, edit_from_index?, search_agent_enabled? }`; creates or continues a conversation, returns conversation detail + reply.
- `POST /api/conversations/{conversation_id}/rename` — body: `{ title }`.
- `POST /api/conversations/{conversation_id}/move` — body: `{ project_id }`; reassigns conversation.
- `POST /api/conversations/{conversation_id}/search-agent` — body: `{ enabled }`; toggles search agent flag.
- `POST /api/conversations/{conversation_id}/compact` — compacts history, returns refreshed conversation detail.
- `POST /api/conversations/{conversation_id}/interrupt` — body: `{ spoken_text }`; truncate or remove the last assistant message based on spoken portion.
- `DELETE /api/conversations/{conversation_id}` — remove conversation.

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
- Sync client: `X-Sync-Token: <sync_token>` (see `minichatgpt.conf` / env for value).
