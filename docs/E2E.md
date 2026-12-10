# End-to-end tests on the emulator

Language: English, ASD-STE100.

The harness simulates calls on an Android emulator and checks what the `:phone` app (Call Filter, a Fossify Phone fork) does. It needs no phone and no person. The app under test is the debug build, application ID `io.github.tomiwu.callfilter.debug`.

## What it tests

- Telecom: the app is the default Phone app and gets a real incoming call (`adb emu gsm call`).
- Contacts: a saved contact rings and is not answered (log line `screening: decision Ring`, call state ringing).
- Greeting: no greeting → the call is not answered. With a greeting → the app answers, routes to the speaker, plays it.
- Speech: the offline Vosk model hears invented Polish caller lines and the classifier drops or passes the call.
- Ringtone: scenario `screened_silent` checks that a screened call has no active ringtone player after the filter answers (`dumpsys audio`). That is the harness substitute for gRPC output capture, which this host cannot use (see below). The harness does not prove that a contact call makes a sound: the ring of a contact call is the Fossify notification, and the emulator has no audio output here.
- Telecom actions: hang-up for a drop, the call stays up for a pass.
- Dial pad: the `DIAL` intent opens the dial pad with the number, the call button places a call, and the in-call screen ends it. An outgoing call is never screened.
- In-call screen: after a pass, the screen shows the number and a hang-up button.
- Ring delay: an unknown caller rings first. The filter answers after the "Answer after" delay (scenario `answer_delay`). A caller that hangs up during the delay gives a missed call with no answer and no note (scenario `hangup_during_delay`).
- Call list: the call list has the screening note of a dropped call, and the debug provider has the same row. A missed contact call has no note.

## What it does not test

