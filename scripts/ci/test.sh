#!/usr/bin/env bash
# CI job "test": JUnit tests for all modules, and the tests of the repo scripts (scripts/ and scripts/ml/).
set -euo pipefail
cd "$(dirname "$0")/../.."
python3 -m unittest discover --start-directory scripts --pattern "test_*.py"
python3 -m unittest discover --start-directory scripts/ml --pattern "test_*.py"
if [[ "${SKIP_ANDROID:-0}" == "1" ]]; then
  ./gradlew --no-daemon :core:test :detekt-rules:test
else
  ./gradlew --no-daemon test
fi
