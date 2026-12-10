"""Load the sets for the classifier (issue #62). Text only. The standard library only.

- `stt(name)`: the Vosk text of a set (`data/vosk_<name>.tsv`): what the phone sees.
- `clean(name)`: the source lines of a set, before speech (same lines as the `line` column).
"""

from __future__ import annotations

import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import gen_lines  # noqa: E402
import grammar_pl  # noqa: E402

DATA = HERE / "data"
HAND = HERE / "hand.tsv"
STORED_SEED = 1
STORED_PER_CATEGORY = 150  # the stored sets: gen_lines.py --seed 1 --per-category 150 --noise 0
CLASSES = grammar_pl.CATEGORIES
PASS_CLASSES = frozenset({"courier", "known_person", "clinic_or_office"})
DROP_CLASSES = frozenset({"marketing", "finance", "bank_fraud"})


def action_of(category: str) -> str:
    """The action of ADR 0008 for a true category: drop, pass or ask (`other`)."""
    if category in DROP_CLASSES:
        return "drop"
    return "pass" if category in PASS_CLASSES else "ask"


def stt(name: str, data_dir: Path = DATA) -> list[tuple[str, str]]:
    rows: list[tuple[str, str]] = []
    for row in (data_dir / f"vosk_{name}.tsv").read_text(encoding="utf-8").splitlines():
        if row.strip():
            category, text = row.split("\t")[:2]
            rows.append((category, text))
    return rows


def clean(name: str) -> list[tuple[str, str]]:
    if name == "hand":
        return gen_lines.load_tsv(HAND)
    exclude = frozenset(text for _, text in gen_lines.load_tsv(HAND))
    rows = gen_lines.generate(STORED_SEED, name, STORED_PER_CATEGORY, 0.0, exclude)
    return [(row.category, row.text) for row in rows]
