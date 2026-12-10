#!/usr/bin/env python3
"""Vosk word error rate per voice, from the result TSV files of transcribe.py (issue #61).

WER = total word errors / total reference words (not the mean of per-line rates).
Usage: report.py holdout=data/vosk_holdout.tsv hand=data/vosk_hand.tsv [--out FILE]
"""

from __future__ import annotations

import argparse
import sys
from collections import defaultdict
from dataclasses import dataclass
from pathlib import Path
from typing import Callable, Iterable, Sequence

COLUMNS = 6  # category, vosk_text, errors, ref_words, voice, line


class ReportError(Exception):
    """A result row is malformed."""


@dataclass(frozen=True)
class Row:
    category: str
    voice: str
    errors: int
    ref_words: int
    empty: bool


@dataclass(frozen=True)
class Stat:
    clips: int
    ref_words: int
    errors: int

    @property
    def wer(self) -> float:
        return self.errors / self.ref_words if self.ref_words else 0.0


def parse_rows(lines: Iterable[str]) -> list[Row]:
    rows: list[Row] = []
    for number, line in enumerate(lines, start=1):
        if not line.strip("\n"):
            continue
        fields = line.rstrip("\n").split("\t")
        if len(fields) < COLUMNS:
            raise ReportError(f"row {number}: expected {COLUMNS} columns, got {len(fields)}")
        try:
            rows.append(Row(fields[0], fields[4], int(fields[2]), int(fields[3]), not fields[1].strip()))
        except ValueError as error:
            raise ReportError(f"row {number}: errors and ref_words must be integers") from error
    return rows


def wer_by(rows: Iterable[Row], key: Callable[[Row], str]) -> dict[str, Stat]:
    totals: dict[str, list[int]] = defaultdict(lambda: [0, 0, 0])
    for row in rows:
        entry = totals[key(row)]
        entry[0] += 1
        entry[1] += row.ref_words
        entry[2] += row.errors
    return {name: Stat(*values) for name, values in sorted(totals.items())}


def _line(*cells: object) -> str:
    return "| " + " | ".join(str(cell) for cell in cells) + " |"


def _stat_row(*labels: str, stat: Stat) -> str:
    return _line(*labels, stat.clips, stat.ref_words, stat.errors, f"{stat.wer * 100:.1f}%")


def markdown(sets: dict[str, list[Row]]) -> str:
    out = ["## Word error rate per voice", "", _line("set", "voice", "clips", "ref words", "errors", "WER"), _line(*["---"] * 6)]
    for name, rows in sets.items():
        by_voice = wer_by(rows, lambda row: row.voice)
        out += [_stat_row(name, voice, stat=stat) for voice, stat in by_voice.items()]
        out.append(_stat_row(name, "all", stat=wer_by(rows, lambda row: "all")["all"] if rows else Stat(0, 0, 0)))
    out += ["", "## Word error rate per category", "", _line("set", "category", "clips", "ref words", "errors", "WER"), _line(*["---"] * 6)]
    for name, rows in sets.items():
        out += [_stat_row(name, cat, stat=stat) for cat, stat in wer_by(rows, lambda row: row.category).items()]
    out += ["", "## Clips with empty Vosk text", "", _line("set", "voice", "empty clips"), _line("---", "---", "---")]
    for name, rows in sets.items():
        empty = wer_by((row for row in rows if row.empty), lambda row: row.voice)
        out += [_line(name, voice, stat.clips) for voice, stat in empty.items()] or [_line(name, "-", 0)]
    return "\n".join(out) + "\n"


def _parse_args(argv: Sequence[str] | None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="WER per voice from transcribe.py result files.")
    parser.add_argument("sets", nargs="+", metavar="NAME=FILE", help="a set name and its result TSV")
    parser.add_argument("--out", type=Path, help="write Markdown to this file instead of stdout")
    return parser.parse_args(argv)


def main(argv: Sequence[str] | None = None) -> int:
    args = _parse_args(argv)
    try:
        sets = {}
        for spec in args.sets:
            name, _, path = spec.partition("=")
            if not path:
                raise ReportError(f"expected NAME=FILE, got {spec}")
            sets[name] = parse_rows(Path(path).read_text(encoding="utf-8").splitlines())
    except (ReportError, OSError) as error:
        print(f"report: {error}", file=sys.stderr)
        return 1
    text = markdown(sets)
    if args.out:
        args.out.write_text(text, encoding="utf-8")
    else:
        sys.stdout.write(text)
    return 0


if __name__ == "__main__":
    sys.exit(main())
