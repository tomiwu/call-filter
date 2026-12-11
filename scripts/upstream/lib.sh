#!/usr/bin/env bash
# Shared helpers for diff.sh and update.sh. Source this file. Do not run it.
#
# Paths:
# - The upstream repo has the module in app/. Our copy is phone/. A file app/X is phone/X.
# - CALLFILTER_ROOT sets another call-filter tree (the tests use it).
# - UPSTREAM_URL sets another upstream repo (a URL or a local path; the tests use it).
# - UPSTREAM_TMP sets the dir for the temp clone. The default is /var/tmp (outside the workspace).

ROOT="${CALLFILTER_ROOT:-$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)}"
UPSTREAM_MD="$ROOT/phone/UPSTREAM.md"
PATCHES_MD="$ROOT/phone/PATCHES.md"
SHA_LIST="$ROOT/phone/upstream.sha256"

# Our own files in phone/. They are not upstream files (same list as scripts/ci/patches-check.sh).
OWN_FILES=(
  LICENSE
  PATCHES.md
  UPSTREAM.md
  upstream.sha256
  build.gradle.kts
  lint-baseline.xml
)

# Paths (bash patterns, relative to phone/) that differ from upstream because of the import,
# as phone/UPSTREAM.md says ("Changes made when the code was imported"). They are not patches,
# but only while the file still has the SHA-256 of upstream.sha256.
IMPORT_PATTERNS=(
  '.gitignore'
  'detekt-baseline.xml'
  'src/debug/*'
  'src/foss/*'
  'src/gplay/*'
  'src/main/ic_launcher-playstore.png'
  'src/main/res/values-*'
  'src/main/res/values/donottranslate.xml'
  'src/main/res/values/strings.xml'
  'src/main/res/values/bools.xml'
  'src/main/res/drawable/ic_launcher_foreground.xml'
  'src/main/res/drawable/ic_launcher_monochrome.xml'
)

fail() {
  echo "$(basename "$0"): $*" >&2
  exit 1
}

# Prints the upstream URL: UPSTREAM_URL, or the row "Upstream URL" of phone/UPSTREAM.md.
upstream_url() {
  if [[ -n "${UPSTREAM_URL:-}" ]]; then
    echo "$UPSTREAM_URL"
    return
  fi
  grep -E '^\| Upstream URL \|' "$UPSTREAM_MD" | grep -oE 'https://[^ `|]+' | head -n1
}

# Prints the recorded upstream commit (40 hex digits) from the row "Commit" of phone/UPSTREAM.md.
recorded_commit() {
  [[ -f "$UPSTREAM_MD" ]] || fail "$UPSTREAM_MD not found"
  grep -E '^\| Commit \|' "$UPSTREAM_MD" | grep -oE '[0-9a-f]{40}' | head -n1
}

# Makes a temp dir and removes it on exit. Sets the variable TMP_DIR.
make_tmp_dir() {
  local base="${UPSTREAM_TMP:-/var/tmp}"
  mkdir -p "$base"
  TMP_DIR="$(mktemp -d "$base/callfilter-upstream.XXXXXX")"
  trap 'rm -rf "$TMP_DIR"' EXIT
}

# Clones the upstream repo to $1 (no checkout).
clone_upstream() {
  local url
  url="$(upstream_url)"
  [[ -n "$url" ]] || fail "no upstream URL"
  git clone --quiet --no-checkout "$url" "$1" || fail "cannot clone $url"
}

# Prints the path of each row of phone/PATCHES.md, relative to phone/ (one per line, sorted).
patched_paths() {
  awk -F'|' '
    /^\|/ {
      path = $2
      gsub(/[ `]/, "", path)
      if (path == "File" || path ~ /^-+$/ || path == "") next
      sub(/^phone\//, "", path)
      print path
    }' "$PATCHES_MD" | LC_ALL=C sort -u
}

is_own() {
  local file="$1" own
  for own in "${OWN_FILES[@]}"; do
    [[ "$file" == "$own" ]] && return 0
  done
  return 1
}

matches_import_pattern() {
  local file="$1" pattern
  for pattern in "${IMPORT_PATTERNS[@]}"; do
    # shellcheck disable=SC2053
    [[ "$file" == $pattern ]] && return 0
  done
  return 1
}

# Succeeds when phone/$1 is absent or has the SHA-256 that phone/upstream.sha256 holds for it.
is_as_imported() {
  local file="$1" known
  [[ -f "$ROOT/phone/$file" ]] || return 0
  known="$(awk -v f="phone/$file" '$2 == f { print $1; exit }' "$SHA_LIST")"
  [[ -n "$known" && "$(sha256sum "$ROOT/phone/$file" | cut -d' ' -f1)" == "$known" ]]
}

# Succeeds when the file is an import change that nobody touched since the import.
is_import_change() {
  matches_import_pattern "$1" && is_as_imported "$1"
}

# Prints the real files below $1, relative to $1, sorted. Build output is skipped.
list_files() {
  (cd "$1" && find . -type f -not -path './build/*' -not -path './.gradle/*' | sed 's|^\./||' | LC_ALL=C sort)
}
