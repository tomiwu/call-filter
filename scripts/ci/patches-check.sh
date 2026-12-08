#!/usr/bin/env bash
# Patches check for phone/ (upstream code). Part of CI job "lint".
#
# Rules:
# - phone/upstream.sha256 holds the SHA-256 of each upstream file (made once from the upstream copy).
# - A file in phone/ that is changed, new or deleted must have a row in phone/PATCHES.md.
# - A patch must have at most 40 changed lines. The "Lines changed" column of the row is the claim.
#   When the import commit is in the git history, the check also counts the real changed lines.
# - Our own files are not upstream files: see OWN_FILES.
#
# Run it with no argument: it checks the repo, then runs its own test (see self_test).
# Set PATCHES_ROOT to check another tree. The self test does that.
set -euo pipefail

MAX_LINES=40
# The commit that holds the unchanged upstream copy (the import of issue #43).
BASE_COMMIT="7d4f3ead021392e6b0956a62a6751226989af51e"
OWN_FILES=(
  phone/PATCHES.md
  phone/UPSTREAM.md
  phone/upstream.sha256
  phone/build.gradle.kts
  phone/lint-baseline.xml
)

REPO="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
SELF="$REPO/scripts/ci/patches-check.sh"

is_own() {
  local file="$1" own
  for own in "${OWN_FILES[@]}"; do
    [[ "$file" == "$own" ]] && return 0
  done
  return 1
}

# Prints "path<TAB>lines" for each row of the PATCHES.md table.
patch_rows() {
  awk -F'|' '
    /^\|/ {
      path = $2; lines = $4
      gsub(/[ `]/, "", path); gsub(/[ `]/, "", lines)
      if (path == "File" || path ~ /^-+$/ || path == "") next
      print path "\t" lines
    }' "$1"
}

# Prints the real number of changed lines of a file against the import commit.
# Prints nothing when the import commit is not available.
real_changed_lines() {
  local root="$1" file="$2"
  [[ "$root" == "$REPO" ]] || return 0
  git -C "$REPO" cat-file -e "$BASE_COMMIT^{commit}" 2>/dev/null \
    || git -C "$REPO" fetch --quiet --depth=1 origin "$BASE_COMMIT" 2>/dev/null \
    || return 0
  git -C "$REPO" cat-file -e "$BASE_COMMIT^{commit}" 2>/dev/null || return 0
  if git -C "$REPO" cat-file -e "$BASE_COMMIT:$file" 2>/dev/null; then
    if [[ -f "$root/$file" ]]; then
      diff <(git -C "$REPO" show "$BASE_COMMIT:$file") "$root/$file" | grep -c '^[<>]' || true
    else
      git -C "$REPO" show "$BASE_COMMIT:$file" | wc -l
    fi
  else
    wc -l <"$root/$file"
  fi
}

# Prints each changed upstream file (changed, new or deleted), one path per line.
changed_files() {
  local root="$1" file sum known
  declare -A expected=()
  while read -r sum file; do
    expected["$file"]="$sum"
  done <"$root/phone/upstream.sha256"
  while IFS= read -r file; do
    is_own "$file" && continue
    known="${expected[$file]:-}"
    if [[ -z "$known" ]]; then
      echo "$file"
    else
      [[ "$(sha256sum "$root/$file" | cut -d' ' -f1)" == "$known" ]] || echo "$file"
      unset 'expected[$file]'
    fi
  done < <(cd "$root" && find phone -type f -not -path 'phone/build/*' -not -path 'phone/.gradle/*' | LC_ALL=C sort)
  for file in "${!expected[@]}"; do
    echo "$file"
  done | LC_ALL=C sort
}

check_root() {
  local root="$1" failed=0 file lines real rows
  rows="$(patch_rows "$root/phone/PATCHES.md")"
  while IFS= read -r file; do
    [[ -n "$file" ]] || continue
    lines="$(awk -F'\t' -v f="$file" '$1 == f { print $2; exit }' <<<"$rows")"
    if [[ -z "$lines" ]]; then
      echo "patches-check: $file differs from upstream but is not listed in phone/PATCHES.md" >&2
      failed=1
      continue
    fi
    if ! [[ "$lines" =~ ^[0-9]+$ ]]; then
      echo "patches-check: $file has no number in the 'Lines changed' column of phone/PATCHES.md" >&2
      failed=1
      continue
    fi
    if ((lines > MAX_LINES)); then
      echo "patches-check: patch of $file has $lines changed lines. The limit is $MAX_LINES." >&2
      failed=1
    fi
    real="$(real_changed_lines "$root" "$file")"
    if [[ -n "$real" ]] && ((real > MAX_LINES)); then
      echo "patches-check: patch of $file has $real real changed lines. The limit is $MAX_LINES." >&2
      failed=1
    fi
  done < <(changed_files "$root")
  return "$failed"
}

expect() {
  local want="$1" name="$2" root="$3" status=0
  PATCHES_ROOT="$root" "$SELF" >/dev/null 2>&1 || status=$?
  if [[ "$want" == "pass" && "$status" -ne 0 ]] || [[ "$want" == "fail" && "$status" -eq 0 ]]; then
    echo "patches-check self test: case '$name' must $want but it did not" >&2
    exit 1
  fi
}

# Builds a small fake repo in a temp dir and checks that each rule works.
self_test() {
  local tmp
  tmp="$(mktemp -d)"
  trap 'rm -rf "$tmp"' RETURN
  mkdir -p "$tmp/phone/src"
  printf 'alpha\n' >"$tmp/phone/src/A.kt"
  printf 'beta\n' >"$tmp/phone/src/B.kt"
  (cd "$tmp" && sha256sum phone/src/A.kt phone/src/B.kt >phone/upstream.sha256)
  write_table() { printf '| File | Why | Lines changed |\n| --- | --- | --- |\n%s\n' "$1" >"$tmp/phone/PATCHES.md"; }

  write_table ""
  expect pass "unchanged copy" "$tmp"

  printf 'alpha changed\n' >"$tmp/phone/src/A.kt"
  expect fail "changed file without a row" "$tmp"

  write_table '| `phone/src/A.kt` | test | 2 |'
  expect pass "changed file with a row" "$tmp"

  write_table '| `phone/src/A.kt` | test | 41 |'
  expect fail "patch larger than 40 lines" "$tmp"

  write_table '| `phone/src/A.kt` | test | many |'
  expect fail "row without a number" "$tmp"

  write_table '| `phone/src/A.kt` | test | 2 |'
  printf 'new\n' >"$tmp/phone/src/C.kt"
  expect fail "new file without a row" "$tmp"
  rm "$tmp/phone/src/C.kt"

  rm "$tmp/phone/src/B.kt"
  expect fail "deleted file without a row" "$tmp"

  echo "patches-check: self test ok"
}

if [[ -n "${PATCHES_ROOT:-}" ]]; then
  check_root "$PATCHES_ROOT"
else
  check_root "$REPO"
  echo "patches-check: ok"
  self_test
fi
