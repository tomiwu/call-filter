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

## Consequences

- Debugging relies on short, redacted events, not audio files.
- A future CERT report must not attach call audio.
