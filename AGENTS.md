# Agent Guide for MiniChatGPT

This file is for autonomous coding agents. It captures how to run, build, test,
and modify this repo. If something conflicts with the codebase, follow the
codebase.

## Repo Map

- `src/main/java/`: primary Spring Boot + Spring AI backend
- `src/main/resources/`: `application.yml`, Flyway migrations, static/runtime resources
- `src/test/java/`: Spring Boot integration tests
- `static/`: vanilla JS + Bootstrap UI, plus in-browser voice tooling
- `migrationtool/`: standalone SQLite-to-H2 migration submodule
- `server/`: legacy FastAPI backend kept for reference/migration compatibility
- `python-bin/`: preserved Python launcher scripts for the legacy backend
- `tools/synctool`: Node CLI for syncing files with the REST API
- `data/`: embedded database files in dev
  - Spring app: `data/minichatgpt.mv.db`
  - legacy Python app: `data/chat.db`

## Build / Run / Lint / Test

### Spring application

- Build jar: `mvn package`
- Run tests: `mvn test`
- Run packaged app: `bin/run.sh`
- Background start/stop: `bin/start.sh`
- Debug launcher with request/model logs: `bin/debug.sh`
- Test-token launcher using packaged jar: `bin/test.sh`
- Maven-based dev launcher: `bin/springtestrun.sh`

Important:

- `bin/run.sh`, `bin/start.sh`, `bin/debug.sh`, and `bin/test.sh` expect a built
  executable jar under `target/*-exec.jar`
- only `bin/springtestrun.sh` is allowed to depend on `mvn` at runtime

### Legacy Python environment

Use this only when explicitly working on the old backend:

- Install deps: `uv sync`
- Dev server: `uv run python -m server.app`
- Legacy wrappers:
  - `python-bin/run.sh`
  - `python-bin/start.sh`
  - `python-bin/debug.sh`
  - `python-bin/test.sh`

### Sync tool

- Run from test fixture: `cd tests/synctest` then `../../tools/synctool --help`

## Config and Secrets

Primary Spring runtime config is environment-variable based.

Important variables:

- `OPENAI_API_KEY`
- `APP_TOKEN`
- `SYNC_TOKEN`
- `APP_DATA_PATH`
- `APP_STATIC_DIR`
- `MINICHATGPT_SERVER_MODEL_LOG_DIR`
- `MINICHATGPT_SERVER_REQUEST_LOG_DIR`

Notes:

- Do not commit secrets.
- `minichatgpt.conf` is legacy Python config, not the primary Spring config.
- API auth headers remain:
  - `X-APP-TOKEN` for UI/API routes
  - `X-Sync-Token` for `/files` sync API

## Code Style and Conventions

### Java (primary backend)

- Spring Boot 3.5 + Spring AI + Spring Data JPA + Flyway + H2
- Prefer constructor injection
- Keep controllers thin; push orchestration into services
- Keep repositories persistence-focused; do not hide business logic there
- Prefer records for DTOs and small typed payloads
- Avoid `Map<String, Object>` when the payload shape is known
- Reuse shared JSON infrastructure instead of creating ad hoc `ObjectMapper` instances
- Use `ResponseStatusException` sparingly and keep user-facing messages clear
- Flyway owns schema creation/evolution; do not reintroduce ad hoc runtime schema fixes

### Java package guidance

- `config`: Spring configuration and properties
- `auth`: auth filters/handlers
- `controller`: HTTP endpoints only
- `service`: application/domain orchestration
- `repository`: Spring Data repositories
- `model`: JPA entities and converters
- `mapper`: DTO mapping
- `ai`: Spring AI / OpenAI integration boundary

### Python (legacy backend)

Only follow these when intentionally changing `server/`:

- Python 3.11+
- Use type hints
- Prefer dataclasses for data containers
- Keep FastAPI handlers thin
- Use module loggers
- SQLite access is serialized with a `threading.Lock`

### JavaScript (static)

- Vanilla JS modules under `static/js/`
- Prefer small, focused modules
- Naming: camelCase for functions/vars, kebab-case for filenames
- DOM hooks: prefer `data-` attributes

### Formatting

- Java: follow existing style, 4-space indentation
- Python: black defaults
- JS/CSS/HTML: keep consistent with existing files; use Prettier if needed

## Testing Guidelines

- Prefer Spring Boot integration tests that exercise HTTP endpoints
- Keep tests deterministic by overriding AI-facing interfaces with test beans
- Verify auth failures and success paths where relevant
- For migration work, test against representative SQLite fixtures and existing H2 schema
- If modifying the legacy Python backend, use `uv run pytest` for the old test flow

## Docs and Feature Notes

- Feature docs live in `docs/` and `docs/features/`
- Update docs if you add or change API behavior
- Keep `README.md` Spring-first
- Keep `migrationtool/README.md` aligned with migration behavior

## Agentic Do/Don't

- Do not commit secrets.
- Do not change sync formats without updating `tools/synctool` and docs.
- Do not assume Python is the primary runtime; it is legacy now.
- When modifying API responses, update the relevant Java DTOs, mappers, tests, and docs.
- If you touch the migration flow, preserve exact IDs, timestamps, JSON payloads, and BLOB semantics.

## Quick Reference

- Build Spring app: `mvn package`
- Run Spring tests: `mvn test`
- Start Spring app: `bin/run.sh`
- Background Spring app: `bin/start.sh`
- Debug Spring app: `bin/debug.sh`
- Start with test tokens via Maven: `bin/springtestrun.sh`
- Legacy Python app: `python-bin/run.sh`
- Format JS: `npm exec prettier --write static/js`
