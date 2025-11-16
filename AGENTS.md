# Repository Guidelines

## Project Structure & Module Organization
- `server/` hosts the Python 3.13.7 backend: `app.py` exposes REST endpoints for chat history, `db.py` wraps the SQLite access layer, and `auth.py` enforces the single static password.
- `static/` contains the Bootstrap-based UI served directly by the backend (`index.html`, `styles.css`, and `js/` with vanilla JS helpers for API calls and rendering).
- `data/chat.db` is the SQLite file created on first run; migrations or schema tweaks belong in `server/schema.sql`.
- `tests/` mirrors the server package layout (e.g., `tests/test_api.py`) and includes integration fixtures hitting the REST interface.
- `/api/tts` (implemented in `server/app.py`) proxies GPT-4o mini TTS via `server/openai_client.py` and is toggled from the frontend TTS switch to read assistant replies aloud.
- Voice controls (push-to-talk button + Voice Mode overlay) live in `static/index.html`/`static/js/app.js`, stream audio through `/api/transcribe`, auto-submit chat messages, and force TTS playback while the overlay is active for hands-free replies.
- Talk Mode also resides in the frontend bundle and relies on the browser Web Speech API for local speech-boundary detection; it auto-sends transcripts, queues them when a reply is in flight, and pauses TTS playback the moment you start talking.

## Build, Test, and Development Commands
- `uv sync` – create or refresh the virtualenv declared in `pyproject.toml`.
- `uv run python -m server.app` – start the dev server with hot reload by exporting `APP_ENV=dev`.
- `uv run pytest` – execute unit and integration tests; pass `-k api` to focus on REST behavior.
- `npm exec prettier --write static/js` – optional helper when touching the frontend bundle.
- `bin/run.sh` – wraps `uv sync` (with `--extra dev`) and launches `server.app` while caching dependencies under `.uv-cache`.
- `bin/test.sh` – mirrors `bin/run.sh` setup but runs `pytest`, passing through any CLI args.
- `bin/start.sh` – manages background server lifecycle (`start|stop|restart|status|run`), writing logs to `logs/minichatgpt.log` and tracking the PID in `minichatgpt.pid`.
- `bin/hpsxsynctoionos.sh` – rsync helper that syncs the repo (respecting `.gitignore`) and `minichatgpt.conf` to `hps@hpsionos:minichatgpt/` once the example config exists.

## Coding Style & Naming Conventions
- Python uses `ruff` + `black` defaults (4-space indent, snake_case functions, `PascalCase` classes). Keep modules small and cohesive; prefer dataclasses for DTOs returned to the UI.
- Frontend JS sticks to ES Modules with camelCase functions and kebab-case filenames (e.g., `chat-panel.js`). Keep DOM hooks under a `data-` attribute namespace (`data-role="conversation-list"`).

## Testing Guidelines
- Pair each REST route with a pytest named `test_<route>_<behavior>`.
- Mock OpenAI calls via fixtures under `tests/fixtures/openai.py` and assert that transcripts hit SQLite.
- Aim for ~85% coverage, especially around persistence and password gatekeeping; run `uv run coverage run -m pytest` before large changes.

## Commit & Pull Request Guidelines
- Follow Conventional Commits (`feat: persist conversations`, `fix: sqlite schema migration`). Keep subject ≤72 chars and detail motivation in the body.
- PRs must describe changes, test evidence (`pytest` output), and note schema bumps. Include screenshots/GIFs when UI changes.

## Security & Configuration Tips
- Never commit `.env.local`; instead, document required vars: `APP_PASSWORD`, `OPENAI_API_KEY`, and optional `DATABASE_URL`.
- Review logs before merging to ensure no conversation snippets or API keys are left in debug output.
- `[openai]` supports `tts_voice` and `tts_format` (defaulting to `alloy`/`mp3`) for customizing GPT-4o mini TTS playback; both features require a valid API key.
