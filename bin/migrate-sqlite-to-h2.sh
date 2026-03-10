#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" >/dev/null 2>&1 && pwd)
PROJECT_ROOT=$(cd -- "$SCRIPT_DIR/.." >/dev/null 2>&1 && pwd)

if [[ $# -lt 2 ]]; then
  echo "Usage: $0 <sqlite-db-path> <h2-db-base-path> [extra args...]"
  exit 1
fi

SQLITE_DB=$1
H2_DB=$2
shift 2

cd "$PROJECT_ROOT"

EXEC_ARGS=$(printf -- '--sqlite %q --h2 %q' "$SQLITE_DB" "$H2_DB")
for arg in "$@"; do
  EXEC_ARGS+=" $(printf '%q' "$arg")"
done

mvn -q -DskipTests install
mvn -q -f migrationtool/pom.xml exec:java "-Dexec.args=$EXEC_ARGS"
