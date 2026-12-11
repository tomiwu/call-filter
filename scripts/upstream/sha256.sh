#!/usr/bin/env bash
# Usage: scripts/upstream/sha256.sh <upstream-clone-dir> > phone/upstream.sha256
# Prints the new phone/upstream.sha256 list. Run it after you merged an upstream update into phone/.
# <upstream-clone-dir> is a clone of upstream that is checked out at the new commit.
# Rule for each file of phone/ (own files are not in the list, except LICENSE):
# - a patched file (row in phone/PATCHES.md): the SHA-256 of the upstream file. A new file of ours has no
#   upstream file, so it is not in the list.
# - any other file: the SHA-256 of the file in phone/ (it equals upstream, or it is an import change).
set -euo pipefail
# shellcheck source=scripts/upstream/lib.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

if [[ $# -ne 1 || ! -d "$1/app" ]]; then
  echo "usage: scripts/upstream/sha256.sh <upstream-clone-dir>  (a clone with an app/ directory)" >&2
  exit 2
fi
upstream_app="$1/app"
patched="$(patched_paths)"

while IFS= read -r file; do
  # LICENSE is our copy of the upstream licence text. It is the one own file that stays in the list.
  [[ "$file" != "LICENSE" ]] && is_own "$file" && continue
  source_file="$ROOT/phone/$file"
  if grep -qxF -- "$file" <<<"$patched"; then
    source_file="$upstream_app/$file"
    [[ -f "$source_file" ]] || continue
  fi
  printf '%s  phone/%s\n' "$(sha256sum "$source_file" | cut -d' ' -f1)" "$file"
done < <(list_files "$ROOT/phone")
