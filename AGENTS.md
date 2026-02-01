# Agent Guide for MiniChatGPT

This file is for autonomous coding agents. It captures how to run/build/test the
repo and the code conventions that matter here. If something conflicts with the
codebase, follow the codebase.

## Repo Map
- `server/`: FastAPI backend, SQLite persistence, config parsing, OpenAI clients.
- `static/`: vanilla JS + Bootstrap UI, plus in-browser voice tooling.
- `tests/`: pytest integration tests hitting the HTTP API.
- `tools/synctool`: Node CLI for syncing files with the REST API.
- `data/`: SQLite database file lives here in dev (`data/chat.db`).

## Build / Run / Lint / Test

### Python environment
- Install deps: `uv sync` (uses `pyproject.toml`).
- Dev server: `uv run python -m server.app`
  - Hot reload requires `APP_ENV=dev`.
- Alternate wrappers:
  - `bin/run.sh`: syncs deps (with dev extras) and launches server.
  - `bin/start.sh`: `start|stop|restart|status|run` for background server.

### Tests
- All tests: `uv run pytest`
- Single file: `uv run pytest tests/test_api.py`
- Single test by name: `uv run pytest -k test_chat_flow_creates_conversation`
- Coverage (optional): `uv run coverage run -m pytest`

### Lint / Format
- No dedicated lint script in repo; Python style is standard `black`/`ruff`.
- Frontend formatting (optional):
  - `npm exec prettier --write static/js`

### Sync tool
- Run from test fixture: `cd tests/synctest` then `../../tools/synctool --help`

## Config and Secrets
- Local config is `minichatgpt.conf`. Use `minichatgpt.conf.example` as a base.
- Do not commit `minichatgpt.conf` (contains auth token and OpenAI key).
- API auth headers:
  - `X-APP-TOKEN` for UI/API routes.
  - `X-Sync-Token` for `/files` sync API.

## Code Style and Conventions

### Python (server)
- Python 3.11+ (tests run under 3.13 in this repo).
- Use type hints (PEP 604 unions like `str | None` are common).
- Prefer dataclasses for data containers (`server/database.py`).
- Pydantic models live in `server/schemas.py`.
- Keep FastAPI handlers thin; push persistence logic to `Database` methods.
- Error handling: raise `HTTPException` with clear `detail` strings.
- Logging: use module logger (`logging.getLogger(__name__)`).
- SQLite access is serialized with a `threading.Lock` in `Database`.

### Imports
- Follow stdlib, third-party, local grouping with blank lines.
- Use `from __future__ import annotations` at top of new Python files.
- Prefer explicit imports over `import *`.

### Naming
- Python functions/vars: `snake_case`.
- Classes: `PascalCase`.
- Constants: `UPPER_SNAKE_CASE`.
- FastAPI paths use kebab-free URL segments (`/api/projects/{id}` etc.).

### API and Schema patterns
- `server/schemas.py` defines request/response bodies; use `Field` for bounds.
- Return `List[Model]` for list endpoints; serialize with helper functions in
  `server/app.py`.
- Default project id is `DEFAULT_PROJECT_ID` (from `server/database.py`).

### Error handling and validation
- Validate user input early (e.g., empty names -> 400).
- Use `secrets.compare_digest` for token checks (`server/auth.py`).
- Keep exception messages user-facing but not leaking secrets.

### JavaScript (static)
- Vanilla JS modules under `static/js/`.
- Prefer small, focused modules (`api-client.js`, `state.js`, etc.).
- Naming: camelCase for functions/vars, kebab-case for filenames.
- DOM hooks: prefer `data-` attributes.

### Formatting
- Python: black defaults, 4-space indentation.
- JS/CSS/HTML: keep consistent with existing files; use Prettier if needed.

## Testing Guidelines
- Prefer integration-style tests that exercise HTTP endpoints (FastAPI TestClient).
- Use fixtures in `tests/conftest.py` to override model dependencies.
- Verify auth failures and success paths where relevant.
- Keep tests deterministic (stub OpenAI calls and time-sensitive behavior).

## Docs and Feature Notes
- Feature docs live in `docs/` and `docs/features/`.
- Update docs if you add or change API behavior.

## Cursor / Copilot Rules
- No `.cursor/rules/`, `.cursorrules`, or `.github/copilot-instructions.md` were
  found in this repo at the time of writing.

## Agentic Do/Don't
- Do not commit secrets or the local config file.
- Do not change sync formats without updating `tools/synctool` and docs.
- When modifying API responses, update `server/schemas.py` and tests.

## Quick Reference
- Start server: `uv run python -m server.app`
- Run tests: `uv run pytest`
- Run single test: `uv run pytest -k test_name`
- Format JS: `npm exec prettier --write static/js`
