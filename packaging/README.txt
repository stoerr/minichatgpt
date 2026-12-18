MiniChatGPT Server - release package
====================================

Contents
  target/minichatgpt-server-<version>-exec.jar  Spring Boot executable jar
  static/                                       Web UI (vanilla JS + Bootstrap)
  bin/_spring_common.sh                         shared helpers (sourced)
  bin/start.sh                                  start/stop/status/restart in background
  bin/debug.sh                                  start with request/model logs
  bin/backupdata.sh                             backup of the data directory
  minichatgpt.conf.example                      config template

Requirements
  Java 17 or newer on PATH (or JAVA_HOME set)

Setup
  1. Unzip the archive; run all commands from the unzipped directory.
  2. cp minichatgpt.conf.example minichatgpt.conf and adjust it.
  3. Set the secrets as environment variables:
       export OPENAI_API_KEY=...
       export APP_TOKEN=...      (token for the web UI / API)
       export SYNC_TOKEN=...     (token for the file sync API)

Run
  bin/start.sh start            run in background (logs/ and PID file in this directory)
  bin/start.sh status
  bin/start.sh stop
  bin/debug.sh start            run in background with request/model logging
  java -jar target/minichatgpt-server-<version>-exec.jar    run in foreground

Data
  The H2 database is created in data/ on first start (schema via Flyway).
  Use bin/backupdata.sh before upgrading.

Upgrade
  Stop the server, unzip the new release over this directory (keep
  minichatgpt.conf and data/), start again. Flyway applies new migrations.
