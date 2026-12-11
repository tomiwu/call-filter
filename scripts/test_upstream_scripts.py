"""Tests for scripts/upstream/diff.sh and scripts/upstream/update.sh.

The tests build a fake upstream git repo and a fake call-filter tree in a temp dir.
They use no network. UPSTREAM_URL points to the fake repo, CALLFILTER_ROOT to the fake tree.
"""

import hashlib
import os
import subprocess
import tempfile
import unittest
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parents[1]
DIFF_SH = REPO_ROOT / "scripts/upstream/diff.sh"
UPDATE_SH = REPO_ROOT / "scripts/upstream/update.sh"
SHA256_SH = REPO_ROOT / "scripts/upstream/sha256.sh"

GIT_ENV = {
    "GIT_AUTHOR_NAME": "Test",
    "GIT_AUTHOR_EMAIL": "test@example.invalid",
    "GIT_COMMITTER_NAME": "Test",
    "GIT_COMMITTER_EMAIL": "test@example.invalid",
}

PATCHES_HEADER = "| File | Why | Lines changed |\n| --- | --- | --- |\n"


def git(cwd: Path, *args: str) -> str:
    result = subprocess.run(
        ["git", *args],
        cwd=cwd,
        check=True,
        capture_output=True,
        text=True,
        env={**os.environ, **GIT_ENV},
    )
    return result.stdout.strip()


def write(path: Path, text: str) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(text)


