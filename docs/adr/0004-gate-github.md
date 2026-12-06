# ADR 0004: GATE=github for the public repository

## Status

Accepted (2026-12-06).

## Context

The project blueprint sets GATE from visibility. Public => github. Private => local. Tomasz made `tomiwu/call-filter` public.

## Decision

- Merge gate is GitHub Actions on every pull request and on `main`.
- Required jobs: `format`, `lint`, `build`, `test`, `crap`.
- Branch protection on `main`: those jobs required, force-push off, no direct push, squash merge only.
- The Sandcastle loop squash-merges with `--match-head-commit` when the gate is green on the exact head SHA.

## Consequences

- A fine-grained PAT with Administration is needed to keep protection and to run the loop.
- Local `SKIP_ANDROID=1` is only a developer dry run. CI never skips Android steps.
