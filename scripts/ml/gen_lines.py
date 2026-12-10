#!/usr/bin/env python3
"""Generate synthetic Polish caller lines for the 7 caller categories (issue #60).

Output: TSV, one line per row: category<TAB>text (add --ids for a third column, the body template id).
The text is lower case, has no punctuation, and has STT-like noise.
All data is invented (ADR 0003). Standard library only. Same seed, same output.

A line is: opener x intro x body x closer, with fillers between the parts.
The body carries the category. The template id of a line is the id of its body.
Train and holdout use different phrase lists, so no template id is in both sets.
"""

from __future__ import annotations

import argparse
import random
import re
import sys
from dataclasses import dataclass
from pathlib import Path
from typing import Sequence

import grammar_pl

SPLITS = ("train", "holdout")
DEFAULT_PER_CATEGORY = 300
HAND_FILE = Path(__file__).resolve().parent / "hand.tsv"

P_OPENER = 0.8
P_INTRO = 0.35
P_CLOSER = 0.5
P_FILLER = 0.3

# Per word, at noise level 1.0.
P_WORD_DROP = 0.04
P_LETTER_DROP = 0.04
P_MERGE = 0.05

_SLOT = re.compile(r"\{(\w+)\}")


@dataclass(frozen=True)
class Row:
    category: str
    text: str
    template_id: str


def make_rng(seed: int, label: str) -> random.Random:
    """A seeded generator. A string seed is hashed in a stable way, so runs repeat."""
    return random.Random(f"call-filter:{seed}:{label}")


def digit_words(rng: random.Random, length: int) -> str:
    return " ".join(rng.choice(grammar_pl.DIGIT_WORDS) for _ in range(length))


def _slot_value(rng: random.Random, name: str, cache: dict[str, str]) -> str:
    """One value per slot name for the whole line, so a name or an office repeats in the line."""
    if name not in cache:
        cache[name] = _draw(rng, name, cache)
    return cache[name]


def _draw(rng: random.Random, name: str, cache: dict[str, str]) -> str:
    simple = {
        "name": grammar_pl.NAMES,
        "courier": grammar_pl.COURIERS,
        "bank": grammar_pl.BANKS,
        "telco": grammar_pl.TELCOS,
        "hour": grammar_pl.HOURS,
        "day": grammar_pl.DAYS,
        "amount": grammar_pl.AMOUNTS,
        "product": grammar_pl.PRODUCTS,
        "street": grammar_pl.STREETS,
    }
    if name in simple:
        return rng.choice(simple[name])
    if name == "digits":
        return digit_words(rng, rng.randint(6, 9))
    office_forms = {"office": 0, "office_gen": 1, "office_loc": 2}
    if name in office_forms:
        if "office_index" not in cache:
            cache["office_index"] = str(rng.randrange(len(grammar_pl.OFFICES)))
        return grammar_pl.OFFICES[int(cache["office_index"])][office_forms[name]]
    raise KeyError(f"unknown slot {name}")  # a grammar bug; the tests catch it


def fill(rng: random.Random, template: str) -> str:
    cache: dict[str, str] = {}
    return _SLOT.sub(lambda match: _slot_value(rng, match.group(1), cache), template)


def _noisy_word(rng: random.Random, word: str, level: float) -> str:
    if len(word) >= 4 and rng.random() < P_LETTER_DROP * level:
        cut = rng.randrange(len(word))
        return word[:cut] + word[cut + 1 :]
    return word


def add_noise(rng: random.Random, text: str, level: float) -> str:
    """STT-like noise: drop a word, drop a letter, merge two words. Level 0 keeps the text."""
    if level <= 0:
        return text
    words = text.split(" ")
    kept = [word for word in words if len(words) <= 2 or rng.random() >= P_WORD_DROP * level]
    out: list[str] = []
    for word in map(lambda w: _noisy_word(rng, w, level), kept):
        if out and rng.random() < P_MERGE * level:
            out[-1] = out[-1] + word
        else:
            out.append(word)
    return " ".join(out) if out else text


def _maybe(rng: random.Random, probability: float, pool: Sequence[str]) -> list[str]:
    return [rng.choice(pool)] if rng.random() < probability else []


