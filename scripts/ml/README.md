# scripts/ml: training and test text for the caller classifier

This folder makes the text data for the 7 caller categories of ADR 0008.
All text is invented (ADR 0003). It holds no real caller, number, or call audio.
Python 3. `gen_lines.py`, `report.py`, `phone_line.py`, the classifier scripts (`clf_*.py`, `train.py`, `export.py`, `evaluate.py`) and the tests use the standard library only.
`synth.py` and `transcribe.py` also need `piper-tts` and `vosk` (see "Speech and Vosk" below).
The scripts are not part of the app.

The text is Polish, because the caller speaks Polish. The Polish is training data only.
All code and all documents are English.

## Files

| File | Purpose |
| --- | --- |
| `gen_lines.py` | Generator. Writes TSV: `category<TAB>text`. |
| `grammar_pl.py` | Data for the generator: phrases, names, couriers, banks, telcos, offices, hours, digit words. |
| `hand.tsv` | Lines written by hand, in other wording. 102 lines in the 6 main categories and 30 `other` lines (wrong number, a friend, a question). Use it as a test set. The generator never writes a line that is in this file. |
| `test_gen_lines.py` | Tests of the generator and of `hand.tsv`. |
| `speak.sh` | Speaks a source TSV with synthetic voices and makes it sound like a phone line. Calls `synth.py`, then `phone_line.py`. |
| `synth.py` | Voices: Piper `pl_PL-gosia-medium`, `pl_PL-darkman-medium`, `pl_PL-mc_speech-medium`; macOS `say -v Zosia` at 3 rates. |
| `phone_line.py` | ffmpeg: 8 kHz, band 300-3400 Hz, mu-law round trip, white noise at 15-30 dB SNR, random gain (-6 to +6 dB). |
| `transcribe.py` | Vosk `vosk-model-small-pl-0.22`, same path as the app. Writes the result TSV and the partials TSV. |
| `report.py` | Word error rate per voice and per category from the result TSV files. |
| `requirements-speech.txt` | Pinned `vosk` and `piper-tts`. |
| `data/` | Stored text results: `vosk_<set>.tsv` and `vosk_<set>.partials.tsv`. No audio. |
| `report.md` | The Vosk word error rate per voice and per category, with the method and its limits. |
| `clf_model.py` | Tier A features (word 1-2-grams, character 3-5-grams, hash 2^18), the model file format and the reference `predict`. The Kotlin reader follows it. |
| `clf_data.py` | Loads the sets (Vosk text and clean text) and maps a category to its action. |
| `train.py` | Tf-idf and multinomial logistic regression (SGD, L2). Train data: `train` Vosk text (weight 1) plus the clean `train` lines (weight 0.3). |
| `export.py` | Trains and writes `model/callerclf.bin` and `model/golden.tsv`. |
| `evaluate.py` | Measures `model/callerclf.bin` on `holdout` and `hand` and writes `model/report.md`. Exit code 1 if the gate on `hand` fails. |
| `model/` | `callerclf.bin` (the model, about 220 kB), `golden.tsv` (200 lines for the Kotlin parity test), `report.md` (accuracy, coverage by threshold). |
| `test_clf.py` | Tests of the classifier scripts and of the files in `model/`. |

Categories: `courier`, `known_person`, `clinic_or_office`, `marketing`, `finance`, `bank_fraud`, `other`.

## How to run

```bash
# Training text, 300 lines for each category, to stdout
python3 scripts/ml/gen_lines.py --seed 1

# Holdout text (other templates), to a file
python3 scripts/ml/gen_lines.py --seed 1 --split holdout --out /tmp/holdout.tsv

# Show the template id of each line in a third column
python3 scripts/ml/gen_lines.py --seed 1 --per-category 5 --ids
```

Options: `--seed N`, `--split train|holdout`, `--per-category N`, `--noise X` (0 = none, default 1), `--ids`, `--hand FILE`, `--out FILE`.
The same seed and options give the same output.

## How the text is made

A line is `opener x intro x body x closer`, with fillers (`yyy`, `no`, ...) between the parts.
The body carries the category. Each category has 40 train bodies and 10 holdout bodies.
Slots in a body are filled with names, couriers, banks, telcos, offices, digit-word numbers, hours, days, amounts, products and streets.

Then the generator makes the line look like speech-to-text output:

- lower case, no punctuation, no digits (numbers are words);
- word drop, letter drop, and merged words (set the level with `--noise`).

## Train and holdout

The two sets use different templates. The split is by template id, never by random row.

- A template id is `<category>.t<NN>` (train) or `<category>.h<NN>` (holdout). The id is the id of the body.
- The openers, intros, fillers and closers are also split. Their ids are `opener.t00`, `closer.h02`, and so on.
- No id is in both sets. The tests check this.

Use `train` to fit a model, `holdout` to measure it on new phrasings, and `hand.tsv` to measure it on wording that the grammar does not make.
Use the 30 `other` lines of `hand.tsv` to count false drops: a model must not drop them.

## Speech and Vosk

Goal: make the text look like real Vosk output (ADR 0002), so that the classifier trains on STT errors and not on clean text.

```text
source TSV --synth.py--> raw/<voice>/<line>.wav --phone_line.py--> phone/<voice>/<line>.wav --transcribe.py--> data/vosk_<set>.tsv
```

Setup (once, in a venv outside the repo):

