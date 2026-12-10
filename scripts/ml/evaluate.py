#!/usr/bin/env python3
"""Measure the exported classifier and write `model/report.md` (issue #62, ADR 0008).

Sets: `holdout` and `hand`, both as Vosk text (what the phone sees). `hand` as clean text is a third row.
The model is the file `model/callerclf.bin` (the quantized model, read with `clf_model.py`).

Definitions:
- Category accuracy: the top class is the true category.
- Action: `drop` for marketing, finance, bank_fraud; `pass` for courier, known_person,
  clinic_or_office; `ask` for other.
- Action accuracy: the action of the top class is the true action. This is the gate.
- Policy action accuracy: the action of the decision policy of ADR 0008 is the true action. The policy drops
  only if the top class is a drop class with p >= 0.85 and margin >= 0.20, and passes only if a pass class
  has p >= 0.50. Else it asks. It is lower, because an unsure drop line becomes `ask` (a safe error).
- Wrong-drop rate: the share of lines whose true action is not drop and that the policy drops.
- Coverage at t: the share of lines with top probability >= t. Accuracy at t counts only those lines.

Exit code 1 if on `hand` (Vosk text): wrong-drop rate > 3 % (at the drop threshold of the policy) or
action accuracy (top class) < 85 %.
"""

from __future__ import annotations

import argparse
import sys
from dataclasses import dataclass
from pathlib import Path
from typing import Callable, Sequence

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import clf_data  # noqa: E402
import clf_model  # noqa: E402

MODEL_FILE = HERE / "model" / "callerclf.bin"
REPORT_FILE = HERE / "model" / "report.md"
THRESHOLDS = (0.5, 0.6, 0.7, 0.85)
DROP_MIN_CONFIDENCE = 0.85
DROP_MIN_MARGIN = 0.20
PASS_MIN_CONFIDENCE = 0.50
MAX_WRONG_DROP = 0.03
MIN_ACTION_ACCURACY = 0.85
BASELINE = {"category": 0.43, "action": 0.51}  # the old rules on `hand`, from issue #62


@dataclass(frozen=True)
class Scored:
    truth: str
    predicted: str
    top: float
    margin: float


def score(model: clf_model.Model, rows: Sequence[tuple[str, str]]) -> list[Scored]:
    out = []
    for truth, text in rows:
        probs = model.predict(text)
        ranked = sorted(probs, reverse=True)
        out.append(Scored(truth, model.top_class(probs), ranked[0], ranked[0] - ranked[1]))
    return out


def policy_action(item: Scored) -> str:
    if item.predicted in clf_data.DROP_CLASSES and item.top >= DROP_MIN_CONFIDENCE and item.margin >= DROP_MIN_MARGIN:
        return "drop"
    if item.predicted in clf_data.PASS_CLASSES and item.top >= PASS_MIN_CONFIDENCE:
        return "pass"
    return "ask"


def ratio(count: int, total: int) -> float:
    return count / total if total else 0.0


def argmax_action(item: Scored) -> str:
    return clf_data.action_of(item.predicted)


def category_accuracy(items: Sequence[Scored]) -> float:
    return ratio(sum(i.truth == i.predicted for i in items), len(items))


def action_accuracy(items: Sequence[Scored], action: Callable[[Scored], str] = None) -> float:
    pick = action or argmax_action
    return ratio(sum(pick(i) == clf_data.action_of(i.truth) for i in items), len(items))


def policy_action_accuracy(items: Sequence[Scored]) -> float:
    return action_accuracy(items, policy_action)


def wrong_drop_rate(items: Sequence[Scored]) -> float:
    real = [i for i in items if clf_data.action_of(i.truth) != "drop"]
    return ratio(sum(policy_action(i) == "drop" for i in real), len(real))


def threshold_row(items: Sequence[Scored], t: float) -> tuple[float, float, float, float]:
    """Coverage, category accuracy and action accuracy of the lines with p >= t, and the wrong-drop rate at t."""
    covered = [i for i in items if i.top >= t]
    real = [i for i in items if clf_data.action_of(i.truth) != "drop"]
    wrong = sum(i.top >= t and i.predicted in clf_data.DROP_CLASSES for i in real)
    return (
        ratio(len(covered), len(items)),
        category_accuracy(covered),
        action_accuracy(covered),
        ratio(wrong, len(real)),
    )


def percent(value: float) -> str:
    return f"{value * 100:.1f}%"


def summary_row(name: str, items: Sequence[Scored]) -> str:
    return (
        f"| {name} | {len(items)} | {percent(category_accuracy(items))} | "
        f"{percent(action_accuracy(items))} | {percent(policy_action_accuracy(items))} | "
        f"{percent(wrong_drop_rate(items))} |"
    )


