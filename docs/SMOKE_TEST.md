# Real-device smoke test (Galaxy S9, LineageOS 24)

Language: English, ASD-STE100. For Tomasz. Do not put a real token, chat id, or phone number in this file.

Target phone (2026-12-07): Samsung Galaxy S9 **SM-G960F** (Exynos), unofficial LineageOS **24.0** (Android 17, build 20261112, krazey90). The bootloader is unlocked. This ROM likely has **no Google Play** and no GApps. The Call Filter app does not use Google Play services, FCM, or other Play-only APIs.

Telegram messages go to Tomasz's **iPhone**. You do not need a Telegram app on the S9.

## 1. Check voice calls first (do this before you install Call Filter)

VoLTE on Polish networks is untested on this unofficial ROM. A network or IMS problem will look like an app failure.

1. Keep the **stock Lineage Phone app** as the default phone app.
2. Insert the SIM you will use for the test.
3. Place one outgoing call to a second phone and end it.
4. Receive one incoming call on the S9 and answer it.
5. Confirm two-way audio on both calls.

If a call does not connect or has no audio, **stop**. Do not install Call Filter yet. Fix voice service first (network, VoLTE, APN).

## 2. Install the APK (no Play Store)

Use the GitHub Release asset (debug APK of `:phone`, includes the offline Polish Vosk model, about 50 MB plus the app). The `release-apk` workflow builds it from a tag `v*`, and names it `call-filter-<tag>.apk`:

`https://github.com/tomiwu/call-filter/releases/download/v0.2.0-smoke/call-filter-v0.2.0-smoke.apk`

To build the APK yourself: `python3 scripts/vosk_model.py`, then `./gradlew :phone:assembleDebug`. The file is `phone/build/outputs/apk/debug/phone-debug.apk`.

On the S9 (Lineage browser):

1. Open the link.
2. Download the APK.
3. Open the file. If Android blocks the install, allow the browser (or the Files app) to install unknown apps, then retry.
4. Open **Call Filter**.

From a Mac with USB (`adb`):

```bash
adb install -r call-filter-v0.2.0-smoke.apk
```

This is a **debug** build. It is not signed for Play.

Each release APK is signed with a new debug key. If an older Call Filter build is on the phone (the old `:app` build, or an older `:phone` build), **uninstall it first** (Settings → Apps → Call Filter → Uninstall), or the install fails. Then repeat the steps below, because the settings go with the old app.

The debug build has the application id `io.github.tomiwu.callfilter.debug`.

## 3. Allow restricted settings

Android 13 and later blocks the accessibility switch for an app that you installed from a file. Do this once, **before** step 5:

1. Open **Settings → Apps → Call Filter**.
2. Tap the three dots (top right), then **Allow restricted settings**. If the item is not there, the phone does not block the app. Go on.

## 4. Set Call Filter as the default Phone app

1. Open **Call Filter** and allow the permissions that it asks for:
   - **Contacts** — without this, every call is treated as unknown.
   - **Microphone** — without this, the app cannot listen after the greeting.
   - **Notifications** (Android 13 and later) — without this, the app cannot show a notice.
2. When the app asks to become the default phone app, choose **Call Filter** in the system sheet.
3. If the sheet does not appear: **Settings → Apps → Default apps → Phone app** (wording can differ on LineageOS) and select Call Filter.

After the app became the default phone app, it opens a first-run help screen once. It has one step for each of: permissions, call listening and default phone app. You can use it, or the steps here.

## 5. Turn on call listening (accessibility)

Android gives an ordinary app **silence** from the microphone while a call is active. The one documented exception is an enabled accessibility service. Call Filter ships one that does nothing else. It reads no screen.

1. In the first-run help screen tap **Open accessibility settings**, or open **Settings → Accessibility** on the phone.
2. Open **Call Filter** and turn it **on**. If the switch is grey, do step 3 (restricted settings) and try again.
3. Open **Call Filter → Settings → Call filter**. In the **Status** block, "Accessibility service" must say **on**.

Without this step the greeting still plays, but the app cannot hear the caller. After 10 seconds it treats the call as unclear and **hangs up**.

## 5a. Import your own Polish greeting

The APK has **no built-in greeting**. You must import your own WAV (human voice, Polish). There is no in-app recorder in this version.

**Until you import a greeting, Call Filter does not answer unknown calls.** They ring as normal. This is on purpose: an answered call with nothing to play is an open line to your room.

1. Record a short greeting on another device (for example the iPhone). Save it as a **WAV**, under **300 KB**.
2. Copy the file to the S9 (USB, SD card, or a local share). Do not put a real call recording in the public repo.
3. In Call Filter open **Settings → Call filter**. Under **Greeting** tap **Import** and pick the file. Tap **Play** to check it.
4. The screen must say that the greeting is imported. Turn **Call filter on** on.
5. In the **Status** block, "Default Phone app", "Accessibility service" and "Microphone permission" must be positive. Fix each line that is not.

The file is stored only in the app private directory. It is not backed up (backup is off).

## 6. Create a Telegram bot and enter the token on the phone

Do this on the **iPhone** (or any Telegram client you already use):

1. Open Telegram. Talk to **@BotFather**.
2. Create a bot (`/newbot`). Copy the token. Do not paste it into chat, email, or git.
3. Send any short message **to your new bot** from your own Telegram account (the iPhone).
4. On the iPhone browser, open (replace TOKEN with your token, then delete the history later):

   `https://api.telegram.org/botTOKEN/getUpdates`

5. In the JSON, read `message.chat.id` (a number). That is your chat id.

On the S9, in Call Filter open **Settings → Call filter**:

