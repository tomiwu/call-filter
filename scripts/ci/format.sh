#!/usr/bin/env bash
# CI job "format": ktlint check. It skips phone/src (upstream code, GPL-3.0). Fix with: scripts/ci/format.sh --fix
set -euo pipefail
cd "$(dirname "$0")/../.."
source scripts/tools.sh
if [[ "${1:-}" == "--fix" ]]; then
  "$KTLINT" --format "**/*.kt" "**/*.kts" "!**/build/**" "!phone/src/**"
else
  "$KTLINT" "**/*.kt" "**/*.kts" "!**/build/**" "!phone/src/**"
fi
