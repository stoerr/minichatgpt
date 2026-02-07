# MiniChatGPT

FastAPI + SQLite chatbot with per-project knowledge, voice features, and a syncable document store. Frontend is vanilla JS + Bootstrap; backend uses OpenAI for chat, embeddings, and TTS (when configured).

## Features
- Projects & conversations: per-project chats with rename/move/delete/compact flows, search-agent toggle, and activity log
- Canvas workspace: per-conversation Markdown canvas with autosave, AI edit toggle, undo last AI edit, and dictation
- Retrieval & documents: text/Markdown uploads are chunked + embedded, with preview/chunk viewer/delete and auto-enabled search tool when docs exist
- Syncable doc store: REST `/files` + `tools/synctool` (md5 diff, rename-aware); UI uploads and sync share the same backing store
- Voice & speech: speech input, push-to-talk, Voice Mode overlay, Talk Mode (hands-free VAD + interruption), TTS toggle, custom speech prompt
- Auth & config: static UI token prompt, dedicated sync token, file size limits, and project ID copy-to-clipboard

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
