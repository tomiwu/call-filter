# Upstream

This directory holds a plain copy of the `app/` module of Fossify Phone. It is not a submodule.

| Item | Value |
| --- | --- |
| Upstream URL | https://github.com/FossifyOrg/Phone |
| Commit | `9c31d2b695e8c97b708c38f0de6a46a9e6c822c0` ("chore: update lint baselines (#953)") |
| Commit date | 2026-12-04 (main on 2026-12-08) |
| Licence | GPL-3.0 (`phone/LICENSE`) |

## Rule

**Do not reformat upstream files.** Do not run ktlint, detekt or an IDE formatter on `phone/src`.
A reformat makes each later merge of upstream hard. Change an upstream file only with a small patch.
Write each patch in `PATCHES.md`.

## Changes made when the code was imported

These changes are part of the import. They are not patches.

- Not copied: `src/debug`, `src/foss`, `src/gplay`, `detekt-baseline.xml`, `ic_launcher-playstore.png`,
  and all upstream signing, fastlane, Gemfile and CI files.
- Translations: all `values-*` folders are removed, except `values-pl`.
  The Fossify Commons library still has its own translations.
- Flavors: the `gplay` / `foss` split is removed. There is one variant.
  The two bool values of the `foss` flavor are in `src/main/res/values/bools.xml`.
- Name: `app_launcher_name` and `app_name` are "Call Filter" (in `values` and in `values-pl`).
- Icon: `drawable/ic_launcher_foreground.xml` and `drawable/ic_launcher_monochrome.xml` use the handset
  of the icon of the old `:app` module (removed in #50).
- Build: `build.gradle.kts` is ours. The `namespace` stays `org.fossify.phone`.
  The `applicationId` is `io.github.tomiwu.callfilter` (`.debug` suffix for debug).
  The root `gradle.properties` has `android.enableJetifier=true` and `android.nonTransitiveRClass=false`, as upstream.

## Gates

- `upstream.sha256` has the SHA-256 of each upstream file as imported. `scripts/ci/patches-check.sh` uses it.
  Our own files are not in the list: `build.gradle.kts`, `lint-baseline.xml`, `PATCHES.md`, `UPSTREAM.md`, `upstream.sha256`.
- After you merge a new upstream version, make `upstream.sha256` again with `scripts/upstream/sha256.sh`.
  `scripts/upstream/diff.sh` compares `phone/` with upstream at the commit above. `docs/UPSTREAM.md` says how to take an update.
- `lint-baseline.xml` is made by Android lint. Do not edit it by hand. See `docs/CODING_STANDARDS.md`, "Fork scope".
