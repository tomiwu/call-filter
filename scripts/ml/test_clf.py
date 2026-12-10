"""Tests for the Tier A classifier scripts (issue #62): features, file format, train, export, evaluate.

The tests train only on tiny invented data. Two tests read the committed model files.
Run: python3 -m unittest discover --start-directory scripts/ml --pattern "test_*.py"
"""

import sys
import tempfile
import unittest
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import clf_data  # noqa: E402
import clf_model  # noqa: E402
import evaluate  # noqa: E402
import export  # noqa: E402
import train  # noqa: E402

MODEL_DIR = HERE / "model"
TINY = (
    [("courier", "dzień dobry kurier z paczką"), ("courier", "mam paczkę dla pana")] * 4
    + [("marketing", "oferta promocja dla pana tylko dziś"), ("marketing", "specjalna promocja oferta")] * 4
    + [("other", "pomyłka zły numer"), ("other", "to pomyłka przepraszam")] * 4
)


def tiny_model() -> clf_model.Model:
    samples = [train.Sample(c, t) for c, t in TINY]
    return train.to_model(train.fit(samples, epochs=30, lr=2.0, min_df=1))


class FeatureTest(unittest.TestCase):
    def test_tokens_are_lower_case_runs_of_letters(self):
        self.assertEqual(["zażółć", "gęślą", "jaźń"], clf_model.tokens("Zażółć, GĘŚLĄ  jaźń!"))
        self.assertEqual(["a", "b"], clf_model.tokens("a1b"))
        self.assertEqual([], clf_model.tokens("  123 "))

    def test_features_are_words_bigrams_and_char_ngrams(self):
        got = clf_model.features("ab cd")
        self.assertIn("w:ab", got)
        self.assertIn("b:ab cd", got)
        self.assertIn("c:<ab", got)
        self.assertIn("c:ab>", got)
        self.assertIn("c:<ab>", got)
        self.assertEqual(2 + 1 + 2 * (2 + 1 + 0), len(got))  # "<ab>" has 2 trigrams, 1 four-gram, no 5-gram

    def test_hash_is_fnv1a_with_a_final_fold(self):
        # FNV-1a 32 of "a" with the standard start value is 0xe40c292c.
        h = 0xE40C292C
        self.assertEqual((h ^ (h >> 16)) & 0x3FFFF, clf_model.bucket("a"))
        self.assertEqual(clf_model.bucket("a"), clf_model.bucket("a", clf_model.SEED))
        self.assertNotEqual(clf_model.bucket("a"), clf_model.bucket("a", seed=7))

    def test_bucket_is_in_the_hash_space(self):
        for feature in ("w:kurier", "b:dzień dobry", "c:<kur"):
            self.assertLess(clf_model.bucket(feature), 1 << clf_model.HASH_BITS)

    def test_vector_has_unit_length_and_skips_unknown_buckets(self):
        vector = clf_model.sparse_vector({1: 1, 2: 4, 3: 1}, {1: 1.0, 2: 2.0})
        self.assertEqual({1, 2}, set(vector))
        self.assertAlmostEqual(1.0, sum(v * v for v in vector.values()))
        self.assertEqual({}, clf_model.sparse_vector({9: 1}, {1: 1.0}))


