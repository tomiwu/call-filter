# ADR 0008: System-1 caller classifier and the call note

## Status

Accepted (2026-12-09). Tomasz made the decision.

The issue (#57) asked for the file name `0007-system1-classifier-and-note.md`. ADR 0007 already exists (ringtone handling). This ADR has the next free number, 0008.

## Context

Tomasz does not want an LLM on the phone. He wants a fast decision model. He also wants a note in the call list with the category, who called and what about. He asked for these details on 2026-12-08.

The first classifier (`OfflineClassifier`) is a scripted state machine with a word lexicon. It drops a call when it is unsure (`CLASSIFIER_UNCLEAR_DEFAULT = Drop`). A wrong drop loses a real call. A wrong pass only shows one extra call. So the default for an unsure call must be pass.

The call note today is one fixed label, for example `Unknown caller: courier (pass)`. ADR 0003 says that the phone stores no recognised words. The new note needs a small set of values from the speech of the caller. ADR 0003 changes for this reason (see "Privacy amendment").

## Decision

### Classifier

- The classifier is a small supervised text classifier. It is not an LLM.
- The classifier sits behind one port, `CallerClassifierPort`. The port takes the text of the caller and returns a category, a probability for each category, and the note slots. It returns a typed error with Arrow `Either`. It never throws.
- **Tier A (ships first):** hashed word n-gram features and hashed character n-gram features, and a linear softmax layer (fastText style). Pure Kotlin in `:core`. The model file is smaller than 1 MB. One classification takes less than 5 ms on the phone.
- **Tier B (optional):** `multilingual-e5-small` (int8) on ONNX Runtime, plus a linear head. We build Tier B only after a measured benchmark on the Galaxy S9 shows that it meets the timing target below. It uses the same port. A setting or a build flag selects the tier. Tier A stays the fallback.
- The model file is a local asset of the app. It holds no call data. The training data is invented text only. No real call text enters the repository.
- Training and evaluation scripts go in `scripts/ml/`. They are not part of the app. They use no network in CI.

### Tier A runtime (Kotlin, issue #63)

`scripts/ml/clf_model.py` is the reference. The Kotlin code in `:core` (`NgramFeatures.kt`, `NgramModel.kt`, `NgramModelFile.kt`) must give the same probabilities. `NgramParityTest` reads `scripts/ml/model/golden.tsv` and fails when a probability differs by 0.01 or more, or when the top class differs. No library is used.

Feature rules:

1. Lower case the text (`String.lowercase()`, root locale). A token is a maximal run of Unicode letters (category `L*`). Digits, punctuation, spaces and combining marks split tokens.
2. For each token `t`: the feature `w:t`.
3. For each pair of next tokens `a b`: the feature `b:a b` (one space).
4. For each token `t`, let `p` be `<` + `t` + `>`. For each `n` in 3, 4, 5 and each window of `n` code points of `p`: the feature `c:<window>`. A window counts code points, not UTF-16 units.

Hash and weights:

5. Hash of a feature: FNV-1a over the UTF-8 bytes, 32 bit, start value = the `seed` of the model file, prime 16777619. Then `h ^= h >>> 16` and `bucket = h & (2^hash_bits - 1)`.
6. Count the features of each bucket. Weight of a bucket = `(1 + ln(count)) * idf`. A bucket that is not in the file is skipped. Scale the weights to unit length (L2). A text with no known bucket gets a zero vector, so the probabilities come from the bias only.
7. `logit(class) = bias(class) + scale(class) * sum(weight * int8 weight)`. The probabilities are the softmax of the logits, in the class order of the file.

File reader:

- The layout is in the header of `clf_model.py` and in `NgramModelFile.kt`. Numbers are little endian. The idf is a half-precision float (`halfToDouble`).
- `parseNgramModel` returns `Either<CallFilterError, NgramModel>`. A file that is too short, has a wrong magic, version, size, hash bits, a class that is not one of the 7 keys, a class twice, buckets that are not strictly ascending or outside the hash space, or a number that is not finite gives `CallFilterError.InvalidModelFile`.
- The class names of the file are the keys of `CallerCategory` (`courier`, `known_person`, `clinic_or_office`, `marketing`, `finance`, `bank_fraud`, `other`).
- The app reads the file from the asset `callerclf.bin`. The `:screening` build copies it from `scripts/ml/model/`. `NgramClassifierAdapter` reads it once, at the first `classify`.
- `NgramBenchmarkTest` prints the parse time and the median and p95 time of one line to the test log. It is not a CI gate. The emulator load time (target: less than 50 ms) is measured on a device.

### Streaming decision loop (issue #64)

`listenForDecision` in `:core` replaces the keyword state machine (`OfflineClassifier*` is removed).

- Vosk: `setEndpointerDelays(5.0, 0.4, 12.0)`. The edge reads one result for each 200 ms of audio: a partial result, or a final result when the endpointer ends an utterance.
- On each partial result the loop classifies the text and applies `earlyDecision`. On the final result it applies `decideAssessment`. A partial result never decides a drop or a pass alone: 2 sure results in a row are needed.
- `AskAgain` plays the clip `ask_again` once. The uplink is live while it plays and muted again at its end. The heard text and the recognizer are reset, the caller answers again, and the text of both answers is classified together. A missing clip gives no ask: the call is unclear at once.
- `PassUnclear` passes the call with the note "Unclear, passed". The setting "Unclear calls" has no screen yet, so the engine uses `Pass`. `UnclearSetting.Drop` is in the code path and has a test.
- Each answer has a listen budget of 10 s. When it ends, the text so far counts as the final result.
- The timing line is `timing: decision_ms=<n> early=<true|false> category=<key> p=<0.xx>`. It has no words. `decision_ms` runs from the final result (or the early partial result) to the action call.
- The note store keeps the outcome, the category, the probability and the slot values of each classifier note. The call list shows `noteRow` for such a note. A note without them (a robocall drop, "no greeting imported") keeps the fixed line.

### Categories

There are 7 categories.

| Category | Label in the note | Action |
| --- | --- | --- |
| `courier` | Courier | Pass |
| `known_person` (changed number) | Known person | Pass |
| `clinic_or_office` | Clinic or office | Pass |
| `marketing` | Marketing | Drop |
| `finance` (offer or debt collector) | Finance offer | Drop |
| `bank_fraud` | Bank fraud | Drop |
| `other` | Other | Ask once, then pass |

The pass classes are `courier`, `known_person` and `clinic_or_office`. The drop classes are `marketing`, `finance` and `bank_fraud`.

### Decision policy

Let `p` be the highest probability and `margin` the gap between the highest and the second probability.

1. **Drop** if the top class is a drop class, `p >= 0.85` and `margin >= 0.20`.
2. **Pass** if a pass class has `p >= 0.50`.
3. Otherwise, play the "ask again" clip once. Classify the joined text of both answers. Apply rules 1 and 2 again.
4. If the caller is still unclear, **pass** the call. The note says `Unclear`.

A new setting "Unclear calls" has two values: **Pass** (default) and **Drop**. It applies to step 4 only. This replaces the constant `CLASSIFIER_UNCLEAR_DEFAULT = Drop`. The code change is a separate issue.

The `other` class gets the same ask-once rule as an unclear result. After the second answer, `other` passes.

### Timing

- Vosk endpointer: `setEndpointerDelays(5.0, 0.4, 12.0)`.
- Target: the decision comes at most 300 ms after the Vosk final result. This is the 95th percentile on the Galaxy S9. The `hardware` benchmark issue measures it.
- Early decision on partial results is allowed only when 2 partial results in a row have `p >= 0.92` for the same class, and the text has at least 5 words. The early decision uses the same drop and pass rules, with the higher `p` limit.

### Note slots

- The slots come from fixed rules (patterns and tables in `:core`). No model writes text. No free text is stored.
- The slots are:
  - **name:** at most 2 words.
  - **company:** a name from a fixed list or a fixed pattern.
  - **reason:** a phrase from a fixed phrase table, for example "loan offer", "new number", "where to leave it".
  - **parcel or order digits.**
  - **callback time.**
  - **callback number.**
- A value that does not match a rule is not stored.

## Note format

### Row (second line of the call list)

At most 70 characters. Empty fields are skipped. The parts are joined with ` · `.

```
<Outcome> · <Category> · <Who> · <About>
```

If the row is too long, cut the `About` part first, then `Who`.

Outcomes: `Passed`, `Dropped`, `Unclear, passed`, `Answered by you`, `Declined by you`, `No answer`, `Caller left`.

Examples:

- `Passed · Courier · DPD · parcel 582124, where to leave it`
- `Passed · Known person · Marek · new number`
- `Dropped · Finance offer · loan offer`

### Detail screen

Each line is shown only when it has a value.

```
Category: <label> (<confidence> %)
Outcome: <text>
Who: <name> (<company>)
About: <reason phrase>
Parcel or order: <digits>
Call back: <time or number>
Heard: <time of day>, <seconds> s
No audio or transcript is stored.
```

## Privacy amendment (ADR 0003 and PRD D4, D7)

ADR 0003 and the PRD said that the phone never stores the recognised words. The new rule is:

- The phone stores **only** these values for a call:
  - the whitelisted slot values (name of at most 2 words, company, reason from the fixed phrase table, parcel or order digits, callback time, callback number),
  - the category,
  - the confidence.
- The phone never stores the transcript. The phone never stores call audio.
- The notes stay on the phone, in a database that Android does not back up.
- Tomasz decided on 2026-12-08 to keep all the slot values, including the callback number. The app does not purge notes by time. A note stays until its call log entry is deleted. The detail screen has no "Delete this note" button, because the use is private. This replaces the 90-day purge and the button in the first text of #57.
- Logs and the Telegram message follow the old rule. They hold no slot values (the Telegram message is for a later issue).

### Text for the PRD

The PRD must change in these places. The PRD is not edited in this change. The change is in the comment on issue #57.

- **D4 (Classifier):** "Offline Vosk speech-to-text and a small supervised text classifier (ADR 0008). No LLM. Categories: courier, known_person, clinic_or_office = pass; marketing, finance, bank_fraud = drop; other = ask once, then pass. An unclear call passes by default (setting)."
- **D6 (Pass action):** unchanged. The note of a passed call comes from ADR 0008.
- **D7 (Privacy):** "Call audio and the transcript are never stored. The phone stores only the whitelisted note slots, the category and the confidence (ADR 0003, ADR 0008)."

## Options that we rejected

- **LLM on the phone.** Too slow and too large for a Galaxy S9. Tomasz does not want it.
- **Keep the lexicon state machine.** It cannot give probabilities, so it cannot give a margin or a confidence for the note.
- **Drop an unclear call.** A wrong drop loses a real call.
- **Store the transcript for the note.** It breaks the privacy rule.

## Consequences

- Code issues follow: `CallerClassifierPort`, the Tier A model and its training script, the decision policy, the slot rules, the new note model and the call list UI, and the setting "Unclear calls".
- The Tier B benchmark on the Galaxy S9 is a `hardware` issue. It is not a `Sandcastle` issue.
- `ScreeningNote` (`:core`) changes from a fixed label to the structure above.
- The privacy guard and its tests must allow the slot values in the note database and still block a transcript.
- A numbers claim (the speed, the size, the accuracy) needs a measurement. This ADR gives targets, not results.
