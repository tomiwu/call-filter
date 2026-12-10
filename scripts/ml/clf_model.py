"""Tier A caller classifier: features, model file format and prediction (ADR 0008, issue #62).

This module is the reference for the Kotlin reader. It uses the standard library only.
The Kotlin parity test reads `model/golden.tsv`, which `export.py` writes with `predict` below.

Feature rules (the Kotlin code must do the same):

1. Lower case the text. A token is a maximal run of letters (Unicode letters, no digits, no marks of
   punctuation). Other characters split tokens.
2. For each token `t`: the feature `w:t`.
3. For each pair of next tokens `a b`: the feature `b:a b` (one space).
4. For each token `t`: let `p` = `<` + `t` + `>`. For each n in 3, 4, 5 and each window of n
   characters of `p`: the feature `c:<window>`.
5. Hash of a feature: FNV-1a over the UTF-8 bytes, 32 bit, start value = the seed of the model file
   (the standard FNV start value is 0x811C9DC5), prime 16777619. Then `h ^= h >> 16` and
   bucket = `h & (2^hash_bits - 1)`.
6. Count the features of each bucket. Weight of a bucket = (1 + ln(count)) * idf. A bucket that is not
   in the model file is skipped. Scale the weights to unit length (L2).
7. logit(class) = bias(class) + scale(class) * sum(weight * int8 weight). Probabilities = softmax.

File layout (little endian, version 1):

    4 bytes   magic "CCLF"
    u16       version = 1
    u8        hash_bits
    u8        class count K
    u32       seed
    u32       feature count F
    K times   u8 length, UTF-8 name
    K * f32   scale of each class
    K * f32   bias of each class
    F * u32   bucket numbers, ascending
    F * f16   idf of each bucket
    F * K * i8  weights, feature after feature (feature 0: class 0..K-1, feature 1: ...)
"""

from __future__ import annotations

import math
import struct
from collections import Counter
from dataclasses import dataclass
from functools import cached_property
from pathlib import Path
from typing import Sequence

MAGIC = b"CCLF"
VERSION = 1
HASH_BITS = 18
SEED = 0x811C9DC5
CHAR_NGRAMS = (3, 4, 5)
FNV_PRIME = 16777619
MASK32 = 0xFFFFFFFF
INT8_MAX = 127
HEADER = struct.Struct("<4sHBBII")


class ModelError(Exception):
    """The model file is not valid."""


def tokens(text: str) -> list[str]:
    """Maximal runs of letters in the lower-cased text."""
    out: list[str] = []
    current: list[str] = []
    for char in text.lower():
        if char.isalpha():
            current.append(char)
        elif current:
            out.append("".join(current))
            current = []
    if current:
        out.append("".join(current))
    return out


def features(text: str) -> list[str]:
    """Word 1-grams, word 2-grams and character 3-5-grams (with `<` and `>` around each word)."""
    words = tokens(text)
    out = [f"w:{word}" for word in words]
    out += [f"b:{a} {b}" for a, b in zip(words, words[1:])]
    for word in words:
        padded = f"<{word}>"
        for n in CHAR_NGRAMS:
            out += [f"c:{padded[i:i + n]}" for i in range(len(padded) - n + 1)]
    return out


def bucket(feature: str, seed: int = SEED, hash_bits: int = HASH_BITS) -> int:
    h = seed & MASK32
    for byte in feature.encode("utf-8"):
        h = ((h ^ byte) * FNV_PRIME) & MASK32
    h ^= h >> 16
    return h & ((1 << hash_bits) - 1)


def bucket_counts(text: str, seed: int = SEED, hash_bits: int = HASH_BITS) -> Counter:
    return Counter(bucket(feature, seed, hash_bits) for feature in features(text))


def round_half(value: float) -> float:
    """The value as it is after a trip through float16."""
    return struct.unpack("<e", struct.pack("<e", value))[0]


def sparse_vector(counts: dict[int, int], idf: dict[int, float]) -> dict[int, float]:
    """The unit-length tf-idf vector. Buckets without an idf are skipped."""
    raw = {b: (1.0 + math.log(c)) * idf[b] for b, c in counts.items() if b in idf}
    norm = math.sqrt(sum(v * v for v in raw.values()))
    if norm == 0.0:
        return {}
    return {b: v / norm for b, v in raw.items()}


