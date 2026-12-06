# ADR 0005: Arrow Either / Raise for typed errors

## Status

Accepted (2026-12-06).

## Context

Tomasz's Scala projects use `Either` and forbid escaping exceptions. This project is Kotlin.

## Decision

Use Arrow Core (`Either`, and Raise where it fits). Errors are a sealed hierarchy in `:core`. One catch helper (`catching`) wraps platform throws. One last-resort uncaught handler lives in `CallFilterApplication`. detekt and custom rules (issue #2) enforce the rest of the coding standards.

## Consequences

- Core stays free of Android and of unchecked throws.
- Edge modules convert platform failures at the boundary.
