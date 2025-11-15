#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" >/dev/null 2>&1 && pwd)
PROJECT_ROOT=$(cd -- "$SCRIPT_DIR/.." >/dev/null 2>&1 && pwd)
CACHE_DIR="${CACHE_DIR:-$PROJECT_ROOT/.uv-cache}"

mkdir -p "$CACHE_DIR"
cd "$PROJECT_ROOT"

uv sync --extra dev --cache-dir "$CACHE_DIR"
uv run --cache-dir "$CACHE_DIR" -- python -m server.app
