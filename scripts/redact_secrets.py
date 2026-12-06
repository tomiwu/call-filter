#!/usr/bin/env python3
"""Removes secret values from log text before anyone shows or shares the log.

Reads standard input and writes standard output. It replaces:
- the value of each environment variable in SECRET_NAMES (when it is set and 8+ characters),
- token-shaped values (GitHub PATs, OAuth tokens, Telegram bot tokens, Bearer values, sk- keys),
- Polish and other phone-shaped values (privacy rule: no caller numbers in logs).
"""

from __future__ import annotations

import os
import re
import sys

SECRET_NAMES = (
    "GH_TOKEN",
    "GITHUB_TOKEN",
    "GITHUB_PAT_CALL_FILTER",
    "CLAUDE_CODE_OAUTH_TOKEN",
    "ANTHROPIC_API_KEY",
    "CURSOR_API_KEY",
    "LOOP_WEBHOOK_KEY",
    "TELEGRAM_BOT_TOKEN",
    "telegramBotToken-callfilter",
)

PATTERNS = (
    re.compile(r"github_pat_[A-Za-z0-9_]{20,}"),
    re.compile(r"gh[pousr]_[A-Za-z0-9]{20,}"),
    re.compile(r"\b\d{6,12}:[A-Za-z0-9_-]{30,}\b"),  # Telegram bot token shape
    re.compile(r"(?i)bearer\s+[A-Za-z0-9._~+/=-]{8,}"),
    re.compile(r"\bsk-[A-Za-z0-9_-]{16,}"),
    re.compile(r"\+?48[\d \-]{9,}"),  # Polish numbers (+48, compact, grouped)
    re.compile(r"\b0048[\d \-]{9,}"),
    re.compile(r"\b[5678]\d{2}[\- ]\d{3}[\- ]\d{3}\b"),  # Polish local 9-digit mobile
    re.compile(r"\+?\d[\d \-]{7,}\d"),  # other long digit sequences (caller IDs)
)

MASK = "[REDACTED]"


def redact(text: str, env: dict[str, str]) -> str:
    for name in SECRET_NAMES:
        value = env.get(name, "")
        if len(value) >= 8:
            text = text.replace(value, MASK)
    for pattern in PATTERNS:
        text = pattern.sub(MASK, text)
    return text


if __name__ == "__main__":
    sys.stdout.write(redact(sys.stdin.read(), dict(os.environ)))