```bash
python3 -m venv --without-pip /tmp/venv && /tmp/venv/bin/python get-pip.py   # only if the box has no ensurepip
/tmp/venv/bin/pip install -r scripts/ml/requirements-speech.txt
scripts/fetch_vosk_model.sh                                  # the pinned model, in phone/src/main/assets (git-ignored)
# Piper voices: pl_PL-<gosia|darkman|mc_speech>-medium.onnx (+ .onnx.json) from the rhasspy/piper-voices project,
# into .tools/piper-voices (git-ignored) or any folder that you pass with --voices-dir.
# ffmpeg: from PATH, or set FFMPEG.
```

Run, for each set (`train`, `holdout`, `hand`):

```bash
python3 scripts/ml/gen_lines.py --seed 1 --split holdout --per-category 150 --noise 0 --out /tmp/work/holdout.tsv
PYTHON=/tmp/venv/bin/python scripts/ml/speak.sh --src /tmp/work/holdout.tsv --out /tmp/work/holdout
/tmp/venv/bin/python scripts/ml/transcribe.py --src /tmp/work/holdout.tsv --audio /tmp/work/holdout/phone \
  --model phone/src/main/assets/vosk-model-small-pl-0.22 \
  --out scripts/ml/data/vosk_holdout.tsv --partials-out scripts/ml/data/vosk_holdout.partials.tsv
python3 scripts/ml/report.py train=scripts/ml/data/vosk_train.tsv holdout=scripts/ml/data/vosk_holdout.tsv hand=scripts/ml/data/vosk_hand.tsv
```

For `hand`, the source is `scripts/ml/hand.tsv`. The stored `train` and `holdout` sets use `--seed 1 --per-category 150 --noise 0` (1050 lines each); a larger set only makes the files bigger.
On a Mac, `speak.sh` makes the 3 `say` voices (`zosia-r140`, `zosia-r175`, `zosia-r210`). Write that run to other files (for example `--out scripts/ml/data/vosk_hand_mac.tsv`) and give them to `report.py` as more sets.

### Result TSV (`data/vosk_<set>.tsv`)

One row for each clip: `category`, `vosk_text`, `errors`, `ref_words`, `voice`, `line`.

- `errors`: word errors (substitution, insertion, deletion) of `vosk_text` against the source line.
- `ref_words`: word count of the source line. WER = sum of `errors` / sum of `ref_words`.
- `line`: 1-based number of the source line. The source is `gen_lines.py --seed 1 --per-category 150 --noise 0 --split <set>` (same seed, same lines), or `hand.tsv`.
- `vosk_text` can be empty (Vosk heard nothing).

### Partials TSV (`data/vosk_<set>.partials.tsv`)

For the early-decision tests. One row each time the text changes: `category`, `voice`, `line`, `t_ms`, `text`.
`t_ms` is the time from the start of the clip, in steps of 200 ms. `text` is the finished text so far plus the current partial text.
The audio goes to Vosk in chunks of 1600 samples at 16 kHz (100 ms), as `Microphone.kt` does, after upsampling from 8 kHz.

### Rules

- Speak clean text: use `gen_lines.py --noise 0` for the sets that go to `speak.sh`. The noise of `gen_lines.py` (dropped letters and words, merged words) imitates STT errors, but here Vosk makes the real errors. With noise in the source, the TTS reads garbled words and the word error count is wrong.
- Audio is synthetic and is never in git (`.gitignore`: `*.wav`, `*.aiff`, `*.flac`, `scripts/ml/audio/`). Only the text TSV files go in `data/`.
- The random SNR, gain and noise are seeded (`--seed`). The same seed gives the same audio on the same ffmpeg build.
- The SNR is against the mean level of the clip, pauses included.

## Tests

```bash
python3 -m unittest discover --start-directory scripts/ml --pattern "test_*.py"
```

`scripts/ci/test.sh` runs these tests in the CI `test` job.
The tests also check the voice lists, the phone-line parameters and commands (and a real ffmpeg run when ffmpeg exists), the word error count, the 200 ms partials (with a fake recognizer), the report, and the stored TSV files in `data/`.
The tests of the generator check: all 7 categories, the same output for the same seed, no template id in both sets, no line equal to a line in `hand.tsv`, and the text format.

## Caller classifier (Tier A, ADR 0008)

```bash
python3 scripts/ml/export.py      # trains (about 1 minute, no extra package) and writes model/callerclf.bin and model/golden.tsv
python3 scripts/ml/evaluate.py    # prints and writes model/report.md; exit code 1 if the gate on `hand` fails
```

The same data gives the same bytes (fixed seeds). The feature rules and the file layout are in the docstring of `clf_model.py`.
`model/report.md` is the classifier report. `report.md` in this folder is the Vosk report of #61.

`golden.tsv` has no header. Each line: the expected class, the 7 probabilities (order of the classes in the model file, 6 decimals), the text.
The Kotlin parity test must give the same class and the same probabilities within 1e-4. The file holds 130 `holdout` lines,
60 `hand` lines and 10 edge texts (empty, only spaces, digits, capital letters, repeated words, a long line).

The gate of `evaluate.py` (on `hand`, Vosk text): wrong-drop rate at most 3 % with the drop rule of ADR 0008
(p >= 0.85 and margin >= 0.20), and action accuracy (action of the top class) at least 85 %.
The policy action accuracy (with the p limits, an unsure line becomes `ask`) is also in the report. It is lower.
