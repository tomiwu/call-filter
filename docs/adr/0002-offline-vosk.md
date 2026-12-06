# ADR 0002: Offline Polish STT with Vosk

## Status

Accepted (2026-12-06).

## Context

The classifier needs the caller's first words. No paid cloud STT. No live LLM. The phone is an old Galaxy S9/S10.

## Decision

Use Vosk with `vosk-model-small-pl-0.22`. Classification is a scripted state machine on the transcript. The model ships as an on-device asset (not committed as a large binary in git if size forces a download script; checksum is pinned).

## Consequences

- Works offline.
- Polish accuracy is limited to the small model.
- No call audio leaves the device.
