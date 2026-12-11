# Product requirements: call-filter

Language: English, ASD-STE100 Simplified Technical English.
No Polish in code or docs. The app speaks Polish only to callers at runtime.

## Decisions (veto allowed)

| Id | Decision | Choice | Reason |
| --- | --- | --- | --- |
| PS1 | Repository | `tomiwu/call-filter` | Short kebab-case name under `tomiwu`. |
| PS2 | Visibility | **PUBLIC**, MIT licence | Tomasz switched the empty private repo to public on 2026-12-06. |
| GATE | Merge gate | **GATE=github** | Public repo => GitHub Actions plus branch protection on `main`. |
| PS3 | GitHub token | Fine-grained PAT for this repo only (Contents, Issues, Pull requests, Workflows, Administration, Actions, read/write) | Required for the Sandcastle loop. Name: `GITHUB_PAT_CALL_FILTER`. Not yet in the environment. |
| PS4 | Other secrets | `telegramBotToken-callfilter` (later, BotFather). Loop webhook URL and key when the loop starts. | No paid API keys. Free/self-hosted only. |
| PS5 | Language and stack | Native Android, Kotlin 2.5.0, Arrow 2.3.0.1, Vosk `vosk-model-small-pl-0.22`, min SDK 29 (Android 10), target/compile SDK 36 | Fits an old Galaxy S9/S10 and stock One UI. Newest stable versions on 2026-12-06. |
| PS6 | Required CI jobs | `format` (ktlint 1.8.0), `lint` (detekt 1.23.8 + Android lint), `build` (assembleDebug), `test` (JUnit 6.1.3), `crap` (JaCoCo 0.8.16 + CRAP gate, fail when a unit has CRAP ≥ 4) | No "skip if missing" steps. In-memory fakes only. No paid API in CI. |
| D1 | Default dialer | Hold `ROLE_DIALER` and implement `InCallService`. Auto-answer unknown callers with `Call.answer()`. | Research FPA-1: CallScreeningService cannot answer or capture audio. |
| D2 | Contacts | Contacts always ring. Never screened. | Owner rule. |
| D3 | Greeting | Pre-recorded human voice of Tomasz in Polish. Not AI TTS. Played through the speaker. Mic listens. | Owner rule. Acoustic path for the first version. |
| D4 | Classifier | Offline Vosk + scripted state machine. No live LLM. Categories: marketing / finance / sales = drop; courier / "knows me / new number" = pass. | Free, local, private. |
| D5 | Robocall | Wait 1–3 s of silence. Hang up at once if an obvious auto-dialer speaks. | Owner rule. |
| D6 | Pass action | Short Telegram message via a new BotFather bot. Token via a masked field. Secret name: `telegramBotToken-callfilter`. | Owner rule. |
| D7 | Privacy | Nothing is recorded or stored. No call audio on disk. Transcription is live and local only. No real numbers, contacts, tokens, or call logs in the repo. Invented test data only. | Owner hard rule. Public repo makes this mandatory. |
| D8 | Future | Fraud detection and a report to CERT Polska (`incydent.cert.pl`, no public API). | Note only. Do not build yet. |
| D9 | Paid services | No new paid services. Free/self-hosted only. | Owner hard rule. |
| D10 | Agents | Never use Cursor cloud agents for code. Sandcastle loop on the box. | Standing code-rules. |
| D11 | Coding style | Typed errors with Arrow Either/Raise. No thrown exceptions that escape. No `!!`. No null. No `var`. No bare `return` in core. Side effects only at the edges. One last-resort guard in the Application class. detekt enforces these. CRAP < 4 for every unit. | Mirror of crap4s, adapted to Kotlin + Arrow. See `docs/CODING_STANDARDS.md`. |
| D12 | Target device | EU Exynos Galaxy S9 (SM-G960F) or S10 (SM-G973F). Prefer S10 when both are available. Stock One UI or LineageOS. | From call-filter research. Exact model is still open. |
| D13 | Loop model selection (blueprint v0.4, 2026-12-11) | The primary loop agent stays Claude Code (`claude-sonnet-5-5`) with the Claude subscription. When Claude hits its usage limit, the loop does not wait idle. It changes to the local Cursor CLI fallback chain, in this order: `gemini-4-hydrogen-medium`, `gpt-6-luna-medium`, `claude-haiku-5-5-medium`, then the stronger set `gemini-4-neon-medium`, `gpt-6.1-sol-medium`, `claude-sonnet-5-5-high`, `claude-opus-5-5-medium`. During the fallback, the reviewer is `gpt-6-luna-medium`, or `gemini-4-hydrogen-medium` when the author is `gpt-6-luna-medium`. The loop goes back to Claude Code at the start of the next phase after the Claude reset. `AGENT_PRIMARY=claude` and `CURSOR_FALLBACK=1` stay. Never Composer 2.5, never Grok 4.7, no `-fast` model. Never Cursor cloud agents. `AGENT_PRIMARY=cursor` is not the normal mode. The loop files `.sandcastle/main.mts` and `scripts/start-loop.sh` are local and not in git. | Tomasz model rules, 2026-12-11. |

