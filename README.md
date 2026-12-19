# MiniChatGPT

MiniChatGPT is a small single-user chat with the AI app that needs very few resources. It runs on small cloud VMs and 
even on a Raspberry Pi 2.

MiniChatGPT uses the OpenAI API for the AI work, but nothing is stored at OpenAI. Chats, projects, documents and 
everything else live locally in an embedded H2 database on your machine / server.

It is also my experimentation bed for AI features: sub-agents with web access, RAG, memory, and watchers that observe 
the conversation and give two cents on it, and more to come.

## Features

- Projects & conversations: per-project chats with rename/move/delete/compact flows, search-agent toggle, and branching conversation history
- Canvas workspace: per-conversation Markdown canvas with autosave, AI edit toggle, undo last AI edit, and dictation
- Retrieval & documents: uploaded documents are chunked, embedded, searchable, and viewable by chunk
- Search-agent: a sub-agent that can search the web and summarize results for you
- Memory: lets the AI store and retrieve information across conversations, project-specific or global, with a simple UI to view and edit the memory
- Watchers:  sub-agents that that observe aspects of the conversation and give its two cents
- Syncable doc store: REST `/files` API plus `tools/synctool` for md5-based file sync
- Voice & speech: transcription, push-to-talk, Talk Mode, and TTS

<div align="center">
  <a href="docs/img/minichatgptscreenshot.png">
    <img src="docs/img/minichatgptscreenshot.png" alt="MiniChatGPT screenshot" width="50%">
  </a>
</div>

## Quickstart

See [INSTALLATION.md](INSTALLATION.md) for full setup, configuration, and start options.

Build the executable jar:

```bash
mvn package
```

Run the packaged Spring app:

```bash
cp minichatgpt.conf.example minichatgpt.conf   # set api_key, [auth] token, [sync] token
bin/run.sh
```

Or run the development launcher that still uses Maven:

```bash
bin/springtestrun.sh
```

Open `http://127.0.0.1:3010`.

## Main Scripts

- `bin/run.sh`: run the packaged Spring Boot jar in the foreground
- `bin/start.sh`: start/stop/status/restart the packaged Spring Boot jar in the background
- `bin/debug.sh`: same as `start.sh`, but also enables request/model log directories
- `bin/test.sh`: start the packaged Spring Boot jar with `test-token` / `sync-token`
- `bin/springtestrun.sh`: Maven-based dev start with test tokens

These scripts expect a built jar under `target/*-exec.jar`. They do not use `mvn`, except for `bin/springtestrun.sh`.

## Configuration

The configuration file `minichatgpt.conf` is the primary way to configure the app. Create it from `minichatgpt.conf.example`. [INSTALLATION.md](INSTALLATION.md#3-configure-both-paths) lists every key with its environment override and default. Environment variables are optional overrides; you normally do not need them.

Minimal file:

```ini
[auth]
token = <token for the UI and /api>

[sync]
token = <token for the file sync API>

[openai]
api_key = <your OpenAI API key>
```

For Astra with application tools, set `model = gpt-6-astra` and `reasoning_effort = high` in `[openai]`; the default `chat_api = auto` selects the Responses API for it. See [Responses API configuration and behavior](docs/features/responses-api.md).

## Technology

- Java 17, Spring Boot 3.5, Spring AI (OpenAI; Anthropic optional as chat provider)
- H2 embedded file database, Flyway migrations, Spring Data JPA
- Frontend: vanilla JS modules with Bootstrap, served by the same Spring Boot process
- Maven build; `tools/synctool` is a Node.js sync CLI

## Tests

```bash
mvn test
```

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

## Data

- Database file: `data/minichatgpt.mv.db` (default; set `APP_DATA_PATH` to change the directory). Stop the app before copying it.
- Flyway creates and migrates the schema on startup (`src/main/resources/db/migration`).
- Backup: `bin/backupdata.sh` (see [INSTALLATION.md](INSTALLATION.md#5-data-and-backup)).

## Notes

- Default project id: `default`
- Static frontend and API are served by the same Spring Boot process
- Flyway owns schema creation and evolution
