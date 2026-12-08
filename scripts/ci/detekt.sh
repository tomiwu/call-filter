#!/usr/bin/env bash
# Runs detekt on our code only: core, screening (when it exists) and app. phone/ is upstream code and is not scanned.
# With one argument it scans that input instead (comma-separated paths). lint.sh uses it for the gate fixture.
set -euo pipefail
cd "$(dirname "$0")/../.."
source scripts/tools.sh
./gradlew --no-daemon :detekt-rules:jar
DETEKT_PLUGIN="detekt-rules/build/libs/detekt-rules.jar"

run_detekt() {
  java -jar "$DETEKT_JAR" \
    --plugins "$DETEKT_PLUGIN" \
    --config config/detekt.yml \
    --build-upon-default-config \
    --input "$1" \
    --excludes "**/build/**,phone/**"
}

if [[ $# -ge 1 ]]; then
  run_detekt "$1"
  exit 0
fi
inputs=()
for module in core screening app; do
  if [[ -d "$module/src" ]]; then
    inputs+=("$module/src")
  fi
done
run_detekt "$(IFS=,; echo "${inputs[*]}")"