def _compose(rng: random.Random, split: str, body: str) -> str:
    filler = grammar_pl.FILLERS[split]
    parts = (
        _maybe(rng, P_OPENER, grammar_pl.OPENERS[split])
        + _maybe(rng, P_FILLER, filler)
        + _maybe(rng, P_INTRO, grammar_pl.INTROS[split])
        + _maybe(rng, P_FILLER, filler)
        + [body]
        + _maybe(rng, P_FILLER, filler)
        + _maybe(rng, P_CLOSER, grammar_pl.CLOSERS[split])
    )
    return " ".join(fill(rng, " ".join(parts)).lower().split())



def component_ids(split: str) -> frozenset[str]:
    """Ids of every template component (opener, intro, filler, closer, body) of one split."""
    letter = split[0]
    pools = {
        "opener": grammar_pl.OPENERS[split],
        "intro": grammar_pl.INTROS[split],
        "filler": grammar_pl.FILLERS[split],
        "closer": grammar_pl.CLOSERS[split],
    }
    ids = {f"{kind}.{letter}{index:02d}" for kind, pool in pools.items() for index in range(len(pool))}
    for category in grammar_pl.CATEGORIES:
        ids |= {f"{category}.{letter}{index:02d}" for index in range(len(grammar_pl.BODIES[category][split]))}
    return frozenset(ids)


def _one_row(rng: random.Random, category: str, split: str, noise: float) -> Row:
    bodies = grammar_pl.BODIES[category][split]
    index = rng.randrange(len(bodies))
    clean = _compose(rng, split, bodies[index])
    noisy = add_noise(rng, clean, noise)
    return Row(category, noisy, f"{category}.{split[0]}{index:02d}")


def generate(
    seed: int,
    split: str,
    per_category: int,
    noise: float = 1.0,
    exclude: frozenset[str] = frozenset(),
) -> list[Row]:
    """Rows of one split: per_category unique lines for each category, shuffled.

    A line in `exclude` is never returned. If a category has no more new lines
    after many tries, it returns fewer rows.
    """
    rng = make_rng(seed, split)
    rows: list[Row] = []
    seen: set[str] = set(exclude)
    for category in grammar_pl.CATEGORIES:
        made = 0
        tries = 0
        while made < per_category and tries < per_category * 50:
            tries += 1
            row = _one_row(rng, category, split, noise)
            if row.text not in seen:
                seen.add(row.text)
                rows.append(row)
                made += 1
    rng.shuffle(rows)
    return rows


def load_tsv(path: Path) -> list[tuple[str, str]]:
    pairs: list[tuple[str, str]] = []
    for line in path.read_text(encoding="utf-8").splitlines():
        if line.strip():
            category, text = line.split("\t")[:2]
            pairs.append((category, text))
    return pairs


def _format(rows: Sequence[Row], with_ids: bool) -> str:
    fields = (lambda r: (r.category, r.text, r.template_id)) if with_ids else (lambda r: (r.category, r.text))
    return "".join("\t".join(fields(row)) + "\n" for row in rows)


def _parse_args(argv: Sequence[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="Generate synthetic caller lines (TSV: category, text).")
    parser.add_argument("--seed", type=int, default=1, help="random seed (default 1)")
    parser.add_argument("--split", choices=SPLITS, default="train", help="template set (default train)")
    parser.add_argument("--per-category", type=int, default=DEFAULT_PER_CATEGORY, help="lines for each category")
    parser.add_argument("--noise", type=float, default=1.0, help="STT noise level, 0 for none (default 1)")
    parser.add_argument("--ids", action="store_true", help="add the body template id as a third column")
    parser.add_argument("--hand", type=Path, default=HAND_FILE, help="hand.tsv: its lines are never generated")
    parser.add_argument("--out", type=Path, help="write to this file instead of stdout")
    return parser.parse_args(argv)


def main(argv: Sequence[str] | None = None) -> int:
    args = _parse_args(argv)
    exclude = frozenset(text for _, text in load_tsv(args.hand)) if args.hand.exists() else frozenset()
    rows = generate(args.seed, args.split, args.per_category, args.noise, exclude)
    text = _format(rows, args.ids)
    if args.out:
        args.out.write_text(text, encoding="utf-8")
    else:
        sys.stdout.write(text)
    return 0


if __name__ == "__main__":
    sys.exit(main())
