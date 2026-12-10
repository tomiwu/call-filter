"""Checks of the stored Vosk result files in scripts/ml/data (issue #61). Text TSV only, never audio.

Run: python3 -m unittest discover --start-directory scripts/ml --pattern "test_*.py"
"""

import subprocess
import sys
import unittest
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import gen_lines  # noqa: E402
import grammar_pl  # noqa: E402
import transcribe  # noqa: E402

DATA = HERE / "data"
SETS = ("train", "holdout", "hand")
STORED_PER_CATEGORY = 150  # the sets were made with: gen_lines.py --seed 1 --per-category 150 --noise 0
VOICES = {"gosia", "darkman", "mc_speech"}
# Vosk text: lower case letters and single spaces. It may be empty (silence).
ALLOWED_AUDIO = {".wav", ".aiff", ".flac", ".mp3", ".ogg", ".m4a", ".pcm"}


def source_for(name: str) -> list[tuple[str, str]]:
    if name == "hand":
        return gen_lines.load_tsv(HERE / "hand.tsv")
    exclude = frozenset(text for _, text in gen_lines.load_tsv(HERE / "hand.tsv"))
    rows = gen_lines.generate(1, name, STORED_PER_CATEGORY, 0.0, exclude)
    return [(row.category, row.text) for row in rows]


class StoredResultsTest(unittest.TestCase):
    def test_holdout_and_hand_result_files_exist(self):
        for name in ("holdout", "hand"):
            self.assertTrue((DATA / f"vosk_{name}.tsv").is_file(), name)

    def test_each_row_is_well_formed_and_matches_its_source_line(self):
        for name in SETS:
            path = DATA / f"vosk_{name}.tsv"
            if not path.exists():
                continue
            source = source_for(name)
            rows = path.read_text(encoding="utf-8").splitlines()
            self.assertGreater(len(rows), 0, name)
            for row in rows:
                category, text, errors, ref_words, voice, line = row.split("\t")
                category_ok = category in grammar_pl.CATEGORIES
                self.assertTrue(category_ok, row)
                self.assertTrue(voice in VOICES or voice.startswith("zosia-r"), row)
                src_category, src_text = source[int(line) - 1]
                self.assertEqual(src_category, category, row)
                self.assertEqual(len(src_text.split()), int(ref_words), row)
                self.assertEqual(transcribe.word_errors(src_text, text), int(errors), row)

    def test_every_voice_has_every_line_of_the_hand_set(self):
        path = DATA / "vosk_hand.tsv"
        if not path.exists():
            self.skipTest("no hand result file")
        lines_by_voice: dict[str, set[int]] = {}
        for row in path.read_text(encoding="utf-8").splitlines():
            fields = row.split("\t")
            lines_by_voice.setdefault(fields[4], set()).add(int(fields[5]))
        expected = set(range(1, len(gen_lines.load_tsv(HERE / "hand.tsv")) + 1))
        for voice in VOICES:
            self.assertEqual(expected, lines_by_voice.get(voice), voice)

    def test_partial_rows_have_five_columns_and_rising_time(self):
        for name in SETS:
            path = DATA / f"vosk_{name}.partials.tsv"
            if not path.exists():
                continue
            last: dict[tuple[str, str], int] = {}
            for row in path.read_text(encoding="utf-8").splitlines():
                category, voice, line, t_ms, text = row.split("\t")
                key = (voice, line)
                self.assertGreater(int(t_ms), last.get(key, 0), row)
                self.assertEqual(0, int(t_ms) % transcribe.PARTIAL_EVERY_MS, row)
                self.assertTrue(text, row)
                last[key] = int(t_ms)

    def test_data_folder_holds_text_files_only(self):
        for path in DATA.glob("*"):
            self.assertNotIn(path.suffix, ALLOWED_AUDIO, path.name)
            self.assertIn(path.suffix, {".tsv", ".md"}, path.name)


class AudioIsIgnoredTest(unittest.TestCase):
    def test_git_ignores_audio_files_and_the_audio_folder(self):
        for name in ("scripts/ml/audio/raw/gosia/0001.wav", "scripts/ml/data/x.wav", "x.aiff", "x.flac", "scripts/ml/audio/a.txt"):
            result = subprocess.run(
                ["git", "check-ignore", "-q", name], cwd=HERE.parents[1], capture_output=True, check=False
            )
            self.assertEqual(0, result.returncode, f"{name} is not ignored")


if __name__ == "__main__":
    unittest.main()
