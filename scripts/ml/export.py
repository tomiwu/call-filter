#!/usr/bin/env python3
"""Train and export the Tier A model (issue #62): `model/callerclf.bin` and `model/golden.tsv`.

`golden.tsv` has 200 lines for the Kotlin parity test, with no header. Columns (tab separated):
the expected class, the 7 probabilities (class order of the model file, 6 decimals), the text.
The probabilities come from the quantized file, read back with `clf_model.py`.
The Kotlin test must accept a difference of 1e-4 in each probability.
"""

from __future__ import annotations

import argparse
import random
import sys
from pathlib import Path
from typing import Sequence

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import clf_data  # noqa: E402
import clf_model  # noqa: E402
import train  # noqa: E402

MODEL_FILE = HERE / "model" / "callerclf.bin"
GOLDEN_FILE = HERE / "model" / "golden.tsv"
GOLDEN_HOLDOUT = 130
GOLDEN_HAND = 60
MAX_BYTES = 1_000_000

EDGE_TEXTS = (
    "",
    "   ",
    "halo",
    "123 456 789",
    "Dzień Dobry, ZAŻÓŁĆ gęślą jaźń",
    "dzień dobry dzień dobry dzień dobry dzień dobry",
    "x",
    "dzwonię z banku w sprawie pana konta ' - ; ! ?",
    "paczka " * 40,
    "zażółć",
)


def golden_texts() -> list[tuple[str, str]]:
    """(source, text) pairs: 130 of holdout, 60 of hand, then the edge texts. Seeded, so the same each time."""
    holdout = random.Random(1).sample(clf_data.stt("holdout"), GOLDEN_HOLDOUT)
    hand = random.Random(2).sample(clf_data.stt("hand"), GOLDEN_HAND)
    return [t for _, t in holdout] + [t for _, t in hand] + list(EDGE_TEXTS)


def golden_lines(model: clf_model.Model, texts: Sequence[str]) -> list[str]:
    out = []
    for text in texts:
        probs = model.predict(text)
        cells = [model.top_class(probs)] + [f"{p:.6f}" for p in probs] + [text]
        out.append("\t".join(cells))
    return out


def export(model_file: Path, golden_file: Path) -> clf_model.Model:
    model = train.train_default()
    size = clf_model.write_model(model, model_file)
    if size >= MAX_BYTES:
        raise SystemExit(f"model file is {size} bytes, the limit is {MAX_BYTES}")
    # Read the file back: the golden values must come from the bytes that the phone reads.
    stored = clf_model.read_model(model_file)
    golden_file.write_text("\n".join(golden_lines(stored, golden_texts())) + "\n", encoding="utf-8")
    print(f"{model_file}: {size} bytes, {len(stored.buckets)} features; {golden_file}: {len(golden_texts())} lines")
    return stored


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--model", type=Path, default=MODEL_FILE)
    parser.add_argument("--golden", type=Path, default=GOLDEN_FILE)
    args = parser.parse_args(argv)
    export(args.model, args.golden)
    return 0


if __name__ == "__main__":
    sys.exit(main())
