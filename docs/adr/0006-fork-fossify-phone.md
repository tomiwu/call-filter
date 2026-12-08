# ADR 0006: Fork Fossify Phone as the app base

## Status

Accepted (2026-12-08). Tomasz made the decision.

## Context

The first plan was to build our own dialer, in-call screen and call list in `:app`.
That is a large amount of work that is not the product. The product is the call filter.
A mature open-source phone app can give us the dialer, the in-call screen and the call list.
We add the call filter to it.

## Options

### Option A: LineageOS Dialer (rejected)

- Source: `LineageOS/android_packages_apps_Dialer`.
- About 926 Java files.
- It builds only with Soong (`Android.bp`) inside an AOSP tree. It is a system app.
- It cannot build with Gradle. It cannot be sideloaded in a normal way.
- It is Java. We could not use Arrow, ktlint or JaCoCo with it.
- Its Apache-2.0 licence is easier. But the build and the language rule it out.

### Option B: Fossify Phone (chosen)

- Source: `https://github.com/FossifyOrg/Phone`. Licence: GPL-3.0. Language: Kotlin. Build: Gradle.
- About 7,500 lines of Kotlin in one Gradle module. `targetSdk` is 36. The project is active (commits in Dec 2026).
- It has a dial pad, an in-call screen, a call list (the system call log), an `InCallService`,
  `ROLE_DIALER` support and a call screening service.
- It built on the build box with the Android SDK in `/var/tmp/call-filter-android`:
  `./gradlew :app:assembleFossDebug` took 2 min 16 s and made a 33 MB debug APK.

## Decision

Fork Fossify Phone. Put the upstream code in `phone/`. Add the call filter as a separate library, `:screening`.
Change upstream files only with small patches.

This ADR changes the plan in ADR 0001 only in who writes the dialer UI.
The app still holds `ROLE_DIALER`, still implements `InCallService`, and still auto-answers unknown callers.

## Licence rules

- The repository root licence stays MIT for our own files: `core/`, `screening/`, `scripts/`, `docs/`.
- `phone/` keeps the upstream GPL-3.0 text in `phone/LICENSE`.
- The APK that combines `phone/` and our modules is GPL-3.0.
  Tomasz uses it on his own phone. The source is public. So GPL-3.0 is met.
- MIT, Apache-2.0 (Vosk, Arrow) and GPL-3.0 are compatible.
  MIT and Apache-2.0 code can go into a GPL-3.0 combined work. The reverse is not true:
  `core/` and `screening/` must never copy GPL-3.0 code from `phone/`.
- Each new file in `phone/` has this header line: `SPDX-License-Identifier: GPL-3.0-only`.
- Each file in our modules has this header line: `SPDX-License-Identifier: MIT`.
- Rename the app label and the launcher icon. Do not ship the Fossify name or logo as our app.
  Keep the upstream copyright notices and the upstream licence text.

## Layout

| Module | Type | Licence | Content |
| --- | --- | --- | --- |
| `:core` | Pure Kotlin, Arrow | MIT | Unchanged. Classifier, state machine, typed errors. |
| `:screening` | Android library (new) | MIT | Our screening engine: greeting player, Vosk, mic capture, Telegram edge (off by default), contacts port, call decision, note store. Fully gated. |
| `:phone` | Android application | GPL-3.0 | The Fossify Phone code in `phone/`. |
| `:app` | Android application | MIT | Old app. It stays until the cut-over issue removes it. |

Rules for `:phone`:

- We keep upstream files as they are.
- Each change to an upstream file is a small **patch**. We list each patch in `phone/PATCHES.md`.
- Target: fewer than 10 patched files. Each patch is a call into `:screening`.
- `:phone` depends on `:screening`. `:screening` depends on `:core`. `:core` depends on nothing.
  No module depends on `:phone`.

The next issues build this layout. This ADR changes no code.

## Gate rules

| Check | `core/` | `screening/` | `scripts/` | `detekt-rules/` | `phone/` |
| --- | --- | --- | --- | --- | --- |
| ktlint | yes | yes | yes | yes | no |
| detekt | yes | yes | yes | yes | no |
| CRAP < 4 | yes | yes | yes | yes | no |
| Build | yes | yes | n/a | yes | yes |
| Android lint with the upstream baseline | n/a | yes | n/a | n/a | yes |
| E2E harness | n/a | n/a | n/a | n/a | yes |

- `phone/` is upstream code. It has no unit tests. So ktlint, detekt and the CRAP gate do not apply to it.
  The format and lint scripts must exclude `phone/`.
- `phone/` must still pass the build, Android lint with the upstream baseline, and the E2E harness.
  A new lint warning in `phone/` that is not in the baseline fails the gate.
- A patch in `phone/` has at most a few lines. It calls into `:screening`. The tests for that logic are in `:screening`.
- The five CI jobs stay: `format`, `lint`, `build`, `test`, `crap`.

## Consequences

- We do not write or maintain a dialer UI, an in-call screen or a call list.
- We must merge upstream changes into `phone/`. Small patches keep that work small.
- A patch can conflict with an upstream change. `phone/PATCHES.md` shows where to look.
- The combined APK is GPL-3.0. We must keep the source public.
- The CI build gets longer, because `:phone` is a larger Gradle module.