@dataclass(frozen=True)
class Model:
    classes: tuple[str, ...]
    seed: int
    hash_bits: int
    scale: tuple[float, ...]
    bias: tuple[float, ...]
    buckets: tuple[int, ...]
    idf: tuple[float, ...]
    weights: tuple[tuple[int, ...], ...]  # one tuple of K int8 values for each feature

    @cached_property
    def _idf_by_bucket(self) -> dict[int, float]:
        return dict(zip(self.buckets, self.idf))

    @cached_property
    def _row_by_bucket(self) -> dict[int, int]:
        return {b: i for i, b in enumerate(self.buckets)}

    def logits(self, text: str) -> list[float]:
        counts = bucket_counts(text, self.seed, self.hash_bits)
        vector = sparse_vector(counts, self._idf_by_bucket)
        sums = [0.0] * len(self.classes)
        for b, value in vector.items():
            for k, q in enumerate(self.weights[self._row_by_bucket[b]]):
                sums[k] += value * q
        return [self.bias[k] + self.scale[k] * sums[k] for k in range(len(self.classes))]

    def predict(self, text: str) -> list[float]:
        return softmax(self.logits(text))

    def top_class(self, probabilities: Sequence[float]) -> str:
        return self.classes[max(range(len(probabilities)), key=probabilities.__getitem__)]


def softmax(logits: Sequence[float]) -> list[float]:
    top = max(logits)
    exps = [math.exp(x - top) for x in logits]
    total = sum(exps)
    return [e / total for e in exps]


def quantize(
    classes: Sequence[str],
    columns: Sequence[int],
    idf: Sequence[float],
    weights: Sequence[Sequence[float]],
    bias: Sequence[float],
    seed: int = SEED,
    hash_bits: int = HASH_BITS,
) -> Model:
    """Make the model of the file: idf as float16, weights as int8 with one scale for each class."""
    k = len(classes)
    order = sorted(range(len(columns)), key=columns.__getitem__)
    top = [max((abs(weights[i][c]) for i in order), default=0.0) for c in range(k)]
    scale = tuple((t / INT8_MAX) if t > 0 else 1.0 for t in top)
    rows = tuple(
        tuple(max(-INT8_MAX, min(INT8_MAX, round(weights[i][c] / scale[c]))) for c in range(k)) for i in order
    )
    return Model(
        classes=tuple(classes),
        seed=seed,
        hash_bits=hash_bits,
        scale=tuple(struct.unpack("<f", struct.pack("<f", s))[0] for s in scale),
        bias=tuple(struct.unpack("<f", struct.pack("<f", b))[0] for b in bias),
        buckets=tuple(columns[i] for i in order),
        idf=tuple(round_half(idf[i]) for i in order),
        weights=rows,
    )


def to_bytes(model: Model) -> bytes:
    k = len(model.classes)
    f = len(model.buckets)
    parts = [HEADER.pack(MAGIC, VERSION, model.hash_bits, k, model.seed, f)]
    for name in model.classes:
        raw = name.encode("utf-8")
        parts.append(bytes([len(raw)]) + raw)
    parts.append(struct.pack(f"<{k}f", *model.scale))
    parts.append(struct.pack(f"<{k}f", *model.bias))
    parts.append(struct.pack(f"<{f}I", *model.buckets))
    parts.append(struct.pack(f"<{f}e", *model.idf))
    parts.append(b"".join(struct.pack(f"<{k}b", *row) for row in model.weights))
    return b"".join(parts)


def from_bytes(data: bytes) -> Model:
    if len(data) < HEADER.size:
        raise ModelError("file is too short")
    magic, version, hash_bits, k, seed, f = HEADER.unpack_from(data, 0)
    if magic != MAGIC:
        raise ModelError("bad magic")
    if version != VERSION:
        raise ModelError(f"unknown version {version}")
    pos = HEADER.size
    names: list[str] = []
    for _ in range(k):
        if pos >= len(data):
            raise ModelError("file ends inside the class names")
        length = data[pos]
        try:
            names.append(data[pos + 1 : pos + 1 + length].decode("utf-8"))
        except UnicodeDecodeError as error:
            raise ModelError("class name is not UTF-8") from error
        pos += 1 + length
    expected = pos + 8 * k + f * (4 + 2 + k)
    if len(data) != expected:
        raise ModelError(f"size {len(data)} does not match the header (expected {expected})")
    scale = struct.unpack_from(f"<{k}f", data, pos)
    pos += 4 * k
    bias = struct.unpack_from(f"<{k}f", data, pos)
    pos += 4 * k
    buckets = struct.unpack_from(f"<{f}I", data, pos)
    pos += 4 * f
    idf = struct.unpack_from(f"<{f}e", data, pos)
    pos += 2 * f
    flat = struct.unpack_from(f"<{f * k}b", data, pos)
    rows = tuple(tuple(flat[i * k : (i + 1) * k]) for i in range(f))
    return Model(tuple(names), seed, hash_bits, scale, bias, buckets, idf, rows)


def write_model(model: Model, path: Path) -> int:
    data = to_bytes(model)
    path.write_bytes(data)
    return len(data)


def read_model(path: Path) -> Model:
    return from_bytes(path.read_bytes())
