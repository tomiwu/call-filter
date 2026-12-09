#!/usr/bin/env bash
# CI job "build": compile everything and assemble the debug and release APKs of :phone (the only app).
set -euo pipefail
cd "$(dirname "$0")/../.."
./gradlew --no-daemon :core:assemble :screening:assembleDebug :phone:assembleDebug :phone:assembleRelease
