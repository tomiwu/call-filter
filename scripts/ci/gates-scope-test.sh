#!/usr/bin/env bash
# Proves that the format and detekt gates apply to our code only.
# 1. A ktlint and detekt violation in phone/ (upstream code) must NOT fail the gates.
# 2. The same violation in core/ must fail both gates.
# The temp files are removed on every exit path.
set -euo pipefail
cd "$(dirname "$0")/../.."

PHONE_FILE="phone/src/main/kotlin/org/fossify/phone/ZzGateScopeViolation.kt"
CORE_FILE="core/src/main/kotlin/io/github/tomiwu/callfilter/core/ZzGateScopeViolation.kt"

cleanup() {
  rm -f "$PHONE_FILE" "$CORE_FILE"
}
trap cleanup EXIT

# Writes a file with a ktlint violation (extra spaces) and a detekt violation (var in core).
write_violation() {
  local file="$1" package="$2"
  mkdir -p "$(dirname "$file")"
  printf 'package %s\n\nobject ZzGateScopeViolation {\n    var counter   =   1\n}\n' "$package" >"$file"
}

# Runs one gate and prints its result. Prints the exit code only.
status_of() {
  local status=0
  "$@" >/tmp/gates-scope.out 2>&1 || status=$?
  echo "$status"
}

fail() {
  echo "gates-scope-test: $1" >&2
  tail -n 20 /tmp/gates-scope.out >&2 || true
  exit 1
}

echo "gates-scope-test: violation in phone/ must pass the gates"
write_violation "$PHONE_FILE" "org.fossify.phone"
[[ "$(status_of scripts/ci/format.sh)" == "0" ]] || fail "format gate fails on a violation in phone/"
[[ "$(status_of scripts/ci/detekt.sh)" == "0" ]] || fail "detekt gate fails on a violation in phone/"
rm -f "$PHONE_FILE"

echo "gates-scope-test: violation in core/ must fail the gates"
write_violation "$CORE_FILE" "io.github.tomiwu.callfilter.core"
[[ "$(status_of scripts/ci/format.sh)" != "0" ]] || fail "format gate passes on a violation in core/"
[[ "$(status_of scripts/ci/detekt.sh)" != "0" ]] || fail "detekt gate passes on a violation in core/"
rm -f "$CORE_FILE"

echo "gates-scope-test: ok"
