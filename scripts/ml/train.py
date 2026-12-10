#!/usr/bin/env python3
"""Train the Tier A caller classifier (issue #62, ADR 0008). The standard library only.

Features: hashed word 1-2-grams and character 3-5-grams (2^18 buckets), tf-idf, then multinomial
logistic regression with L2, fitted by SGD (the L2 term is exact, with a global scale).
Train data: the Vosk text of `train` (weight 1) plus the clean source lines of `train` (weight 0.3).

`export.py` calls `train_default()` and writes the model file. Run this file to see the fit alone.
"""

from __future__ import annotations

import argparse
import math
import random
import sys
from dataclasses import dataclass
from pathlib import Path
from typing import Sequence

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import clf_data  # noqa: E402
import clf_model  # noqa: E402

CLEAN_WEIGHT = 0.3
MIN_DF = 2
EPOCHS = 40
LEARNING_RATE = 2.0
L2 = 1e-7
SEED = 1
RENORM_BELOW = 1e-8


@dataclass(frozen=True)
class Sample:
    category: str
    text: str
    weight: float = 1.0


@dataclass(frozen=True)
class Fit:
    """Float result of the fit. `columns[i]` is the bucket of feature i."""

    classes: tuple[str, ...]
    columns: tuple[int, ...]
    idf: tuple[float, ...]
    weights: tuple[tuple[float, ...], ...]
    bias: tuple[float, ...]


def build_idf(counts: Sequence[dict[int, int]], min_df: int) -> dict[int, float]:
    """Smooth idf = ln((1 + N) / (1 + df)) + 1 as float16, for each bucket with df >= min_df."""
    df: dict[int, int] = {}
    for doc in counts:
        for b in doc:
            df[b] = df.get(b, 0) + 1
    n = len(counts)
    return {b: clf_model.round_half(math.log((1 + n) / (1 + d)) + 1.0) for b, d in df.items() if d >= min_df}


def vectorize(
    samples: Sequence[Sample], idf: dict[int, float], column: dict[int, int]
) -> list[list[tuple[int, float]]]:
    out = []
    for sample in samples:
        vector = clf_model.sparse_vector(clf_model.bucket_counts(sample.text), idf)
        out.append([(column[b], v) for b, v in vector.items()])
    return out


def softmax_of(weights: list[list[float]], bias: list[float], scale: float, vector: list[tuple[int, float]]):
    logits = list(bias)
    for col, value in vector:
        row = weights[col]
        for k in range(len(logits)):
            logits[k] += scale * row[k] * value
    return clf_model.softmax(logits)


def sgd_epoch(
    order: Sequence[int],
    vectors: list[list[tuple[int, float]]],
    labels: Sequence[int],
    sample_weights: Sequence[float],
    state: "SgdState",
    lr: float,
    l2: float,
) -> None:
    for i in order:
        probs = softmax_of(state.weights, state.bias, state.scale, vectors[i])
        state.scale *= 1.0 - lr * l2
        if state.scale < RENORM_BELOW:
            state.renormalize()
        step = lr * sample_weights[i] / state.scale
        for k in range(len(probs)):
            grad = probs[k] - (1.0 if k == labels[i] else 0.0)
            state.bias[k] -= lr * sample_weights[i] * grad
            for col, value in vectors[i]:
                state.weights[col][k] -= step * grad * value


@dataclass
class SgdState:
    weights: list[list[float]]
    bias: list[float]
    scale: float = 1.0

    def renormalize(self) -> None:
        for row in self.weights:
            for k in range(len(row)):
                row[k] *= self.scale
        self.scale = 1.0


def fit(
    samples: Sequence[Sample],
    classes: Sequence[str] = clf_data.CLASSES,
    min_df: int = MIN_DF,
    epochs: int = EPOCHS,
    lr: float = LEARNING_RATE,
    l2: float = L2,
    seed: int = SEED,
) -> Fit:
    counts = [clf_model.bucket_counts(s.text) for s in samples]
    idf = build_idf(counts, min_df)
    columns = sorted(idf)
    column = {b: i for i, b in enumerate(columns)}
    vectors = vectorize(samples, idf, column)
    index = {name: i for i, name in enumerate(classes)}
    labels = [index[s.category] for s in samples]
    state = SgdState([[0.0] * len(classes) for _ in columns], [0.0] * len(classes))
    rng = random.Random(seed)
    order = list(range(len(samples)))
    sample_weights = [s.weight for s in samples]
    for epoch in range(epochs):
        rng.shuffle(order)
        sgd_epoch(order, vectors, labels, sample_weights, state, lr / (1.0 + 0.1 * epoch), l2)
    state.renormalize()
    return Fit(
        classes=tuple(classes),
        columns=tuple(columns),
        idf=tuple(idf[b] for b in columns),
        weights=tuple(tuple(row) for row in state.weights),
        bias=tuple(state.bias),
    )


def to_model(result: Fit) -> clf_model.Model:
    return clf_model.quantize(result.classes, result.columns, result.idf, result.weights, result.bias)


def default_samples() -> list[Sample]:
    stt = [Sample(c, t) for c, t in clf_data.stt("train")]
    clean = [Sample(c, t, CLEAN_WEIGHT) for c, t in clf_data.clean("train")]
    return stt + clean


def train_default() -> clf_model.Model:
    return to_model(fit(default_samples()))


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.parse_args(argv)
    model = train_default()
    train = clf_data.stt("train")
    right = sum(model.top_class(model.predict(t)) == c for c, t in train)
    print(f"features: {len(model.buckets)}, train category accuracy: {right / len(train):.1%}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
