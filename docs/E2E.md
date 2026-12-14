# End-to-end tests on the emulator

Language: English, ASD-STE100.

The harness simulates calls on an Android emulator and checks what the `:phone` app (Call Filter, a Fossify Phone fork) does. It needs no phone and no person. The app under test is the debug build, application ID `io.github.tomiwu.callfilter.debug`.

## What it tests

- Telecom: the app is the default Phone app and gets a real incoming call (`adb emu gsm call`).
- Contacts: a saved contact rings and is not answered (log line `screening: decision Ring`, call state ringing).
- Greeting: no greeting → the call is not answered. With a greeting → the app answers, routes to the speaker, plays it.
- Speech: the offline Vosk model hears invented Polish caller lines and the classifier drops or passes the call.
- Ringtone: scenario `screened_silent` checks that a screened call that the filter does not pass (a finance sales line, dropped) has no active ringtone player after the filter answers (`dumpsys audio`). A passed call rings again for the owner (issues #66, #67), so the row must not use a passed line. That is the harness substitute for gRPC output capture, which this host cannot use (see below). The harness does not prove that a contact call makes a sound: the ring of a contact call is the Fossify notification, and the emulator has no audio output here.
- Telecom actions: hang-up for a drop. After a pass the call stays up and rings for the owner (state `RingingForUser`, uplink muted); nobody answers, so the ring time ends and the call is hung up (scenario `ring_timeout`).
- Uplink: the mute flag and the audio route of Telecom are right in each phase of a screened call (see "Uplink check").
- Dial pad: the `DIAL` intent opens the dial pad with the number, the call button places a call, and the in-call screen ends it. An outgoing call is never screened.
- Ring for the owner: after a pass the log has `pass: ringing`. The harness answers and declines on the ring screen (issue #68, see the rows `pass_*` below). The real audio route needs a person: it stays on the S9 check (#15).
- Ring delay: an unknown caller rings first. The filter answers after the "Answer after" delay (scenario `answer_delay`). A caller that hangs up during the delay gives a missed call with no answer and no note (scenario `hangup_during_delay`).
- Call list: the call list has the screening note of a dropped call, and the debug provider has the same row. A missed contact call has no note.

## What it does not test

The emulator gives an app **no microphone audio during a call**. We measured it: the capture is "not silenced" by the audio policy, but every sample is zero. Audio injected with the emulator gRPC `injectAudio` also does not reach the guest (on macOS, emulator 37.3.10). So the caller audio comes from a **debug-only seam**: before a call, the harness copies raw PCM to `files/e2e/before.pcm` (heard from the answer) and `files/e2e/after.pcm` (heard after the greeting). A release build never reads these files. The real microphone path can only be checked on the phone (issue #15).

The emulator also cannot test: how a caller hears the greeting (no audio output is captured), the real Polish voice of a caller, VoLTE or IMS on a real network, the real SIM and the carrier call log, the lock screen with a full-screen call notification, and the Telegram message (the harness does not check it). The harness taps the screen with `adb input` and reads it with `uiautomator dump`. It swipes the handle of the ring screen to Answer or Decline with `adb input swipe` (a tap when the app has the setting "no swipe to answer"). It does not test other touch gestures.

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

On the Mac, use the one command in the next section (`mac-run.sh`). The steps below are for one phase.

```bash
./gradlew :phone:assembleDebug               # debug APK with the Vosk model: phone/build/outputs/apk/debug/*.apk
scripts/e2e/emu-start.sh                     # cold boot, about 30-60 s
scripts/e2e/run.sh                           # install that APK, run all rows
scripts/e2e/run.sh path/to/phone-debug.apk   # a given APK
scripts/e2e/run.sh courier dial_out          # only these rows (names from the two TSV files)
```

The APK must be a **debug** build with the Vosk model (`python3 scripts/vosk_model.py` first). The model is in `phone/src/main/assets` (git-ignored), and `:phone` packages it from there. `E2E_SKIP_INSTALL=1` skips the install and uses the app that is on the emulator.

If the install fails, `run.sh` prints the full `adb install` output and stops with exit code 1. When the output has `INSTALL_FAILED_UPDATE_INCOMPATIBLE` (the debug app on the emulator has another signature, for example a CI build and a local build), `run.sh` prints that error, runs `adb uninstall` for the debug app on the emulator, and installs again. This is safe because `scripts/e2e/target.sh` allows an emulator only. The uninstall also removes the app data: `run.sh` sets the role, the permissions and the test contact again. Any other install error is not repaired.

`run.sh` makes the fixtures on the first run (`scripts/e2e/fixtures/`, not in git), installs the APK with all permissions granted, marks the first-run help screen as shown, sets the default Phone app role, turns on the accessibility service (`io.github.tomiwu.callfilter.app.dialer.CallAudioAccessibilityService`, in `:screening`), and adds the test contact. It stops with exit code 1 if the install fails or the app does not get the role.

Output goes to `scripts/e2e/out/<time>/`:

- `summary.md`: one Markdown table with one row per scenario (scenario, kind, expected, got, result, seconds) and a total line. The bot posts this file.
- `results.tsv`: the same rows as tab-separated text. The column `uplink` is `ok`, `-` (no uplink check for the row), or the first wrong phase with its time.
- `<scenario>.uplink.raw`, `<scenario>.uplink.tsv`: the samples and the phase timeline of a row with an uplink check.
- `<scenario>.log`: the `CallFilter` log of one incoming row. `<scenario>.ui.xml`: the last screen dump of a UI row.

The exit code is 1 when any row fails, when no row runs (for example a wrong name), or when the setup fails. It is 2 when the target is not one emulator.

## One command on the Mac (issue #108)

```bash
scripts/e2e/mac-run.sh [--apk PATH | --ref REF] [ROW...]
```

It goes from a cold start to one pass/fail table. It needs no person, no real microphone, no speaker sound and no paid service.

| Option | APK that the run uses |
| --- | --- |
| `--apk PATH` | A given debug APK of `:phone` (with the Vosk model). |
| `--ref REF` | The `call-filter-smoke-apk` artifact of the latest green `release-apk.yml` run of the branch or tag `REF` (`gh run list` and `gh run download`; `gh` must be logged in). That workflow runs `scripts/vosk_model.py`, so the APK has the Vosk model. The `CI` workflow does not, so `--ref` never uses its APK. When `REF` has no green `release-apk.yml` run, the script stops and prints `gh workflow run release-apk.yml --ref REF`. |
| none | `./gradlew :phone:assembleDebug`. It needs a JDK. |

`ROW...` are row names from `scenarios.tsv` and `scenarios-ui.tsv`. With no names, all rows run.

Steps:

1. **Host check.** The script looks for `python3`, `adb`, the emulator binary, the AVD `callfilter36`, the helper `cfaudio` and the audio device `BlackHole 2ch`. It lists each missing item with the fix, and exits with code 2 before it starts anything. It also refuses to start when the default input is already BlackHole (an earlier run was killed).
2. **APK.** As in the table. Then the script checks that the APK has `assets/vosk-model-small-pl-0.22/`. When it has not, the script exits with code 2 before it starts the emulator, and the message names the missing model (without it, every row that listens fails with `speech-to-text model failed: FileNotFoundException`, issue #137). This check also covers `--apk` and the Gradle build.
3. **Seam run.** `emu-start.sh` cold-boots the emulator. `run.sh` runs all rows with the PCM seam. The rows of `uplink.tsv` have their uplink check here too.
4. **Microphone run.** `blackhole-run.sh` restarts the emulator with BlackHole as the default input (the emulator reads the default input only when it boots), and `run.sh` runs with `E2E_MIC=blackhole`. These rows run: each row of `scenarios.tsv` with a caller line, and each row of `uplink.tsv`. These rows also have the uplink check (#104).
5. **Table.** The script writes `summary.md` and `results.tsv` in `scripts/e2e/out/mac-<time>/` and prints the table. Columns: phase, scenario, kind, expected, got, result, uplink, seconds, peak, zero reads, transcript. The folders `seam/` and `mic/` have the normal output of `run.sh`, and `seam.log` and `mic.log` have its screen output.
6. **Cleanup.** On every exit (also Ctrl-C and a failed run) the script sets the saved default input again and stops the emulator.

Two more rows come from the script, not from `run.sh`:

- `echo_guard`: each row of `uplink.tsv` that was selected must have the uplink check `ok` in the microphone run. The uplink must be muted while the app listens. A row that did not run, has no check, or has a wrong phase fails the guard, and the run fails (exit code 1).
- `time_budget`: the total time must be at most 1800 s (30 minutes). Set `E2E_BUDGET_S` to change it. The run of 12 Dec 2026 took 1234 s (seam phase about 795 s for 28 rows, microphone phase about 400 s for 10 rows), so 1800 s leaves a margin of about 45 %. Check the `seconds` column of `summary.md` for slow rows before you raise it again.

A phase that cannot start (for example the install fails, or another run holds the BlackHole lock) shows one `run` row with `exit-<code>` or `no-results`. The exit code of the script is 0 when all rows pass, 1 when any row fails, and 2 when the host, the APK or the arguments are wrong.

Run it again on the same build: the result must be the same. `incall_pass` answers on the ring screen first (a passed call rings for the owner, issues #66 and #67). Then it waits for the in-call activity (`dumpsys activity top` shows `CallActivity`) before it taps. When the screen is not on top after 6 s (`E2E_INCALL_WAIT`), `run.sh` opens it with `am start -n` and waits again. The failure results are `no-answer-button`, `not-answered` and `no-incall-screen`.

### Run it from the bot

The bot runs the command through the Mac shell tool. It does not need a terminal that stays open, but the call can take about 20 to 30 minutes: use the longest timeout of the tool, or start it in the background and read the file.

```bash
cd ~/call-filter && git pull --ff-only
scripts/e2e/mac-run.sh --ref main > /tmp/mac-run.out 2>&1; echo "exit $?"
tail -n 40 /tmp/mac-run.out                       # the table is at the end
cat scripts/e2e/out/mac-*/summary.md | tail -n 40  # the same table, as a file
```

Rules for the bot:

- Post `summary.md` and the exit code. Do not post the logs before `scripts/redact_secrets.py` has cleaned them.
- Run one command at a time. The BlackHole lock makes a second run exit with code 3, and the default input is shared by the whole Mac.
- Never change the default output of the Mac. The scripts do not change it.
- When the script says "the host is not ready", send the list of missing items to the owner. Do not install drivers without the owner.
- Exit code 2 or a `run` row means a set-up problem, not a bug in the app. Exit code 1 with row failures is a result to report.

Status: the script has tests with fake tools (`scripts/test_e2e_mac.py`): the host check, the three APK sources, the two phases, the echo guard, the table, the exit codes and the cleanup. The run on the Mac (3 runs in a row with the same result, total time under 30 minutes) was **not run in the sandbox**: it has no emulator and no BlackHole. The owner or the bot must confirm it on the Mac and write the times here.

## Scenarios

Two files hold the rows. A row runs its own calls, so the order of rows does not matter, and `run.sh` can run one row alone.

### `scenarios.tsv`: incoming calls

Columns: name, invented number, contact yes/no, greeting yes/no, caller line before the greeting, caller line after it, expected result (`ring`, `not-answered`, `drop`, `pass`, `silent`, `pass-word`, `pass-ask`), and an optional lead of silence in ms before the "after" line. The harness pushes the test clip `ask_again.wav` before each row, so an unclear caller hears the ask.

| Row | Expected | Meaning |
| --- | --- | --- |
| `contact_rings` | `ring` | A contact. The engine does not take the call, it is not answered, the state is ringing. |
| `no_greeting` | `not-answered` | No greeting is imported: the call is not answered. |
| `silent_caller` | `pass-ask` | The caller says nothing: the filter asks again once, then the call passes as "Unclear, passed" (ADR 0008). |
| `sales_finance`, `sales_insurance` | `drop` | A sales line: the filter hangs up. |
| `bank_fraud` | `drop` | A bank-fraud line: the filter hangs up. |
| `unclear_ask` | `pass-ask` | An unclear line: the log has `uplink: live for the ask clip` (the clip plays once), then the call passes. |
| `courier`, `new_number` | `pass` | A courier, or a person who says that the number is new: the call stays up. |
| `robocall_first` | `drop` | A robocall line before the greeting. |
| `screened_silent` | `silent` | The caller says a finance sales line, so the filter does not pass the call. The filter answers, `ring: decision Silent` is in the log, and no ringtone player is active. A passed call rings for the owner, so a pass line would fail this row. |
| `early_first_word` | `pass-word` | The first word comes early and is heard. |

Every row that listens must also have a timing line `timing: decision_ms=<n> early=<true|false> category=<name> p=<0.xx>` with `n` at most 300 (`E2E_DECISION_MS_MAX`). A row with a right result and a slower decision gets the result `slow-decision(<n>ms)`, and a row with no timing line gets `no-timing-line`. The S9 value comes from issue #15. A row that never listens (a robocall drop) has no timing line and is not checked. The classifier lines of these rows also run through the real model in `E2eLinesTest` (`:screening`), so a row and the model cannot drift apart. That test does not replace the emulator run: Vosk may write other words than the line that the voice speaks.

### `scenarios-ui.tsv`: dial pad, in-call screen, call list

Columns: name, kind, number, base, expected result, arg. A `-` means "not used". `base` is a row of `scenarios.tsv` that the harness runs first, with its own check. If the base row fails, the UI row fails with `base-<name>:<got>`.

The helper `scripts/e2e/ui.py` finds a view by the end of its resource id (`:id/call_end`) in a `uiautomator dump`, and `run.sh` taps its center with `adb shell input tap`. The helper also reads the rows of the debug provider.

| Row | Kind | What it does | Expected result |
| --- | --- | --- | --- |
| `dial_out` | `dial_out` | The harness clears the call log. `am start -a android.intent.action.DIAL -d tel:+48111000009`: the dial pad shows the number. Tap `dialpad_call_button`. `adb emu gsm list` shows an outbound call. Tap `call_end` on the in-call screen: the call is gone. The log has no `screening: started`, no `answer:` and no greeting. The provider row is `outgoing` with no note. If no outbound call shows within 8 s and the dial pad is still open, the harness taps the call button once more. It then waits 12 s more (also when the pad is closed, but without a second tap). A row with no call fails with `no-outbound-call(pad-still-open)` or `no-outbound-call(pad-closed)`. Every result keeps the evidence in the run folder: `dial_out.logcat.txt` (the full device log, all tags), `dial_out.telecom.txt` (`dumpsys telecom`), `dial_out.gsm.txt` (each `adb emu gsm list` poll with its time) and, after a missing call, `dial_out.ui-after-tap.xml`. Read the log from the tap time to find where the call stops: the intent, the Telecom call, the modem. | `outgoing-unscreened` |
| `incall_pass` | `incall_pass` | Base `courier` (pass), ring time 20 s, no `connecting` clip. The log has `pass: ringing`. The harness swipes the handle of the ring screen to Answer (the same action as `pass_answer`): the log has `pass: answered`. Then the harness waits until `CallActivity` is on top (`dumpsys activity top`), or opens it with `am start -n`. The in-call screen shows the number. Tap `call_end`: the call ends. `pass_answer` does not check `call_end`: this row does. | `call-ended` |
| `ring_timeout` | `ring_timeout` | Sets the ring time to 10 s (debug provider, method `ring_time`). Base `courier` (pass). The log has `pass: ringing`, then `pass: timeout` within 25 s, and the emulator call ends. Nobody answers: the caller hears the `cannot_talk` clip, then the hang-up. The answer and the decline have their own rows (`pass_answer`, `pass_decline`). | `ring-timeout-hangup` |
| `calllog_note` | `calllog_note` | The harness clears the call log. Base `sales_finance` (drop). The provider has exactly one row for the number: direction `dropped_by_filter`, a note that starts with `Dropped · Finance offer` (the outcome and the category of the classifier, then the slot values that Vosk gave). The call list screen (`VIEW` of `vnd.android.cursor.dir/calls`) shows that start. | `note-listed` |
| `pass_answer` | `pass_answer` | Base `courier` (pass), ring time 20 s, no `connecting` clip. The log has `pass: ringing` and `dumpsys audio` shows the microphone muted. The harness swipes the handle to Answer: the log has `pass: answered`, the microphone is live, the call is active. The caller hangs up. The note starts with `Answered by you · Courier`. | `answered-unmuted` |
| `pass_decline` | `pass_decline` | The `cannot_talk` clip is imported. The harness swipes to Decline: the log has `pass: declined` and `route: cannot-talk-start`, the call ends, the note starts with `Declined by you · Courier`. | `declined-cannot-talk` |
| `pass_no_answer` | `pass_no_answer` | Ring time 10 s (the arg `NOTE@10`). Nobody answers: the log has `pass: timeout` within 25 s, the call ends, the note starts with `No answer · Courier`. The ring time is set back to 20 s. | `timeout-no-answer` |
| `pass_caller_left` | `pass_caller_left` | The caller hangs up while the phone rings: the log has `pass: caller_left`. The provider row has the direction `missed` and a note that starts with `Caller left · Courier`. | `caller-left-missed` |
| `pass_note` (`note_unclear`, `note_new_number`) | `pass_note` | The base row runs (`unclear_ask`: the ask clip plays, then the call passes. `new_number`: a known person gives a new number). The caller hangs up while the phone rings. The arg is a note spec `START\|WORD;!WORD` (`ui.py note`). `note_new_number` needs `Caller left · Known person` and `new number`. `note_unclear` needs no category in the note. | `note-listed` |
| `note_bank_fraud` | `calllog_note` | Like `calllog_note`, base `bank_fraud`: the note starts with `Dropped · Bank fraud`. | `note-listed` |
| `answer_delay` | `answer_delay` | Sets the ring delay to 5 s. An unknown caller (`+48111000011`, with a greeting) calls. The log (`logcat -v epoch`, tag `CallFilter`) has the line `ring: decision Ring, answer after 5000 ms` and then `answer: requested`. The time between the two lines must be at least 4.8 s and at most 8 s: the filter does not answer before the delay. | `answered-after-delay` |
| `hangup_during_delay` | `hangup_during_delay` | Sets the ring delay to 5 s. An unknown caller (`+48111000012`) calls and hangs up after 2 s. The harness waits 5 s more. The log has no `answer:`, no `screening: started` and no greeting. The provider has one row: direction `missed`, empty note. | `no-answer-no-note` |
| `missed_contact` | `missed_contact` | The harness clears the call log. Base `contact_rings`. The caller hangs up and nobody answered. The provider has one row: direction `missed`, empty note. | `missed-no-note` |
| `clips_all` | `clips_settings` | Copies a test clip to `files/connecting.wav`, `files/ask_again.wav` and `files/cannot_talk.wav` (the three extra clips, issue #65). Opens the settings screen with `am start -n` (the screen is not exported, and the harness runs as root). The harness scrolls until each clip status shows its file name. | `clips-all-imported` |
| `clips_none` | `clips_settings` | Deletes the three clip files. Opens the settings screen. Each clip status must show the rule for a missing clip: `connecting` mutes the caller and rings with no message, `ask_again` asks no second question and passes an unclear call, `cannot_talk` hangs up with no message. | `clips-none-imported` |

The rows of `scenarios.tsv` run with a ring delay of 0 (the harness sets it before each call), so the filter answers at once as before. The harness sets the delay with the debug provider: `adb shell content call --uri content://io.github.tomiwu.callfilter.debug.calllog/entries --method answer_delay --arg 5`. The answer holds the stored value (`answer_delay_s=5`). The provider has no other write command, and a release build has no provider. The harness sets the delay back to 0 at the end.

Failure results name the step that failed, for example `delay-not-set`, `no-ring-line`, `no-answer`, `answered-at-<seconds>s`, `answered`, `pad-no-number`, `no-call-button`, `no-outbound-call`, `no-end-button`, `call-not-ended`, `no-incall-screen`, `no-number-on-screen`, `no-log-row`, `rows=<n>`, `bad-log-row(<direction>	<note>)`, `note-not-on-screen`, `clip-not-shown(<file>)`, `rule-not-shown(<text>)`.

The debug provider is `content://io.github.tomiwu.callfilter.debug.calllog/entries` (columns `direction`, `number`, `started_at`, `duration`, `note`). A release build has no such provider.

To add a row, add a line to a TSV file. A new kind of UI row needs one `kind_<name>` function in `run.sh` that sets `GOT`.

### Status of the checks

The script logic (UI rows, summary, exit codes, target refusal) has tests with a fake `adb` (`scripts/test_e2e_run.py`), and the parsing of dumps and provider rows has tests in `scripts/test_e2e_ui.py`. Both run in CI. The sandbox that wrote the UI rows had no emulator and no KVM, so the rows were **not yet run on a real emulator**. The first run on the Mac emulator must confirm the exact `adb emu gsm list` text, the `content delete` of the call log, and the resource ids on the screens. Write the result here. The rows `answer_delay` and `hangup_during_delay` (issue #53) were also written in a sandbox with no emulator: the fake-`adb` tests cover their logic, but the real log timing and the text of `content call` were **not yet run on a real emulator**.

## Uplink check

Issue #104. The owner cannot test each build with a live call. A live microphone next to the loudspeaker sends the voice of the caller back to him (see `docs/screening-flow.md`). The emulator has no real echo. But it has the real Telecom state, and that state causes the echo. So the harness checks the state.

### How it works

`run.sh` starts `scripts/e2e/uplink-check.sh` before the call of a row and stops it after the check of the row. The poller calls `adb shell` about every 200 ms (the sleep is `E2E_UPLINK_INTERVAL`, default 0.2 s, and the adb call adds its own time). One sample has three facts: the device time, the line of `dumpsys telecom` with `isMuted: ..., route: ...` (when the Android image has it), and the telephony call state. A sample has no audio, no transcript and no phone number.

After the row, `scripts/e2e/uplink.py` cuts the samples into phases. It uses the epoch times of the `CallFilter` log lines of the app (`logcat -v epoch`). It compares each phase with the expected values and writes the phase timeline.

The Android 16 emulator image has no `isMuted:` line in `dumpsys telecom` (issue #116). A sample with no mute or no route then gets the value from the logcat of the row. `run.sh` keeps only the `CallFilter` lines and the Telecom lines with `updateCallAudioState`. The latest event before the sample time wins, from these lines:

- the Telecom line `updateCallAudioState ... AudioState isMuted: ..., route: ...` (mute and route);
- the app line `audio: muted=... route=...` (mute and route);
- the app lines `uplink: muted` and `hang-up:` (muted), and `uplink: released` and `uplink: live` (unmuted).

A value of `dumpsys telecom` always wins over the log. A sample with no value in the dump and no event in the log still fails with `muted=?`.

| Phase | Starts at the log line | Ends at | Expected (file `uplink-phases.tsv`) |
| --- | --- | --- | --- |
| `greeting` | `greeting: playing` | `greeting: finished` | unmuted, route speaker, call active |
| `listen` | `greeting: finished` | `uplink: released`, `hang-up:`, `abort:`, `hand-over:` or `screening: decision` | muted, call active (the route is recorded, not checked) |
| `ringing` | `pass: ringing` | the first of `pass: answered`, `pass: declined`, `pass: timeout`, `pass: caller_left`, `pass: failed` (or the last sample) | muted, call active (the route is recorded, not checked) |
| `pass` | `uplink: released` (or the decision `Pass` plus 1.5 s when the build has no such line) | the last sample | unmuted on a route that is not the speaker, or muted after `uplink: release blocked route=SPEAKER`; call active. Builds before issue #66 only: the phase `pass` is not used by any row now |
| `drop` | `hang-up:` | the last sample | call ended (the last sample of the phase is checked) |

A row with the phase `pass` has one more rule (issue #113): from the first of `uplink: release` and `screening: decision`, no sample with an active call may show unmuted plus route speaker. This rule has no grace time. A release that the app blocks (`uplink: release blocked route=SPEAKER`, issue #115) keeps the uplink muted. This is right when the route cannot leave the speaker, as on the emulator, which supports the speaker only. So the phase `pass` accepts a muted sample after that log line. A muted sample with no such line, and an unmuted sample on the speaker, still fail.

The first 0.6 s of a phase and the last 0.3 s of a phase that ends with a change are not checked. Telecom needs a moment to apply a change.

The rows that have the check are in `uplink.tsv` (scenario name, then its phases):

| Row | Phases |
| --- | --- |
| `courier` | `greeting`, `listen`, `ringing` |
| `sales_finance` | `greeting`, `listen`, `drop` |
| `silent_caller` | `greeting`, `listen`, `ringing` |
| `new_number` | `greeting`, `listen`, `ringing` |

The other rows of `scenarios.tsv` and all rows of `scenarios-ui.tsv` have `-` in the column `uplink`.

A phase with a wrong value fails the row and the run (exit code 1). `run.sh` prints the first wrong phase and its time, for example:

```text
  uplink: phase listen: muted=false, expected muted=true at +8.4 s (14:02:11.400)
```

The time is the seconds since the first sample, and the clock time of the device. A phase with no sample, a missing log line or a dump that cannot be read also fails. The check never passes by default.

A row whose caller says a phrase after the greeting (`courier`, `sales_finance`) has one more rule: the log must have the transcript line (`stt: transcript:`, debug build only). The decision of the row also needs that phrase. So the row proves that the muted app still hears the caller. The phrase comes through the debug PCM seam (a file in the debug build), so the Telecom mute cannot silence it. This proves that the screening logic does not depend on the uplink state. It does not prove that the mute leaves the microphone capture of a real phone alive: that is a risk for the real S9 (`docs/screening-flow.md`, issue #103).

### Run it

```bash
scripts/e2e/run.sh                                   # all rows, with the uplink check on its four rows
scripts/e2e/run.sh courier sales_finance silent_caller new_number
scripts/e2e/uplink-check.sh start /tmp/up.raw        # by hand: sample while you make a call
scripts/e2e/uplink-check.sh stop /tmp/up.raw
```

Negative test: install a build of `main` before the fix of #102 (commit 05096d4) and run the rows. The listen phase must fail with `muted=false`. A build with the fix must pass.

Negative test for #115: install the build c944fd1 (before #115) and run `courier`. It unmutes on the speaker, so the row must fail with `route=SPEAKER`. A build with #115 must pass on the emulator with the blocked release.

### What it proves, and what it cannot prove

It proves:

- The app asks Telecom to mute the uplink when the greeting ends and keeps it muted while it listens (`isMuted: true`).
- The route is the speaker for the greeting. After a pass the uplink stays muted for the whole ring (phase `ringing`). The earpiece route and the unmute after the owner answers need the S9 (#15).
- A drop ends the call.
- The app still gets the caller phrase while the uplink is muted (see above).

It cannot prove:

- That the caller hears no echo. The emulator has no acoustic path from the speaker to the microphone.
- That the real S9 and its modem behave like the emulator Telecom. The owner test on the S9 stays (issue #103).
- That the app capture stays alive on a real phone after the Telecom mute.
- The format of `dumpsys telecom` on every Android version. The poller reads the `[AudioState isMuted: ..., route: ...]` text of `CallAudioState`, and it falls back to the loose lines `isMuted:` and `route:`. When the dump has neither, the log gives the state (see above). If a new Android version changes both texts, the check fails with `muted=?`. It does not pass. Then change the parser in `uplink.py` (functions `audio_state` and `event_of`).

Status: the sandbox that wrote the check had no emulator. The parser, the phase windows and the verdict have tests with invented samples (`scripts/test_e2e_uplink.py`). The wiring in `run.sh` has tests with a fake `adb` (`scripts/test_e2e_run.py`). The real `dumpsys telecom` text, the real Telecom logcat line (the test lines follow the text of the issue) and the negative tests on the Mac harness were **not run here**.

## Real microphone path on a Mac (BlackHole)

The emulator reads the **current default input of the Mac** as its microphone. To test the real microphone path with no person and no real microphone, make BlackHole 2ch the default input while the harness runs. Caller lines come from the Polish TTS WAV fixtures in `scripts/e2e/fixtures/`: the harness plays them into the BlackHole **output**, the emulator reads the BlackHole **input**, Vosk transcribes them, and the harness reads `screening: decision` from logcat (not the earlier `ring: decision Silent` line).

Set `E2E_MIC=blackhole` on `scripts/e2e/run.sh`. The harness pushes no `before.pcm` or `after.pcm`. For each row it plays `<row>.before.wav` when the log shows `mic-timing: microphone open`, and `<row>.after.wav` 0.3 s after `stt: model loaded and microphone open`. The row result also shows `peak`, `zeroReads` and the transcript. A row whose capture has only zero reads is **no-audio** (not pass or drop). The harness retries that row once.

Run it through `scripts/e2e/mic/blackhole-run.sh` with `E2E_MIC=blackhole`. That wrapper boots the emulator with `QEMU_AUDIO_IN_DRV=coreaudio` and `QEMU_AUDIO_OUT_DRV=none` (host input on, emulator audio output off), refuses to run when emulator output is not off, sets BlackHole as the default input for the command, and restores the old input on exit.

The scripts are in `scripts/e2e/mic/`:

- `install-blackhole.sh`: builds the helper and installs the BlackHole 2ch driver with Homebrew (`brew install --cask blackhole-2ch`). The repo holds no driver binary. Run it once.
- `cfaudio.swift`: CoreAudio helper. `cfaudio list | get | set <UID>` reads and sets the default **input** only. `cfaudio play-blackhole FILE [VOLUME]` plays a WAV to the BlackHole output and refuses any other output device.
- `blackhole-run.sh [COMMAND...]`: holds BlackHole as the default input, optionally boots the emulator for `E2E_MIC=blackhole`, runs the command (default: `scripts/e2e/run.sh`), and restores the old input.

```bash
scripts/e2e/mic/install-blackhole.sh   # once
E2E_MIC=blackhole scripts/e2e/mic/blackhole-run.sh scripts/e2e/run.sh phone-debug.apk \
  courier new_number sales_finance robocall_first silent_caller
```

For PCM-seam runs (default), `emu-start.sh` sets `QEMU_AUDIO_DRV=none` and does not pass `-allow-host-audio`. Do not use that for the real microphone path.

For the mic phase (`QEMU_AUDIO_IN_DRV` set to a real driver such as `coreaudio`), `emu-start.sh` passes `-allow-host-audio` to the emulator. Without that flag the emulator zeroes the host audio input, and the app hears only silence (peak 8, no transcript; issue #136). The output stays off (`QEMU_AUDIO_OUT_DRV=none`), and `blackhole-run.sh` still refuses to run when it is not. `scripts/test_emu_start.py` checks both command lines. The real effect on the Mac emulator is **not proved here**: the mic rows must show a peak near 13000 and a transcript in the full `scripts/e2e/mac-run.sh` run.

### What it proves, and what it cannot prove

It proves:

- The real microphone capture path in the app (not the debug PCM seam), the offline Vosk model, and the screening decision from logcat.
- That the caller WAV fixtures can drive a pass or a drop end to end with no person.

It cannot prove:

- How a real caller hears the greeting or whether echo reaches them (issue #104). The emulator has no acoustic path from the speaker to the microphone, and this harness does not check the uplink on the caller side of the line.
- That every run catches the caller audio on the first try. One flaky loss is expected; the harness retries a no-audio row once.

Rules of the scripts:

- **MODE=hold only.** The emulator follows the current default input, so the script holds BlackHole as the default input for the whole run. Any other `MODE` is refused.
- **Emulator serial lock.** The target is pinned with `scripts/e2e/target.sh`: `emulator-NNNN` only, a real device is refused. The default input is shared by the whole Mac, so only one run can hold it. The lock is the directory `${TMPDIR:-/tmp}/callfilter-blackhole.lock`. It records the process ID and the emulator serial. A second run exits with code 3 and names the serial that holds the lock. A lock of a dead process, or a lock with no owner record after one second, is replaced.
- **Default-input restore trap.** The script saves the current default input first. A trap on exit, Ctrl-C (`INT`), `TERM` and `HUP` stops the command and sets the saved input again. If the restore fails, the script prints a warning: set the input in System Settings > Sound. If the default input is already BlackHole at the start (an earlier run was killed with `KILL`), the script refuses, so it never saves BlackHole as the "old" input.
- **No speaker output from the emulator.** `blackhole-run.sh` starts the emulator with `QEMU_AUDIO_OUT_DRV=none` and refuses when output is not off. `play-blackhole` routes WAV playback to BlackHole only and refuses any other output device. `blackhole-run.sh` does not change the Mac default output.
- **Never record a real microphone.** The script checks that BlackHole is the default input after the change and before the command starts. If not, it refuses to run. Do not set a real microphone as the input during a run, and do not save audio from a run.

Status: the shell wiring has unit tests with a fake helper and a fake `adb` (`scripts/test_blackhole_run.py`, `scripts/test_e2e_run.py`). `cfaudio.swift` and `install-blackhole.sh` run on macOS only; they were not executed in the Linux sandbox.

## Target safety

The scripts talk to one emulator only. `ANDROID_SERIAL` must start with `emulator-`. If it is not set, exactly one emulator must be online. The scripts refuse a real phone, even when it is the only device on USB.

## Clips (issue #65)

The settings screen has an import slot for each extra clip next to the greeting: `connecting`, `ask_again`
and `cannot_talk`. They use the same import path and the same size checks as the greeting, and the copy is
private to the app. The rules for a missing clip are in `ClipSlot` and `clipAction` in `:core`:

| Clip | When it is missing |
| --- | --- |
| `connecting` | The app mutes the caller and rings the owner with no message. |
| `ask_again` | The app asks no second question. The call passes as Unclear. |
| `cannot_talk` | The app hangs up with no message. |

`SpeakerClipPlayer` and `SpeakerGreetingPlayer` share one player (`SpeakerFilePlayer`): the same call stream, the same
full volume. The rows `clips_all` and `clips_none` check the status text of the settings screen. The flow
does not play the clips yet: a later issue connects them.

## Pass-through notes (issue #68)

The note of a passed call is saved when the call leaves. The outcome of the pass-through (`Answered by you`, `Declined by you`, `No answer`, `Caller left`) replaces the first part of the note (`Passed`, `Unclear, passed`). So a row that sees the note after the call checks the outcome first, then the category and the slots. The decision time (at most 300 ms) is checked by every base row: a drop or a pass with a slow `decision_ms` fails the row. The microphone state comes from the lines of `dumpsys audio` that have `mic mute` (`ui.py mic`: `muted`, `live` or `unknown`; `unknown` fails the row). The debug provider has the method `ring_time` (`content call --method ring_time --arg 10`), like `answer_delay`.
