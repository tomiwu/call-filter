#!/usr/bin/env bash
# CI job "format": ktlint check. Fix with: scripts/ci/format.sh --fix
set -euo pipefail
cd "$(dirname "$0")/../.."
source scripts/tools.sh
if [[ "${1:-}" == "--fix" ]]; then
  "$KTLINT" --format "**/*.kt" "**/*.kts" "!**/build/**"
else
  "$KTLINT" "**/*.kt" "**/*.kts" "!**/build/**"
fi
