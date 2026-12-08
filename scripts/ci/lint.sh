#!/usr/bin/env bash
# CI job "lint": detekt (coding standards) and Android lint (warnings are errors).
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
run_detekt "core/src,app/src"
echo "Checking detekt fails on intentional violation fixture..."
set +e
run_detekt "lint-gate-fixture/core/src" >/tmp/detekt-gate.out 2>&1
gate_status=$?
set -e
if [[ "$gate_status" -eq 0 ]]; then
  echo "detekt must fail on lint-gate-fixture (intentional var in core)" >&2
  exit 1
fi
if [[ "${SKIP_ANDROID:-0}" != "1" ]]; then
  ./gradlew --no-daemon :app:lintDebug
fi