#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" >/dev/null 2>&1 && pwd)
PROJECT_ROOT=$(cd -- "$SCRIPT_DIR/.." >/dev/null 2>&1 && pwd)

cd "$PROJECT_ROOT"

export APP_TOKEN=test-token
export SYNC_TOKEN=sync-token
export MINICHATGPT_SERVER_MODEL_LOG_DIR="${MINICHATGPT_SERVER_MODEL_LOG_DIR:-$PROJECT_ROOT/logs/model}"

mvn spring-boot:run
