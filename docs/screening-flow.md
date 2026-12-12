# Screening flow: audio phases

A third-party app cannot put audio into the cellular uplink. The greeting plays on the loudspeaker and the
microphone of the phone carries it to the caller. So the loudspeaker and a live microphone are on during the
greeting. After the greeting this state must end. A live microphone next to the loudspeaker sends the
voice of the caller back to him (acoustic feedback). The caller must never hear his own voice.

| Phase | Route | Uplink (Telecom mute) | Caller hears |
| --- | --- | --- | --- |
| Ringing, silence window | speaker | live | silence |
| Greeting plays | speaker, full call volume | live (the microphone carries the greeting) | the greeting |
| Listening (after the greeting, until the decision) | speaker (the app microphone must hear the caller) | MUTED | nothing: not the room, not his own voice |
| Ask again (the clip `ask_again`, once) | speaker | LIVE while the clip plays (the microphone carries the clip), MUTED again as soon as it ends | the clip, then nothing |
| Decision Drop | - | muted, then hang up | the call ends |
| Decision Pass, the clip `connecting` | speaker | LIVE while the clip plays (the microphone carries the clip) | the clip |
| Decision Pass, the phone rings for the owner (state `RingingForUser`, up to the ring time) | speaker | MUTED (Telecom state stays ACTIVE, no `Call.hold()`) | nothing: not the ring, not the room |
| Owner answers | earpiece (never the speaker) | UNMUTED | the owner |
| Owner declines, or the ring time ends | speaker | UNMUTED while the clip `cannot_talk` plays, then muted by the hang-up | the clip, then the call ends |
| Caller hangs up during the ring | - | - | the call ends. The call list shows a missed call with the note |
| Failure after the answer | - | muted, then hang up | the call ends |
| Microphone failure after the answer (hand-over) | route from before the screening (earpiece when there was none) | unmuted | the owner |

## Rules in the code

- `playGreetingOnSpeaker` calls `CallControlPort.muteUplink()` as soon as the greeting ends, also when the
  greeting failed, and before the listen starts. A listen that cannot start still ends with the mute on.
- `listenForDecision` is the streaming loop. It reads one result for each 200 ms of audio, classifies the text and
  decides at once when it can (early decision on 2 sure partial results, or a final result). The step AskAgain runs
  `playAskClip`: `unmuteUplink()`, the clip, `muteUplink()` and `discardHeard()` (the microphone buffer and the
  recognizer start clean, so the clip is not heard as the answer). The second answer is classified together with the
  first. A missing `ask_again` clip gives no second question: the call passes as "Unclear, passed".
- The timing line `timing: decision_ms=<n> early=<true|false> category=<key> p=<0.xx>` is written just before the
  action call. `decision_ms` runs from the final result (or the early partial result) to that call. It holds no words.
- `performScreeningAction`: a drop calls `hangUp()`. A pass does nothing there: `actOnDecision` calls
  `PassThroughPort.begin` (see "Pass-through" below). `TelecomCallControl.hangUp()` mutes the uplink before it
  disconnects.
- `releaseToOwner()` puts back the route (the speaker is never put back). It waits for the route
  confirmation and asks once more when there is none. Then it restores the call volume. It unmutes only
  when the route is not the speaker. When the route stays on the speaker the uplink stays muted, the log has
  `uplink: release blocked route=SPEAKER`. Only a hand-over (below) uses it now: a pass uses the pass-through.
- `handOverToOwner()` (microphone failure, or a drop on a call that never connected) releases the call like
  `releaseToOwner()`, and the host opens the in-call screen.
- The pump of the app microphone keeps reading while the uplink is muted. The log has one line per step
  (`uplink: muted`, `uplink: released route=EARPIECE confirmed=true`, `uplink: release blocked route=SPEAKER`). It has no audio and no transcript.

## Pass-through (issue #66)

After a pass decision the call stays up and the phone rings for the owner. The caller does not hear the ring.
The pure machine is `passStep` in `:core` (`PassThrough.kt`). The edge is `PassThroughRunner` in `:screening`.

| State | Event | Next state | Commands, in order | Log |
| --- | --- | --- | --- | --- |
| Connecting | clip ended | RingingForUser | mute uplink, start ringing | `pass: ringing` |
| Connecting | caller hangs up | CallerLeft | none | `pass: caller_left` |
| Connecting | error | Failed | abort (mute, then disconnect) | `pass: failed` |
| RingingForUser | owner answers | Answered | stop ringing, unmute, earpiece, open the call screen | `pass: answered` |
| RingingForUser | owner declines | Declined | stop ringing, unmute, play `cannot_talk`, hang up | `pass: declined` |
| RingingForUser | ring time ends | TimedOut | the same as a decline | `pass: timeout` |
| RingingForUser | caller hangs up | CallerLeft | stop ringing | `pass: caller_left` |
| RingingForUser | error | Failed | stop ringing, abort | `pass: failed` |

Every other pair changes nothing. An end state is final.

- The call outcome of the note is `Answered by you`, `Declined by you`, `No answer` or `Caller left`. The error
  state keeps the outcome of the classifier.
- A caller who left is marked as a missed call in the system call log (the type of the row changes), with the note.
- A missing `connecting` clip mutes the caller and rings with no message. A missing `cannot_talk` clip hangs up with
  no message and no unmute.
- The ring time is a setting: 20 s by default, 10 to 40 s.
- The app plays the ringtone and the vibration itself (`Ringer`). The ringer mode and Do Not Disturb apply
  (`ringOutput` in `:core`). The call notification has the note, a full-screen intent, Answer and Decline. When the
  full-screen alert is off (Android 14 and later: `canUseFullScreenIntent()`), the notification asks the owner to
  turn it on in the settings.
- On an error the abort mutes the uplink first and then disconnects, so the microphone never stays open on a
  failed call. This is the existing rule of `abortScreening()`. A reset of the mute follows when the call leaves.
- On Android 14 and later the earpiece request uses `requestCallEndpointChange`. Older versions use `setAudioRoute`.
- The unit tests run the machine with a fake clock (`FakeRingTimer`). The real audio route is checked on the S9
  (issue #15).

## Risk: the Telecom mute may silence the app capture

On some devices the Telecom mute can also silence the capture of the app. Then the pump reads only zero
samples after `muteUplink()` and the classifier is blind. The pump window log then has the warning
`mic-pump: capture silent after mute`. The real S9 decides which variant ships (issue #103).
Fallback for that case: after the greeting keep the uplink live, move the route to the earpiece and set the
call volume low, so the loudspeaker feedback stops.

The emulator harness checks the mute and the route of each phase. See `docs/E2E.md`, "Uplink check".
