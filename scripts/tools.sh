#!/usr/bin/env bash
# Downloads the pinned lint and format tools into .tools/ and checks the SHA-256.
# Source this file. It sets KTLINT and DETEKT_JAR.
set -euo pipefail

KTLINT_VERSION="1.8.0"
KTLINT_SHA256="a3fd620207d5c40da6ca789b95e7f823c54e854b7fade7f613e91096a3706d75"
DETEKT_VERSION="1.23.8"
DETEKT_SHA256="2ce2ff952e150baf28a29cda70a363b0340b3e81a55f43e51ec5edffc3d066c1"

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
TOOLS="$ROOT/.tools"
mkdir -p "$TOOLS"

fetch() {
  local url="$1" out="$2" sha="$3"
  if [[ ! -f "$out" ]] || ! echo "$sha  $out" | sha256sum --check --status; then
    curl --fail --silent --show-error --location --retry 3 --output "$out.tmp" "$url"
    echo "$sha  $out.tmp" | sha256sum --check --status || { echo "Checksum failed for $url" >&2; rm -f "$out.tmp"; exit 1; }
    mv "$out.tmp" "$out"
  fi
}

KTLINT="$TOOLS/ktlint-$KTLINT_VERSION"
fetch "https://github.com/pinterest/ktlint/releases/download/$KTLINT_VERSION/ktlint" "$KTLINT" "$KTLINT_SHA256"
chmod +x "$KTLINT"

DETEKT_JAR="$TOOLS/detekt-cli-$DETEKT_VERSION-all.jar"
fetch "https://github.com/detekt/detekt/releases/download/v$DETEKT_VERSION/detekt-cli-$DETEKT_VERSION-all.jar" "$DETEKT_JAR" "$DETEKT_SHA256"

export KTLINT DETEKT_JAR
