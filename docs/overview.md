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
| `:app` | Android edges: `InCallService`, default dialer, Application guard. The service forwards the Telecom events to `ScreeningCoordinator` and handles every call that the engine does not take (it rings, or opens the in-call screen). Stays until the cut-over issue removes it. |
| `:screening` | Android library (MIT). Our screening engine. `ScreeningCoordinator` takes `onCallAdded(call): Boolean` (true for an unknown incoming caller, the filter on, and a greeting that exists), `onCallRemoved(call)` and `onAudioStateChanged(state)`. It reports `Screening`, `Passed`, `Dropped`, `HandedOver` (the microphone failed, the call stays up) or `Ended` (the call left before a decision) with a reason label to a `ScreeningListener`. `ScreeningHost` is the one engine of the process: the host application installs it in `onCreate`, and the in-call service forwards the Telecom events to it. It shows the quiet "Screening a call" notice and the "Dropped a call" notice, and it has the first-run setup screen `ScreeningSetupActivity`. It holds the greeting player, Vosk, mic capture, the Telegram edge, the contacts port, the Telecom call control and `CallAudioAccessibilityService`. The old packages stay `io.github.tomiwu.callfilter.app.*` for the support code, so the move has no rename in `:app`. The debug-only PCM test seam is in `screening/src/debug`. |
| `:phone` | Android application (GPL-3.0). The Fossify Phone fork in `phone/`. `CallService` hands each call to `ScreeningHost` first. A call that the engine takes gets no `CallActivity` and no full-screen notification. A pass opens the normal Fossify `CallActivity` on the active call. A drop ends the call and leaves a notice. Each patch is in `phone/PATCHES.md`. |

The app base is a fork of Fossify Phone. See [ADR 0006](adr/0006-fork-fossify-phone.md).
The fork gives us the dial pad, the in-call screen and the call list. Our own files are MIT.
The `phone/` directory is GPL-3.0. The ktlint, detekt and CRAP gates do not apply to `phone/`.

## Data rules

- No call audio on disk.
- No real phone numbers, contacts, or tokens in the repository.
- Tests use invented numbers and phrases with valid checksums where a checksum applies.

## Research source

Background notes (not product code): `/workspace/call-filter-research/README.md` on the build box.
