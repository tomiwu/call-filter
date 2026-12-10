"""Tests for the speech synthesis planning and for speak.sh (issue #61). No voice model is needed.

Run: python3 -m unittest discover --start-directory scripts/ml --pattern "test_*.py"
"""

import subprocess
import sys
import unittest
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import synth  # noqa: E402


class VoiceListTest(unittest.TestCase):
    def test_piper_voices_are_the_three_polish_medium_voices(self):
        self.assertEqual(
            ("pl_PL-gosia-medium", "pl_PL-darkman-medium", "pl_PL-mc_speech-medium"),
            synth.PIPER_VOICES,
        )

    def test_say_voice_is_zosia_with_three_rates(self):
        self.assertEqual("Zosia", synth.SAY_VOICE)
        self.assertEqual(3, len(synth.SAY_RATES))
        self.assertEqual(3, len(set(synth.SAY_RATES)))

    def test_short_names_are_used_for_folders_and_tsv_rows(self):
        self.assertEqual("gosia", synth.short_name("pl_PL-gosia-medium"))
        self.assertEqual("mc_speech", synth.short_name("pl_PL-mc_speech-medium"))
        self.assertEqual("zosia-r175", synth.say_name(175))


class ClipNameTest(unittest.TestCase):
    def test_clip_file_name_has_four_digits(self):
        self.assertEqual("0007.wav", synth.clip_name(7))
        self.assertEqual("1234.wav", synth.clip_name(1234))


class SayCommandTest(unittest.TestCase):
    def test_say_command_sets_voice_rate_and_wav_output(self):
        args = synth.say_command("Zosia", 175, "dzień dobry", Path("x.wav"))
        self.assertEqual(["say", "-v", "Zosia", "-r", "175", "-o", "x.wav"], args[:7])
        self.assertIn("--file-format=WAVE", args)
        self.assertIn("--data-format=LEI16@22050", args)
        self.assertEqual("dzień dobry", args[-1])

    def test_text_that_starts_with_a_dash_cannot_become_an_option(self):
        args = synth.say_command("Zosia", 175, "-v evil", Path("x.wav"))
        self.assertEqual(["--", "-v evil"], args[-2:])


class SpeakScriptTest(unittest.TestCase):
    def test_script_has_valid_bash_syntax(self):
        subprocess.run(["bash", "-n", str(HERE / "speak.sh")], check=True)

    def test_help_prints_usage_and_exits_zero(self):
        result = subprocess.run(["bash", str(HERE / "speak.sh"), "--help"], capture_output=True, text=True)
        self.assertEqual(0, result.returncode)
        self.assertIn("Usage:", result.stdout)

    def test_missing_source_is_a_clear_error(self):
        result = subprocess.run(
            ["bash", str(HERE / "speak.sh"), "--src", "/nonexistent.tsv", "--out", "/tmp/never"],
            capture_output=True,
            text=True,
        )
        self.assertNotEqual(0, result.returncode)
        self.assertIn("source file", result.stderr)


if __name__ == "__main__":
    unittest.main()
