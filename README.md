# MiniChatGPT

Spring Boot + Spring AI chatbot with per-project knowledge, voice features, and a syncable document store. The frontend is still vanilla JS + Bootstrap. The main application now runs from `src/main/java` with H2, Flyway, Spring Data JPA, and OpenAI-backed Spring AI integrations.

## Features

- Projects & conversations: per-project chats with rename/move/delete/compact flows, search-agent toggle, and branching conversation history
- Canvas workspace: per-conversation Markdown canvas with autosave, AI edit toggle, undo last AI edit, and dictation
- Retrieval & documents: uploaded documents are chunked, embedded, searchable, and viewable by chunk
- Syncable doc store: REST `/files` API plus `tools/synctool` for md5-based file sync
- Voice & speech: transcription, push-to-talk, Talk Mode, and TTS
- Embedded database: H2 file database managed by Flyway inside the application

<div align="center">
  <a href="docs/img/minichatgptscreenshot.png">
    <img src="docs/img/minichatgptscreenshot.png" alt="MiniChatGPT screenshot" width="50%">
  </a>
</div>

## Quickstart

Build the executable jar:

```bash
mvn package
```

Run the packaged Spring app:

```bash
export OPENAI_API_KEY=...
export APP_TOKEN=...
export SYNC_TOKEN=...
bin/run.sh
```

Or run the development launcher that still uses Maven:

```bash
bin/springtestrun.sh
```

Open `http://127.0.0.1:8080`.

## Main Scripts

- `bin/run.sh`: run the packaged Spring Boot jar in the foreground
- `bin/start.sh`: start/stop/status/restart the packaged Spring Boot jar in the background
- `bin/debug.sh`: same as `start.sh`, but also enables request/model log directories
- `bin/test.sh`: start the packaged Spring Boot jar with `test-token` / `sync-token`
- `bin/springtestrun.sh`: Maven-based dev start with test tokens

These scripts expect a built jar under `target/*-exec.jar`. They do not use `mvn`, except for `bin/springtestrun.sh`.

## Configuration

The Spring app is configured through environment variables and `application.yml`.

Important settings:

- `OPENAI_API_KEY`
- `APP_TOKEN`
- `SYNC_TOKEN`
- `APP_DATA_PATH` for the H2 database directory
- `APP_STATIC_DIR` for the static frontend directory
- `MINICHATGPT_SERVER_MODEL_LOG_DIR`
- `MINICHATGPT_SERVER_REQUEST_LOG_DIR`

Default database location:

```text
data/minichatgpt.mv.db
```

## Tests

```bash
mvn test
```

## Migration from the Old SQLite Database

The legacy Python backend used SQLite. The Spring application uses H2.

Use the migration submodule to copy old data into the Spring database:

```bash
bin/migrate-sqlite-to-h2.sh data/chat.db data/minichatgpt --truncate-target
```

See [migrationtool/README.md](/Users/hans-peter.stoerr/dev/my/minichatgpt/migrationtool/README.md).

## Legacy Python Backend

The old FastAPI implementation is still in `server/`, and the old Python launcher scripts were moved to `python-bin/`.

Examples:

- `python-bin/run.sh`
- `python-bin/start.sh`
- `python-bin/debug.sh`
- `python-bin/test.sh`

That code is now legacy compatibility/reference code, not the primary runtime.

## Sync Tool

`tools/synctool` still syncs local files through the REST API.

```bash
cd tests/synctest
../../tools/synctool --help
```

## API Highlights

- Chat: `POST /api/chat` with `X-APP-TOKEN`
- Projects: `GET/POST/PUT/DELETE /api/projects`
- Documents: `POST /api/projects/{id}/documents`
- Sync files: `GET/POST/PUT/DELETE /api/projects/{id}/files` with `X-Sync-Token`
- Audio: `POST /api/transcribe` and `POST /api/tts`

## Notes

- Default project id: `default`
- Static frontend and API are served by the same Spring Boot process
- Flyway owns schema creation and evolution
