import os
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, os.path.dirname(__file__))
import privacy_guard  # noqa: E402

REPO_ROOT = Path(__file__).resolve().parents[1]
MANIFEST = REPO_ROOT / "app/src/main/AndroidManifest.xml"
DATA_RULES = REPO_ROOT / "app/src/main/res/xml/data_extraction_rules.xml"


class ManifestBackupTest(unittest.TestCase):
    def test_application_disables_backup(self):
        errors = privacy_guard.manifest_backup_errors(MANIFEST, DATA_RULES)
        self.assertEqual(errors, [])


class CallAudioStorageTest(unittest.TestCase):
    def test_fake_session_leaves_no_call_audio_extensions(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            privacy_guard.run_fake_call_session(root)
            privacy_guard.assert_no_call_audio_files(root)

    def test_scanner_finds_call_audio_extensions(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            (root / "capture.pcm").write_bytes(b"fake-bytes-only")
            found = privacy_guard.find_call_audio_files(root)
            self.assertEqual([root / "capture.pcm"], found)


if __name__ == "__main__":
    unittest.main()