#!/usr/bin/env python3
"""Helper for the E2E harness (docs/E2E.md). It reads files only. It never talks to a device.

  ui.py point   DUMP.xml ID        print "x y", the center of the node whose resource id ends in ":id/ID" (exit 1: none)
  ui.py text    DUMP.xml TEXT      exit 0 when a node text or content description contains TEXT
  ui.py digits  DUMP.xml NUMBER    exit 0 when a node text has the digits of NUMBER (spaces and signs ignored)
  ui.py rows    ROWS.txt NUMBER    print "direction<TAB>note" for each provider row of NUMBER
  ui.py summary RESULTS.tsv        print the Markdown summary table

DUMP.xml comes from `uiautomator dump`. ROWS.txt comes from `adb shell content query` on the debug call-log provider.
"""
from __future__ import annotations

import re
import sys
import xml.etree.ElementTree as ET

BOUNDS = re.compile(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]")
ROW = re.compile(r"^Row: \d+ direction=(?P<direction>[^,]*), number=(?P<number>[^,]*),.*? note=(?P<note>.*)$")
MIN_TAIL_DIGITS = 9


def nodes(dump: str) -> list[ET.Element]:
    """All nodes of a dump. A broken dump has none."""
    try:
        return list(ET.fromstring(dump).iter("node"))
    except ET.ParseError:
        return []


def center(dump: str, resource_id: str) -> tuple[int, int] | None:
    """The center of the first node whose resource id is ID or ends in ":id/ID"."""
    for node in nodes(dump):
        rid = node.get("resource-id", "")
        found = BOUNDS.fullmatch(node.get("bounds", ""))
        if found and (rid == resource_id or rid.endswith(":id/" + resource_id)):
            left, top, right, bottom = (int(part) for part in found.groups())
            return (left + right) // 2, (top + bottom) // 2
    return None


def has_text(dump: str, text: str) -> bool:
    return any(text in node.get("text", "") or text in node.get("content-desc", "") for node in nodes(dump))


def digits_of(text: str) -> str:
    return re.sub(r"\D", "", text)


def has_digits(dump: str, number: str) -> bool:
    """True when a node shows the number. A number with no country code counts: the last digits must match."""
    wanted = digits_of(number)[-MIN_TAIL_DIGITS:]
    return any(wanted in digits_of(node.get("text", "")) for node in nodes(dump)) if wanted else False


def rows_for(rows: str, number: str) -> list[tuple[str, str]]:
    """The (direction, note) pairs of the provider rows whose number has the same last digits as NUMBER."""
    wanted = digits_of(number)[-MIN_TAIL_DIGITS:]
    found = (ROW.match(line.strip()) for line in rows.splitlines())
    return [
        (row["direction"], row["note"].strip())
        for row in found
        if row and wanted and digits_of(row["number"]).endswith(wanted)
    ]


def cell(value: str) -> str:
    return value.replace("|", "\\|")


def summary(results_tsv: str) -> str:
    """One Markdown table of the result rows, and a total line."""
    lines = [line.split("\t") for line in results_tsv.splitlines()[1:] if line.strip()]
    rows = [f"| {' | '.join(cell(value) for value in fields)} |" for fields in lines]
    passed = sum(1 for fields in lines if len(fields) > 4 and fields[4] == "PASS")
    head = ["| Scenario | Kind | Expected | Got | Result | Seconds |", "| --- | --- | --- | --- | --- | --- |"]
    return "\n".join(["# E2E summary", "", *head, *rows, "", f"{passed} of {len(lines)} passed", ""])


def read(path: str) -> str:
    with open(path, encoding="utf-8", errors="replace") as handle:
        return handle.read()


def run(argv: list[str]) -> int:
    command, args = (argv[0] if argv else ""), argv[1:]
    if command == "point" and len(args) == 2:
        point = center(read(args[0]), args[1])
        print(f"{point[0]} {point[1]}" if point else "", end="\n" if point else "")
        return 0 if point else 1
    if command == "text" and len(args) == 2:
        return 0 if has_text(read(args[0]), args[1]) else 1
    if command == "digits" and len(args) == 2:
        return 0 if has_digits(read(args[0]), args[1]) else 1
    if command == "rows" and len(args) == 2:
        for direction, note in rows_for(read(args[0]), args[1]):
            print(f"{direction}\t{note}")
        return 0
    if command == "summary" and len(args) == 1:
        print(summary(read(args[0])), end="")
        return 0
    print(__doc__, file=sys.stderr)
    return 2


if __name__ == "__main__":
    sys.exit(run(sys.argv[1:]))