class FormatTest(unittest.TestCase):
    def test_bytes_round_trip(self):
        model = tiny_model()
        self.assertEqual(model, clf_model.from_bytes(clf_model.to_bytes(model)))

    def test_file_size_follows_the_layout(self):
        model = tiny_model()
        k, f = len(model.classes), len(model.buckets)
        names = sum(1 + len(c.encode()) for c in model.classes)
        self.assertEqual(16 + names + 8 * k + f * (4 + 2 + k), len(clf_model.to_bytes(model)))

    def test_header_fields(self):
        data = clf_model.to_bytes(tiny_model())
        self.assertEqual(b"CCLF", data[:4])
        self.assertEqual(1, int.from_bytes(data[4:6], "little"))
        self.assertEqual(18, data[6])
        self.assertEqual(7, data[7])
        self.assertEqual(clf_model.SEED, int.from_bytes(data[8:12], "little"))

    def test_bad_files_are_rejected(self):
        data = clf_model.to_bytes(tiny_model())
        for bad in (b"", b"XXXX" + data[4:], data[:-1], data + b"0", data[:4] + b"\x09\x00" + data[6:]):
            with self.assertRaises(clf_model.ModelError):
                clf_model.from_bytes(bad)

    def test_cut_or_broken_class_names_are_rejected(self):
        data = clf_model.to_bytes(tiny_model())
        header = clf_model.HEADER.size
        broken_name = data[: header + 1] + b"\xff" + data[header + 2 :]
        for bad in (data[:header], data[: header + 3], broken_name):
            with self.assertRaises(clf_model.ModelError):
                clf_model.from_bytes(bad)

    def test_buckets_are_ascending(self):
        buckets = tiny_model().buckets
        self.assertEqual(sorted(buckets), list(buckets))

    def test_weights_are_int8_and_idf_is_float16_exact(self):
        model = tiny_model()
        self.assertTrue(all(-127 <= q <= 127 for row in model.weights for q in row))
        self.assertTrue(all(v == clf_model.round_half(v) for v in model.idf))

    def test_quantization_keeps_the_probabilities_close(self):
        samples = [train.Sample(c, t) for c, t in TINY]
        result = train.fit(samples, epochs=30, lr=2.0, min_df=1)
        model = train.to_model(result)
        idf = dict(zip(result.columns, result.idf))
        text = "oferta promocja dla pana"
        vector = clf_model.sparse_vector(clf_model.bucket_counts(text), idf)
        column = {b: i for i, b in enumerate(result.columns)}
        logits = list(result.bias)
        for b, value in vector.items():
            for k in range(len(logits)):
                logits[k] += value * result.weights[column[b]][k]
        exact = clf_model.softmax(logits)
        for a, b in zip(exact, model.predict(text)):
            self.assertAlmostEqual(a, b, delta=0.02)


class TrainTest(unittest.TestCase):
    def test_idf_drops_rare_buckets_and_is_float16(self):
        idf = train.build_idf([{1: 1, 2: 1}, {1: 1}, {1: 1, 3: 1}], min_df=2)
        self.assertEqual({1}, set(idf))
        self.assertEqual(clf_model.round_half(idf[1]), idf[1])

    def test_rare_bucket_gets_a_higher_idf(self):
        idf = train.build_idf([{1: 1, 2: 1}, {1: 1, 2: 1}, {1: 1}], min_df=1)
        self.assertGreater(idf[2], idf[1])

    def test_fit_learns_the_tiny_set(self):
        model = tiny_model()
        for category, text in TINY:
            self.assertEqual(category, model.top_class(model.predict(text)))

    def test_probabilities_sum_to_one_and_are_in_class_order(self):
        model = tiny_model()
        probs = model.predict("oferta promocja")
        self.assertAlmostEqual(1.0, sum(probs))
        self.assertEqual(clf_data.CLASSES, model.classes)
        self.assertEqual("marketing", model.classes[max(range(7), key=probs.__getitem__)])

    def test_fit_is_deterministic(self):
        self.assertEqual(clf_model.to_bytes(tiny_model()), clf_model.to_bytes(tiny_model()))

    def test_text_without_known_features_gets_the_prior(self):
        model = tiny_model()
        self.assertAlmostEqual(1.0, sum(model.predict("")))
        self.assertEqual(model.predict(""), model.predict("zzzz qqqq"))

    def test_default_samples_use_the_clean_lines_at_a_lower_weight(self):
        samples = train.default_samples()
        weights = {s.weight for s in samples}
        self.assertEqual({1.0, train.CLEAN_WEIGHT}, weights)
        self.assertLess(train.CLEAN_WEIGHT, 1.0)
        self.assertEqual(3150 + 1050, len(samples))


