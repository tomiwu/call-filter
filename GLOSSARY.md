# Glossary

| Term | Meaning |
| --- | --- |
| Call filter | The Android app in this repository. It is a fork of Fossify Phone (module `:phone`, the only app). It is the default phone app and screens unknown callers. |
| Contact | A number that is in the device contacts. Contacts always ring. The app never screens them. |
| Unknown caller | A number that is not in the device contacts. |
| ROLE_DIALER | The Android role of the default phone app. The filter holds this role. |
| `:phone` | The Gradle module of the Android application (the Fossify Phone fork in `phone/`). |
| `:screening` | The Gradle module of our screening engine (Android library). |
| Restricted settings | An Android 13+ block: an app that is installed from a file cannot turn on an accessibility service until the user taps "Allow restricted settings" in the app info. |
| InCallService | The Android service that controls an active call. In the fork it is `CallService` in `:phone`. It hands each call to `ScreeningHost` first. |
| Auto-answer | The filter answers an unknown call with `Call.answer()` after a short delay. |
| Greeting | A short WAV that Tomasz records in his own voice. The app plays it. It is not AI speech. |
| Acoustic path | The greeting goes through the speaker. The mic listens. The app does not inject audio into the telephony uplink in the first version. |
| Robocall | An obvious auto-dialer that speaks before or over the greeting. The filter hangs up at once. |
| Classifier | Offline Vosk Polish STT plus a scripted state machine. No live LLM. |
| Drop | Silent hang up. The filter says nothing more to the caller. |
| Pass | Keep the call and send Tomasz a short Telegram message. The phone then rings for Tomasz (the pass-through). |
| Pass-through | What happens after a pass: the `connecting` clip, the Telecom mute of the uplink, a ring for Tomasz (state `RingingForUser`), then answer, decline, no answer or caller left. The call stays ACTIVE. `Call.hold()` is not used. |
| Vosk | Offline speech-to-text engine. Model: `vosk-model-small-pl-0.22`. |
| CRAP | Change Risk Anti-Patterns score. Formula: `cc² × (1 − cov)³ + cc`. Gate: every unit below 4. |
| Sandcastle | The agent loop that implements GitHub issues. Code issues carry the `Sandcastle` label. |
| GATE | Merge gate. This public repo uses `GATE=github` (GitHub Actions + branch protection). |
| CERT Polska | Polish CERT. Future feature: report fraud calls to `incydent.cert.pl` (no public API). |
| Fork | Our copy of the Fossify Phone repository. The code is in `phone/`. See ADR 0006. |
| Upstream | The original Fossify Phone repository (`FossifyOrg/Phone`). We merge its changes into `phone/`. |
| Patch | A small change to an upstream file in `phone/`. Each patch calls into `:screening` and is listed in `phone/PATCHES.md`. |
| Fossify Phone | An open-source Kotlin phone app (GPL-3.0). It is the base of our app. |
