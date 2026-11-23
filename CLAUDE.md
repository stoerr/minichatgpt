# CLAUDE.md

This file provides guidance to Claude Code when working in this repository.

Spring Boot 3.5 + Spring AI chatbot with per-project knowledge, voice features, and a syncable document store. Backend in Java (`src/main/java`), vanilla JS + Bootstrap frontend (`static/`).

## Commands

- Build jar: `mvn package`
- Tests: `mvn test` (Spring Boot integration tests, `src/test/java`)
- Run packaged app: `bin/run.sh` (needs `target/*-exec.jar` + `OPENAI_API_KEY`, `APP_TOKEN`, `SYNC_TOKEN`)
- Manage background app: `bin/start.sh` (start/stop/status/restart)
- Maven-based dev launcher: `bin/springtestrun.sh` (test tokens, no jar needed)
- Debug with request/model logs: `bin/debug.sh`
- Format JS: `npm exec prettier --write static/js`
- Sync tool: `cd tests/synctest && ../../tools/synctool --help`

## Architecture

- `net.stoerr.minichatgpt/` packages: `config`, `auth`, `controller` (HTTP only), `service` (orchestration), `repository` (Spring Data JPA), `model` (JPA entities/converters), `mapper` (DTOs), `dto` (records), `ai` (Spring AI/OpenAI boundary)
- H2 file DB (`data/minichatgpt.mv.db`) managed by Flyway (`src/main/resources/db/migration`) — don't reintroduce ad hoc runtime schema fixes
- Frontend: vanilla JS modules under `static/js/`, camelCase functions / kebab-case filenames, `data-` attribute DOM hooks
- Auth: `X-APP-TOKEN` for UI/API routes, `X-Sync-Token` for `/api/projects/{id}/files` sync API
- Config via env vars + `application.yml`; see `minichatgpt.conf`
- `migrationtool/` = standalone SQLite→H2 migration submodule; `tools/synctool` = Node sync CLI

## Conventions

- Java: constructor injection; thin controllers; records for DTOs; avoid `Map<String,Object>` when shape is known; reuse shared JSON infra, no ad hoc `ObjectMapper`; `ResponseStatusException` sparingly
- Update docs on change: `docs/Allfeatures.md` (features), `docs/DataModel.md` (data structures), `docs/APIs.md` (endpoints/formats), `docs/features/`
- Tests: prefer Spring Boot integration tests hitting HTTP endpoints; override AI-facing interfaces with test beans for determinism
- Commits: conventional (`feat:`, `fix:`, `refactor:`, `docs:`, `test:`, `chore:`) with beads refs like `fix(bd-a1b2): ...`; never force-push, never commit secrets

## Issue Tracking (bd / beads)

All issue tracking via `bd` (beads) — no markdown TODO lists or external trackers.

- Ready work: `bd ready --json`
- Create/claim/close: `bd create "title" -t bug|feature|task -p 0-4 --json`, `bd update <id> --claim`, `bd close <id> --reason "..."` (use `--json` everywhere)
- Link discovered work with `--deps discovered-from:<id>`

## Pushing (IMPORTANT)

The user has explicitly requested: **never push to any remote for this repo without explicit permission.** AGENTS.md's "must push" protocol does not apply — leave commits local and ask before any `git push`.

@.claude/rules/git-safety.md
@.claude/rules/security.md
