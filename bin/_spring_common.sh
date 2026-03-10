#!/usr/bin/env bash
set -euo pipefail

spring_script_dir() {
  cd -- "$(dirname -- "${BASH_SOURCE[1]}")" >/dev/null 2>&1 && pwd
}

spring_project_root() {
  cd -- "$(spring_script_dir)/.." >/dev/null 2>&1 && pwd
}

spring_exec_jar() {
  local project_root=${1:?project root required}
  local jar
  for jar in "$project_root"/target/*-exec.jar; do
    if [ -f "$jar" ]; then
      printf '%s\n' "$jar"
      return 0
    fi
  done
  echo "Executable Spring Boot jar not found under $project_root/target." >&2
  echo "Build the app first on a machine with Maven, for example: mvn package" >&2
  return 1
}

spring_java_bin() {
  printf '%s\n' "${JAVA_BIN:-java}"
}

spring_prepare_common_env() {
  local project_root=${1:?project root required}
  export APP_DATA_PATH="${APP_DATA_PATH:-$project_root/data}"
  export APP_STATIC_DIR="${APP_STATIC_DIR:-$project_root/static}"
}

spring_run_packaged_app() {
  local project_root
  project_root=$(spring_project_root)
  local jar
  jar=$(spring_exec_jar "$project_root")
  spring_prepare_common_env "$project_root"
  cd "$project_root"
  exec "$(spring_java_bin)" ${JAVA_OPTS:-} -jar "$jar" "$@"
}
