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

Use the GitHub Release asset (debug APK, includes the offline Polish Vosk model, about 50 MB plus the app):

`https://github.com/tomiwu/call-filter/releases/download/v0.1.0-smoke/call-filter-v0.1.0-smoke.apk`

On the S9 (Lineage browser):

1. Open the link.
2. Download the APK.
3. Open the file. If Android blocks the install, allow the browser (or the Files app) to install unknown apps, then retry.
4. Open **Call Filter**.

From a Mac with USB (`adb`):

```bash
adb install -r call-filter-v0.1.0-smoke.apk
```

This is a **debug** build. It is not signed for Play.

## 3. Grant permissions

In Call Filter, tap **Grant contacts and microphone**. Allow:

- **Contacts** — without this, every call is treated as unknown.
- **Microphone** — without this, the app cannot listen after the greeting.

The app also uses telephone and internet permissions at install time (default dialer, Telegram HTTPS).

## 4. Set Call Filter as the default Phone app

1. In Call Filter, tap **Set as default phone app**.
2. In the system sheet, choose **Call Filter**.
3. The screen must show that Call Filter is the default phone app.

If the sheet does not appear: **Settings → Apps → Default apps → Phone app** (wording can differ on LineageOS) and select Call Filter.

## 5. Import your own Polish greeting

The APK ships a short **placeholder tone**, not your voice. The app can import your own WAV (human voice, Polish). There is no in-app recorder in this version.

1. Record a short greeting on another device (for example the iPhone). Save it as a **WAV**, under **300 KB**.
2. Copy the file to the S9 (USB, SD card, or a local share). Do not put a real call recording in the public repo.
3. In Call Filter, tap **Import my greeting (WAV)** and pick the file.
4. The screen must say that a custom greeting is on the device.

The file is stored only in the app private directory. It is not backed up (backup is off).

## 6. Create a Telegram bot and enter the token on the phone

Do this on the **iPhone** (or any Telegram client you already use):

1. Open Telegram. Talk to **@BotFather**.
2. Create a bot (`/newbot`). Copy the token. Do not paste it into chat, email, or git.
3. Send any short message **to your new bot** from your own Telegram account (the iPhone).
4. On the iPhone browser, open (replace TOKEN with your token, then delete the history later):

   `https://api.telegram.org/botTOKEN/getUpdates`

5. In the JSON, read `message.chat.id` (a number). That is your chat id.

On the S9, in Call Filter:

1. Paste the bot token (the field hides it).
2. Enter the chat id.
3. Tap **Save Telegram settings**.
4. The token field clears. The screen must say that Telegram settings are saved. The app does not log the token.

The token lives in private app preferences on the S9 only. It is not in the public APK. A build-time `local.properties` value is only a fallback for developers.

## 7. Prepare contacts

After a clean Lineage install, the contact list can be empty. Add **one test contact** in the stock Contacts app, using the second phone's number in a form the device can match (include the country code, for example `+48…`).

## 8. Test calls

Use a second phone. Keep the S9 screen on so you can watch the first runs.

| Test | What you do | Expected result |
| --- | --- | --- |
| Contact rings | Call the S9 from the test contact | The call rings as a normal incoming call. Call Filter does not auto-answer and does not play the greeting. |
| Unknown + greeting | Call the S9 from a number that is **not** in contacts | After a short silence (about 2 s), the S9 answers and plays your greeting on the speaker. |
| Marketing drop | As an unknown caller, after the greeting, say a sales phrase in Polish (for example you sell insurance or a loan) | The S9 hangs up in silence. No Telegram message. |
| Courier pass | As an unknown caller, after the greeting, say you are a courier with a parcel | The call stays up. A short Telegram message arrives on the **iPhone**. |
| No recording | After the tests, search the S9 for new WAV/PCM files from the call | There must be no call-audio file. The greeting file in the app directory is not a call recording. |

## 9. If something fails

- **No incoming or outgoing voice before install:** a ROM or network problem, not this app. See step 1.
- **Install blocked:** allow unknown sources for the browser or use `adb install`.
- **Every call is screened, including a contact:** grant contacts permission and check the number format of the contact.
- **Greeting is a beep, not your voice:** import the WAV (step 5).
- **No Telegram message on a pass:** check token, chat id, that you sent a first message to the bot, and that the S9 has internet (Wi-Fi is enough).
- **Greeting plays but the app never classifies speech:** confirm microphone permission. On Android 17, microphone use during a call as the default dialer should be allowed; if it is still silent, note it as a platform issue.
- **The screen says the speech model is missing:** you installed a CI APK without the model. Install the GitHub Release APK from step 2.

## 10. Known limits of this build

- The robocall (auto-dialer) hang-up is a placeholder: it does **not** drop obvious robocalls yet. Sales drop still depends on the spoken words after the greeting.
- The app targets Android API 36. The S9 runs Android 17 (API 37). Role, InCallService, and microphone APIs still exist. This combination was not tested before this smoke test.
- The APK is a debug build.
