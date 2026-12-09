#!/usr/bin/env bash
# Downloads vosk-model-small-pl-0.22 into phone/src/main/assets (git-ignored) and checks the pinned SHA-256.
# Run it once before a local :phone build that must listen. CI and unit tests never run it.
set -euo pipefail
cd "$(dirname "$0")/.."
exec python3 -I scripts/vosk_model.py "$@"
