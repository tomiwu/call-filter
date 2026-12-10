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
| Decision Drop | - | muted, then hang up | the call ends |
| Decision Pass (hand-over to the owner) | route from before the screening (earpiece when there was none) | UNMUTED | the owner, when he answers |
| Failure after the answer | - | muted, then hang up | the call ends |
| Microphone failure after the answer (hand-over) | route from before the screening (earpiece when there was none) | unmuted | the owner |

## Rules in the code

- `playGreetingOnSpeaker` calls `CallControlPort.muteUplink()` as soon as the greeting ends, also when the
  greeting failed, and before the listen starts. A listen that cannot start still ends with the mute on.
- `performScreeningAction`: a pass calls `releaseToOwner()`. A drop calls `hangUp()`.
  `TelecomCallControl.hangUp()` mutes the uplink before it disconnects.
- `releaseToOwner()` puts back the route (the speaker is never put back), then the call volume, then it
  unmutes. A route that Telecom does not confirm in time does not block the unmute.
- `handOverToOwner()` (microphone failure, or a drop on a call that never connected) does the same release.
- The pump of the app microphone keeps reading while the uplink is muted. The log has one line per step
  (`uplink: muted`, `uplink: released route=EARPIECE confirmed=true`). It has no audio and no transcript.

## Risk: the Telecom mute may silence the app capture

On some devices the Telecom mute can also silence the capture of the app. Then the pump reads only zero
samples after `muteUplink()` and the classifier is blind. The pump window log then has the warning
`mic-pump: capture silent after mute`. The real S9 decides which variant ships (issue #103).
Fallback for that case: after the greeting keep the uplink live, move the route to the earpiece and set the
call volume low, so the loudspeaker feedback stops.

The emulator harness checks the mute and the route of each phase. See `docs/E2E.md`, "Uplink check".
