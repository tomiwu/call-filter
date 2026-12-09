import os
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path
from unittest import mock

sys.path.insert(0, os.path.dirname(__file__))
import vosk_model  # noqa: E402

REPO_ROOT = Path(__file__).resolve().parents[1]


def make_zip(path: Path, members: dict[str, bytes]) -> None:
    with zipfile.ZipFile(path, "w") as archive:
        for name, data in members.items():
            archive.writestr(name, data)


class VoskModelTest(unittest.TestCase):
    def setUp(self):
        self._tmp = tempfile.TemporaryDirectory()
        self.tmp = Path(self._tmp.name)
        self.addCleanup(self._tmp.cleanup)

    def test_pins_a_sha256_for_the_expected_model(self):
        self.assertEqual("vosk-model-small-pl-0.22", vosk_model.MODEL_NAME)
        self.assertRegex(vosk_model.MODEL_SHA256, r"^[0-9a-f]{64}$")
        self.assertTrue(vosk_model.MODEL_URL.endswith("vosk-model-small-pl-0.22.zip"))

    def test_verify_rejects_a_wrong_checksum(self):
        blob = self.tmp / "a.bin"
        blob.write_bytes(b"invented bytes")
        with self.assertRaises(vosk_model.ModelError):
            vosk_model.verify_sha256(blob, "0" * 64)

    def test_verify_accepts_the_right_checksum(self):
        blob = self.tmp / "a.bin"
        blob.write_bytes(b"invented bytes")
        vosk_model.verify_sha256(blob, vosk_model.sha256_of(blob))

    def test_fetch_from_a_local_file_unpacks_and_adds_uuid(self):
        archive = self.tmp / "model.zip"
        make_zip(archive, {f"{vosk_model.MODEL_NAME}/conf/model.conf": b"--x=1"})
        sha = vosk_model.sha256_of(archive)
        dest = self.tmp / "assets"
        target = vosk_model.fetch(archive.as_uri(), dest, sha)
        self.assertEqual(dest / vosk_model.MODEL_NAME, target)
        self.assertEqual(b"--x=1", (target / "conf/model.conf").read_bytes())
        self.assertEqual(sha[:32], (target / "uuid").read_text().strip())
        self.assertEqual([vosk_model.MODEL_NAME], [p.name for p in dest.iterdir()])

    def test_fetch_replaces_an_older_copy(self):
        archive = self.tmp / "model.zip"
        make_zip(archive, {f"{vosk_model.MODEL_NAME}/new.txt": b"n"})
        dest = self.tmp / "assets"
        (dest / vosk_model.MODEL_NAME).mkdir(parents=True)
        (dest / vosk_model.MODEL_NAME / "old.txt").write_bytes(b"o")
        target = vosk_model.fetch(archive.as_uri(), dest, vosk_model.sha256_of(archive))
        self.assertFalse((target / "old.txt").exists())
        self.assertTrue((target / "new.txt").exists())

    def test_fetch_with_a_bad_checksum_writes_nothing(self):
        archive = self.tmp / "model.zip"
        make_zip(archive, {f"{vosk_model.MODEL_NAME}/a.txt": b"a"})
        dest = self.tmp / "assets"
        with self.assertRaises(vosk_model.ModelError):
            vosk_model.fetch(archive.as_uri(), dest, "f" * 64)
        self.assertFalse(dest.exists())

    def test_unpack_rejects_a_path_that_leaves_the_folder(self):
        archive = self.tmp / "evil.zip"
        make_zip(archive, {"../escape.txt": b"x"})
        with self.assertRaises(vosk_model.ModelError):
            vosk_model.unpack(archive, self.tmp / "assets", "u")
        self.assertFalse((self.tmp / "escape.txt").exists())

    def test_unpack_rejects_a_foreign_top_level_folder(self):
        archive = self.tmp / "other.zip"
        make_zip(archive, {"other-model/a.txt": b"x"})
        with self.assertRaises(vosk_model.ModelError):
            vosk_model.unpack(archive, self.tmp / "assets", "u")

    def test_main_reports_a_failure_with_exit_code_one(self):
        with mock.patch.object(vosk_model, "fetch", side_effect=vosk_model.ModelError("bad")):
            self.assertEqual(1, vosk_model.main(["--dest", str(self.tmp / "assets")]))

    def test_main_returns_zero_when_the_fetch_works(self):
        with mock.patch.object(vosk_model, "fetch", return_value=self.tmp / "model"):
            self.assertEqual(0, vosk_model.main(["--dest", str(self.tmp / "assets")]))

    def test_unpacked_model_folder_is_git_ignored(self):
        ignored = (REPO_ROOT / ".gitignore").read_text()
        self.assertIn("phone/src/main/assets/vosk-model-*/", ignored)
        self.assertNotIn("app/src/main/assets", ignored.replace("phone/src/main/assets", ""))

    def test_default_destination_is_the_phone_assets_folder(self):
        self.assertEqual(REPO_ROOT / "phone/src/main/assets", vosk_model.DEFAULT_DEST)

    def test_phone_module_packages_the_model_from_its_own_assets_folder(self):
        gradle = (REPO_ROOT / "phone/build.gradle.kts").read_text()
        self.assertNotIn("app/src/main/assets", gradle)
        self.assertFalse((REPO_ROOT / "app").exists())


if __name__ == "__main__":
    unittest.main()
