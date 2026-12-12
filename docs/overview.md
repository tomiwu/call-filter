# Overview

call-filter is a native Android app, a fork of Fossify Phone. It holds the default phone app role.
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
                  ├─ play the `connecting` clip, mute the caller, ring the owner
                  ├─ answer ──► unmute, earpiece, call screen
                  ├─ decline or no answer ──► `cannot_talk` clip, hang up
                  └─ caller hangs up ──► missed call with the note
```

## Modules

| Module | Role |
| --- | --- |
| `:core` | Pure Kotlin + Arrow. Classifier, state machine, typed errors. No Android APIs. |
| `:screening` | Android library (MIT). Our screening engine. `ScreeningCoordinator` takes `onCallAdded(call): Boolean` (true for an unknown incoming caller, the filter on, and a greeting that exists), `onCallRemoved(call)` and `onAudioStateChanged(state)`. It reports `Screening`, `Passed`, `RingingForOwner`, `RingEnded`, `Answered`, `Dropped`, `HandedOver` (the microphone failed, the call stays up) or `Ended` (the call left before a decision) with a reason label to a `ScreeningListener`. After a pass, `PassThroughRunner` runs the pass-through machine of `:core`: the phone rings for the owner and the caller hears nothing (`docs/screening-flow.md`). `ScreeningHost` is the one engine of the process: `CallFilterApplication` of `:phone` installs it in `onCreate`, and `CallService` forwards the Telecom events to it. It shows the quiet "Screening a call" notice and the "Dropped a call" notice, and it has the first-run setup screen `ScreeningSetupActivity`. It holds the greeting player, Vosk, mic capture, the Telegram edge, the contacts port, the Telecom call control and `CallAudioAccessibilityService`. The packages of the support code stay `io.github.tomiwu.callfilter.app.*`. The component names that the user turned on in Android settings (the accessibility service) stay the same. The debug-only PCM test seam is in `screening/src/debug`. |
| `:phone` | The only Android application (GPL-3.0). The Fossify Phone fork in `phone/`. It gives the dial pad, the in-call screen, the call list and the settings. `CallFilterApplication` holds the last-resort guard. The application id is `io.github.tomiwu.callfilter` (`.debug` for a debug build). It packages the Vosk model from `phone/src/main/assets`. Backup is off. `CallService` hands each call to `ScreeningHost` first. A call that the engine takes gets no `CallActivity` and no full-screen notification. A pass rings the owner; the answer opens the normal Fossify `CallActivity` on the active call. A drop ends the call and leaves a notice. Each patch is in `phone/PATCHES.md`. |

The audio route and the uplink mute for each phase of a screened call are in [screening-flow.md](screening-flow.md).

The app base is a fork of Fossify Phone. See [ADR 0006](adr/0006-fork-fossify-phone.md).
The fork gives us the dial pad, the in-call screen and the call list. Our own files are MIT.
The `phone/` directory is GPL-3.0. The ktlint, detekt and CRAP gates do not apply to `phone/`.

## Data rules

- No call audio on disk.
- No real phone numbers, contacts, or tokens in the repository.
- Tests use invented numbers and phrases with valid checksums where a checksum applies.

## Research source

Background notes (not product code): `/workspace/call-filter-research/README.md` on the build box.
