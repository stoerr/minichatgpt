#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" >/dev/null 2>&1 && pwd)
PROJECT_ROOT=$(cd -- "$SCRIPT_DIR/.." >/dev/null 2>&1 && pwd)
source "$SCRIPT_DIR/_spring_common.sh"

export APP_TOKEN="${APP_TOKEN:-test-token}"
export SYNC_TOKEN="${SYNC_TOKEN:-sync-token}"
export MINICHATGPT_SERVER_MODEL_LOG_DIR="${MINICHATGPT_SERVER_MODEL_LOG_DIR:-$PROJECT_ROOT/logs/model}"
mkdir -p "$MINICHATGPT_SERVER_MODEL_LOG_DIR"

spring_run_packaged_app "$@"
