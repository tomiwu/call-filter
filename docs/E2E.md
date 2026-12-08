# End-to-end tests on the emulator

Language: English, ASD-STE100.

The harness simulates incoming calls on an Android emulator and checks what Call Filter does. It needs no phone and no person.

## What it tests

- Telecom: the app is the default Phone app and gets a real incoming call (`adb emu gsm call`).
- Contacts: a saved contact rings and is not answered.
- Greeting: no greeting → the call is not answered. With a greeting → the app answers, routes to the speaker, plays it.
- Speech: the offline Vosk model hears invented Polish caller lines and the classifier drops or passes the call.
- Ringtone: a contact call starts the app ringer. Scenario `screened_silent` checks that a screened call starts no ringer and has no active ringtone player after the filter answers (`dumpsys audio`). That is the harness substitute for gRPC output capture, which this host cannot use (see below).
- Telecom actions: hang-up for a drop, the call stays up for a pass.

## What it does not test

The emulator gives an app **no microphone audio during a call**. We measured it: the capture is "not silenced" by the audio policy, but every sample is zero. Audio injected with the emulator gRPC `injectAudio` also does not reach the guest (on macOS, emulator 37.3.10). So the caller audio comes from a **debug-only seam**: before a call, the harness copies raw PCM to `files/e2e/before.pcm` (heard from the answer) and `files/e2e/after.pcm` (heard after the greeting). A release build never reads these files. The real microphone path can only be checked on the phone (issue #15).

## Set up a host (once)

1. Android command-line tools in `~/Android/sdk`, then: `sdkmanager "platform-tools" "emulator" "system-images;android-36;default;x86_64"` (AOSP image, no Google Play, like the S9).
2. `avdmanager create avd -n callfilter36 -k "system-images;android-36;default;x86_64" -d pixel_6`
3. Hardware acceleration: macOS Hypervisor.Framework or Linux KVM.
4. Fixture voice: macOS `say -v Zosia`, or Linux `espeak-ng` + `ffmpeg`.

## Run

```bash
scripts/e2e/emu-start.sh                     # cold boot, about 30-60 s
scripts/e2e/run.sh path/to/app-debug.apk     # all scenarios; or add scenario names
```

The APK must be a **debug** build with the Vosk model (`python3 scripts/vosk_model.py`, then `./gradlew :app:assembleDebug`). The script makes the fixtures on the first run (`scripts/e2e/fixtures/`, not in git), sets the default Phone app role, turns on the accessibility service, adds the test contact, and prints one row per scenario. Logs per scenario go to `scripts/e2e/out/<time>/`.

## Scenarios

`scripts/e2e/scenarios.tsv`: name, invented number, contact yes/no, greeting yes/no, caller line before and after the greeting, expected result (`ring`, `not-answered`, `drop`, `pass`, `silent`). Add a row to add a scenario.

## Target safety

The scripts talk to one emulator only. `ANDROID_SERIAL` must start with `emulator-`. If it is not set, exactly one emulator must be online. The scripts refuse a real phone, even when it is the only device on USB.
