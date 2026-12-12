# call-filter

Android call filter for a personal phone. The app is a fork of Fossify Phone (module `:phone`, the only app). It becomes the default phone app.
Contacts ring normally. Unknown callers hear a short pre-recorded greeting in
Polish (the owner's own voice). An offline Polish speech-to-text model classifies
the first words. Marketing and sales calls are dropped. Courier and personal
calls pass, and a short Telegram message goes to the owner.

## Licence

The repository has two licences. See [ADR 0006](docs/adr/0006-fork-fossify-phone.md).

| Part | Licence |
| --- | --- |
| Our own files: `core/`, `screening/`, `scripts/`, `docs/`, and the root files | MIT. See [LICENSE](LICENSE). |
| `phone/` (the Fossify Phone fork) | GPL-3.0. See `phone/LICENSE`. |

- Each new file in `phone/` has `SPDX-License-Identifier: GPL-3.0-only`.
  Each file in our modules has `SPDX-License-Identifier: MIT`.
- The APK that combines `phone/` and our modules is GPL-3.0. The source is public, so GPL-3.0 is met.
- MIT, Apache-2.0 (Vosk, Arrow) and GPL-3.0 are compatible.
- The app label and the launcher icon are our own. The Fossify name and logo are not ours to ship.

This repository is public. It contains no real phone
numbers, call logs, contacts, tokens, or personal data. Real settings and secrets
go in a local `.env` file or in masked fields only. Tests use invented data with
valid checksums.

## Product rules

- Product: [docs/PRD.md](docs/PRD.md)
- Overview: [docs/overview.md](docs/overview.md)
- Terms: [GLOSSARY.md](GLOSSARY.md)
- Coding standards: [docs/CODING_STANDARDS.md](docs/CODING_STANDARDS.md)
- Decision to fork Fossify Phone: [docs/adr/0006-fork-fossify-phone.md](docs/adr/0006-fork-fossify-phone.md)
- Ringtone handling: [docs/adr/0007-ringtone-handling.md](docs/adr/0007-ringtone-handling.md)
- Caller classifier and call note: [docs/adr/0008-system1-classifier-and-note.md](docs/adr/0008-system1-classifier-and-note.md)
- Real-device smoke test: [docs/SMOKE_TEST.md](docs/SMOKE_TEST.md)

## Stack

- Native Android, Kotlin 2.5.0, Arrow 2.3.0.1
- Minimum Android 10 (API 29)
- Offline STT: Vosk (`vosk-model-small-pl-0.22`)
- CI: format (ktlint), lint (detekt + Android lint), build, test, crap

## Local checks

```bash
./scripts/precommit.sh
```

On a machine without the Android SDK, use `SKIP_ANDROID=1` for a local dry run.
CI never sets that flag.

## Build and install the app

1. Fetch the speech model once (see the next section), then build the debug APK:
   `./gradlew :phone:assembleDebug`. The APK is `phone/build/outputs/apk/debug/phone-debug.apk`.
   The application id is `io.github.tomiwu.callfilter.debug`. A release build
   (`./gradlew :phone:assembleRelease`) is unsigned and has the id `io.github.tomiwu.callfilter`.
2. Install it: `adb install -r phone/build/outputs/apk/debug/phone-debug.apk`.
3. Open **Call Filter**. Allow the permissions that the app asks for.
4. Set Call Filter as the default phone app (the app asks, or use **Settings → Apps → Default apps → Phone app**).
5. Open **Settings → Call filter**. Import your greeting, turn the filter on, and check the **Status** block.

On a phone, follow [docs/SMOKE_TEST.md](docs/SMOKE_TEST.md). The emulator tests are in
[docs/E2E.md](docs/E2E.md) (`scripts/e2e/run.sh`).

## Dial pad, in-call screen and call list

These are the Fossify Phone screens. The launcher entry **Call Filter** opens the app. Outgoing calls are never
screened. A contact call rings as normal. An unknown caller is screened first. A passed call stays up and the phone
rings for you (the caller hears the `connecting` clip, then nothing). When you answer, the normal in-call screen
opens. See [docs/screening-flow.md](docs/screening-flow.md). The **Recents** tab shows a note line for each screened call
(for example `Unknown caller: courier (pass)`). The notes stay on the phone.
`adb shell am start -a android.intent.action.DIAL -d tel:+48111000009` opens the dial pad with that (invented) number.

## Offline speech model (Vosk)

The Polish model is not in git (about 50 MB). Download it once before a local `:phone` build that must listen:

```bash
./scripts/fetch_vosk_model.sh
```

The script checks a pinned SHA-256 and unpacks the model into `phone/src/main/assets/vosk-model-small-pl-0.22/`
(git-ignored). `:phone` packages it in the APK. CI and unit tests never download it. They use a scripted fake STT.
The app listens through the microphone and keeps text only. It writes no call audio to disk.
The microphone needs the `RECORD_AUDIO` runtime permission.

## Telegram notice (pass only)

Telegram is **off by default**. Turn on the switch "Telegram notice" in **Settings → Call filter** to enable it. While it is off, a passed call sends no request and logcat shows `telegram: off`.

When it is on, a passed call sends one short Telegram message. Set two values before a local build that must send:

- `telegramBotToken-callfilter`: the bot token from BotFather.
- `telegramChatId-callfilter`: the chat id of the owner.

Set each as an environment variable or as a key in the git-ignored `local.properties`. The build copies them
into `BuildConfig`. CI sets none, and unit tests use an in-memory fake. Never commit a value and never log it.
A build without them makes the send return a `TelegramNotConfigured` error and makes no request.
