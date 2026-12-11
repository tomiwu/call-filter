# Take an upstream update (Fossify Phone)

Language: English, ASD-STE100.

`phone/` is a plain copy of the `app/` module of [FossifyOrg/Phone](https://github.com/FossifyOrg/Phone). It is not a submodule. The recorded upstream commit is in `phone/UPSTREAM.md`. Our patches are in `phone/PATCHES.md`. See `docs/adr/0006-fork-fossify-phone.md` for the reason.

## How often

Check **once a month**. Do the update when upstream has a fix or a feature that we need, or when a check shows a big gap. A long gap makes each merge harder.
This repo has no recurring routine for this check. Tomasz decides that later.

## Files that matter most for us

We patch these upstream files, or the call filter depends on their behaviour. Read changes in them with care:

- `CallService` (`services/CallService.kt`): the engine takes the call here. Patched.
- `CallManager` (`helpers/CallManager.kt`): answer, hang up, audio route. Patched.
- `CallActivity` (`activities/CallActivity.kt`): the in-call screen that opens after a pass. Not patched. A change can break the pass flow.
- `RecentsHelper` (`helpers/RecentsHelper.kt`): the call list and its rows. Not patched. The screening notes depend on it.
- `SettingsActivity` (`activities/SettingsActivity.kt`): the row "Call filter". Patched.

## The scripts

All scripts are in `scripts/upstream/`. They clone upstream to a temp dir in `/var/tmp` (outside the workspace) and remove it on exit. They need the network.

| Script | What it does |
| --- | --- |
| `diff.sh` | Prints our patch set: the diff between upstream (at the commit in `phone/UPSTREAM.md`) and `phone/`. It fails when a changed file has no row in `phone/PATCHES.md`, or when a row names a file that equals upstream. Run it on a clean tree: it must pass. |
| `update.sh <new-commit-or-tag>` | Prints the upstream changes between the recorded commit and the new one (`git diff --stat` and the list of changed files). It flags each file (see below). It does not change `phone/`. |
| `sha256.sh <upstream-clone-dir>` | Prints the new `phone/upstream.sha256` from a clone that is checked out at the new commit. |

Flags of `update.sh`:

| Flag | Meaning | What to do |
| --- | --- | --- |
| `PATCHED` | The file has a row in `phone/PATCHES.md`. | Merge by hand. |
| `IMPORT` | The file differs from upstream because of the import (name "Call Filter", icon, `bools.xml`, `values-pl`). | Merge by hand. A copy removes our change. |
| `OWN` | One of our own files: `build.gradle.kts`, `lint-baseline.xml`, `LICENSE`. | Merge by hand. |
| `SKIP` | We did not copy this file at the import (other languages, `debug`, `foss`, `gplay`, `ic_launcher-playstore.png`, `detekt-baseline.xml`). | Skip it again. |
| (blank) | We did not change the file. | Copy it from upstream. |

`diff.sh` treats the import changes and our own files as not part of the patch set. The list of them is in `scripts/upstream/lib.sh` (`OWN_FILES` and `IMPORT_PATTERNS`). An import change counts as a patch when someone edits the file after the import (its SHA-256 no longer matches `phone/upstream.sha256`).

## Steps

Do the work on a new branch. Do not reformat upstream files (see `phone/UPSTREAM.md`).

1. **Check that the tree is clean.** Run `scripts/upstream/diff.sh`. It must pass. If it fails, fix `phone/PATCHES.md` first.
2. **Read the diff.** Run `scripts/upstream/update.sh <new-commit-or-tag>`. Read the `--stat` and the list. Read the upstream commit messages for the range, and `CHANGELOG.md` of upstream. Look first at the five files above.
3. **Make a working clone** outside the workspace, at the new commit:
   ```bash
   git clone https://github.com/FossifyOrg/Phone /var/tmp/fossify-phone-work
   git -C /var/tmp/fossify-phone-work checkout <new-commit-or-tag>
   ```
4. **Copy the unpatched files** (blank flag): copy `app/<path>` to `phone/<path>`. Add the new files. Delete the files that upstream deleted. Do not copy `SKIP` files.
5. **Merge the patched files by hand** (`PATCHED`, `IMPORT`, `OWN`). For each file, look at the upstream change: `git -C /var/tmp/fossify-phone-work diff <old-commit> <new-commit> -- app/<path>`. Apply that change to our file and keep our patch. Keep each patch small (at most 40 changed lines). Update the row in `phone/PATCHES.md` (file, why, lines changed). If upstream took in one of our patches, remove the patch and its row.
6. **Record the new commit.** In `phone/UPSTREAM.md`, change the commit, its message and the date. Then make the new hash list:
   ```bash
   scripts/upstream/sha256.sh /var/tmp/fossify-phone-work > /tmp/upstream.sha256 && mv /tmp/upstream.sha256 phone/upstream.sha256
   ```
7. **Check the patch set.** Run `scripts/upstream/diff.sh` and `scripts/ci/patches-check.sh`. Both must pass. A failure of `diff.sh` shows a file that is not in `phone/PATCHES.md`, or a row that is no longer true.
8. **Rebuild.** Run `./gradlew :phone:assembleDebug` and `./scripts/precommit.sh`. Fix compile errors in our patches. If Android lint reports new warnings in `phone/`, see "Fork scope" in `docs/CODING_STANDARDS.md`. Do not edit `phone/lint-baseline.xml` by hand.
9. **Run the E2E harness** on the emulator: `scripts/e2e/run.sh` (see `docs/E2E.md`). All rows must pass. Then do the checks in `docs/SMOKE_TEST.md` on the phone when the update touches the five files above.
10. **Commit.** Say the old and new upstream commit in the message. Remove the working clone: `rm -rf /var/tmp/fossify-phone-work`.

## When a merge is too hard

If a patch no longer applies in a small way, do not grow the patch. Open an issue, and think about a seam in `:screening` that needs a smaller patch. The target is fewer than 10 patched files.

## Fossify "fake version" and sideloading dialogs (issue #106)

Fossify Commons shows the dialog "You are using a fake version of the app" (with a Play Store link) when the package name does not start with `org.fossify.`. Our package is `io.github.tomiwu.callfilter`. The owner must never see it, and it blocks the E2E harness.

Where Commons does it (version 7.1.3):

| Place | Condition | Our answer |
| --- | --- | --- |
| `BaseSimpleActivity.onCreate` | `appRunCount % 100 == 0` or `(0..50).random() == 10` (about 1 start in 51) | `SimpleActivity` shows a Fossify package name to this one caller, only while `onCreate` runs (`ModdedAppGuard`). |
| `AppTheme` (Compose) runs `FakeVersionCheck` | same condition | `phone/` has no Compose screen. The test `NoFakeVersionCallTest` fails when one comes in. |
| `startCustomizationActivity` and `CustomizationActivity.pickPrimaryColor` | `appRunCount > 100` or `> 50` | `CallFilterApplication` caps `appRunCount` at 2 (`ModdedAppGuard.safeRunCount`). |
| `checkAppSideloading` in `DialpadActivity` and `BaseSplashActivity` | `getDrawable(ic_camera_vector)` fails | We removed the call in `DialpadActivity` (a dialog plus `finish` on the dial pad). `CallFilterApplication` sets `appSideloadingStatus` to `SIDELOADING_FALSE`, so `BaseSplashActivity` skips the check. |

Why the cap alone is not enough: the random branch has no switch. Only the package name changes it. The mask is narrow: `getPackageName` returns the Fossify name only when the flag is set and the direct caller is `BaseSimpleActivity`. Other callers (for example AndroidX in the same `onCreate`) see the real name.

Known gap: the Commons screens that we cannot subclass (`AboutActivity`, `CustomizationActivity`, `ManageBlockedNumbersActivity`; the classes are final) run their own `onCreate`. They have the random branch (1 in 51 per open). The run count cap does not help for it. They open only from the menu and from the settings, never at the first launch. If the owner sees the dialog there, replace the screen with our own copy.

After an upstream sync: run `./gradlew :phone:testDebugUnitTest` and check that `NoFakeVersionCallTest` still passes. When the Commons version changes, read `BaseSimpleActivity.onCreate`, `ActivityExtensions.fakeVersionCheck` and `AppTheme` again.

Manual check: set `app_run_count` to 0 in `shared_prefs/Prefs.xml`, start the app, then run `uiautomator dump`. The dump must not hold the text "fake version".
