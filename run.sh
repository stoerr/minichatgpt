#!/usr/bin/env bash
set -euo pipefail

CACHE_DIR="${CACHE_DIR:-$PWD/.uv-cache}"
mkdir -p "$CACHE_DIR"

uv sync --extra dev --cache-dir "$CACHE_DIR"
uv run --cache-dir "$CACHE_DIR" -- python -m server.app
