# call-filter coding standards

Scope: all Kotlin code in this repository. Native Android, Kotlin 2.5, Arrow Core.
Each rule has one reason. Adapted from [tomiwu/crap4s docs/CODING_STANDARDS.md](https://github.com/tomiwu/crap4s/blob/main/docs/CODING_STANDARDS.md).

## 1. Design

1. **Keep each concern in its own file.** Classifier, call policy, Telegram message, audio edge, dialer edge. Reason: a change then touches the smallest part of the code.
2. **Compose the flow from small steps.** Answer → wait → greet → listen → classify → act. Reason: each step is easy to read and to test alone.
3. **Model the domain with data classes and sealed types**, not with raw `String` or `Int`. Reason: names in code show the domain, and the compiler finds mix-ups.
4. **Use an interface only where there are two or more real implementations, or a test double is necessary.** Reason: abstraction has a cost.
5. **Inject dependencies through constructor or function parameters.** No DI framework. Reason: plain parameters keep tests simple.
6. **Keep side effects at the edges.** Only the edge types of `:screening` touch Android APIs, files, network, and logs. `:core` is pure. Reason: pure code needs no device to test.
7. **Write a unit test for each business rule** without the device where possible. Reason: small tests find the exact failure.

## 2. Kotlin and Arrow

8. **Prefer expression bodies and `when` / `fold` / `getOrElse`.** Do not use a bare `return` in main code. Reason: one exit path, easy to follow.
9. **Give an explicit result type to every public top-level or member function.** Reason: stable API and clearer compiler errors.
10. **Do not use `null`, `!!`, `var`, or unsafe casts in core logic.** Prefer non-null types. Wrap a nullable platform value at the edge into `Option` / `Either` at once. Reason: these break the pure, type-safe core.
11. **Report errors as values** (`Either<CallFilterError, A>` or Raise). No exception may escape from core. Reason: errors stay visible in types.
12. **Use immutable collections.** Reason: no shared mutable state.
13. **Keep the CRAP score of every unit below 4.** Formula: `CRAP = cc² × (1 − cov)³ + cc`. Reason: same gate as crap4s (stricter than the generic threshold of 6).
14. **Wire implementations only at the edge** (`CallFilterApplication` in `phone/`, `ScreeningHost` in `:screening`, test fakes). Core asks for ports through parameters. Reason: one place picks the implementations.
15. **Do not write a pass-through function** whose body only calls another function with the same parameters. Inline it. Reason: the name adds no logic.
16. **No exception may escape.** Do not write `throw` in main code. Do not write `try` outside the allow list (`core/.../Eithers.kt` and declared edge files). Wrap each call that can throw with `catching`. Do not use `error`, `require`, `check`, `TODO`, or `!!`. Reason: a failure is then a value.
17. **Do side effects only at the edge.** Log, network, audio, contacts, dialer, files, and `var` are allowed only in `:screening` edge code and the allow list. Reason: pure code needs no files and no device to test.
18. **Keep one last-resort guard, in `CallFilterApplication` only.** It logs the exception class name only (never a message that can hold a number), then defers to the previous handler. Reason: one place for an unexpected failure.
19. **Do not hide a violation.** Do not widen detekt excludes to pass CI. Change the code. Reason: a long allow list removes the protection of the rules.
20. **Privacy rules are coding rules.** Do not import `MediaRecorder`. Do not write call audio. Do not put real numbers or tokens in tests or logs. Reason: public repository and owner hard rule.

## 3. Formatting (ktlint)

- Tool: ktlint 1.8.0 (`ktlint_official` style).
- Config: `.editorconfig`.
- Check: `scripts/ci/format.sh`. Fix: `scripts/ci/format.sh --fix`.

## 4. Static checks

### 4.1 Kotlin compiler

- JVM target 17.
- `allWarningsAsErrors = true` in every module.

### 4.2 detekt 1.23.8

Config: `config/detekt.yml` with `--build-upon-default-config`.
Active gates that mirror this file:

- `ReturnCount` max 0 in main code (no bare `return`).
- `ThrowsCount` max 0 in main code.
- `ForbiddenMethodCall` for `error` / `require` / `check` / `TODO` / `println` / `exitProcess`.
- `ForbiddenImport` for `android.media.MediaRecorder`.
- `UnsafeCallOnNullableType`, `LateinitUsage`, complexity limits.

Custom detekt plugin (`:detekt-rules`, wired in `scripts/ci/lint.sh`):

- `NoVarInCore` — no `var` under `core/src/main`.
- `NoNullLiteralInCore` — no `null` literal under `core/src/main`.
- `NoThrow` — no `throw` in main code of our modules.
- `NoBareReturn` — no bare `return` in main code of our modules (lambdas excluded).
- `NoTryOutsideAllowList` — `try` only on paths in `config/detekt.yml` → `call-filter>NoTryOutsideAllowList>tryAllowList` (`**/core/**/Eithers.kt` and the declared edge files of `:screening`).
- `SideEffectsAtEdge` — no `android.*`, `java.io.*`, `java.net.*` imports and no `print`/`println` outside `:screening`.

detekt scans `core/src` and `screening/src`. It does not scan `phone/`.

CI also runs detekt on `lint-gate-fixture/` (intentional `var` in core) and fails the `lint` job if that scan passes.

### 4.3 Android lint

- `abortOnError = true`, `warningsAsErrors = true`.
- Unstable version-noise checks are disabled only when they make the gate non-deterministic across tool releases.
- `:phone:lintDebug` uses the upstream baseline `phone/lint-baseline.xml`. A new finding fails the gate.
  Do not edit the baseline by hand. Delete it and run `:phone:lintDebug` once to regenerate it.

## 5. CI gate

On each pull request and on `main`, GitHub Actions runs:

1. `format` — ktlint check
2. `lint` — detekt + Android lint (`:screening`, `:phone`), `scripts/ci/gates-scope-test.sh`, `scripts/ci/patches-check.sh`
3. `build` — `:phone:assembleDebug`, `:phone:assembleRelease`
4. `test` — JUnit + script unit tests
5. `crap` — JaCoCo on `:core` and `:screening`, then `scripts/crap_gate.py --threshold 4`

No "skip if missing" steps. CI uses in-memory fakes only.

## 6. Fork scope

`phone/` is a copy of Fossify Phone (GPL-3.0). The gates apply to our code only.

1. **ktlint, detekt and the CRAP gate skip `phone/`.** Do not reformat upstream files. Reason: a reformat makes each merge of upstream hard.
2. **Android lint runs on `phone/` with the upstream baseline.** A new finding fails the gate.
3. **`scripts/ci/gates-scope-test.sh` proves the scope.** A violation in `phone/` must not fail the gates. The same violation in `core/` must fail them.
4. **Each change to an upstream file needs a row in `phone/PATCHES.md`.** A patch has at most 40 changed lines. `scripts/ci/patches-check.sh` compares each file with `phone/upstream.sha256` and fails on an unlisted change or on a patch that is too large.
5. **Put new logic in `:core` or `:screening`**, where all gates apply. A patch in `phone/` only calls it.
