#!/usr/bin/env python3
"""Helper for the uplink check of the E2E harness (docs/E2E.md). It reads files only. It never talks to a device.

  uplink.py verdict RAW.txt LOG.txt PHASES EXPECT.tsv OUT.tsv [heard]
      Compare the samples of the audio state with the expected value of each phase.
      Print "ok" (exit 0), or the first wrong phase and its time (exit 1). OUT.tsv gets the phase timeline.
      PHASES is a comma list, for example greeting,listen,pass. "heard" means that the caller says a phrase:
      the log must then have a transcript line, so the muted app is not deaf.

RAW.txt comes from scripts/e2e/uplink-check.sh. LOG.txt comes from `logcat -d -v epoch -s CallFilter:V`.
The files hold no audio and no transcript text. The timeline has only phase names, times and state values.
"""
from __future__ import annotations

import re
import sys
import time
from dataclasses import dataclass

GRACE_S = 0.6  # Telecom needs a moment to apply a change: ignore the start of a phase.
MARGIN_S = 0.3  # And the end of a phase that ends with a change.
PASS_FALLBACK_S = 1.5  # A build with no "uplink: released" line: the pass phase starts this long after the decision.

STAMP = re.compile(r"^\s*(?P<time>\d+\.\d+)\s.*?\bCallFilter\s*:\s(?P<text>.*)$")
STATE = re.compile(r"AudioState\s+isMuted:\s*(true|false),\s*route:\s*([A-Z_]+)")
MUTED = re.compile(r"isMuted:\s*(true|false)")
ROUTE = re.compile(r"\broute:\s*([A-Z_]+)")
CALL = re.compile(r"mCallState=(\d)")
CALL_NAMES = {"0": "ended", "1": "ringing", "2": "active"}
LISTEN_ENDS = ("uplink: released", "uplink: release blocked", "hang-up:", "abort:", "hand-over:", "screening: decision", "screening: stopped")
TRANSCRIPT = "stt: transcript:"
UNKNOWN = "?"


@dataclass(frozen=True)
class Sample:
    time: float
    muted: str
    route: str
    call: str


@dataclass(frozen=True)
class Window:
    phase: str
    found: bool
    start: float = 0.0
    end: float = 0.0
    missing: str = ""
    ends_with_change: bool = False


@dataclass(frozen=True)
class Expect:
    muted: str
    route: str
    call: str
    check: str


@dataclass(frozen=True)
class Verdict:
    ok: bool
    message: str
    timeline: str


def read(path: str) -> str:
    with open(path, encoding="utf-8", errors="replace") as handle:
        return handle.read()


# --- The samples ---


def audio_state(lines: list[str]) -> tuple[str, str]:
    """(muted, route) from the audio lines of one sample. The "[AudioState ...]" form wins over loose lines."""
    for line in lines:
        strict = STATE.search(line)
        if strict:
            return strict.group(1), strict.group(2)
    text = "\n".join(lines)
    muted, route = MUTED.search(text), ROUTE.search(text)
    return (muted.group(1) if muted else UNKNOWN), (route.group(1) if route else UNKNOWN)


def make_sample(stamp: float, lines: list[str], call: str) -> Sample:
    muted, route = audio_state(lines)
    return Sample(stamp, muted, route, CALL_NAMES.get(call, UNKNOWN))


def stamp_of(line: str) -> float | None:
    try:
        return float(line[2:].strip()) if line.startswith("T ") else None
    except ValueError:
        return None


def parse_raw(raw: str) -> list[Sample]:
    """One sample per "T <epoch>" line. Lines after it: the audio state lines and the telephony call state."""
    samples: list[Sample] = []
    stamp: float | None = None
    audio: list[str] = []
    call = UNKNOWN
    for line in [*raw.splitlines(), "T end"]:
        if line.startswith("T "):
            if stamp is not None:
                samples.append(make_sample(stamp, audio, call))
            stamp, audio, call = stamp_of(line), [], UNKNOWN
        elif "isMuted:" in line or " route:" in line:
            audio.append(line)
        elif CALL.search(line):
            call = CALL.search(line).group(1)
    return samples


# --- The phase windows, from the epoch log of the app ---


def first_line_time(log: str, texts: tuple[str, ...]) -> float | None:
    """The epoch time of the first CallFilter line that has one of the texts."""
    for line in log.splitlines():
        found = STAMP.match(line)
        if found and any(text in found["text"] for text in texts):
            return float(found["time"])
    return None


def window_of(log: str, phase: str, last: float) -> Window:
    starts = {
        "greeting": ("greeting: playing",),
        "listen": ("greeting: finished",),
        "pass": ("uplink: released",),
        "drop": ("hang-up:",),
    }
    if phase not in starts:
        return Window(phase, False, missing=f"unknown phase {phase}")
    start = first_line_time(log, starts[phase])
    if start is None and phase == "pass":
        decision = first_line_time(log, ("screening: decision Pass",))
        start = None if decision is None else decision + PASS_FALLBACK_S
    if start is None:
        return Window(phase, False, missing=f"log line '{starts[phase][0]}' not found")
    ends = {"greeting": ("greeting: finished",), "listen": LISTEN_ENDS}
    end = first_line_time(log, ends[phase]) if phase in ends else None
    return Window(phase, True, start, last if end is None else end, ends_with_change=end is not None)


