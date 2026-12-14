#!/usr/bin/env python3
"""Helper of scripts/e2e/mac-run.sh (docs/E2E.md, issue #108). It reads and writes files only. It never talks to a device.

  mac.py mic-rows SCENARIOS.tsv UPLINK.tsv [ROW...]
        print the rows of the real microphone phase: each row of scenarios.tsv that has a caller line, and each row
        with an uplink check. With ROW names, only those rows. One name on each line.
  mac.py merge [--uplink UPLINK.tsv] [--select "ROW ROW"] [--budget SECONDS] [--elapsed SECONDS] PHASE=FILE:CODE...
        print one results table (TSV) of all phases. FILE is the results.tsv of run.sh, CODE is its exit code.
        It adds the phase column, the row `echo_guard` (each row of UPLINK.tsv must pass its uplink check in the
        phase `mic`) and the row `time_budget`.
  mac.py failed RESULTS.tsv
        exit 1 when a row has the result FAIL, or when the table has no row.
  mac.py apk-model APK
        exit 0 when the APK has the Vosk model folder (assets/vosk-model-small-pl-0.22/). Exit 1 when it has not, or when
        the file is not a zip.
"""
from __future__ import annotations

import sys
import zipfile

RESULT_COLUMNS = ["scenario", "kind", "expect", "got", "result", "uplink", "seconds", "peak", "zeroReads", "transcript"]
HEADER = ["phase", *RESULT_COLUMNS]
GUARD_PHASE = "mic"
DEFAULT_BUDGET_SECONDS = 1800
MODEL_DIR = "assets/vosk-model-small-pl-0.22/"


def read_rows(path: str) -> list[list[str]]:
    """The non-comment lines of a TSV file, split in fields. A missing file has no rows."""
    try:
        with open(path, encoding="utf-8", errors="replace") as handle:
            return [line.split("\t") for line in handle.read().splitlines() if line.strip() and not line.startswith("#")]
    except OSError:
        return []


def has_caller_line(fields: list[str]) -> bool:
    """A row of scenarios.tsv has a caller line when the column `before` or `after` is not "-"."""
    return len(fields) > 5 and (fields[4] != "-" or fields[5] != "-")


def mic_rows(scenarios: list[list[str]], uplink_rows: set[str], chosen: list[str]) -> list[str]:
    names = [f[0] for f in scenarios if has_caller_line(f) or f[0] in uplink_rows]
    return [name for name in names if not chosen or name in chosen]


def pad(fields: list[str]) -> list[str]:
    return [*fields, *["-"] * (len(RESULT_COLUMNS) - len(fields))][: len(RESULT_COLUMNS)]


def row(phase: str, scenario: str, kind: str, expect: str, got: str, elapsed: str = "-") -> list[str]:
    result = "PASS" if got == expect else "FAIL"
    return [phase, scenario, kind, expect, got, result, "-", elapsed, "-", "-", "-"]


def phase_rows(phase: str, path: str, code: int) -> list[list[str]]:
    """The rows of one phase. A phase that did not run, or ended with a setup error, has one FAIL row."""
    body = read_rows(path)[1:]  # the first line is the header of run.sh
    if code not in (0, 1) or not body:
        return [row(phase, "run", "run", "rows-ran", f"exit-{code}" if code not in (0, 1) else "no-results")]
    return [[phase, *pad(fields)] for fields in body]


def echo_guard(mic: list[list[str]], required: list[str]) -> list[str] | None:
    """The row `echo_guard`, or None when no row needs the check. The uplink must be muted while the app listens (#104)."""
    if not required:
        return None
    verdicts = {f[1]: f[6] for f in mic}
    bad = [f"{name}:{'not-run' if name not in verdicts else verdicts[name]}" for name in required if verdicts.get(name) != "ok"]
    return row("check", "echo_guard", "echo_guard", "uplink-muted", "; ".join(bad) if bad else "uplink-muted", "-")


def time_budget(elapsed: int, budget: int) -> list[str]:
    got = "under-budget" if elapsed <= budget else f"{elapsed}s-over-{budget}s"
    return row("check", "time_budget", "time_budget", "under-budget", got, str(elapsed))


def merge(phases: list[tuple[str, str, int]], uplink_rows: set[str], select: list[str], elapsed: int, budget: int) -> str:
    rows = [r for name, path, code in phases for r in phase_rows(name, path, code)]
    required = [name for name in sorted(uplink_rows) if not select or name in select]
    guard = echo_guard([r for r in rows if r[0] == GUARD_PHASE], required)
    rows += [guard] if guard else []
    rows.append(time_budget(elapsed, budget))
    return "\n".join("\t".join(fields) for fields in [HEADER, *rows]) + "\n"


def failed(table: str) -> bool:
    lines = [line.split("\t") for line in table.splitlines()[1:] if line.strip()]
    return not lines or any(len(f) > 5 and f[5] == "FAIL" for f in lines)


def apk_has_model(path: str) -> bool:
    """True when the APK (a zip) has at least one file in the Vosk model folder."""
    try:
        with zipfile.ZipFile(path) as apk:
            return any(name.startswith(MODEL_DIR) and not name.endswith("/") for name in apk.namelist())
    except (OSError, zipfile.BadZipFile):
        return False


def parse_phase(spec: str) -> tuple[str, str, int] | None:
    """`seam=path/results.tsv:0` gives ("seam", "path/results.tsv", 0)."""
    name, _, rest = spec.partition("=")
    path, _, code = rest.rpartition(":")
    return (name, path, int(code)) if name and path and code.lstrip("-").isdigit() else None


def parse_merge(args: list[str]) -> str | None:
    """The merged table for the arguments of the command `merge`. None when an argument is wrong."""
    opts = {"--uplink": "", "--select": "", "--budget": str(DEFAULT_BUDGET_SECONDS), "--elapsed": "0"}
    specs: list[str] = []
    rest = iter(args)
    for arg in rest:
        if arg in opts:
            opts[arg] = next(rest, "")
        else:
            specs.append(arg)
    phases = [parse_phase(spec) for spec in specs]
    if not specs or None in phases or not opts["--budget"].isdigit() or not opts["--elapsed"].isdigit():
        return None
    uplink = {f[0] for f in read_rows(opts["--uplink"])} if opts["--uplink"] else set()
    return merge([p for p in phases if p], uplink, opts["--select"].split(), int(opts["--elapsed"]), int(opts["--budget"]))


def run(argv: list[str]) -> int:
    command, args = (argv[0] if argv else ""), argv[1:]
    if command == "mic-rows" and len(args) >= 2:
        uplink = {f[0] for f in read_rows(args[1])}
        print("\n".join(mic_rows(read_rows(args[0]), uplink, args[2:])))
        return 0
    if command == "merge":
        merged = parse_merge(args)
        if merged:
            print(merged, end="")
            return 0
    if command == "failed" and len(args) == 1:
        with open(args[0], encoding="utf-8") as handle:
            return 1 if failed(handle.read()) else 0
    if command == "apk-model" and len(args) == 1:
        return 0 if apk_has_model(args[0]) else 1
    print(__doc__, file=sys.stderr)
    return 2


if __name__ == "__main__":
    sys.exit(run(sys.argv[1:]))
