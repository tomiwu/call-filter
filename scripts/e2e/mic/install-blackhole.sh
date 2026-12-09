#!/bin/bash
# One-time set-up of the BlackHole real-mic path on a Mac (see docs/E2E.md).
# Installs the BlackHole 2ch virtual audio driver with Homebrew and builds the cfaudio helper.
# The repo holds no driver binary. Homebrew downloads the driver and asks for your password.
# Usage: scripts/e2e/mic/install-blackhole.sh
set -eu
HERE="$(cd "$(dirname "$0")" && pwd)"
NAME="${BLACKHOLE_NAME:-BlackHole 2ch}"
[ "$(uname -s)" = Darwin ] || { echo "install-blackhole: macOS only." >&2; exit 2; }
command -v swiftc >/dev/null || { echo "install-blackhole: swiftc not found. Run: xcode-select --install" >&2; exit 2; }
mkdir -p "$HERE/.build"
swiftc -O "$HERE/cfaudio.swift" -o "$HERE/.build/cfaudio"
echo "built $HERE/.build/cfaudio"
if "$HERE/.build/cfaudio" list | awk -F'\t' -v n="$NAME" '$2 == n { found = 1 } END { exit !found }'; then
  echo "'$NAME' is already installed."
  exit 0
fi
command -v brew >/dev/null || { echo "install-blackhole: Homebrew not found (https://brew.sh)." >&2; exit 2; }
brew install --cask blackhole-2ch
echo "Installed. If '$NAME' is not in the input list yet, log out and in (or restart coreaudiod), then run this script again to check."