def threshold_rows(name: str, items: Sequence[Scored]) -> list[str]:
    rows = []
    for t in THRESHOLDS:
        coverage, cat, act, wrong = threshold_row(items, t)
        rows.append(f"| {name} | {t} | {percent(coverage)} | {percent(cat)} | {percent(act)} | {percent(wrong)} |")
    return rows


def category_rows(name: str, items: Sequence[Scored]) -> list[str]:
    rows = []
    for category in clf_data.CLASSES:
        part = [i for i in items if i.truth == category]
        rows.append(f"| {name} | {category} | {len(part)} | {percent(category_accuracy(part))} |")
    return rows


def failures(hand: Sequence[Scored]) -> list[str]:
    out = []
    if wrong_drop_rate(hand) > MAX_WRONG_DROP:
        out.append(f"wrong-drop rate on hand {percent(wrong_drop_rate(hand))} is above {percent(MAX_WRONG_DROP)}")
    if action_accuracy(hand) < MIN_ACTION_ACCURACY:
        out.append(f"action accuracy on hand {percent(action_accuracy(hand))} is below {percent(MIN_ACTION_ACCURACY)}")
    return out


def markdown(results: dict[str, Sequence[Scored]], size: int, features: int, problems: Sequence[str]) -> str:
    lines = [
        "# Tier A classifier: measured quality",
        "",
        "Issue #62. Made by `evaluate.py` from `model/callerclf.bin` (the quantized file that the phone reads).",
        f"Model file: {size} bytes, {features} features, hash space 2^{clf_model.HASH_BITS}.",
        "",
        "- `holdout`: Vosk text of other templates than `train` (1050 lines, 3 voices).",
        "- `hand`: lines written by hand, in wording that the grammar does not make (132 lines, 3 voices).",
        "- `hand (clean)`: the 132 hand lines as written, with no speech step.",
        "- Action accuracy: the action of the top class is the true action (drop, pass or ask). This is the gate.",
        "- Policy action accuracy: the action of the ADR 0008 policy (drop: p >= 0.85 and margin >= 0.20; pass: p >= 0.50;",
        "  else ask) is the true action. It is lower, because an unsure drop line becomes `ask`, which is a safe error.",
        "- Wrong-drop rate: the share of lines that must not drop (pass or ask) and that the policy drops.",
        "",
        "## Accuracy",
        "",
        "| set | lines | category accuracy | action accuracy | policy action accuracy | wrong-drop rate |",
        "| --- | --- | --- | --- | --- | --- |",
        *[summary_row(name, items) for name, items in results.items()],
        "",
        f"Old rules on `hand`: {percent(BASELINE['category'])} category, {percent(BASELINE['action'])} action (issue #62).",
        "",
        "## Coverage and accuracy by threshold",
        "",
        "Lines with top probability >= t. Accuracy counts only these lines. The action is the action of the top class.",
        "The last column is the share of lines that must not drop and that have a drop class on top with p >= t.",
        "",
        "| set | t | coverage | category accuracy | action accuracy | wrong-drop rate |",
        "| --- | --- | --- | --- | --- | --- |",
        *[row for name, items in results.items() for row in threshold_rows(name, items)],
        "",
        "## Accuracy by category",
        "",
        "| set | category | lines | category accuracy |",
        "| --- | --- | --- | --- |",
        *[row for name, items in results.items() for row in category_rows(name, items)],
        "",
        "## Gate (on `hand`, Vosk text)",
        "",
        f"Wrong-drop rate must be at most {percent(MAX_WRONG_DROP)}. Action accuracy must be at least {percent(MIN_ACTION_ACCURACY)}.",
        "",
        *(["Result: " + "; ".join(problems)] if problems else ["Result: pass."]),
        "",
    ]
    return "\n".join(lines)


def run(model_file: Path, report_file: Path) -> int:
    model = clf_model.read_model(model_file)
    results = {
        "holdout": score(model, clf_data.stt("holdout")),
        "hand": score(model, clf_data.stt("hand")),
        "hand (clean)": score(model, clf_data.clean("hand")),
    }
    problems = failures(results["hand"])
    text = markdown(results, model_file.stat().st_size, len(model.buckets), problems)
    report_file.write_text(text, encoding="utf-8")
    print(text)
    return 1 if problems else 0


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--model", type=Path, default=MODEL_FILE)
    parser.add_argument("--report", type=Path, default=REPORT_FILE)
    args = parser.parse_args(argv)
    return run(args.model, args.report)


if __name__ == "__main__":
    sys.exit(main())
