#!/usr/bin/env python3
"""Helper for the E2E harness (docs/E2E.md). It reads files only. It never talks to a device.

  ui.py point   DUMP.xml ID        print "x y", the center of the node whose resource id ends in ":id/ID" (exit 1: none)
  ui.py text    DUMP.xml TEXT      exit 0 when a node text or content description contains TEXT
  ui.py digits  DUMP.xml NUMBER    exit 0 when a node text has the digits of NUMBER (spaces and signs ignored)
  ui.py rows    ROWS.txt NUMBER    print "direction<TAB>note" for each provider row of NUMBER
  ui.py note    ROWS.txt NUMBER SPEC   exit 0 when a provider row of NUMBER has a note that fits SPEC: "START|WORD;WORD;!WORD".
                                   The note begins with START. It has each WORD. It has no WORD that begins with "!". "|..." is optional.
  ui.py mic     AUDIO.txt          print "muted", "live" or "unknown": the microphone mute state in `dumpsys audio`
  ui.py summary RESULTS.tsv        print the Markdown summary table
  ui.py capture LOG.txt            print "reads<TAB>zeroReads<TAB>peak<TAB>transcript" of the microphone capture of one
                                   row ("-" for a missing value). Reads and zero reads are summed over the capture
                                   windows (mic-timing and stt), the peak is the largest, the transcript is the last.
  ui.py gap     LOG.txt START END  print the seconds between the first CallFilter log line with START and the first
                                   with END (exit 1: a line is missing). LOG.txt comes from `logcat -d -v epoch`.

DUMP.xml comes from `uiautomator dump`. ROWS.txt comes from `adb shell content query` on the debug call-log provider.
"""
from __future__ import annotations

import re
import sys
import xml.etree.ElementTree as ET
from typing import NamedTuple

BOUNDS = re.compile(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]")
ROW = re.compile(r"^Row: \d+ direction=(?P<direction>[^,]*), number=(?P<number>[^,]*),.*? note=(?P<note>.*)$")
STAMP = re.compile(r"^\s*(?P<time>\d+\.\d+)\s.*?\bCallFilter\s*:\s(?P<text>.*)$")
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


def note_fits(note: str, spec: str) -> bool:
    """True when NOTE fits SPEC: it begins with the part before "|", has each word and has none of the "!" words."""
    start, _bar, words = spec.partition("|")
    wanted = [word for word in words.split(";") if word]
    return note.startswith(start) and all((word[1:] not in note) if word.startswith("!") else (word in note) for word in wanted)


def note_matches(rows: str, number: str, spec: str) -> bool:
    """True when a provider row of NUMBER has a note that fits SPEC (see note_fits)."""
    return any(note_fits(note, spec) for _direction, note in rows_for(rows, number))


MIC_LINE = re.compile(r"mic(?:rophone)?[ :-]*mute[^\n]*", re.IGNORECASE)
MIC_FLAG = re.compile(r"(?:=|:\s*)(true|false)\b", re.IGNORECASE)


def mic_state(audio: str) -> str:
    """The mute state of the microphone in a `dumpsys audio` text: "muted" (any flag is true), "live" or "unknown" (no flag)."""
    flags = [flag.group(1).lower() for line in MIC_LINE.finditer(audio) for flag in MIC_FLAG.finditer(line.group(0))]
    if not flags:
        return "unknown"
    return "muted" if "true" in flags else "live"


def first_time(log: str, text: str) -> float | None:
    """The epoch time of the first CallFilter line that contains TEXT."""
    found = (STAMP.match(line) for line in log.splitlines())
    return next((float(line["time"]) for line in found if line and text in line["text"]), None)


def gap_seconds(log: str, start: str, end: str) -> float | None:
    """The seconds from the first line with START to the first line with END. None when a line is missing."""
    begin, finish = first_time(log, start), first_time(log, end)
    return None if begin is None or finish is None else finish - begin


def cell(value: str) -> str:
    return value.replace("|", "\\|")


class Capture(NamedTuple):
    reads: int
    zero_reads: int
    peak: int
    transcript: str

    @property
    def all_zero(self) -> bool:
        """True when the app read audio and every read was zero: the caller audio did not reach the app."""
        return self.reads > 0 and self.zero_reads == self.reads


CAPTURE_CLOSED = re.compile(r"(?:stt: closed after \d+ ms|mic-timing: closed), reads=(\d+) zeroReads=(\d+) peak=(\d+)")
TRANSCRIPT = re.compile(r"stt: transcript: (.*)$", re.MULTILINE)


def capture(log: str) -> Capture:
    """The microphone capture of one row, from the `closed` summary lines of the app and the last transcript."""
    windows = [tuple(int(number) for number in match.groups()) for match in CAPTURE_CLOSED.finditer(log)]
    transcripts = TRANSCRIPT.findall(log)
    return Capture(
        reads=sum(w[0] for w in windows),
        zero_reads=sum(w[1] for w in windows),
        peak=max((w[2] for w in windows), default=0),
        transcript=transcripts[-1].strip().replace("\t", " ") if transcripts else "",
    )


def capture_line(log: str) -> str:
    got = capture(log)
    if got.reads == 0:
        return "-\t-\t-\t" + (got.transcript or "-")
    return f"{got.reads}\t{got.zero_reads}\t{got.peak}\t{got.transcript or '-'}"


TITLES = {"expect": "Expected", "got": "Got", "zeroReads": "Zero reads"}


def title(column: str) -> str:
    return TITLES.get(column, column[:1].upper() + column[1:])


def summary(results_tsv: str) -> str:
    """One Markdown table of the result rows, and a total line. The titles come from the header line."""
    header, *body = results_tsv.splitlines() or [""]
    lines = [line.split("\t") for line in body if line.strip()]
    rows = [f"| {' | '.join(cell(value) for value in fields)} |" for fields in lines]
    columns = header.split("\t")
    at = columns.index("result") if "result" in columns else 4  # the merged table of mac-run.sh has the phase first
    passed = sum(1 for fields in lines if len(fields) > at and fields[at] == "PASS")
    titles = [title(column) for column in columns]
    head = [f"| {' | '.join(titles)} |", f"| {' | '.join('---' for _ in titles)} |"]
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
    if command == "note" and len(args) == 3:
        return 0 if note_matches(read(args[0]), args[1], args[2]) else 1
    if command == "mic" and len(args) == 1:
        print(mic_state(read(args[0])))
        return 0
    if command == "gap" and len(args) == 3:
        seconds = gap_seconds(read(args[0]), args[1], args[2])
        print(f"{seconds:.2f}" if seconds is not None else "", end="\n" if seconds is not None else "")
        return 0 if seconds is not None else 1
    if command == "capture" and len(args) == 1:
        print(capture_line(read(args[0])))
        return 0
    if command == "summary" and len(args) == 1:
        print(summary(read(args[0])), end="")
        return 0
    print(__doc__, file=sys.stderr)
    return 2


if __name__ == "__main__":
    sys.exit(run(sys.argv[1:]))
