# ADR 0007: The app plays the ringtone itself

## Status

Accepted (2026-12-08).

## Context

During an emulated call, the output capture of the emulator had a loud ringtone (two tones, 478 Hz and 618 Hz) for the full 14.7 s. It also played after the filter answered the call. The app did not say that it handles ringing, so Telecom played the ringtone itself.

A screened call must be silent. The caller hears the greeting, not the ringtone of the phone, and the owner is not disturbed by a call that the filter handles. A contact call and a call that the filter does not answer must ring as usual.

## Options

### Option A: `silenceRinger` after the answer (rejected)

`TelecomManager.silenceRinger()` stops the ringtone, but only after Telecom started it. The ringtone and the vibration start first and play until the app calls it. The caller of a screened call would also hear the ring tone for a short time before the app stops it.

### Option B: notification sound or ringtone on the notification channel (rejected)

Telecom plays the ringtone of an incoming call, not the notification channel. The channel stays silent. This does not stop Telecom.

### Option C: `IN_CALL_SERVICE_RINGING` metadata (chosen)

The `InCallService` declares `android.telecom.IN_CALL_SERVICE_RINGING` (`TelecomManager.METADATA_IN_CALL_SERVICE_RINGING`, API 28). Telecom then does not play the ringtone and does not vibrate. The app is responsible for both. The app can then choose, per call, to ring or not.

## Decision

- The in-call service manifest entry sets `android.telecom.IN_CALL_SERVICE_RINGING` to `true`. The app holds the `VIBRATE` permission.
- `:core` decides. `ringDecision(number, contacts, greeting)` gives `Ring` for a contact and for an unknown caller when no greeting can play (the filter then does not answer). It gives `Silent` for an unknown caller that the filter will screen.
- `ringOutput(decision, ringerMode)` maps the decision and the ringer switch of the phone to sound and vibration. `Silent` gives nothing. `Ring` gives sound and vibration in Normal mode, vibration only in Vibrate mode, and nothing in Silent mode.
- The ringer edge plays the default ringtone with `USAGE_NOTIFICATION_RINGTONE` and the vibration. It stops when the call leaves the ringing state (answer, decline, hang-up) and when the service ends. An invalid dial handle rings, because the filter does not screen the call.
- The filter answers an unknown call at once, so a screened call never rings. When a ring delay before the answer ships (issue #53), the ringer will start for the delay only if the product wants it. The decision function stays the same. The ringer already stops on the state change to active.

## Consequences

- If the app crashes before it rings, a contact call is silent. The last-resort guard logs it. This risk comes with every dialer that handles ringing.
- Do-not-disturb and the ringer switch are the job of the app now. The first version follows the ringer switch only. Do-not-disturb filters are a later issue.
- E2E: the scenario `screened_silent` checks that the app starts no ringer and that no ringtone player is active after the filter answers a call that it does not pass (a dropped sales line). A passed call rings for the owner (issues #66, #67). The scenario `contact_rings` checks that the ringer starts for a contact.

## Amendment (issue #50, cut-over)

The old `:app` module is removed. Its `InCallService`, its ringer and the pure ring policy in `:core` (`ringDecision`, `ringOutput`) went with it. The application is now `:phone` (the Fossify Phone fork, ADR 0006). Its `CallService` hands each call to `ScreeningHost` first, and a call that the filter does not take is handled by the Fossify code. Read the text above as the record of the decision that the old app used.

## Amendment (issue #66, pass-through)

A call that passed the filter is active, so Telecom does not ring it. The app plays the ring for the owner itself
(`Ringer` in `:screening`): the default ringtone with `USAGE_NOTIFICATION_RINGTONE`, and the vibration. The pure rule
`ringOutput` in `:core` maps the ringer mode and Do Not Disturb to sound and vibration. The caller does not hear the
ring: the uplink is muted with the Telecom mute, and the call stays ACTIVE. The call notification has a full-screen
intent, Answer and Decline. Contact calls and calls that the filter does not answer still ring through the Fossify
code. See `docs/screening-flow.md`, "Pass-through".
