# call-filter

Android call filter for a personal phone. The app becomes the default dialer.
Contacts ring normally. Unknown callers hear a short pre-recorded greeting in
Polish (the owner's own voice). An offline Polish speech-to-text model classifies
the first words. Marketing and sales calls are dropped. Courier and personal
calls pass, and a short Telegram message goes to the owner.

## Licence

MIT. See [LICENSE](LICENSE). This repository is public. It contains no real phone
numbers, call logs, contacts, tokens, or personal data. Real settings and secrets
go in a local `.env` file or in masked fields only. Tests use invented data with
valid checksums.

## Product rules

- Product: [docs/PRD.md](docs/PRD.md)
- Overview: [docs/overview.md](docs/overview.md)
- Terms: [GLOSSARY.md](GLOSSARY.md)
- Coding standards: [docs/CODING_STANDARDS.md](docs/CODING_STANDARDS.md)

## Stack

- Native Android, Kotlin 2.5.0, Arrow 2.3.0.1
- Minimum Android 10 (API 29)
- Offline STT: Vosk (`vosk-model-small-pl-0.22`)
- CI: format (ktlint), lint (detekt + Android lint), build, test, crap

## Local checks

```bash
./scripts/precommit.sh
```

On a machine without the Android SDK, use `SKIP_ANDROID=1` for a local dry run.
CI never sets that flag.