1. Turn on **Telegram notice** first. The token and chat id fields show only when the switch is on.
2. Paste the bot token (the field hides it).
3. Enter the chat id. Tap **Save**.
4. The token field clears. The screen must say "Bot token: saved" and "Chat id: saved". The app does not log the token.

The token lives in private app preferences on the S9 only. It is not in the public APK. A build-time `local.properties` value is only a fallback for developers.

## 7. Prepare contacts

After a clean Lineage install, the contact list can be empty. Add **one test contact** in the stock Contacts app, using the second phone's number in a form the device can match (include the country code, for example `+48…`).

## 8. Test calls

Use a second phone. Keep the S9 screen on so you can watch the first runs.

| Test | What you do | Expected result |
| --- | --- | --- |
| Contact rings | Call the S9 from the test contact | The call rings as a normal incoming call. Call Filter does not auto-answer and does not play the greeting. The in-call screen of the app shows the contact name, **Answer** and **Decline**. |
| Answer, mute, speaker, hang up | Tap **Answer**, then **Mute**, **Speaker**, and **Hang up** | The call becomes active. The screen shows the call timer. The call ends at **Hang up**. |
| Decline | Call from the test contact, then tap **Decline** | The call ends. The call list shows it as a declined call. |
| Outgoing call | Open the dial pad, type the number of the second phone, tap the call button | The call is placed. It is not screened. |
| Unknown + greeting | Call the S9 from a number that is **not** in contacts | The S9 answers, switches to the speaker at full call volume, and after about 2 s plays your greeting. The caller hears the greeting. Hold the second phone away from the S9 so it does not feed back. The app shows a "Screening a call" notice, not the in-call screen. To take over after a pass, use the in-call screen that opens, turn **Mute** off and **Speaker** off, then talk. |
| Marketing drop | As an unknown caller, after the greeting, say a sales phrase in Polish (for example you sell insurance or a loan) | The S9 hangs up in silence. No Telegram message. |
| Courier pass | As an unknown caller, after the greeting, say you are a courier with a parcel | The call stays up. A short Telegram message arrives on the **iPhone**. |
| Call list notes | After the tests, open the **Recents** tab | Each screened call has a second line, for example `Unknown caller: courier (pass)` or `Unknown caller: finance offer (dropped)`. A dropped call shows once, not in the red missed-call colour. A contact call and an outgoing call have no note. The call details dialog shows the same note. |
| No recording | After the tests, search the S9 for new WAV/PCM files from the call | There must be no call-audio file. The greeting file in the app directory is not a call recording. |

## 9. Read the log

Every state change writes one line with the tag `CallFilter`. The log never holds a number, a transcript, or a token. Connect the S9 to the Mac with USB debugging on, then run:

```bash
adb logcat -s CallFilter:V
```

A good unknown call shows this order: `call-added`, `greeting` (ready), `screening: started`, `answer`, `call-state: ACTIVE`, `route-speaker` (confirmed=true), `mic-timing` (open), `greeting: playing`, `greeting: finished`, `stt` (open), then `screening: decision`, `hang-up` or a Telegram step, then `call-removed`.

Each screened call writes one more line when it leaves: `calllog: saved incoming <decision>`. The decision is `pass`, `dropped` or `not_screened`. The line has no number.

A debug build can show the call list with its notes. The release build has no such provider:

```bash
adb shell content query --uri content://io.github.tomiwu.callfilter.debug.calllog/entries
```

Each row has `direction`, `number`, `started_at`, `duration` and `note`. The notes stay on the phone, in a database that Android does not back up (ADR 0003).

Warnings to look for:

- `greeting: not ready` — no greeting imported. The call keeps ringing.
- `route-speaker: NOT confirmed` — Telecom did not move the call to the speaker.
- `microphone gives only zeros` — Android silences capture in this call. Turn on call listening (step 5). If it stays silent with the service on, this phone blocks capture in calls and the app cannot hear the caller.
- `abort` — a step failed after the answer. The app muted the microphone and hung up. It never leaves an open line.

## 10. If something fails

- **No incoming or outgoing voice before install:** a ROM or network problem, not this app. See step 1.
- **Install blocked:** allow unknown sources for the browser or use `adb install`.
- **The accessibility switch is grey:** allow restricted settings (step 3).
- **Every call is screened, including a contact:** grant contacts permission and check the number format of the contact.
- **The unknown call only rings and is not answered:** you have not imported a greeting, or **Call filter on** is off (step 5a).
- **No Telegram message on a pass:** check token, chat id, that you sent a first message to the bot, and that the S9 has internet (Wi-Fi is enough).
- **Greeting plays but the app never classifies speech:** confirm microphone permission. On Android 17, microphone use during a call as the default dialer should be allowed; if it is still silent, note it as a platform issue.
- **The screen says the speech model is missing:** you installed a CI APK without the model. Install the GitHub Release APK from step 2, or build with the model (`python3 scripts/vosk_model.py` first).

## 11. Known limits of this build

- The robocall (auto-dialer) hang-up is a placeholder: it does **not** drop obvious robocalls yet. Sales drop still depends on the spoken words after the greeting.
- The app targets Android API 36. The S9 runs Android 17 (API 37). Role, InCallService, and microphone APIs still exist. This combination was not tested before this smoke test.
- The APK is a debug build.
- **Acoustic path only.** A third-party app cannot put audio into the cellular uplink. Call Filter plays the greeting on the speaker and the microphone of the same phone carries it to the caller. The caller also hears the room during the whole screening. The microphone must stay open, because the greeting and the listening both need it. Muting would silence both. The app mutes only when it aborts.
- **Listening needs the accessibility service.** Without it Android returns silence. Even with it, some phone makers block capture in calls. The log line `microphone gives only zeros` shows this.
