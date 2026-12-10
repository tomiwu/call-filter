"""Tests for the word error rate report (issue #61).

Run: python3 -m unittest discover --start-directory scripts/ml --pattern "test_*.py"
"""

import sys
import unittest
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import report  # noqa: E402

ROWS = [
    "courier\tx\t1\t4\tgosia\t1",
    "courier\tx\t3\t4\tgosia\t2",
    "other\tx\t0\t2\tgosia\t3",
    "courier\tx\t4\t4\tdarkman\t1",
]


class ReportTest(unittest.TestCase):
    def test_parse_reads_voice_errors_and_reference_words(self):
        rows = report.parse_rows(ROWS)
        self.assertEqual(("courier", "gosia", 1, 4), (rows[0].category, rows[0].voice, rows[0].errors, rows[0].ref_words))

    def test_wer_is_total_errors_over_total_reference_words(self):
        rows = report.parse_rows(ROWS)
        by_voice = report.wer_by(rows, lambda row: row.voice)
        self.assertAlmostEqual(4 / 10, by_voice["gosia"].wer)
        self.assertAlmostEqual(1.0, by_voice["darkman"].wer)
        self.assertEqual(3, by_voice["gosia"].clips)

    def test_wer_of_nothing_is_zero(self):
        self.assertEqual(0.0, report.Stat(0, 0, 0).wer)

    def test_markdown_has_a_row_for_each_voice_and_an_all_row(self):
        text = report.markdown({"holdout": report.parse_rows(ROWS)})
        self.assertIn("| holdout | gosia | 3 | 10 | 4 | 40.0% |", text)
        self.assertIn("| holdout | darkman | 1 | 4 | 4 | 100.0% |", text)
        self.assertIn("| holdout | all | 4 | 14 | 8 | 57.1% |", text)

    def test_a_row_with_too_few_columns_is_an_error(self):
        with self.assertRaises(report.ReportError):
            report.parse_rows(["courier\tx\t1"])


if __name__ == "__main__":
    unittest.main()