## Problem

Tomasz gets many unknown calls. Contacts must always reach him. Unknown callers must hear a short greeting in his voice, then a local classifier must drop sales calls and pass courier or personal calls. Nothing may be recorded.

## Users

- Tomasz (owner, one phone).
- Callers (contacts or unknown). The app speaks Polish to them at runtime only.

## Hard limits

- Box disk: keep headroom. Podman images and the Android SDK are large.
- GitHub Actions: public repo, GATE=github. Required jobs must stay green.
- Kody: 2500 fetches/week (loop health later). Cron in UTC.
- Secrets: masked fields only. Never print a token. `.sandcastle/.env` is gitignored.
- Vosk model and greeting WAV: local device assets. Never commit real audio of a real call.

## Lowest target device and resource budget

- Min Android 10 (API 29), 4 GB RAM class (Galaxy S9/S10).
- Offline STT only (`vosk-model-small-pl-0.22`). No cloud STT.
- Greeting WAV under a few hundred kilobytes.
- No call audio buffer written to storage.

## Test decisions

Filled before the first code issues.

| Area | Decision |
| --- | --- |
| Unit tests | JUnit 5 (Jupiter 6.1.3) on the JVM for `:core`. Pure functions. Invented numbers and phrases only. |
| Coverage | JaCoCo 0.8.16 on `:core`. CRAP gate fails when any unit has CRAP ≥ 4. Formula: `cc² × (1 − cov)³ + cc`. |
| Fakes | In-memory fakes for contacts, call state, STT, Telegram. No network and no paid API in CI. |
| Android instrumentation | Not in the first CI gate. A later `hardware` issue covers a real-device smoke test. |
| Script tests | `scripts/test_*.py` run in the `test` job (CRAP gate and secret redaction). |
| Privacy test | A deterministic test fails if a sample log still contains a fake PAT or a fake phone number after redaction. |
| Device smoke | Early issue with label `hardware` (never `Sandcastle`): install debug APK, set default dialer, place one invented unknown call. |

## Out of scope (now)

- Live LLM classification.
- Digital inject into the telephony uplink (ABOX / incall_music).
- CERT Polska report.
- iPhone path and SIP/DID forwarding (separate architecture).
- Root-only capture.

## Acceptance for the first release

1. Contacts ring with no screening.
2. An unknown call is auto-answered after 1–3 s of silence (or hung up if it is a clear robocall).
3. The pre-recorded Polish greeting plays through the speaker.
4. Offline Vosk classifies the first words. Sales categories drop. Courier / personal categories pass.
5. A passed call sends one short Telegram message.
6. No call audio file exists on the device after the call.
7. All five CI jobs are green. Every unit has CRAP < 4.
