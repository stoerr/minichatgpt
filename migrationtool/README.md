# SQLite to H2 Migration Tool

This submodule provides a one-off offline migration tool for copying MiniChatGPT
data from the legacy SQLite database used by the Python backend into the H2
database used by the Spring application.

It is intentionally isolated from the main runtime. The Spring application does
not call this code.

## Scope

The tool:

- reads an existing SQLite database
- writes into an existing H2 database
- assumes the H2 schema already exists
- preserves primary keys, timestamps, JSON payloads, and file BLOBs
- resets the H2 `messages.id` identity after import
- validates the migrated result

The tool does not:

- run Flyway
- create the H2 schema
- perform incremental sync
- migrate broken legacy rows that violate referential integrity

## Assumptions

Before running the tool:

1. The old Python app has already created the SQLite database.
2. The Spring app has already been started at least once and created the H2 database.
3. No application is writing to either database during migration.

If the target H2 database already contains data, use `--truncate-target`.

## What gets migrated

Tables are copied in this order:

1. `projects`
2. `conversations`
3. `messages`
4. `kb_files`
5. `documents`
6. `document_chunks`

## Legacy SQLite compatibility

The tool supports older SQLite schemas from the Python app:

- missing `messages.tool_calls`
- missing `messages.tool_call_id`
- missing `messages.name`
- missing optional conversation fields such as project/canvas/search columns

When those message tool columns do not exist physically, the tool extracts:

- `tool_calls`
- `tool_call_id`
- `name`

from the old `messages.metadata` JSON, matching the Python backend behavior.

## Broken source rows

Some legacy SQLite files may contain orphan rows, especially `messages` whose
`conversation_id` no longer exists in `conversations`.

Those rows are skipped instead of causing the migration to fail. The JSON report
includes them in `skippedCounts`.

Currently the tool explicitly reports skipped orphan `messages`.

## Build

From the repo root:

```bash
mvn -q -DskipTests install
mvn -q -f migrationtool/pom.xml -DskipTests package
```

The first command installs the reusable main-project jar that this submodule
depends on.

## Run

Preferred wrapper:

```bash
bin/migrate-sqlite-to-h2.sh <sqlite-db-path> <h2-db-base-path> [extra args...]
```

Direct jar invocation:

```bash
java -jar migrationtool/target/minichatgpt-migrationtool-0.1.0-SNAPSHOT-exec.jar \
  --sqlite <sqlite-db-path> --h2 <h2-db-base-path>
```

Example:

```bash
bin/migrate-sqlite-to-h2.sh data/chat.db data/minichatgpt --truncate-target --report logs/migration.json
```

## Arguments

- `--sqlite <path>`: source SQLite database file
- `--h2 <path>`: target H2 database base path, without the `.mv.db` suffix
- `--truncate-target`: clear migrated tables in H2 before import
- `--report <path>`: write the JSON migration report to a file

## Target database path

For H2 URLs of the form:

```text
jdbc:h2:file:/path/to/data/minichatgpt
```

pass this as `--h2`:

```text
/path/to/data/minichatgpt
```

Do not pass the `.mv.db` filename.

## Report format

On success the tool prints a JSON report to stdout. With `--report`, the same
JSON is also written to a file.

The report contains:

- `sqlitePath`
- `h2Path`
- `migratedCounts`
- `skippedCounts`
- `nextMessageId`
- `status`

## Failure modes

The tool fails if:

- the SQLite source file or H2 target schema is missing
- the target H2 database is not empty enough and `--truncate-target` is not used
- required target tables/columns are missing
- migrated data violates target referential integrity

## Notes

- The tool is JDBC-based on purpose. It does not use JPA for copying data.
- The main project now publishes a reusable `plain` jar for this submodule and a
  separate executable Spring Boot jar.
- The wrapper script does not use Maven at runtime; it runs the packaged migration jar directly.
