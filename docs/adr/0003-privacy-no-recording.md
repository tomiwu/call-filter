# ADR 0003: No recording and no storage of call audio

## Status

Accepted (2026-12-06).

## Context

The owner forbids recording. The repository is public. Personal call data must never enter the repo or durable storage.

## Decision

- Transcription is live and local only.
- Do not write call audio to disk.
- Forbid `MediaRecorder` imports via detekt.
- Disable backup and device-transfer of app data in the manifest.
- Tests use invented numbers and phrases only.
- Secret redaction strips tokens and phone-shaped values from logs before share.
- The phone never stores the transcript. It stores only the whitelisted note slots, the category and the confidence. See the amendment below.

## Amendment (2026-12-09, ADR 0008)

The first text said that the phone stores no recognised words. The new rule is:

- The phone stores only the **whitelisted slot values**: a name of at most 2 words, a company, a reason from a fixed phrase table, parcel or order digits, a callback time and a callback number. It also stores the category and the confidence.
- The phone never stores the transcript. The phone never stores call audio.
- The notes stay on the phone, in a database that Android does not back up.
- A note stays until its call log entry is deleted. There is no purge by time and no "Delete this note" button (decision of Tomasz, 2026-12-08, for private use).
- Logs hold no slot values.

The reason: Tomasz asked for the category, who called and what about in the call list. See [ADR 0008](0008-system1-classifier-and-note.md).

## Consequences

- Debugging relies on short, redacted events, not audio files.
- A future CERT report must not attach call audio.