The emulator gives an app **no microphone audio during a call**. We measured it: the capture is "not silenced" by the audio policy, but every sample is zero. Audio injected with the emulator gRPC `injectAudio` also does not reach the guest (on macOS, emulator 37.3.10). So the caller audio comes from a **debug-only seam**: before a call, the harness copies raw PCM to `files/e2e/before.pcm` (heard from the answer) and `files/e2e/after.pcm` (heard after the greeting). A release build never reads these files. The real microphone path can only be checked on the phone (issue #15).

The emulator also cannot test: how a caller hears the greeting (no audio output is captured), the real Polish voice of a caller, VoLTE or IMS on a real network, the real SIM and the carrier call log, the lock screen with a full-screen call notification, and the Telegram message (the harness does not check it). The harness taps the screen with `adb input` and reads it with `uiautomator dump`. It does not test touch gestures such as the swipe on the incoming-call screen.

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
./gradlew :phone:assembleDebug               # debug APK with the Vosk model: phone/build/outputs/apk/debug/*.apk
scripts/e2e/emu-start.sh                     # cold boot, about 30-60 s
scripts/e2e/run.sh                           # install that APK, run all rows
scripts/e2e/run.sh path/to/phone-debug.apk   # a given APK
scripts/e2e/run.sh courier dial_out          # only these rows (names from the two TSV files)
```

The APK must be a **debug** build with the Vosk model (`python3 scripts/vosk_model.py` first). The model is in `phone/src/main/assets` (git-ignored), and `:phone` packages it from there. `E2E_SKIP_INSTALL=1` skips the install and uses the app that is on the emulator.

`run.sh` makes the fixtures on the first run (`scripts/e2e/fixtures/`, not in git), installs the APK with all permissions granted, marks the first-run help screen as shown, sets the default Phone app role, turns on the accessibility service (`io.github.tomiwu.callfilter.app.dialer.CallAudioAccessibilityService`, in `:screening`), and adds the test contact. It stops with exit code 1 if the install fails or the app does not get the role.

Output goes to `scripts/e2e/out/<time>/`:

- `summary.md`: one Markdown table with one row per scenario (scenario, kind, expected, got, result, seconds) and a total line. The bot posts this file.
- `results.tsv`: the same rows as tab-separated text.
- `<scenario>.log`: the `CallFilter` log of one incoming row. `<scenario>.ui.xml`: the last screen dump of a UI row.

The exit code is 1 when any row fails, when no row runs (for example a wrong name), or when the setup fails. It is 2 when the target is not one emulator.

## Scenarios

Two files hold the rows. A row runs its own calls, so the order of rows does not matter, and `run.sh` can run one row alone.

### `scenarios.tsv`: incoming calls

Columns: name, invented number, contact yes/no, greeting yes/no, caller line before the greeting, caller line after it, expected result (`ring`, `not-answered`, `drop`, `pass`, `silent`, `pass-word`), and an optional lead of silence in ms before the "after" line. All 10 rows keep the expected results that they had before the move to `:phone`.

| Row | Expected | Meaning |
| --- | --- | --- |
| `contact_rings` | `ring` | A contact. The engine does not take the call, it is not answered, the state is ringing. |
| `no_greeting` | `not-answered` | No greeting is imported: the call is not answered. |
| `silent_caller` | `drop` | The caller says nothing: the filter hangs up. |
| `sales_finance`, `sales_insurance` | `drop` | A sales line: the filter hangs up. |
| `courier`, `new_number` | `pass` | A courier, or a person who says that the number is new: the call stays up. |
| `robocall_first` | `drop` | A robocall line before the greeting. |
| `screened_silent` | `silent` | The filter answers and no ringtone player is active. |
| `early_first_word` | `pass-word` | The first word comes early and is heard. |

### `scenarios-ui.tsv`: dial pad, in-call screen, call list

Columns: name, kind, number, base, expected result, arg. A `-` means "not used". `base` is a row of `scenarios.tsv` that the harness runs first, with its own check. If the base row fails, the UI row fails with `base-<name>:<got>`.

The helper `scripts/e2e/ui.py` finds a view by the end of its resource id (`:id/call_end`) in a `uiautomator dump`, and `run.sh` taps its center with `adb shell input tap`. The helper also reads the rows of the debug provider.

| Row | Kind | What it does | Expected result |
| --- | --- | --- | --- |
| `dial_out` | `dial_out` | The harness clears the call log. `am start -a android.intent.action.DIAL -d tel:+48111000009`: the dial pad shows the number. Tap `dialpad_call_button`. `adb emu gsm list` shows an outbound call. Tap `call_end` on the in-call screen: the call is gone. The log has no `screening: started`, no `answer:` and no greeting. The provider row is `outgoing` with no note. | `outgoing-unscreened` |
| `incall_pass` | `incall_pass` | Base `courier` (pass). The in-call screen shows the number. Tap `call_end`: the call ends. | `call-ended` |
| `calllog_note` | `calllog_note` | The harness clears the call log. Base `sales_finance` (drop). The provider has exactly one row for the number: direction `dropped_by_filter`, note `Unknown caller: finance offer (dropped)`. The call list screen (`VIEW` of `vnd.android.cursor.dir/calls`) shows that text. | `note-listed` |
| `answer_delay` | `answer_delay` | Sets the ring delay to 5 s. An unknown caller (`+48111000011`, with a greeting) calls. The log (`logcat -v epoch`, tag `CallFilter`) has the line `ring: decision Ring, answer after 5000 ms` and then `answer: requested`. The time between the two lines must be at least 4.8 s and at most 8 s: the filter does not answer before the delay. | `answered-after-delay` |
| `hangup_during_delay` | `hangup_during_delay` | Sets the ring delay to 5 s. An unknown caller (`+48111000012`) calls and hangs up after 2 s. The harness waits 5 s more. The log has no `answer:`, no `screening: started` and no greeting. The provider has one row: direction `missed`, empty note. | `no-answer-no-note` |
| `missed_contact` | `missed_contact` | The harness clears the call log. Base `contact_rings`. The caller hangs up and nobody answered. The provider has one row: direction `missed`, empty note. | `missed-no-note` |

The rows of `scenarios.tsv` run with a ring delay of 0 (the harness sets it before each call), so the filter answers at once as before. The harness sets the delay with the debug provider: `adb shell content call --uri content://io.github.tomiwu.callfilter.debug.calllog/entries --method answer_delay --arg 5`. The answer holds the stored value (`answer_delay_s=5`). The provider has no other write command, and a release build has no provider. The harness sets the delay back to 0 at the end.

Failure results name the step that failed, for example `delay-not-set`, `no-ring-line`, `no-answer`, `answered-at-<seconds>s`, `answered`, `pad-no-number`, `no-call-button`, `no-outbound-call`, `no-end-button`, `call-not-ended`, `no-number-on-screen`, `no-log-row`, `rows=<n>`, `bad-log-row(<direction>	<note>)`, `note-not-on-screen`.

The debug provider is `content://io.github.tomiwu.callfilter.debug.calllog/entries` (columns `direction`, `number`, `started_at`, `duration`, `note`). A release build has no such provider.

To add a row, add a line to a TSV file. A new kind of UI row needs one `kind_<name>` function in `run.sh` that sets `GOT`.

### Status of the checks

The script logic (UI rows, summary, exit codes, target refusal) has tests with a fake `adb` (`scripts/test_e2e_run.py`), and the parsing of dumps and provider rows has tests in `scripts/test_e2e_ui.py`. Both run in CI. The sandbox that wrote the UI rows had no emulator and no KVM, so the rows were **not yet run on a real emulator**. The first run on the Mac emulator must confirm the exact `adb emu gsm list` text, the `content delete` of the call log, and the resource ids on the screens. Write the result here. The rows `answer_delay` and `hangup_during_delay` (issue #53) were also written in a sandbox with no emulator: the fake-`adb` tests cover their logic, but the real log timing and the text of `content call` were **not yet run on a real emulator**.

## Real microphone path on a Mac (BlackHole)

The emulator reads the **current default input of the Mac** as its microphone. To test the real microphone path with no person and no real microphone, make BlackHole 2ch (a virtual device that gives digital silence) the default input while the harness runs. The scripts are in `scripts/e2e/mic/`:

- `install-blackhole.sh`: builds the helper and installs the BlackHole 2ch driver with Homebrew (`brew install --cask blackhole-2ch`). The repo holds no driver binary. Run it once.
- `cfaudio.swift`: small CoreAudio helper (`cfaudio list | get | set <UID>`). It reads and sets the default **input** only. It has no output commands.
- `blackhole-run.sh [COMMAND...]`: sets BlackHole as the default input, runs the command (default: `scripts/e2e/run.sh`), and restores the old input.

```bash
scripts/e2e/mic/install-blackhole.sh                          # once
ANDROID_SERIAL=emulator-5554 scripts/e2e/mic/blackhole-run.sh scripts/e2e/run.sh phone-debug.apk silent_caller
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
