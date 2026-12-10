# Tier A classifier: measured quality

Issue #62. Made by `evaluate.py` from `model/callerclf.bin` (the quantized file that the phone reads).
Model file: 219897 bytes, 16904 features, hash space 2^18.

- `holdout`: Vosk text of other templates than `train` (1050 lines, 3 voices).
- `hand`: lines written by hand, in wording that the grammar does not make (132 lines, 3 voices).
- `hand (clean)`: the 132 hand lines as written, with no speech step.
- Action accuracy: the action of the top class is the true action (drop, pass or ask). This is the gate.
- Policy action accuracy: the action of the ADR 0008 policy (drop: p >= 0.85 and margin >= 0.20; pass: p >= 0.50;
  else ask) is the true action. It is lower, because an unsure drop line becomes `ask`, which is a safe error.
- Wrong-drop rate: the share of lines that must not drop (pass or ask) and that the policy drops.

## Accuracy

| set | lines | category accuracy | action accuracy | policy action accuracy | wrong-drop rate |
| --- | --- | --- | --- | --- | --- |
| holdout | 3150 | 89.7% | 93.3% | 79.2% | 0.0% |
| hand | 396 | 88.4% | 89.9% | 82.1% | 1.2% |
| hand (clean) | 132 | 90.2% | 91.7% | 83.3% | 1.2% |

Old rules on `hand`: 43.0% category, 51.0% action (issue #62).

## Coverage and accuracy by threshold

Lines with top probability >= t. Accuracy counts only these lines. The action is the action of the top class.
The last column is the share of lines that must not drop and that have a drop class on top with p >= t.

| set | t | coverage | category accuracy | action accuracy | wrong-drop rate |
| --- | --- | --- | --- | --- | --- |
| holdout | 0.5 | 92.1% | 92.6% | 95.7% | 0.8% |
| holdout | 0.6 | 85.1% | 95.3% | 97.7% | 0.3% |
| holdout | 0.7 | 77.9% | 97.6% | 98.6% | 0.0% |
| holdout | 0.85 | 62.5% | 99.4% | 99.5% | 0.0% |
| hand | 0.5 | 93.7% | 91.9% | 93.0% | 1.2% |
| hand | 0.6 | 89.1% | 94.9% | 95.8% | 1.2% |
| hand | 0.7 | 83.1% | 97.0% | 97.0% | 1.2% |
| hand | 0.85 | 72.2% | 98.3% | 98.3% | 1.2% |
| hand (clean) | 0.5 | 94.7% | 92.8% | 93.6% | 1.2% |
| hand (clean) | 0.6 | 90.2% | 95.8% | 95.8% | 1.2% |
| hand (clean) | 0.7 | 85.6% | 97.3% | 97.3% | 1.2% |
| hand (clean) | 0.85 | 72.7% | 97.9% | 97.9% | 1.2% |

## Accuracy by category

| set | category | lines | category accuracy |
| --- | --- | --- | --- |
| holdout | courier | 450 | 78.9% |
| holdout | known_person | 450 | 86.4% |
| holdout | clinic_or_office | 450 | 89.1% |
| holdout | marketing | 450 | 94.2% |
| holdout | finance | 450 | 90.9% |
| holdout | bank_fraud | 450 | 95.3% |
| holdout | other | 450 | 92.9% |
| hand | courier | 51 | 78.4% |
| hand | known_person | 51 | 100.0% |
| hand | clinic_or_office | 51 | 94.1% |
| hand | marketing | 51 | 96.1% |
| hand | finance | 51 | 88.2% |
| hand | bank_fraud | 51 | 94.1% |
| hand | other | 90 | 76.7% |
| hand (clean) | courier | 17 | 82.4% |
| hand (clean) | known_person | 17 | 100.0% |
| hand (clean) | clinic_or_office | 17 | 100.0% |
| hand (clean) | marketing | 17 | 100.0% |
| hand (clean) | finance | 17 | 88.2% |
| hand (clean) | bank_fraud | 17 | 94.1% |
| hand (clean) | other | 30 | 76.7% |

## Gate (on `hand`, Vosk text)

Wrong-drop rate must be at most 3.0%. Action accuracy must be at least 85.0%.

Result: pass.
