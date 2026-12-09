#!/usr/bin/env bash
# CI job "build": compile everything and assemble the debug APK.
set -euo pipefail
cd "$(dirname "$0")/../.."
./gradlew --no-daemon :core:assemble :screening:assembleDebug :app:assembleDebug :phone:assembleDebug
