# Vosk word error rate on the synthetic phone-line clips

Issue #61. Made by `report.py` from `data/vosk_*.tsv` (tables) plus notes. Make the tables again with the command at the end.

## What was measured

- Source lines: `train` and `holdout` from `gen_lines.py --seed 1 --per-category 150 --noise 0` (1050 lines each), and `hand.tsv` (132 lines).
- Voices: the 3 Piper voices `gosia`, `darkman`, `mc_speech` (`pl_PL-<name>-medium`), 3 clips for each line (3150 clips for `train`, 3150 for `holdout`, 396 for `hand`).
- Phone line (`phone_line.py`, seed 1): 8 kHz, band 300-3400 Hz, mu-law round trip, white noise at a random SNR of 15-30 dB, random gain of -6 to +6 dB.
- Recognizer: `vosk-model-small-pl-0.22` (the model of the app), 16 kHz after upsampling, chunks of 100 ms, no grammar.
- WER = total word errors / total reference words. The reference is the source line (clean text, no digits).

## What was not measured

- The 3 macOS `say -v Zosia` voices (3 rates). The box has no macOS. `speak.sh --voices say` makes them on a Mac. See `README.md`.
- Real calls. The voices are synthetic and clean, so the real error rate is probably higher.

## Notes

- The text of the sets has no injected STT noise (`--noise 0`). With the default noise, the first holdout run gave 23.4% WER, because the reference had errors that Vosk never made.
- `known_person` has the highest WER of the categories (17-20% on `train` and `holdout`).
- No clip gave an empty Vosk text.

## Word error rate per voice

| set | voice | clips | ref words | errors | WER |
| --- | --- | --- | --- | --- | --- |
| train | darkman | 1050 | 13780 | 2184 | 15.8% |
| train | gosia | 1050 | 13780 | 1390 | 10.1% |
| train | mc_speech | 1050 | 13780 | 2059 | 14.9% |
| train | all | 3150 | 41340 | 5633 | 13.6% |
| holdout | darkman | 1050 | 15464 | 2724 | 17.6% |
| holdout | gosia | 1050 | 15464 | 1367 | 8.8% |
| holdout | mc_speech | 1050 | 15464 | 2004 | 13.0% |
| holdout | all | 3150 | 46392 | 6095 | 13.1% |
| hand | darkman | 132 | 1209 | 138 | 11.4% |
| hand | gosia | 132 | 1209 | 121 | 10.0% |
| hand | mc_speech | 132 | 1209 | 152 | 12.6% |
| hand | all | 396 | 3627 | 411 | 11.3% |

## Word error rate per category

| set | category | clips | ref words | errors | WER |
| --- | --- | --- | --- | --- | --- |
| train | bank_fraud | 450 | 6642 | 969 | 14.6% |
| train | clinic_or_office | 450 | 6000 | 862 | 14.4% |
| train | courier | 450 | 6030 | 871 | 14.4% |
| train | finance | 450 | 5691 | 632 | 11.1% |
| train | known_person | 450 | 5895 | 1016 | 17.2% |
| train | marketing | 450 | 6099 | 676 | 11.1% |
| train | other | 450 | 4983 | 607 | 12.2% |
| holdout | bank_fraud | 450 | 7833 | 1259 | 16.1% |
| holdout | clinic_or_office | 450 | 6105 | 574 | 9.4% |
| holdout | courier | 450 | 6855 | 976 | 14.2% |
| holdout | finance | 450 | 6849 | 651 | 9.5% |
| holdout | known_person | 450 | 6564 | 1302 | 19.8% |
| holdout | marketing | 450 | 6339 | 659 | 10.4% |
| holdout | other | 450 | 5847 | 674 | 11.5% |
| hand | bank_fraud | 51 | 555 | 58 | 10.5% |
| hand | clinic_or_office | 51 | 495 | 62 | 12.5% |
| hand | courier | 51 | 501 | 52 | 10.4% |
| hand | finance | 51 | 474 | 41 | 8.6% |
| hand | known_person | 51 | 486 | 81 | 16.7% |
| hand | marketing | 51 | 519 | 41 | 7.9% |
| hand | other | 90 | 597 | 76 | 12.7% |

## Clips with empty Vosk text

| set | voice | empty clips |
| --- | --- | --- |
| train | - | 0 |
| holdout | - | 0 |
| hand | - | 0 |

## How to make this file again

```bash
python3 scripts/ml/report.py train=scripts/ml/data/vosk_train.tsv holdout=scripts/ml/data/vosk_holdout.tsv hand=scripts/ml/data/vosk_hand.tsv
```
