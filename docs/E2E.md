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

## Known: full-scale bursts in the in-call capture (issue #77)

Symptom (issue #72, Mac, BlackHole 2ch as the host input, digital silence): the capture of an emulated call shows reads with peak 32767 or 32768 and one-letter Vosk transcripts such as `p` or `b`. An idle probe outside a call gives only zeros.

Status: **cause not proved.** The sandbox that made this change has no emulator and no BlackHole, so no run could be measured here. What is known:

- `SharedMicrophone.restart()` (stop, then start the capture) is **gone** since #82. The current build has no `restart()` and no second capture start. The #72 runs that showed the bursts were made before #82, so they still had it. A run of the current build is the "build with no restart()" test. It has not been done yet.
- Looping of the greeting is not proved or ruled out. The audio route of the earlier Mac runs is not recorded (the BlackHole scripts came into the repo later; see "Real microphone path on a Mac (BlackHole)"). A looped greeting would not give exactly 32767 or 32768 in a read, so it is not the first suspect.
- A level of exactly 32767 or 32768 in a read points to a driver or route glitch (a buffer that was not filled, or a stream restart) and not to speech. Android invalidates the capture record at the answer and at the route change, and it restores the record by itself (see `MicrophonePump`).

Since #77 `CaptureStats` logs the first full-scale read once, with its read number, and adds `fullScaleReads` and `firstFullScaleRead` to the summary line (tags `stt` and `mic-timing`). Use it like this:

1. Build the current debug APK and run one scenario with a silent caller (`silent_caller`) with no `before.pcm` and no `after.pcm` in `files/e2e/` (the real microphone path), with BlackHole as the only input and no audio output (use `scripts/e2e/mic/blackhole-run.sh`, see below).
2. Read the `full-scale read #N` warning and the `closed after ... ms` line in the log. Compare read #N with the log lines `mic-ready`, `answer`, `route-speaker` and `greeting`. Each read is 100 ms, and each tag (`stt`, `mic-timing`) counts its own reads from its own start.
3. If `fullScaleReads=0` in several runs, the bursts came from `restart()` and #77 is fixed by #82. Write this here.
4. If bursts remain, repeat the run with the greeting muted (set the guest volume to zero before the call; a call without a greeting is not answered, so do not remove the greeting). If the bursts go away, the emulator loops the greeting back. If they stay, they come from the answer or the route change. Write the result here.

Do not hide the bursts in the classifier or the scenario checks until the cause is known. A transcript that comes from a burst is wrong input.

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

## Real microphone path on a Mac (BlackHole)

The emulator reads the **current default input of the Mac** as its microphone. To test the real microphone path with no person and no real microphone, make BlackHole 2ch (a virtual device that gives digital silence) the default input while the harness runs. The scripts are in `scripts/e2e/mic/`:

- `install-blackhole.sh`: builds the helper and installs the BlackHole 2ch driver with Homebrew (`brew install --cask blackhole-2ch`). The repo holds no driver binary. Run it once.
- `cfaudio.swift`: small CoreAudio helper (`cfaudio list | get | set <UID>`). It reads and sets the default **input** only. It has no output commands.
- `blackhole-run.sh [COMMAND...]`: sets BlackHole as the default input, runs the command (default: `scripts/e2e/run.sh`), and restores the old input.

```bash
scripts/e2e/mic/install-blackhole.sh                          # once
ANDROID_SERIAL=emulator-5554 scripts/e2e/mic/blackhole-run.sh scripts/e2e/run.sh app-debug.apk silent_caller
```

Start the emulator with host audio input on (not with `QEMU_AUDIO_DRV=none`, which `emu-start.sh` sets for the PCM-seam runs). Put no `before.pcm` or `after.pcm` in `files/e2e/` for a real-microphone run.

Rules of the scripts:

- **MODE=hold only.** The emulator follows the current default input, so the script holds BlackHole as the default input for the whole run. Any other `MODE` is refused.
- **Emulator serial lock.** The target is pinned with `scripts/e2e/target.sh`: `emulator-NNNN` only, a real device is refused. The default input is shared by the whole Mac, so only one run can hold it. The lock is the directory `${TMPDIR:-/tmp}/callfilter-blackhole.lock`. It records the process ID and the emulator serial. A second run exits with code 3 and names the serial that holds the lock. A lock of a dead process, or a lock with no owner record after one second, is replaced.
- **Default-input restore trap.** The script saves the current default input first. A trap on exit, Ctrl-C (`INT`), `TERM` and `HUP` stops the command and sets the saved input again. If the restore fails, the script prints a warning: set the input in System Settings > Sound. If the default input is already BlackHole at the start (an earlier run was killed with `KILL`), the script refuses, so it never saves BlackHole as the "old" input.
- **No speaker output.** The scripts never change the output device and play no sound.
- **Never record a real microphone.** The script checks that BlackHole is the default input after the change and before the command starts. If not, it refuses to run. Do not set a real microphone as the input during a run, and do not save audio from a run.

Status: the scripts were written for issue #78 in a sandbox with no macOS, no Swift compiler and no emulator. The shell script has unit tests with a fake helper (`scripts/test_blackhole_run.py`). `cfaudio.swift` and `install-blackhole.sh` have **not** been run on a Mac yet.

## Target safety

The scripts talk to one emulator only. `ANDROID_SERIAL` must start with `emulator-`. If it is not set, exactly one emulator must be online. The scripts refuse a real phone, even when it is the only device on USB.
