# scripts/ml: training and test text for the caller classifier

This folder makes the text data for the 7 caller categories of ADR 0008.
All text is invented (ADR 0003). It holds no real caller, number, or call audio.
Python 3, standard library only. The scripts are not part of the app.

The text is Polish, because the caller speaks Polish. The Polish is training data only.
All code and all documents are English.

## Files

| File | Purpose |
| --- | --- |
| `gen_lines.py` | Generator. Writes TSV: `category<TAB>text`. |
| `grammar_pl.py` | Data for the generator: phrases, names, couriers, banks, telcos, offices, hours, digit words. |
| `hand.tsv` | Lines written by hand, in other wording. 102 lines in the 6 main categories and 30 `other` lines (wrong number, a friend, a question). Use it as a test set. The generator never writes a line that is in this file. |
| `test_gen_lines.py` | Tests of the generator and of `hand.tsv`. |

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

## Tests

```bash
python3 -m unittest discover --start-directory scripts/ml --pattern "test_*.py"
```

`scripts/ci/test.sh` runs these tests in the CI `test` job.
The tests check: all 7 categories, the same output for the same seed, no template id in both sets, no line equal to a line in `hand.tsv`, and the text format.
