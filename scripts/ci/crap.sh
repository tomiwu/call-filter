#!/usr/bin/env bash
# CI job "crap": JaCoCo coverage, then fail if one unit has CRAP >= 4.
# Scope: :core, and :screening when the module exists and SKIP_ANDROID is not set (it needs the Android SDK).
# phone/ is upstream code and has no CRAP check.
# A :screening module must apply the same JaCoCo setup as core/build.gradle.kts (XML report on).
set -euo pipefail
cd "$(dirname "$0")/../.."
modules=(core)
if [[ -f screening/build.gradle.kts && "${SKIP_ANDROID:-0}" != "1" ]]; then
  modules+=(screening)
fi
tasks=()
reports=()
for module in "${modules[@]}"; do
  tasks+=(":$module:test" ":$module:jacocoTestReport")
  reports+=("$module/build/reports/jacoco/test/jacocoTestReport.xml")
done
./gradlew --no-daemon "${tasks[@]}"
python3 scripts/crap_gate.py --threshold 4 "${reports[@]}"