def windows(log: str, phases: list[str], last: float) -> list[Window]:
    return [window_of(log, phase, last) for phase in phases]


# --- The expected values ---


def parse_expect(text: str) -> dict[str, Expect]:
    table: dict[str, Expect] = {}
    for line in text.splitlines():
        fields = line.rstrip("\n").split("\t")
        if line.strip() and not line.startswith("#") and len(fields) >= 5:
            table[fields[0]] = Expect(fields[1], fields[2], fields[3], fields[4].strip())
    return table


def wrong_values(sample: Sample, expect: Expect) -> list[str]:
    """The fields of a sample that differ from the expected values, as "name=value, expected ..." texts."""
    wrong = []
    if expect.muted != "any" and sample.muted != expect.muted:
        wrong.append(f"muted={sample.muted}, expected muted={expect.muted}")
    speaker = sample.route == "SPEAKER"
    if (expect.route == "speaker" and not speaker) or (expect.route == "not-speaker" and (speaker or sample.route == UNKNOWN)):
        wrong.append(f"route={sample.route}, expected route={expect.route}")
    if expect.call != "any" and sample.call != expect.call:
        wrong.append(f"call={sample.call}, expected call={expect.call}")
    return wrong


# --- The verdict ---


def moment(stamp: float, origin: float) -> str:
    clock = time.strftime("%H:%M:%S", time.localtime(stamp)) + f".{int(stamp * 1000) % 1000:03d}"
    return f"+{stamp - origin:.1f} s ({clock})"


def checked_samples(samples: list[Sample], window: Window) -> list[Sample]:
    """The samples of a window without the grace at the start and the margin at a change at the end."""
    low = window.start + GRACE_S
    high = window.end - (MARGIN_S if window.ends_with_change else 0.0)
    return [sample for sample in samples if low <= sample.time <= high]


def judge_window(samples: list[Sample], window: Window, expect: Expect, origin: float) -> tuple[str, str]:
    """(result, message). The result is ok, no-samples or FAIL. The message is empty when the phase is ok."""
    inside = checked_samples(samples, window)
    if not inside:
        return "no-samples", f"phase {window.phase}: no samples between the start and the end of the phase"
    for sample in inside[-1:] if expect.check == "last" else inside:
        wrong = wrong_values(sample, expect)
        if wrong:
            return "FAIL", f"phase {window.phase}: {'; '.join(wrong)} at {moment(sample.time, origin)}"
    return "ok", ""


def timeline_row(samples: list[Sample], window: Window, result: str, origin: float) -> str:
    inside = checked_samples(samples, window) if window.found else []

    def values(name: str) -> str:
        return "/".join(dict.fromkeys(getattr(sample, name) for sample in inside))

    fields = [window.phase, f"{window.start - origin:.1f}", f"{window.end - origin:.1f}", str(len(inside)),
              values("muted"), values("route"), values("call"), result]
    return "\t".join(fields)


def echo_after_decision(samples: list[Sample], log: str) -> str:
    """The echo state of issue #113: an unmuted uplink on the speaker while the call is up, after the decision.
    No grace time here: the state must never show, not even for one sample. Gives "" or the problem text."""
    start = first_line_time(log, ("uplink: release", "screening: decision"))
    origin = samples[0].time
    for sample in samples:
        if start is not None and sample.time >= start and (sample.call, sample.muted, sample.route) == ("active", "false", "SPEAKER"):
            return f"unmuted on the speaker after the decision (echo state) at {moment(sample.time, origin)}"
    return ""


def judge(raw: str, log: str, phases: list[str], table: dict[str, Expect], heard: bool) -> Verdict:
    head = "phase\tfrom_s\tto_s\tsamples\tmuted\troute\tcall\tresult"
    samples = parse_raw(raw)
    if not samples:
        return Verdict(False, "no samples from dumpsys telecom (the poller did not run?)", head + "\n")
    origin, last = samples[0].time, samples[-1].time
    rows, problems = [], []
    for window in windows(log, phases, last):
        expect = table.get(window.phase)
        if not window.found or expect is None:
            problems.append(f"phase {window.phase}: {window.missing or 'no expected values'}")
            rows.append(f"{window.phase}\t\t\t0\t\t\t\tno-line")
            continue
        result, message = judge_window(samples, window, expect, origin)
        rows.append(timeline_row(samples, window, result, origin))
        problems.extend([message] if message else [])
    echo = echo_after_decision(samples, log) if "pass" in phases else ""
    problems.extend([echo] if echo else [])
    if heard and not problems and TRANSCRIPT not in log:
        problems.append("phase listen: the app heard no caller phrase while the uplink was muted (it may be deaf)")
    timeline = "\n".join([head, *rows]) + "\n"
    return Verdict(not problems, problems[0] if problems else "ok", timeline)


def run(argv: list[str]) -> int:
    if argv[:1] == ["verdict"] and len(argv) in (6, 7):
        raw, log, phases, table, out = argv[1], argv[2], argv[3], argv[4], argv[5]
        result = judge(read(raw), read(log), phases.split(","), parse_expect(read(table)), argv[6:] == ["heard"])
        with open(out, "w", encoding="utf-8") as handle:
            handle.write(result.timeline)
        print(result.message)
        return 0 if result.ok else 1
    print(__doc__, file=sys.stderr)
    return 2


if __name__ == "__main__":
    sys.exit(run(sys.argv[1:]))
