# MiniChatGPT

FastAPI + SQLite chatbot with per-project knowledge, voice features, and a syncable document store. Frontend is vanilla JS + Bootstrap; backend uses OpenAI for chat, embeddings, and TTS (when configured).

## Features
- Projects & conversations: per-project chats with search-agent toggle, move/rename/compact flows, activity log
- Retrieval & documents: uploads (text/Markdown) chunked + embedded; preview, chunk viewer, delete; search tool auto-added when docs exist
- Syncable doc store: REST `/files` + `tools/synctool` (md5 diff, rename-aware) and UI uploads share the same store
- Voice & speech: push-to-talk, Voice Mode overlay, browser Web Speech API integration, TTS toggle (GPT-4o mini TTS)
- Auth & config: static UI token (prompt), dedicated sync token, file size limits, project ID copy-to-clipboard

<div align="center">
  <a href="docs/img/minichatgptscreenshot.png">
    <img src="docs/img/minichatgptscreenshot.png" alt="MiniChatGPT screenshot" width="50%">
  </a>
</div>

## Quickstart
```bash
uv sync          # install backend deps
uv run python -m server.app  # start dev server (APP_ENV=dev for hot reload)
```
Open http://127.0.0.1:8000 and provide `X-APP-TOKEN` from `minichatgpt.conf`.

## Configuration
`minichatgpt.conf` (see `minichatgpt.conf.example`):
- `[auth] password` UI/API token
- `[sync] token` and `max_file_bytes` for sync uploads
- `[openai] api_key`, model, TTS options

## Tests
```bash
UV_CACHE_DIR=.uv-cache uv run pytest
```

## Sync Tool
`tools/synctool` (Node, no deps) syncs local files via `/api/projects/{projectId}/files`.
```bash
cd tests/synctest
../../tools/synctool --help
```
Sample config: `tests/synctest/.minichatgpt.sync`.

## API Highlights
- Chat: `POST /api/chat` (`X-APP-TOKEN`)
- Projects: `GET/POST/PUT/DELETE /api/projects`
- Documents: `POST /api/projects/{id}/documents` (uploads to document store + sync list)
- Sync: `GET/POST/PUT/DELETE /api/projects/{id}/files` (`X-Sync-Token`)

## Notes
- Sync and UI document uploads share the same store; renames don’t re-upload content.
- Default project id: `default`.
