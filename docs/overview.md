# Overview

call-filter is a native Android app. It holds the default dialer role.
Contacts always ring. Unknown callers are answered by the app.

```
incoming call
    │
    ├─ number in contacts ──► ring as normal (no screen)
    │
    └─ unknown
           │
           ├─ wait 1–3 s silence
           ├─ robocall? ──► hang up
           │
           ├─ play pre-recorded Polish greeting (speaker)
           ├─ listen (mic) → Vosk STT (live, local, not stored)
           │
           ├─ sales / marketing / finance ──► silent hang up
           └─ courier / "knows me" ──► keep call + Telegram note
```

## Modules

| Module | Role |
| --- | --- |
| `:core` | Pure Kotlin + Arrow. Classifier, state machine, typed errors. No Android APIs. |
| `:app` | Android edges: `InCallService`, default dialer, Application guard. It uses `:screening` for the greeting, the microphone, Vosk, contacts and Telegram. Stays until the cut-over issue removes it. |
| `:screening` | Android library (MIT). Our screening engine. It now holds the support code: greeting player, Vosk, mic capture, Telegram edge, contacts port. The packages stay `io.github.tomiwu.callfilter.app.*`, so the move has no rename in `:app`. The call flow moves in a later issue. The debug-only PCM test seam is in `screening/src/debug`. |
| `:phone` | Planned. Android application (GPL-3.0). The Fossify Phone fork in `phone/`. Small patches call into `:screening`. |

The app base is a fork of Fossify Phone. See [ADR 0006](adr/0006-fork-fossify-phone.md).
The fork gives us the dial pad, the in-call screen and the call list. Our own files are MIT.
The `phone/` directory is GPL-3.0. The ktlint, detekt and CRAP gates do not apply to `phone/`.

## Data rules

- No call audio on disk.
- No real phone numbers, contacts, or tokens in the repository.
- Tests use invented numbers and phrases with valid checksums where a checksum applies.

## Research source

Background notes (not product code): `/workspace/call-filter-research/README.md` on the build box.
