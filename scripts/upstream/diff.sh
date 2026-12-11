#!/usr/bin/env bash
# Prints our patch set: the diff between app/ of upstream (at the commit in phone/UPSTREAM.md) and phone/.
# Then it checks that the patch set is the list in phone/PATCHES.md. It fails when
# - a file in phone/ differs from upstream and has no row in phone/PATCHES.md, or
# - a row of phone/PATCHES.md names a file that equals upstream.
# Own files and the changes of the import are not part of the patch set (see lib.sh).
# The clone goes to a temp dir outside the workspace. The script removes it on exit.
# It needs the network (set UPSTREAM_URL to use another repo).
set -euo pipefail
# shellcheck source=scripts/upstream/lib.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib.sh"

commit="$(recorded_commit)"
[[ -n "$commit" ]] || fail "no commit in $UPSTREAM_MD"

make_tmp_dir
clone_upstream "$TMP_DIR/upstream"
git -C "$TMP_DIR/upstream" -c advice.detachedHead=false checkout --quiet "$commit" \
  || fail "commit $commit is not in the upstream repo"
upstream_app="$TMP_DIR/upstream/app"
[[ -d "$upstream_app" ]] || fail "upstream has no app/ directory at $commit"

# Prints the diff of one file (a missing file is an empty file).
print_diff() {
  local file="$1" old="$upstream_app/$1" new="$ROOT/phone/$1"
  [[ -f "$old" ]] || old=/dev/null
  [[ -f "$new" ]] || new=/dev/null
  diff -u --label "upstream/app/$file" --label "phone/$file" "$old" "$new" || true
}

patched="$(patched_paths)"
changed=()
failed=0
while IFS= read -r file; do
  [[ -n "$file" ]] || continue
  if [[ -f "$upstream_app/$file" && -f "$ROOT/phone/$file" ]] && cmp -s "$upstream_app/$file" "$ROOT/phone/$file"; then
    continue
  fi
  is_own "$file" && continue
  is_import_change "$file" && continue
  changed+=("$file")
done < <(sort -u <(list_files "$upstream_app") <(list_files "$ROOT/phone"))

for file in "${changed[@]}"; do
  print_diff "$file"
  if ! grep -qxF -- "$file" <<<"$patched"; then
    echo "diff.sh: phone/$file differs from upstream but is not listed in phone/PATCHES.md" >&2
    failed=1
  fi
done

while IFS= read -r file; do
  [[ -n "$file" ]] || continue
  listed=0
  for changed_file in "${changed[@]}"; do
    [[ "$changed_file" == "$file" ]] && listed=1
  done
  if ((listed == 0)); then
    echo "diff.sh: phone/PATCHES.md lists phone/$file but the file is equal to upstream" >&2
    failed=1
  fi
done <<<"$patched"

if ((failed != 0)); then
  exit 1
fi
echo "diff.sh: ok (${#changed[@]} patched files match phone/PATCHES.md, upstream $commit)"
