#!/usr/bin/env bash
# Runs the same checks as CI, in the same order: format, lint, build, test, crap.
# Run it before each commit. It stops at the first failure.
# SKIP_ANDROID=1 runs only the checks that need no Android SDK (for a box without the SDK).
# CI never sets SKIP_ANDROID.
set -euo pipefail
cd "$(dirname "$0")/.."
for job in format lint build test crap; do
  if [[ "$job" == "build" && "${SKIP_ANDROID:-0}" == "1" ]]; then
    echo "== build (core only, SKIP_ANDROID=1) =="
    ./gradlew --no-daemon :core:assemble
    continue
  fi
  echo "== $job =="
  "scripts/ci/$job.sh"
done
echo "All checks passed."
