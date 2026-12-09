# CLAUDE.md — call-filter

## Language

English only, ASD-STE100 Simplified Technical English, in chat and in all artifacts.
No Polish in code or docs. Polish speech is for callers at runtime only.

## Before every commit

```bash
./scripts/precommit.sh
```

Order: format → lint → build → test → crap.
CI never sets `SKIP_ANDROID`. Use `SKIP_ANDROID=1` only for a local dry run without the Android SDK.

## Coding rules

Read and follow `docs/CODING_STANDARDS.md`. Short form:

- Typed errors with Arrow `Either` / Raise. No escaping exceptions.
- No `!!`, no null in core, no `var`, no bare `return` in core.
- Side effects only at the edges (`screening/` and `phone/`).
- One last-resort guard in `CallFilterApplication` (`phone/`).
- CRAP of every unit < 4 (`cc² × (1 − cov)³ + cc`).
- No call audio on disk. No real numbers, contacts, or tokens in the repo.

## Product

Read `docs/PRD.md` and `docs/overview.md`. Contacts always ring. Unknown callers get the pre-recorded greeting and an offline classifier. Telegram on pass only.

## Secrets

Never print a token. Never commit `.env` or `.sandcastle/.env`.
Telegram secret name pattern: `telegramBotToken-callfilter`.
Redact logs with `scripts/redact_secrets.py` before you share them.

## Issues

Each code issue: label `Sandcastle` + `priority: critical|high|medium|low`, and `Blocked by #N` lines when needed.
Hardware / manual device work: label `hardware`, never `Sandcastle`.
