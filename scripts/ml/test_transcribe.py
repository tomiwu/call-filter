"""Tests for the Vosk transcription of phone-line clips (issue #61). The tests use a fake recognizer.

Run: python3 -m unittest discover --start-directory scripts/ml --pattern "test_*.py"
"""

import json
import sys
import unittest
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import transcribe  # noqa: E402


class WordErrorsTest(unittest.TestCase):
    def test_equal_text_has_no_errors(self):
        self.assertEqual(0, transcribe.word_errors("dzień dobry kurier", "dzień dobry kurier"))

    def test_substitution_insertion_and_deletion_count_one_each(self):
        self.assertEqual(1, transcribe.word_errors("a b c", "a x c"))
        self.assertEqual(1, transcribe.word_errors("a b c", "a b c d"))
        self.assertEqual(1, transcribe.word_errors("a b c", "a c"))

    def test_empty_hypothesis_costs_every_reference_word(self):
        self.assertEqual(3, transcribe.word_errors("a b c", ""))

    def test_empty_reference_costs_every_hypothesis_word(self):
        self.assertEqual(2, transcribe.word_errors("", "a b"))

    def test_extra_spaces_do_not_matter(self):
        self.assertEqual(0, transcribe.word_errors("a  b", " a b "))

    def test_mixed_errors(self):
        self.assertEqual(3, transcribe.word_errors("jedna dwa trzy cztery", "jedna pięć cztery sześć"))


class PcmChunksTest(unittest.TestCase):
    def test_splits_into_chunks_of_the_given_sample_count(self):
        pcm = bytes(range(10)) * 2  # 20 bytes = 10 samples
        chunks = list(transcribe.pcm_chunks(pcm, 4))
        self.assertEqual([8, 8, 4], [len(chunk) for chunk in chunks])
        self.assertEqual(pcm, b"".join(chunks))

    def test_empty_input_has_no_chunks(self):
        self.assertEqual([], list(transcribe.pcm_chunks(b"", 4)))


class FakeRecognizer:
    """Plays a script. Each call of accept returns the next flag; partial and result come from the script."""

    def __init__(self, accepts, partials, results, final=""):
        self.accepts = list(accepts)
        self.partials = list(partials)
        self.results = list(results)
        self.final = final
        self.fed = 0

    def accept_waveform(self, data: bytes) -> bool:
        self.fed += 1
        return self.accepts.pop(0)

    def partial_result(self) -> str:
        return json.dumps({"partial": self.partials.pop(0)})

    def result(self) -> str:
        return json.dumps({"text": self.results.pop(0)})

    def final_result(self) -> str:
        return json.dumps({"text": self.final})


def pcm_of_chunks(count: int) -> bytes:
    return bytes(transcribe.CHUNK_SAMPLES * 2) * count


class TranscribeTest(unittest.TestCase):
    def test_constants_match_the_app(self):
        self.assertEqual(16000, transcribe.SAMPLE_RATE_HZ)
        self.assertEqual(1600, transcribe.CHUNK_SAMPLES)
        self.assertEqual(200, transcribe.PARTIAL_EVERY_MS)

    def test_text_is_the_final_result_and_partials_come_every_200_ms_on_change(self):
        recognizer = FakeRecognizer(
            accepts=[False] * 6,
            partials=["dzień", "dzień", "dzień dobry"],  # asked after chunk 2, 4, 6
            results=[],
            final="dzień dobry kurier",
        )
        outcome = transcribe.transcribe_pcm(recognizer, pcm_of_chunks(6))
        self.assertEqual("dzień dobry kurier", outcome.text)
        self.assertEqual([(200, "dzień"), (600, "dzień dobry")], outcome.partials)

    def test_endpoint_result_is_kept_and_joined_with_the_later_text(self):
        recognizer = FakeRecognizer(
            accepts=[False, True, False, False],
            partials=["mam"],  # chunk 2 had an endpoint, so no partial is read there; only chunk 4 asks
            results=["dzień dobry"],
            final="paczkę",
        )
        outcome = transcribe.transcribe_pcm(recognizer, pcm_of_chunks(4))
        self.assertEqual("dzień dobry paczkę", outcome.text)
        # After the endpoint at 200 ms the text so far is the final segment, then the next partial is added.
        self.assertEqual([(200, "dzień dobry"), (400, "dzień dobry mam")], outcome.partials[:2])

    def test_silence_gives_empty_text_and_no_partials(self):
        recognizer = FakeRecognizer(accepts=[False, False], partials=["", ""], results=[], final="")
        outcome = transcribe.transcribe_pcm(recognizer, pcm_of_chunks(2))
        self.assertEqual("", outcome.text)
        self.assertEqual([], outcome.partials)


class RowsTest(unittest.TestCase):
    def test_result_row_has_category_text_errors_ref_words_voice_and_line(self):
        outcome = transcribe.Outcome("dzień dobry", [])
        row = transcribe.result_row("courier", "dzień dobry kurier", outcome, "gosia", 7)
        self.assertEqual("courier\tdzień dobry\t1\t3\tgosia\t7", row)

    def test_partial_rows_have_category_voice_line_time_and_text(self):
        outcome = transcribe.Outcome("a b", [(200, "a"), (400, "a b")])
        rows = transcribe.partial_rows("other", outcome, "darkman", 3)
        self.assertEqual(["other\tdarkman\t3\t200\ta", "other\tdarkman\t3\t400\ta b"], rows)


class ClipPlanTest(unittest.TestCase):
    def test_pairs_each_wav_with_its_source_line(self):
        source = [("courier", "a b"), ("other", "c d")]
        with_dirs = transcribe.plan_clips(source, {"gosia": {1, 2}, "darkman": {2}})
        self.assertEqual(
            [("darkman", 2, "other", "c d"), ("gosia", 1, "courier", "a b"), ("gosia", 2, "other", "c d")],
            with_dirs,
        )

    def test_a_clip_without_a_source_line_is_an_error(self):
        with self.assertRaises(transcribe.TranscribeError):
            transcribe.plan_clips([("courier", "a b")], {"gosia": {2}})


if __name__ == "__main__":
    unittest.main()
