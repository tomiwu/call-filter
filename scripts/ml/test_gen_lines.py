"""Tests for the synthetic caller-line generator (issue #60).

Run: python3 -m unittest discover --start-directory scripts/ml --pattern "test_*.py"
"""

import ast
import re
import subprocess
import sys
import unittest
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import gen_lines  # noqa: E402
import grammar_pl  # noqa: E402

CATEGORIES = (
    "courier",
    "known_person",
    "clinic_or_office",
    "marketing",
    "finance",
    "bank_fraud",
    "other",
)
HAND = HERE / "hand.tsv"
# Only Unicode letters, single spaces. No digits, no punctuation, no upper case.
CLEAN_TEXT = re.compile(r"^[^\W\d_]+( [^\W\d_]+)*$")


def run_cli(*args: str) -> str:
    result = subprocess.run(
        [sys.executable, str(HERE / "gen_lines.py"), *args],
        check=True,
        capture_output=True,
        text=True,
    )
    return result.stdout


def hand_rows() -> list[tuple[str, str]]:
    return gen_lines.load_tsv(HAND)


class GrammarShapeTest(unittest.TestCase):
    def test_has_the_seven_categories_in_adr_order(self):
        self.assertEqual(CATEGORIES, tuple(grammar_pl.CATEGORIES))

    def test_each_category_has_at_least_40_distinct_bodies(self):
        for category in CATEGORIES:
            train = grammar_pl.BODIES[category]["train"]
            holdout = grammar_pl.BODIES[category]["holdout"]
            all_bodies = train + holdout
            self.assertGreaterEqual(len(all_bodies), 40, category)
            self.assertEqual(len(all_bodies), len(set(all_bodies)), f"duplicate body in {category}")
            self.assertGreaterEqual(len(train), 40, category)
            self.assertGreaterEqual(len(holdout), 10, category)

    def test_slot_pools_are_large_enough(self):
        minimum = {
            "names": 30,
            "couriers": 6,
            "banks": 8,
            "telcos": 4,
            "offices": 10,
            "hours": 10,
            "days": 6,
            "amounts": 6,
            "products": 8,
            "streets": 8,
        }
        for pool, size in minimum.items():
            self.assertGreaterEqual(len(getattr(grammar_pl, pool.upper())), size, pool)

    def test_digit_words_use_only_the_ten_digit_words(self):
        rng = gen_lines.make_rng(1, "train")
        for length in (3, 6, 9):
            words = gen_lines.digit_words(rng, length).split(" ")
            self.assertEqual(length, len(words))
            self.assertTrue(set(words) <= set(grammar_pl.DIGIT_WORDS))

    def test_generator_uses_only_the_standard_library(self):
        for name in ("gen_lines.py", "grammar_pl.py"):
            tree = ast.parse((HERE / name).read_text(encoding="utf-8"))
            for node in ast.walk(tree):
                modules = []
                if isinstance(node, ast.Import):
                    modules = [alias.name for alias in node.names]
                elif isinstance(node, ast.ImportFrom) and node.module:
                    modules = [node.module]
                for module in modules:
                    root = module.split(".")[0]
                    self.assertTrue(
                        root in sys.stdlib_module_names or root == "grammar_pl",
                        f"{name} imports {module}",
                    )


class GenerationTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.train = gen_lines.generate(seed=1, split="train", per_category=60)
        cls.holdout = gen_lines.generate(seed=1, split="holdout", per_category=30)

    def test_all_seven_categories_in_both_sets(self):
        self.assertEqual(set(CATEGORIES), {row.category for row in self.train})
        self.assertEqual(set(CATEGORIES), {row.category for row in self.holdout})

    def test_row_count_per_category(self):
        for category in CATEGORIES:
            self.assertEqual(60, sum(row.category == category for row in self.train))
            self.assertEqual(30, sum(row.category == category for row in self.holdout))

    def test_no_template_id_in_both_sets(self):
        train_ids = {row.template_id for row in self.train}
        holdout_ids = {row.template_id for row in self.holdout}
        self.assertTrue(train_ids and holdout_ids)
        self.assertEqual(set(), train_ids & holdout_ids)

    def test_no_component_id_in_both_sets(self):
        self.assertEqual(set(), gen_lines.component_ids("train") & gen_lines.component_ids("holdout"))

    def test_template_ids_belong_to_their_split(self):
        self.assertTrue(all(".t" in row.template_id for row in self.train))
        self.assertTrue(all(".h" in row.template_id for row in self.holdout))

    def test_text_is_lower_case_without_punctuation(self):
        for row in self.train + self.holdout:
            self.assertRegex(row.text, CLEAN_TEXT)
            self.assertEqual(row.text, row.text.lower())

    def test_no_slot_is_left_unfilled(self):
        for row in self.train + self.holdout:
            self.assertNotIn("{", row.text)

    def test_rows_in_a_set_are_unique(self):
        texts = [row.text for row in self.train]
        self.assertEqual(len(texts), len(set(texts)))

    def test_same_seed_gives_same_rows(self):
        again = gen_lines.generate(seed=1, split="train", per_category=60)
        self.assertEqual(self.train, again)

    def test_other_seed_gives_other_rows(self):
        other = gen_lines.generate(seed=2, split="train", per_category=60)
        self.assertNotEqual(self.train, other)

    def test_noise_changes_the_text(self):
        clean = gen_lines.generate(seed=1, split="train", per_category=60, noise=0.0)
        self.assertNotEqual([row.text for row in clean], [row.text for row in self.train])

    def test_noise_drops_words_drops_letters_and_merges_words(self):
        rng = gen_lines.make_rng(3, "noise")
        text = " ".join(["przesyłka"] * 40)
        noisy = gen_lines.add_noise(rng, text, 1.0)
        words = noisy.split(" ")
        self.assertLess(len(words), 40)  # word drop or merge
        self.assertTrue(any(len(word) < len("przesyłka") for word in words))  # letter drop
        self.assertTrue(any(len(word) > len("przesyłka") for word in words))  # merged words

    def test_noise_zero_keeps_the_text(self):
        rng = gen_lines.make_rng(3, "noise")
        text = "dzień dobry mam paczkę dla pana"
        self.assertEqual(text, gen_lines.add_noise(rng, text, 0.0))

    def test_generated_lines_never_equal_a_hand_line(self):
        hand_texts = {text for _, text in hand_rows()}
        for seed in (1, 2, 3):
            for split in ("train", "holdout"):
                rows = gen_lines.generate(seed=seed, split=split, per_category=400, exclude=frozenset(hand_texts))
                self.assertEqual(set(), {row.text for row in rows} & hand_texts)

    def test_exclude_removes_a_line(self):
        victim = self.train[0].text
        rows = gen_lines.generate(seed=1, split="train", per_category=60, exclude=frozenset({victim}))
        self.assertNotIn(victim, {row.text for row in rows})


