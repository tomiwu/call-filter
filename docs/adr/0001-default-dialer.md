# ADR 0001: Default dialer, not CallScreeningService

## Status

Accepted (2026-12-06).

## Context

Android `CallScreeningService` can allow, silence, or reject a call. It cannot answer the call or capture the audio. The product must answer unknown callers, play a greeting, and listen.

## Decision

Hold `ROLE_DIALER` and implement `InCallService`. Auto-answer unknown callers with `Call.answer(VideoProfile.STATE_AUDIO_ONLY)`.

## Consequences

- The user must set this app as the default Phone app.
- Contacts can ring through the same dialer without screening.
- Audio play and listen use the speaker and the mic (acoustic path) in the first version.
