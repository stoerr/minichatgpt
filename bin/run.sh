#!/usr/bin/env bash
set -euo pipefail

usage() {
  echo "Usage: $0 [--debug-model]"
}

DEBUG_MODEL_REQUESTS=0

while [[ $# -gt 0 ]]; do
  case "$1" in
    --debug-model)
      DEBUG_MODEL_REQUESTS=1
      shift
      ;;
    -h|--help)
      usage
      exit 0
      ;;
    *)
      usage >&2
      exit 1
      ;;
  esac
done

SCRIPT_DIR=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" >/dev/null 2>&1 && pwd)
PROJECT_ROOT=$(cd -- "$SCRIPT_DIR/.." >/dev/null 2>&1 && pwd)
CACHE_DIR="${CACHE_DIR:-$PROJECT_ROOT/.uv-cache}"

mkdir -p "$CACHE_DIR"
cd "$PROJECT_ROOT"

if [[ $DEBUG_MODEL_REQUESTS -eq 1 ]]; then
  export MINICHATGPT_LOG_MODEL_REQUESTS=1
  echo "Model request logging enabled (JSON payloads)."
fi

uv sync --extra dev --cache-dir "$CACHE_DIR"
uv run --cache-dir "$CACHE_DIR" -- python -m server.app