class HandFileTest(unittest.TestCase):
    def test_hand_file_has_all_categories(self):
        self.assertEqual(set(CATEGORIES), {category for category, _ in hand_rows()})

    def test_hand_file_has_100_lines_and_30_other_lines(self):
        rows = hand_rows()
        others = [text for category, text in rows if category == "other"]
        rest = [text for category, text in rows if category != "other"]
        self.assertGreaterEqual(len(rest), 100)
        self.assertGreaterEqual(len(others), 30)

    def test_every_non_other_category_has_hand_lines(self):
        rows = hand_rows()
        for category in CATEGORIES:
            self.assertGreaterEqual(sum(c == category for c, _ in rows), 15, category)

    def test_hand_lines_are_clean_and_unique(self):
        texts = [text for _, text in hand_rows()]
        for text in texts:
            self.assertRegex(text, CLEAN_TEXT)
        self.assertEqual(len(texts), len(set(texts)))

    def test_hand_lines_are_not_template_output_without_noise(self):
        clean = set()
        for split in ("train", "holdout"):
            clean |= {
                row.text for row in gen_lines.generate(seed=1, split=split, per_category=400, noise=0.0)
            }
        self.assertEqual(set(), {text for _, text in hand_rows()} & clean)


class CliTest(unittest.TestCase):
    def test_same_seed_gives_identical_output_twice(self):
        first = run_cli("--seed", "1")
        second = run_cli("--seed", "1")
        self.assertTrue(first)
        self.assertEqual(first, second)

    def test_output_is_category_tab_text(self):
        lines = run_cli("--seed", "1", "--per-category", "10").splitlines()
        self.assertEqual(70, len(lines))
        for line in lines:
            category, text = line.split("\t")
            self.assertIn(category, CATEGORIES)
            self.assertRegex(text, CLEAN_TEXT)

    def test_ids_flag_adds_a_third_column(self):
        lines = run_cli("--seed", "1", "--per-category", "5", "--ids").splitlines()
        for line in lines:
            self.assertEqual(3, len(line.split("\t")))

    def test_holdout_split_uses_holdout_templates(self):
        lines = run_cli("--seed", "1", "--per-category", "5", "--split", "holdout", "--ids").splitlines()
        self.assertTrue(all(".h" in line.split("\t")[2] for line in lines))

    def test_cli_output_has_no_hand_line(self):
        hand_texts = {text for _, text in hand_rows()}
        for split in ("train", "holdout"):
            out = run_cli("--seed", "1", "--per-category", "300", "--split", split)
            texts = {line.split("\t")[1] for line in out.splitlines()}
            self.assertEqual(set(), texts & hand_texts)

    def test_cli_train_and_holdout_share_no_template_id(self):
        def ids(split: str) -> set[str]:
            out = run_cli("--seed", "1", "--per-category", "50", "--split", split, "--ids")
            return {line.split("\t")[2] for line in out.splitlines()}

        self.assertEqual(set(), ids("train") & ids("holdout"))

    def test_missing_hand_file_is_an_error(self):
        result = subprocess.run(
            [sys.executable, str(HERE / "gen_lines.py"), "--hand", str(HERE / "no_such_file.tsv")],
            capture_output=True,
            text=True,
        )
        self.assertNotEqual(0, result.returncode)
        self.assertEqual("", result.stdout)

    def test_output_file_option_writes_the_same_rows(self):
        import tempfile

        with tempfile.TemporaryDirectory() as tmp:
            target = Path(tmp) / "train.tsv"
            run_cli("--seed", "1", "--per-category", "5", "--out", str(target))
            self.assertEqual(run_cli("--seed", "1", "--per-category", "5"), target.read_text(encoding="utf-8"))


if __name__ == "__main__":
    unittest.main()
