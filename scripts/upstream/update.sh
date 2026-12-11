#!/usr/bin/env bash
# Usage: scripts/upstream/update.sh <new-commit-or-tag>
# Prints the upstream changes (app/ only) between the commit in phone/UPSTREAM.md and the new one:
# the `git diff --stat`, then the list of changed files. A flag at the start of a line says what to do:
#   PATCHED  the file has a row in phone/PATCHES.md. Merge it by hand.
#   IMPORT   the file differs from upstream because of the import (name, icon, flavors).
#            Merge it by hand, or the change is lost.
#   OWN      the file is one of our own files of phone/ (build.gradle.kts, lint-baseline.xml). Merge it by hand.
#   SKIP     we did not copy this file at the import (other languages, debug/foss/gplay). Skip it again.
#   (blank)  we did not change the file. Copy it from upstream.
# It does not change phone/. See docs/UPSTREAM.md for the steps.
# The clone goes to a temp dir outside the workspace. The script removes it on exit.
set -euo pipefail
# shellcheck source=scripts/upstream/lib.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

if [[ $# -ne 1 || -z "$1" ]]; then
  echo "usage: scripts/upstream/update.sh <new-commit-or-tag>" >&2
  exit 2
fi
ref="$1"

old="$(recorded_commit)"
[[ -n "$old" ]] || fail "no commit in $UPSTREAM_MD"

make_tmp_dir
clone_upstream "$TMP_DIR/upstream"
repo="$TMP_DIR/upstream"
new="$(git -C "$repo" rev-parse --verify --quiet "$ref^{commit}")" || fail "unknown commit or tag: $ref"
git -C "$repo" cat-file -e "$old^{commit}" 2>/dev/null || fail "recorded commit $old is not in the upstream repo"

echo "Upstream changes in app/: $old -> $new ($ref)"
echo
git -C "$repo" diff --stat "$old" "$new" -- app
echo
echo "Changed files (flag, status, path relative to phone/):"
patched="$(patched_paths)"
count=0
while IFS=$'\t' read -r status path; do
  [[ -n "$path" ]] || continue
  file="${path#app/}"
  flag="       "
  if is_own "$file"; then
    flag="OWN    "
  elif grep -qxF -- "$file" <<<"$patched"; then
    flag="PATCHED"
  elif matches_import_pattern "$file"; then
    flag="IMPORT "
    [[ -e "$ROOT/phone/$file" ]] || flag="SKIP   "
  fi
  printf '%s %s  %s\n' "$flag" "$status" "$file"
  count=$((count + 1))
done < <(git -C "$repo" diff --no-renames --name-status "$old" "$new" -- app)
echo
echo "$count files changed. See docs/UPSTREAM.md for the next steps."
