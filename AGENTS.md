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
- `tools/synctool`: Node CLI for syncing files with the REST API
- `data/`: embedded database files in dev, including `data/minichatgpt.mv.db`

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

### Sync tool

- Run from test fixture: `cd tests/synctest` then `../../tools/synctool --help`

## Config and Secrets

Primary Spring runtime config comes from `application.yml`, environment variables,
and `minichatgpt.conf`.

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

### JavaScript (static)

- Vanilla JS modules under `static/js/`
- Prefer small, focused modules
- Naming: camelCase for functions/vars, kebab-case for filenames
- DOM hooks: prefer `data-` attributes

### Formatting

- Java: follow existing style, 4-space indentation
- JS/CSS/HTML: keep consistent with existing files; use Prettier if needed

## Testing Guidelines

- Prefer Spring Boot integration tests that exercise HTTP endpoints
- Keep tests deterministic by overriding AI-facing interfaces with test beans
- Verify auth failures and success paths where relevant
- For migration work, test against representative SQLite fixtures and existing H2 schema

## Docs and Feature Notes

- Feature docs live in `docs/` and `docs/features/`
- Update docs if you add or change API behavior
- Keep `README.md` Spring-first
- Keep `migrationtool/README.md` aligned with migration behavior

## Agentic Do/Don't

- Do not commit secrets.
- Do not change sync formats without updating `tools/synctool` and docs.
- When modifying API responses, update the relevant Java DTOs, mappers, tests, and docs.
- If you touch the migration flow, preserve exact IDs, timestamps, JSON payloads, and BLOB semantics.

## Quick Reference

- Build Spring app: `mvn package`
- Run Spring tests: `mvn test`
- Start Spring app: `bin/run.sh`
- Background Spring app: `bin/start.sh`
- Debug Spring app: `bin/debug.sh`
- Start with test tokens via Maven: `bin/springtestrun.sh`
- Format JS: `npm exec prettier --write static/js`

<!-- BEGIN BEADS INTEGRATION v:1 profile:full hash:d4f96305 -->
## Issue Tracking with bd (beads)

**IMPORTANT**: This project uses **bd (beads)** for ALL issue tracking. Do NOT use markdown TODOs, task lists, or other tracking methods.

### Why bd?

- Dependency-aware: Track blockers and relationships between issues
- Git-friendly: Dolt-powered version control with native sync
- Agent-optimized: JSON output, ready work detection, discovered-from links
- Prevents duplicate tracking systems and confusion

### Quick Start

**Check for ready work:**

```bash
bd ready --json
```

**Create new issues:**

```bash
bd create "Issue title" --description="Detailed context" -t bug|feature|task -p 0-4 --json
bd create "Issue title" --description="What this issue is about" -p 1 --deps discovered-from:bd-123 --json
```

**Claim and update:**

```bash
bd update <id> --claim --json
bd update bd-42 --priority 1 --json
```

**Complete work:**

```bash
bd close bd-42 --reason "Completed" --json
```

### Issue Types

- `bug` - Something broken
- `feature` - New functionality
- `task` - Work item (tests, docs, refactoring)
- `epic` - Large feature with subtasks
- `chore` - Maintenance (dependencies, tooling)

### Priorities

- `0` - Critical (security, data loss, broken builds)
- `1` - High (major features, important bugs)
- `2` - Medium (default, nice-to-have)
- `3` - Low (polish, optimization)
- `4` - Backlog (future ideas)

### Workflow for AI Agents

1. **Check ready work**: `bd ready` shows unblocked issues
2. **Claim your task atomically**: `bd update <id> --claim`
3. **Work on it**: Implement, test, document
4. **Discover new work?** Create linked issue:
   - `bd create "Found bug" --description="Details about what was found" -p 1 --deps discovered-from:<parent-id>`
5. **Complete**: `bd close <id> --reason "Done"`

### Auto-Sync

bd automatically syncs via Dolt:

- Each write auto-commits to Dolt history
- Use `bd dolt push`/`bd dolt pull` for remote sync
- No manual export/import needed!

### Important Rules

- ✅ Use bd for ALL task tracking
- ✅ Always use `--json` flag for programmatic use
- ✅ Link discovered work with `discovered-from` dependencies
- ✅ Check `bd ready` before asking "what should I work on?"
- ❌ Do NOT create markdown TODO lists
- ❌ Do NOT use external issue trackers
- ❌ Do NOT duplicate tracking systems

For more details, see README.md and docs/QUICKSTART.md.

## Landing the Plane (Session Completion)

**When ending a work session**, you MUST complete ALL steps below. Work is NOT complete until `git push` succeeds.

**MANDATORY WORKFLOW:**

1. **File issues for remaining work** - Create issues for anything that needs follow-up
2. **Run quality gates** (if code changed) - Tests, linters, builds
3. **Update issue status** - Close finished work, update in-progress items
4. **PUSH TO REMOTE** - This is MANDATORY:
   ```bash
   git pull --rebase
   bd dolt push
   git push
   git status  # MUST show "up to date with origin"
   ```
5. **Clean up** - Clear stashes, prune remote branches
6. **Verify** - All changes committed AND pushed
7. **Hand off** - Provide context for next session

**CRITICAL RULES:**
- Work is NOT complete until `git push` succeeds
- NEVER stop before pushing - that leaves work stranded locally
- NEVER say "ready to push when you are" - YOU must push
- If push fails, resolve and retry until it succeeds

<!-- END BEADS INTEGRATION -->