class EvaluateTest(unittest.TestCase):
    def item(self, truth, predicted, top, margin=0.5):
        return evaluate.Scored(truth, predicted, top, margin)

    def test_policy_drops_only_with_strength_and_margin(self):
        self.assertEqual("drop", evaluate.policy_action(self.item("marketing", "marketing", 0.9, 0.3)))
        self.assertEqual("ask", evaluate.policy_action(self.item("marketing", "marketing", 0.84, 0.3)))
        self.assertEqual("ask", evaluate.policy_action(self.item("marketing", "marketing", 0.9, 0.1)))

    def test_policy_passes_a_pass_class_from_half(self):
        self.assertEqual("pass", evaluate.policy_action(self.item("courier", "courier", 0.5, 0.0)))
        self.assertEqual("ask", evaluate.policy_action(self.item("courier", "courier", 0.49)))
        self.assertEqual("ask", evaluate.policy_action(self.item("other", "other", 0.99)))

    def test_accuracies(self):
        items = [
            self.item("courier", "courier", 0.9),
            self.item("courier", "known_person", 0.9),  # wrong category, right action
            self.item("marketing", "marketing", 0.6),  # right action of the top class, policy asks
            self.item("other", "marketing", 0.99),  # wrong
        ]
        self.assertAlmostEqual(0.5, evaluate.category_accuracy(items))
        self.assertAlmostEqual(0.75, evaluate.action_accuracy(items))
        self.assertAlmostEqual(0.5, evaluate.policy_action_accuracy(items))

    def test_wrong_drop_counts_only_lines_that_must_not_drop(self):
        items = [
            self.item("courier", "marketing", 0.95, 0.9),  # wrong drop
            self.item("other", "bank_fraud", 0.95, 0.9),  # wrong drop
            self.item("courier", "courier", 0.95),
            self.item("marketing", "marketing", 0.95),  # right drop: not in the base
            self.item("finance", "courier", 0.95),  # missed drop: not in the rate
        ]
        self.assertAlmostEqual(2 / 3, evaluate.wrong_drop_rate(items))
        self.assertEqual(0.0, evaluate.wrong_drop_rate([]))

    def test_threshold_row(self):
        items = [
            self.item("courier", "courier", 0.9),
            self.item("courier", "marketing", 0.55),
            self.item("marketing", "marketing", 0.3),
            self.item("other", "marketing", 0.9),
        ]
        coverage, category, action, wrong = evaluate.threshold_row(items, 0.5)
        self.assertAlmostEqual(0.75, coverage)
        self.assertAlmostEqual(1 / 3, category)
        self.assertAlmostEqual(1 / 3, action)
        self.assertAlmostEqual(2 / 3, wrong)  # courier (0.55) and other (0.9) of 3 lines that must not drop
        self.assertEqual((0.0, 0.0, 0.0, 0.0), evaluate.threshold_row([], 0.5))

    def test_failures_name_both_gates(self):
        bad = [self.item("courier", "marketing", 0.95, 0.9)] * 4 + [self.item("courier", "courier", 0.9)]
        self.assertEqual(2, len(evaluate.failures(bad)))
        good = [self.item("courier", "courier", 0.9)] * 20
        self.assertEqual([], evaluate.failures(good))

    def test_run_exit_code_and_report_file(self):
        with tempfile.TemporaryDirectory() as tmp:
            report = Path(tmp) / "report.md"
            code = evaluate.run(MODEL_DIR / "callerclf.bin", report)
            self.assertEqual(0, code)
            text = report.read_text(encoding="utf-8")
        for needle in ("| holdout |", "| hand |", "| 0.5 |", "| 0.6 |", "| 0.7 |", "| 0.85 |", "Result: pass."):
            self.assertIn(needle, text)


class ExportTest(unittest.TestCase):
    def test_golden_texts_are_200_and_stable(self):
        texts = export.golden_texts()
        self.assertEqual(200, len(texts))
        self.assertEqual(texts, export.golden_texts())

    def test_golden_line_has_class_seven_probabilities_and_text(self):
        model = tiny_model()
        cells = export.golden_lines(model, ["oferta promocja"])[0].split("\t")
        self.assertEqual(9, len(cells))
        self.assertEqual("marketing", cells[0])
        self.assertAlmostEqual(1.0, sum(float(c) for c in cells[1:8]), places=4)
        self.assertEqual("oferta promocja", cells[8])


class CommittedFilesTest(unittest.TestCase):
    def test_model_file_is_under_one_megabyte_and_valid(self):
        path = MODEL_DIR / "callerclf.bin"
        self.assertLess(path.stat().st_size, 1_000_000)
        model = clf_model.read_model(path)
        self.assertEqual(clf_data.CLASSES, model.classes)
        self.assertEqual(clf_model.HASH_BITS, model.hash_bits)

    def test_golden_file_matches_the_model_file(self):
        model = clf_model.read_model(MODEL_DIR / "callerclf.bin")
        rows = (MODEL_DIR / "golden.tsv").read_text(encoding="utf-8").split("\n")[:-1]
        self.assertEqual(200, len(rows))
        for row in rows:
            cells = row.split("\t")
            self.assertEqual(9, len(cells), row)
            probs = model.predict(cells[8])
            self.assertEqual(model.top_class(probs), cells[0], row)
            for expected, got in zip(cells[1:8], probs):
                self.assertAlmostEqual(float(expected), got, delta=1e-6)

    def test_golden_file_has_the_edge_texts(self):
        text = (MODEL_DIR / "golden.tsv").read_text(encoding="utf-8")
        self.assertIn("zażółć", text)
        self.assertTrue(any(line.endswith("\t") for line in text.split("\n")))


if __name__ == "__main__":
    unittest.main()
