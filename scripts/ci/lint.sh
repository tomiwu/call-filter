#!/usr/bin/env bash
# CI job "lint": detekt (coding standards) and Android lint (warnings are errors).
set -euo pipefail
cd "$(dirname "$0")/../.."
source scripts/tools.sh
java -jar "$DETEKT_JAR" \
  --config config/detekt.yml \
  --build-upon-default-config \
  --input core/src,app/src \
  --excludes "**/build/**"
if [[ "${SKIP_ANDROID:-0}" != "1" ]]; then
  ./gradlew --no-daemon :app:lintDebug
fi
