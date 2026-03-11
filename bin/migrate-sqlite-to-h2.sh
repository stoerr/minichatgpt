#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" >/dev/null 2>&1 && pwd)
PROJECT_ROOT=$(cd -- "$SCRIPT_DIR/.." >/dev/null 2>&1 && pwd)
JAVA_BIN="${JAVA_BIN:-java}"

if [[ $# -lt 2 ]]; then
  echo "Usage: $0 <sqlite-db-path> <h2-db-base-path> [extra args...]"
  exit 1
fi

SQLITE_DB=$1
H2_DB=$2
shift 2

EXEC_JAR=""
for candidate in "$PROJECT_ROOT"/migrationtool/target/*-exec.jar; do
  if [[ -f "$candidate" ]]; then
    EXEC_JAR="$candidate"
    break
  fi
done

if [[ -z "$EXEC_JAR" ]]; then
  echo "Migration tool jar not found under $PROJECT_ROOT/migrationtool/target." >&2
  echo "Build it first on a machine with Maven, for example:" >&2
  echo "  mvn -q -f migrationtool/pom.xml -DskipTests package" >&2
  exit 1
fi

cd "$PROJECT_ROOT"
exec "$JAVA_BIN" -jar "$EXEC_JAR" --sqlite "$SQLITE_DB" --h2 "$H2_DB" "$@"
