#!/usr/bin/env python3
"""CRAP gate for JaCoCo XML reports. Port of the crap4s formula and gate.

CRAP = cc^2 * (1 - cov)^3 + cc
- cc: cyclomatic complexity of the method (JaCoCo COMPLEXITY counter, missed + covered).
- cov: instruction coverage of the method (JaCoCo INSTRUCTION counter), from 0.0 to 1.0.

The gate fails (exit code 1) when one unit has CRAP >= threshold.
A unit is one method in the JaCoCo report. The gate skips only bytecode that the Kotlin compiler
makes for a data class (equals, hashCode, toString, copy, componentN) and that is on the line of
the primary constructor. Hand-written code is never skipped.
Exit code 2: the report is missing or cannot be read.
"""

from __future__ import annotations

import argparse
import re
import sys
import xml.etree.ElementTree as ET
from dataclasses import dataclass

GENERATED = re.compile(r"^(equals|hashCode|toString|copy|copy\$default|component\d+)$")


@dataclass(frozen=True)
class Unit:
    name: str
    line: int
    complexity: int
    coverage: float

    @property
    def crap(self) -> float:
        cc = float(self.complexity)
        return cc * cc * (1.0 - self.coverage) ** 3 + cc


def counter(method: ET.Element, kind: str) -> tuple[int, int]:
    for element in method.findall("counter"):
        if element.get("type") == kind:
            return int(element.get("missed", "0")), int(element.get("covered", "0"))
    return 0, 0


def units_of(root: ET.Element) -> list[Unit]:
    result: list[Unit] = []
    for cls in root.iter("class"):
        methods = cls.findall("method")
        ctor_lines = {m.get("line") for m in methods if m.get("name") == "<init>"}
        for method in methods:
            name = method.get("name", "")
            line = method.get("line")
            if GENERATED.match(name) and line in ctor_lines:
                continue
            missed_i, covered_i = counter(method, "INSTRUCTION")
            if missed_i + covered_i == 0:
                continue
            missed_c, covered_c = counter(method, "COMPLEXITY")
            result.append(
                Unit(
                    name=f"{cls.get('name', '').replace('/', '.')}.{name}",
                    line=int(line or 0),
                    complexity=missed_c + covered_c,
                    coverage=covered_i / (missed_i + covered_i),
                )
            )
    return result


def parse(path: str) -> ET.Element:
    parser = ET.XMLParser()
    # JaCoCo reports have a DOCTYPE line. ElementTree does not load external entities.
    return ET.parse(path, parser=parser).getroot()


def main(argv: list[str]) -> int:
    args = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    args.add_argument("reports", nargs="+", help="JaCoCo XML report files")
    args.add_argument("--threshold", type=float, default=4.0)
    opts = args.parse_args(argv)
    try:
        units = [u for report in opts.reports for u in units_of(parse(report))]
    except (OSError, ET.ParseError) as cause:
        print(f"crap: cannot read the report: {cause}", file=sys.stderr)
        return 2
    if not units:
        print("crap: the report has no units. Check that the tests ran.", file=sys.stderr)
        return 2
    failing = sorted((u for u in units if u.crap >= opts.threshold), key=lambda u: -u.crap)
    print(f"crap: {len(units)} units, threshold {opts.threshold:g}, {len(failing)} at or above.")
    for u in failing:
        print(f"  CRAP {u.crap:6.2f}  cc {u.complexity:3d}  cov {u.coverage:6.1%}  {u.name} (line {u.line})")
    return 1 if failing else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
