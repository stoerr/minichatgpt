#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" >/dev/null 2>&1 && pwd)
PROJECT_ROOT=$(cd -- "$SCRIPT_DIR/.." >/dev/null 2>&1 && pwd)
source "$SCRIPT_DIR/_spring_common.sh"

usage() {
  echo "Usage: $0 [--debug-model] [--debug-requests] [app args...]"
}

DEBUG_MODEL_REQUESTS=0
DEBUG_REQUESTS=0

while [[ $# -gt 0 ]]; do
  case "$1" in
    --debug-model)
      DEBUG_MODEL_REQUESTS=1
      shift
      ;;
    --debug-requests)
      DEBUG_REQUESTS=1
      shift
      ;;
    -h|--help)
      usage
      exit 0
      ;;
    *) break ;;
  esac
done

mvn clean package || exit 1

if [[ $DEBUG_MODEL_REQUESTS -eq 1 ]]; then
  export MINICHATGPT_SERVER_MODEL_LOG_DIR="${MINICHATGPT_SERVER_MODEL_LOG_DIR:-$PROJECT_ROOT/logs/model}"
  mkdir -p "$MINICHATGPT_SERVER_MODEL_LOG_DIR"
  echo "Model request logging enabled: $MINICHATGPT_SERVER_MODEL_LOG_DIR"
fi

if [[ $DEBUG_REQUESTS -eq 1 ]]; then
  export MINICHATGPT_SERVER_REQUEST_LOG_DIR="${MINICHATGPT_SERVER_REQUEST_LOG_DIR:-$PROJECT_ROOT/logs/requests}"
  mkdir -p "$MINICHATGPT_SERVER_REQUEST_LOG_DIR"
  echo "Request logging enabled: $MINICHATGPT_SERVER_REQUEST_LOG_DIR"
fi

spring_run_packaged_app "$@"
