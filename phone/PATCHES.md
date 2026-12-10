# Patches to upstream files

Each change to an upstream file goes in this table. Keep each patch small.
The target is fewer than 10 patched files. See `docs/adr/0006-fork-fossify-phone.md`.

| File | Why | Lines changed |
| --- | --- | --- |
| `phone/src/main/kotlin/org/fossify/phone/services/CallService.kt` | The engine takes the call first. `onCallAdded`: if `ScreeningHost.onCallAdded` is true, no `CallActivity` and no full-screen notification. `onCallRemoved` and `onCallAudioStateChanged` forward the event. The state callback skips the Fossify notification while the engine waits for its decision. | 9 |
| `phone/src/main/kotlin/org/fossify/phone/activities/MainActivity.kt` | `onResume` opens the first-run setup screen of `:screening` once, after the app became the default phone app. | 1 |
| `phone/src/main/AndroidManifest.xml` | The application class is `CallFilterApplication`. It extends `FossifyApp`, so the upstream start-up work stays. Backup is off (`allowBackup`, `fullBackupContent`, `dataExtractionRules`; the rules file is in `:screening`): privacy rule of ADR 0003, and it covers the Telegram settings. | 6 |
| `phone/src/main/kotlin/org/fossify/phone/CallFilterApplication.kt` | New file (GPL-3.0). It installs `ScreeningHost` in `onCreate`, gives it the Telecom commands and the call-screen opener, and holds the last-resort guard. It cannot live in `:screening`: that module (MIT) must not depend on Fossify Commons (GPL-3.0) to extend `FossifyApp`. | 35 |
| `phone/src/main/kotlin/org/fossify/phone/adapters/RecentCallsAdapter.kt` | Shows the screening note of each call (and so in the call details dialog, which uses this adapter). `updateItems` loads the notes once per list refresh with `ScreeningNotes.load`. Each row asks `ScreeningNotes.lineFor` for its note line. A call that the filter dropped does not get the red missed-call colour. | 13 |
| `phone/src/main/res/layout/item_recent_call.xml` | A new hidden `item_recents_note` line under the date line. The date line now ends on the note line instead of on the parent. | 18 |
| `phone/src/main/kotlin/org/fossify/phone/activities/SettingsActivity.kt` | One new row, "Call filter", opens `ScreeningSettingsActivity` of `:screening`. The new function `setupCallFilter` and one call to it in `onResume`. | 8 |
| `phone/src/main/res/layout/activity_settings.xml` | The view of that row: one `RelativeLayout` with a label, in the style of the "Manage blocked numbers" row. The label text is the string `settings_row` of `:screening`. | 15 |
| `phone/src/main/kotlin/org/fossify/phone/helpers/CallManager.kt` | `accept` tells `ScreeningHost.onAnswerRequested` before it answers. Telecom can show RINGING for a moment after the user taps Answer, so the engine must not answer the call again at the end of the ring delay. | 3 |
| `phone/src/main/kotlin/org/fossify/phone/extensions/CallExt.kt` | Calls use `placeCall` instead of the Commons `launchCallIntent`. Commons sets the component `org.fossify.phone[.debug]/...DialerActivity`, which does not exist in this fork (issue #105), so no tap-to-call started. | 11 |
| `phone/src/main/kotlin/org/fossify/phone/extensions/CallIntent.kt` | New file (GPL-3.0). `placeCall` does what `launchCallIntent` does, but the component is `BuildConfig.APPLICATION_ID`. `callIntentSpec` builds a plain description of the intent, so a unit test can check it. | 40 |
| `phone/src/test/kotlin/org/fossify/phone/extensions/CallIntentSpecTest.kt` | New file (GPL-3.0). Unit test of `callIntentSpec`: action CALL, data `tel:`, component is the own application ID. | 36 |
