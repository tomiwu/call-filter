#!/usr/bin/env bash
# CI job "crap": JaCoCo coverage, then fail if one unit has CRAP >= 4.
set -euo pipefail
cd "$(dirname "$0")/../.."
./gradlew --no-daemon :core:test :core:jacocoTestReport
python3 scripts/crap_gate.py --threshold 4 core/build/reports/jacoco/test/jacocoTestReport.xml
