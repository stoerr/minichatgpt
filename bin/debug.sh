#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" >/dev/null 2>&1 && pwd)
PROJECT_ROOT=$(cd -- "$SCRIPT_DIR/.." >/dev/null 2>&1 && pwd)
CACHE_DIR="$PROJECT_ROOT/.uv-cache"
CONFIG_FILE="$PROJECT_ROOT/minichatgpt.conf"
PID_FILE="$PROJECT_ROOT/minichatgpt-debug.pid"
LOG_DIR="$PROJECT_ROOT/logs"
REQUEST_LOG_DIR="$LOG_DIR/requests"
LOG_FILE="$LOG_DIR/minichatgpt-debug.log"

usage() {
  cat <<USAGE
Usage: $0 {start|stop|restart|status|run}

Commands:
  start     Run the server in the background (PID tracked in $PID_FILE)
  stop      Stop the background server if running
  restart   Stop then start
  status    Show whether the background server is running
  run       Run interactively in the foreground
USAGE
}

ensure_config() {
  if [ ! -f "$CONFIG_FILE" ]; then
    echo "Configuration file not found at $CONFIG_FILE" >&2
    exit 1
  fi
}

ensure_env() {
  mkdir -p "$CACHE_DIR" "$LOG_DIR" "$REQUEST_LOG_DIR"
  cd "$PROJECT_ROOT"
  if ! uv sync --cache-dir "$CACHE_DIR"; then
    echo "Warning: uv sync failed (possibly offline). Continuing with existing venv." >&2
  fi
}

is_running() {
  if [ -f "$PID_FILE" ]; then
    local pid
    pid=$(cat "$PID_FILE")
    if [ -n "$pid" ] && ps -p "$pid" >/dev/null 2>&1; then
      return 0
    fi
  fi
  return 1
}

start_server() {
  if is_running; then
    echo "Server already running (PID $(cat "$PID_FILE"))"
    return 0
  fi
  ensure_env
  # Export REQUEST_LOG_DIR so the application writes per-request logs there
  export REQUEST_LOG_DIR="$REQUEST_LOG_DIR"
  if nohup REQUEST_LOG_DIR="$REQUEST_LOG_DIR" uv run --cache-dir "$CACHE_DIR" -- python -m server.app \
    >>"$LOG_FILE" 2>&1 & then
    echo $! > "$PID_FILE"
    echo "Server started with PID $(cat "$PID_FILE") (logs: $LOG_FILE, request logs: $REQUEST_LOG_DIR)"
  else
    echo "Failed to start server" >&2
    return 1
  fi
}

stop_server() {
  if ! [ -f "$PID_FILE" ]; then
    echo "No PID file found; server not running?"
    return 0
  fi
  local pid
  pid=$(cat "$PID_FILE")
  if [ -z "$pid" ]; then
    echo "PID file empty; removing"
    rm -f "$PID_FILE"
    return 0
  fi
  if ps -p "$pid" >/dev/null 2>&1; then
    echo "Stopping server PID $pid"
    kill "$pid"
    for _ in {1..10}; do
      if ! ps -p "$pid" >/dev/null 2>&1; then
        break
      fi
      sleep 1
    done
    if ps -p "$pid" >/dev/null 2>&1; then
      echo "Force killing PID $pid"
      kill -9 "$pid"
    fi
  else
    echo "Process $pid not running; removing stale PID file"
  fi
  rm -f "$PID_FILE"
}

status_server() {
  if is_running; then
    echo "Server running (PID $(cat "$PID_FILE"))"
  else
    echo "Server not running"
  fi
}

run_foreground() {
  ensure_env
  export REQUEST_LOG_DIR="$REQUEST_LOG_DIR"
  REQUEST_LOG_DIR="$REQUEST_LOG_DIR" uv run --cache-dir "$CACHE_DIR" -- python -m server.app
}

ensure_config

case "${1:-}" in
  start)
    start_server
    ;;
  stop)
    stop_server
    ;;
  restart)
    stop_server
    start_server
    ;;
  status)
    status_server
    ;;
  run)
    run_foreground
    ;;
  *)
    usage
    exit 1
    ;;
esac
