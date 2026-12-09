#!/usr/bin/env bash
# CI job "lint": detekt (our code only), the scope and patches checks for the fork, and Android lint.
# Android lint runs on :screening and :app (warnings are errors) and on :phone (upstream baseline phone/lint-baseline.xml).
set -euo pipefail
cd "$(dirname "$0")/../.."
scripts/ci/detekt.sh
echo "Checking detekt fails on intentional violation fixture..."
set +e
scripts/ci/detekt.sh "lint-gate-fixture/core/src" >/tmp/detekt-gate.out 2>&1
gate_status=$?
set -e
if [[ "$gate_status" -eq 0 ]]; then
  echo "detekt must fail on lint-gate-fixture (intentional var in core)" >&2
  exit 1
fi
scripts/ci/patches-check.sh
scripts/ci/gates-scope-test.sh
if [[ "${SKIP_ANDROID:-0}" != "1" ]]; then
  ./gradlew --no-daemon :screening:lintDebug :app:lintDebug :phone:lintDebug
fi
