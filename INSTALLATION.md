# Installation

MiniChatGPT is a Spring Boot 3.5 application (Java 17) with a vanilla JS frontend served by the same process. Data is kept in an embedded H2 file database.

## Requirements

- An OpenAI API key - generate one for yourself [here](https://platform.openai.com/account/api-keys).
- Optional: an Anthropic API key, if you want to use Anthropic as a chat provider.
- Optional: `node` (only for `tools/synctool`)

Two ways to run it:

- **From a release package** (`minichatgpt-server-<version>.zip`): needs only a Java 17+ runtime (JRE, `java -version` shows 17.x or later). Section A.
- **From source** (Maven builds the jar): needs a JDK 17+ and Maven 3.9+ (`mvn -v`). Section B.

Both end with the same smoke test (section C).

## A. Run from a release package

### A1. Download

Releases are published as Maven artifacts on GitHub Packages (the GitHub release page itself has no attachments). GitHub Packages requires authentication even for public packages: use a GitHub token with the `read:packages` scope (a classic personal access token, or `gh auth token` if your `gh` login has that scope).

```bash
VERSION=0.1.1
mkdir minichatgpt-$VERSION && cd minichatgpt-$VERSION
curl -fL -H "Authorization: Bearer $GITHUB_TOKEN" -o release.zip \
  https://maven.pkg.github.com/stoerr/minichatgpt/net/stoerr/minichatgpt-server/$VERSION/minichatgpt-server-$VERSION.zip
unzip release.zip && rm release.zip
```

Alternatively download `minichatgpt-server-<version>.zip` manually from https://github.com/stoerr/minichatgpt/packages/3477516 (login required). The zip has no top-level directory, so unpack it into a directory of its own, as above.

The zip contains `target/minichatgpt-server-<version>-exec.jar`, `bin/` (`_spring_common.sh`, `start.sh`, `debug.sh`, `backupdata.sh`), `static/`, `minichatgpt.conf.example` and `README.txt`. Requires a Java 17+ runtime.

### A2. Configure and start

Follow section 3 (configuration), then:

```bash
cp minichatgpt.conf.example minichatgpt.conf   # set api_key in [openai], token in [auth] and [sync]
bin/start.sh start                              # background; PID and logs in this directory
```

Foreground: `java -jar target/minichatgpt-server-$VERSION-exec.jar`.

Upgrade: stop the server, unzip the new release over the directory (keep `minichatgpt.conf` and `data/`), start again. Flyway applies new migrations.

## B. Run from source

### B1. Get the code

```bash
git clone <repository-url> minichatgpt
cd minichatgpt
git checkout develop
```

### B2. Build

```bash
mvn package
```

This produces the executable jar `target/*-exec.jar`. All `bin/` scripts except `bin/springtestrun.sh` and `bin/debug.sh` `run` use this jar. `bin/run.sh` runs `mvn clean package` itself; the others need an existing jar.

Run the tests (optional):

```bash
mvn test
```

## 3. Configure (both paths)

The configuration file is the primary way to configure the server. Environment variables are optional overrides.

### 3.1 Configuration file

Create it from the example in the project (or package) root:

```bash
cp minichatgpt.conf.example minichatgpt.conf
```

Then set at least `api_key` in `[openai]`. The file is read at startup from `minichatgpt.conf` in the working directory, or from the path in `MINICHATGPT_CONF`. Keep it out of version control; it holds secrets.

Keys the server reads, with their environment overrides and defaults (an environment variable with a non-default value takes precedence over the file):

| File key | Environment override | Default | Description |
|---|---|---|---|
| `[auth] token` | `APP_TOKEN` | (empty) | Token for the UI and `/api` routes (`X-APP-TOKEN`) |
| `[sync] token` | `SYNC_TOKEN` | (empty) | Token for the file sync API (`X-Sync-Token`) |
| `[openai] api_key` | `OPENAI_API_KEY` | (empty) | OpenAI API key |
| `[openai] base_url` | `OPENAI_BASE_URL` | (empty) | OpenAI API base URL |
| `[openai] model` (or `chat_model`) | `OPENAI_CHAT_MODEL` | `gpt-4o-mini` | Main chat model |
| `[openai] reasoning_effort` | `OPENAI_REASONING_EFFORT` | (empty) | Reasoning effort, e.g. `low`, `medium`, `high` |
| `[openai] chat_api` | `OPENAI_CHAT_API` | `auto` | `auto`, `responses`, or `chat-completions` |
| `[openai] summarizer_model` | `OPENAI_SUMMARIZER_MODEL` | `gpt-4o-mini` | Document summarization model (OpenAI provider) |
| `[openai] search_model` | `OPENAI_SEARCH_MODEL` | `gpt-6-luna` | Web search model |
| `[openai] embedding_model` | `OPENAI_EMBEDDING_MODEL` | `text-embedding-3-small` | Embedding model |
| `[openai] transcription_model` | `OPENAI_TRANSCRIPTION_MODEL` | `gpt-4o-transcribe` | Speech-to-text model |
| `[openai] tts_model` | `OPENAI_TTS_MODEL` | `gpt-4o-mini-tts` | Text-to-speech model |
| `[openai] tts_voice` | `OPENAI_TTS_VOICE` | `alloy` | Text-to-speech voice |
| `[openai] tts_format` | `OPENAI_TTS_FORMAT` | `wav` | Text-to-speech audio format |
| `[general] provider` | `CHAT_PROVIDER` | `openai` | Chat provider: `openai` or `anthropic` |
| `[anthropic] api_key` | `ANTHROPIC_API_KEY` | (empty) | Anthropic API key (used when provider is `anthropic`) |
| `[anthropic] base_url` | `ANTHROPIC_BASE_URL` | `https://api.anthropic.com` | Anthropic API base URL |
| `[anthropic] chat_model` (or `model`) | `ANTHROPIC_CHAT_MODEL` | `claude-sonnet-5-5` | Anthropic chat model |
| `[anthropic] reasoning_effort` | `ANTHROPIC_REASONING_EFFORT` | (empty) | Anthropic reasoning effort |
| `[logging] chat` | `LOG_JSON_CHAT` | `false` | JSON log of chat model interactions |
| `[logging] advisor` | `LOG_JSON_ADVISOR` | `false` | JSON log of advisor interactions |
| `[logging] search` | `LOG_JSON_SEARCH` | `false` | JSON log of search interactions |
| `[logging] embedding` | `LOG_JSON_EMBEDDING` | `false` | JSON log of embedding interactions |

Other keys in the file are ignored.

### 3.2 Other environment variables (optional)

| Variable | Default | Purpose |
|---|---|---|
| `APP_DATA_PATH` | `./data` | Directory of the H2 database (`minichatgpt.mv.db`) |
| `APP_STATIC_DIR` | `./static` | Frontend directory |
| `MINICHATGPT_SERVER_MODEL_LOG_DIR` | (unset) | Directory for model request logs |
| `MINICHATGPT_SERVER_REQUEST_LOG_DIR` | (unset) | Directory for HTTP request logs |
| `JAVA_OPTS` | (unset) | Extra JVM options, read by the `bin/` scripts |
| `JAVA_BIN` | `java` | Java executable used by the `bin/` scripts |

The server listens on port **3010** (`application.yml`).

## 4. Start from source (B)

Pick one.

Foreground, packaged jar (needs `api_key`, `[auth] token` and `[sync] token` in `minichatgpt.conf`):

```bash
bin/run.sh                 # add --debug-model / --debug-requests for request logs
```

Background, managed by PID file (`minichatgpt.pid`, log in `logs/minichatgpt.log`):

```bash
bin/start.sh start         # also: stop | restart | status | run
```

Background with request/model logging enabled (`minichatgpt-debug.pid`, `logs/minichatgpt-debug.log`):

```bash
bin/debug.sh start         # also: stop | restart | status | run
```

Local development with test tokens (`test-token` / `sync-token`, Maven runs the app):

```bash
bin/springtestrun.sh
```

Run the packaged jar with test tokens (foreground):

```bash
bin/test.sh
```

## C. Smoke test (both paths)

With the server running (`bin/start.sh start`, or `bin/debug.sh start`, or `bin/springtestrun.sh`):

```bash
curl -fsS http://127.0.0.1:3010/api/health          # expect {"status":"ok"}
curl -s -o /dev/null -w "%{http_code}\n" http://127.0.0.1:3010/   # expect 200
```

Then open `http://127.0.0.1:3010`, enter the `APP_TOKEN` value, and confirm the chat page loads. Stop with `bin/start.sh stop`.

When testing from source with test tokens instead (no real key), `bin/test.sh` runs the packaged jar with `test-token` / `sync-token` (not included in the release zip).

## D. UI test (optional)

`src/test/java/net/stoerr/minichatgpt/ui/ChatUiIT.java` is a Playwright (Java) browser test: it creates a conversation, exchanges two messages with the real AI (asks for the capitals of France and Italy) and deletes the conversation. It needs the source checkout, a JDK and `OPENAI_API_KEY`. On first run Playwright downloads Chromium (~150 MB).

```bash
# temporary local server (random port, in-memory DB), key taken from the environment
mvn verify -Dit.test=ChatUiIT -Dtest=NONE -Dsurefire.failIfNoSpecifiedTests=false

# against an installed server (that server uses its own OpenAI key)
mvn verify -Dit.test=ChatUiIT -Dtest=NONE -Dsurefire.failIfNoSpecifiedTests=false \
  -Dui.baseUrl=http://127.0.0.1:3010 -Dui.appToken=<APP_TOKEN>
```

Add `-Dui.headed=true` to watch the browser. Plain `mvn test` does not run it; `mvn verify` runs it (skipped without `OPENAI_API_KEY`).

## 5. Data and backup

- The database is created and migrated automatically on startup by Flyway (`src/main/resources/db/migration`). No manual schema setup is needed.
- Database file: `data/minichatgpt.mv.db`. Stop the app before copying it.
- Back up with `bin/backupdata.sh [-f DATAFILE] [-b BACKUPDIR]`. The backup directory must already exist and be a git repository, because the script commits the copy.

## 6. Sync tool (optional)

```bash
cd tests/synctest
../../tools/synctool --help
```

## Troubleshooting

- `Executable Spring Boot jar not found`: run `mvn package` first.
- `Server already running`: check `bin/start.sh status`, or stop it with `bin/start.sh stop`.
- Port 3010 in use: stop the other process, or change `server.port` in `application.yml`.
- Settings not applied: check the file is named `minichatgpt.conf` in the directory you start from (or set `MINICHATGPT_CONF`), and that the key is in the section listed in 3.1.
- Logs: `logs/minichatgpt.log` (`start.sh`) or `logs/minichatgpt-debug.log` (`debug.sh`).