class UpstreamScriptsTest(unittest.TestCase):
    def setUp(self):
        self._tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self._tmp.cleanup)
        self.tmp = Path(self._tmp.name)
        self.upstream = self.tmp / "upstream"
        self.root = self.tmp / "tree"
        self.work = self.tmp / "work"
        self.work.mkdir()
        self.upstream.mkdir()
        git(self.upstream, "init", "-q")
        for name, text in {
            "A.kt": "alpha\n",
            "B.kt": "beta\n",
            "res/values/strings.xml": "<string>Fossify Phone</string>\n",
        }.items():
            write(self.upstream / "app/src/main" / name, text)
        write(self.upstream / "app/src/gplay/Play.kt", "play\n")
        write(self.upstream / "app/detekt-baseline.xml", "<baseline/>\n")
        write(self.upstream / "app/build.gradle.kts", "// upstream build\n")
        write(self.upstream / "README.md", "upstream readme\n")
        self.first = self.commit("first")
        self.build_tree(self.first)

    def commit(self, message: str) -> str:
        git(self.upstream, "add", "-A")
        git(self.upstream, "commit", "-q", "-m", message)
        return git(self.upstream, "rev-parse", "HEAD")

    def build_tree(self, commit: str) -> None:
        """Copies upstream app/ to phone/ like the import: some files are not copied, one is renamed."""
        phone = self.root / "phone"
        write(phone / "src/main/A.kt", "alpha\n")
        write(phone / "src/main/B.kt", "beta\n")
        write(phone / "src/main/res/values/strings.xml", "<string>Call Filter</string>\n")
        write(phone / "build.gradle.kts", "// our build\n")
        write(phone / "LICENSE", "licence\n")
        write(phone / "UPSTREAM.md", f"| Commit | `{commit}` (\"first\") |\n| Commit date | 2026-01-01 |\n")
        self.write_patches("")
        self.write_sha256()

    def write_patches(self, rows: str) -> None:
        write(self.root / "phone/PATCHES.md", PATCHES_HEADER + rows)

    def write_sha256(self) -> None:
        lines = []
        phone = self.root / "phone"
        own = {"PATCHES.md", "UPSTREAM.md", "upstream.sha256", "build.gradle.kts", "lint-baseline.xml"}
        for path in sorted(p for p in phone.rglob("*") if p.is_file()):
            relative = path.relative_to(self.root).as_posix()
            if path.relative_to(phone).as_posix() in own:
                continue
            lines.append(f"{hashlib.sha256(path.read_bytes()).hexdigest()}  {relative}")
        write(phone / "upstream.sha256", "\n".join(lines) + "\n")

    def run_script(self, script: Path, *args: str) -> subprocess.CompletedProcess:
        env = {
            **os.environ,
            **GIT_ENV,
            "UPSTREAM_URL": str(self.upstream),
            "CALLFILTER_ROOT": str(self.root),
            "UPSTREAM_TMP": str(self.work),
        }
        return subprocess.run([str(script), *args], capture_output=True, text=True, env=env)

    # diff.sh

    def test_diff_passes_on_a_clean_tree(self):
        result = self.run_script(DIFF_SH)
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertIn("ok", result.stdout)

    def test_diff_fails_when_a_file_changes_without_a_row(self):
        write(self.root / "phone/src/main/A.kt", "alpha changed\n")
        result = self.run_script(DIFF_SH)
        self.assertNotEqual(0, result.returncode)
        self.assertIn("phone/src/main/A.kt", result.stderr)
        self.assertIn("PATCHES.md", result.stderr)

    def test_diff_passes_when_the_changed_file_has_a_row_and_prints_the_diff(self):
        write(self.root / "phone/src/main/A.kt", "alpha changed\n")
        self.write_patches("| `phone/src/main/A.kt` | test | 1 |\n")
        result = self.run_script(DIFF_SH)
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertIn("-alpha", result.stdout)
        self.assertIn("+alpha changed", result.stdout)

    def test_diff_fails_for_a_new_file_without_a_row(self):
        write(self.root / "phone/src/main/New.kt", "new\n")
        result = self.run_script(DIFF_SH)
        self.assertNotEqual(0, result.returncode)
        self.assertIn("phone/src/main/New.kt", result.stderr)

    def test_diff_passes_for_a_new_file_with_a_row(self):
        write(self.root / "phone/src/main/New.kt", "new\n")
        self.write_patches("| `phone/src/main/New.kt` | new file | 1 |\n")
        result = self.run_script(DIFF_SH)
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertIn("+new", result.stdout)

    def test_diff_fails_for_a_deleted_file_without_a_row(self):
        (self.root / "phone/src/main/B.kt").unlink()
        result = self.run_script(DIFF_SH)
        self.assertNotEqual(0, result.returncode)
        self.assertIn("phone/src/main/B.kt", result.stderr)

    def test_diff_fails_for_a_row_of_an_unchanged_file(self):
        self.write_patches("| `phone/src/main/B.kt` | stale | 1 |\n")
        result = self.run_script(DIFF_SH)
        self.assertNotEqual(0, result.returncode)
        self.assertIn("phone/src/main/B.kt", result.stderr)
        self.assertIn("equal", result.stderr)

    def test_diff_ignores_own_files_and_files_not_copied_at_the_import(self):
        write(self.root / "phone/build.gradle.kts", "// another build\n")
        write(self.root / "phone/UPSTREAM.md", (self.root / "phone/UPSTREAM.md").read_text() + "more\n")
        result = self.run_script(DIFF_SH)
        self.assertEqual(0, result.returncode, result.stderr)

    def test_diff_fails_when_an_import_change_file_changes_again(self):
        write(self.root / "phone/src/main/res/values/strings.xml", "<string>Another name</string>\n")
        result = self.run_script(DIFF_SH)
        self.assertNotEqual(0, result.returncode)
        self.assertIn("phone/src/main/res/values/strings.xml", result.stderr)

    def test_diff_fails_when_the_recorded_commit_is_unknown(self):
        write(self.root / "phone/UPSTREAM.md", f"| Commit | `{'0' * 40}` |\n")
        result = self.run_script(DIFF_SH)
        self.assertNotEqual(0, result.returncode)

    def test_diff_removes_its_temp_dir(self):
        self.run_script(DIFF_SH)
        self.assertEqual([], list(self.work.iterdir()))

    # update.sh

    def make_second_commit(self) -> str:
        write(self.upstream / "app/src/main/A.kt", "alpha upstream change\n")
        write(self.upstream / "app/src/main/B.kt", "beta upstream change\n")
        write(self.upstream / "app/src/main/res/values/strings.xml", "<string>Fossify Phone 2</string>\n")
        write(self.upstream / "app/src/main/C.kt", "gamma\n")
        write(self.upstream / "app/src/gplay/Play.kt", "play changed\n")
        write(self.upstream / "README.md", "root change\n")
        return self.commit("second")

    def test_update_prints_the_stat_and_flags_patched_files(self):
        write(self.root / "phone/src/main/A.kt", "alpha changed\n")
        self.write_patches("| `phone/src/main/A.kt` | test | 1 |\n")
        second = self.make_second_commit()
        result = self.run_script(UPDATE_SH, second)
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertIn("files changed", result.stdout)
        lines = result.stdout.splitlines()
        self.assertTrue(any("PATCHED" in line and "src/main/A.kt" in line for line in lines), result.stdout)
        self.assertTrue(any("IMPORT" in line and "src/main/res/values/strings.xml" in line for line in lines), result.stdout)
        self.assertTrue(any("src/main/B.kt" in line and "PATCHED" not in line and "IMPORT" not in line for line in lines))
        self.assertTrue(any("src/main/C.kt" in line for line in lines))
        self.assertTrue(any("SKIP" in line and "src/gplay/Play.kt" in line for line in lines), result.stdout)
        self.assertFalse(any("README.md" in line for line in lines))

    def test_update_accepts_a_tag(self):
        self.make_second_commit()
        git(self.upstream, "tag", "v9.9.9")
        result = self.run_script(UPDATE_SH, "v9.9.9")
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertIn("src/main/C.kt", result.stdout)

    def test_update_does_not_change_phone(self):
        second = self.make_second_commit()
        before = subprocess.run(["find", str(self.root), "-type", "f", "-exec", "sha256sum", "{}", "+"],
                                capture_output=True, text=True).stdout
        self.run_script(UPDATE_SH, second)
        after = subprocess.run(["find", str(self.root), "-type", "f", "-exec", "sha256sum", "{}", "+"],
                               capture_output=True, text=True).stdout
        self.assertEqual(before, after)

    def test_update_needs_an_argument(self):
        result = self.run_script(UPDATE_SH)
        self.assertNotEqual(0, result.returncode)
        self.assertIn("usage", result.stderr.lower())

    def test_update_fails_for_an_unknown_ref(self):
        result = self.run_script(UPDATE_SH, "no-such-tag")
        self.assertNotEqual(0, result.returncode)

    def test_update_removes_its_temp_dir(self):
        second = self.make_second_commit()
        self.run_script(UPDATE_SH, second)
        self.assertEqual([], list(self.work.iterdir()))

    # sha256.sh

    def test_sha256_hashes_the_upstream_file_for_a_patched_file(self):
        write(self.root / "phone/src/main/A.kt", "alpha changed\n")
        write(self.root / "phone/src/main/New.kt", "new\n")
        self.write_patches("| `phone/src/main/A.kt` | test | 1 |\n| `phone/src/main/New.kt` | new | 1 |\n")
        clone = self.tmp / "clone"
        git(self.tmp, "clone", "-q", str(self.upstream), str(clone))
        result = self.run_script(SHA256_SH, str(clone))
        self.assertEqual(0, result.returncode, result.stderr)
        lines = result.stdout.splitlines()
        upstream_a = hashlib.sha256(b"alpha\n").hexdigest()
        self.assertIn(f"{upstream_a}  phone/src/main/A.kt", lines)
        self.assertFalse(any("New.kt" in line for line in lines))
        self.assertFalse(any("PATCHES.md" in line or "build.gradle.kts" in line for line in lines))
        self.assertTrue(any(line.endswith("  phone/LICENSE") for line in lines))
        self.assertTrue(any(line.endswith("  phone/src/main/res/values/strings.xml") for line in lines))

    def test_sha256_needs_an_upstream_clone(self):
        result = self.run_script(SHA256_SH, str(self.tmp / "missing"))
        self.assertNotEqual(0, result.returncode)
        self.assertIn("usage", result.stderr.lower())


if __name__ == "__main__":
    unittest.main()
