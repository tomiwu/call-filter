#!/bin/bash
# One command for the Mac: cold start, all E2E rows, one pass/fail table (docs/E2E.md, issue #108).
# Usage: scripts/e2e/mac-run.sh [--apk PATH | --ref REF] [ROW...]
#   --apk PATH   a debug APK of :phone (with the Vosk model).
#   --ref REF    the APK of the latest green release-apk.yml run of the branch or tag REF (needs gh, logged in). That
#                workflow adds the Vosk model. The CI workflow does not, so its APK is not used.
#   Neither      build it with ./gradlew :phone:assembleDebug (needs a JDK).
#   The run stops with exit code 2 when the APK has no assets/vosk-model-small-pl-0.22 (every row that listens would fail).
#   ROW...       only these rows (names from scenarios.tsv and scenarios-ui.tsv). Default: all rows.
# Steps: 1 check the host, 2 get the APK, 3 start the emulator, 4 run the seam rows (run.sh), restart the emulator, run the
#   real microphone rows (E2E_MIC=blackhole, through mic/blackhole-run.sh; the uplink check of #104 runs in them), 5 write
#   summary.md (also in the output folder) and print it, 6 restore the default input and stop the emulator.
# Exit code: 0 all rows pass. 1 a row fails (or the echo guard, or the time budget). 2 the host, the APK or the arguments are wrong.
# Output: scripts/e2e/out/mac-<time>/ with summary.md, results.tsv, seam/ and mic/ (the folders of run.sh), seam.log, mic.log.
# Env: ADB, CFAUDIO, BLACKHOLE_NAME, ANDROID_HOME, EMU_AVD (default callfilter36), ANDROID_SERIAL (emulator-NNNN, default
#   emulator-5554), E2E_OUT, E2E_BUDGET_S (default 1800). Seams for scripts/test_e2e_mac.py: EMU_START, RUN_SH, BLACKHOLE_RUN,
#   EMULATOR_BIN, GH, GRADLEW, E2E_STOP_WAIT.
set -u
HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
SDK="${ANDROID_HOME:-$HOME/Android/sdk}"
if [ -z "${ADB:-}" ]; then
  if command -v adb >/dev/null 2>&1; then ADB=adb; else ADB="$SDK/platform-tools/adb"; fi
fi
export ADB
AVD="${EMU_AVD:-callfilter36}"
EMULATOR_BIN="${EMULATOR_BIN:-$SDK/emulator/emulator}"
CFAUDIO="${CFAUDIO:-$HERE/mic/.build/cfaudio}"; export CFAUDIO
BLACKHOLE_NAME="${BLACKHOLE_NAME:-BlackHole 2ch}"; export BLACKHOLE_NAME
EMU_START="${EMU_START:-$HERE/emu-start.sh}"; export EMU_START
RUN_SH="${RUN_SH:-$HERE/run.sh}"
BLACKHOLE_RUN="${BLACKHOLE_RUN:-$HERE/mic/blackhole-run.sh}"
GH="${GH:-gh}"
GRADLEW="${GRADLEW:-$ROOT/gradlew}"
BUDGET="${E2E_BUDGET_S:-1800}"
ANDROID_SERIAL="${ANDROID_SERIAL:-emulator-5554}"; export ANDROID_SERIAL
case "$ANDROID_SERIAL" in emulator-[0-9]*) ;; *) echo "E2E: refusing target '$ANDROID_SERIAL': only emulator-NNNN is allowed." >&2; exit 2 ;; esac

log() { echo "$(date +%H:%M:%S) mac-run: $*"; }
die() { echo "mac-run: $*" >&2; exit 2; }
usage() { sed -n '2,/^set -u/p' "$0" | sed '$d' | sed 's/^# \{0,1\}//' >&2; exit 2; }

APK=""; REF=""; ROWS=()
while [ $# -gt 0 ]; do
  case "$1" in
    --apk) [ $# -ge 2 ] || usage; APK="$2"; shift 2 ;;
    --ref) [ $# -ge 2 ] || usage; REF="$2"; shift 2 ;;
    -h|--help) usage ;;
    -*) echo "mac-run: unknown option $1" >&2; usage ;;
    *) ROWS+=("$1"); shift ;;
  esac
done
[ -z "$APK" ] || [ -z "$REF" ] || die "use --apk or --ref, not both."
[ -z "$APK" ] || case "$APK" in *.apk) [ -f "$APK" ] || die "APK not found: $APK" ;; *) die "--apk needs a file that ends in .apk: $APK" ;; esac

# --- 1. The host ---
MISSING=()
need() { MISSING+=("$1"); }
check_host() {
  command -v python3 >/dev/null 2>&1 || need "python3: install Python 3."
  command -v "$ADB" >/dev/null 2>&1 || [ -x "$ADB" ] || need "adb: install the Android platform-tools (ANDROID_HOME=$SDK) or set ADB."
  if [ -x "$EMULATOR_BIN" ]; then
    "$EMULATOR_BIN" -list-avds 2>/dev/null | tr -d '\r' | grep -qx "$AVD" \
      || need "AVD $AVD: create it (docs/E2E.md, 'Set up a host')."
  else
    need "emulator: $EMULATOR_BIN is not an executable. Install the Android emulator (docs/E2E.md, 'Set up a host')."
  fi
  if [ ! -x "$CFAUDIO" ]; then
    need "cfaudio: $CFAUDIO is missing. Run scripts/e2e/mic/install-blackhole.sh."
  else
    local hole; hole="$("$CFAUDIO" list 2>/dev/null | awk -F'\t' -v n="$BLACKHOLE_NAME" '$2 == n { print $1; exit }')"
    if [ -z "$hole" ]; then need "$BLACKHOLE_NAME: the audio driver is missing. Run scripts/e2e/mic/install-blackhole.sh."
    elif [ "$("$CFAUDIO" get 2>/dev/null)" = "$hole" ]; then
      need "default input: it is already $BLACKHOLE_NAME (an earlier run stopped). Set your normal input in System Settings > Sound."
    fi
  fi
  [ -z "$REF" ] || command -v "$GH" >/dev/null 2>&1 || need "gh: --ref needs the GitHub CLI, logged in (gh auth login)."
  [ -n "$APK$REF" ] || command -v java >/dev/null 2>&1 || [ -n "${JAVA_HOME:-}" ] \
    || need "APK: give --apk PATH or --ref REF, or install a JDK to build it."
  [ ${#MISSING[@]} -eq 0 ] && return 0
  echo "mac-run: the host is not ready. Missing:" >&2
  printf '  - %s\n' "${MISSING[@]}" >&2
  return 1
}
check_host || exit 2

# --- 6. Cleanup: always restore the default input, stop the emulator, stop the child ---
RUN_DIR="${E2E_OUT:-$HERE/out}/mac-$(date +%Y%m%d-%H%M%S)"; mkdir -p "$RUN_DIR"
SAVED_INPUT="$("$CFAUDIO" get 2>/dev/null)"
CHILD=""
cleanup() {
  trap - EXIT INT TERM HUP
  if [ -n "$CHILD" ] && kill -0 "$CHILD" 2>/dev/null; then kill "$CHILD" 2>/dev/null; wait "$CHILD" 2>/dev/null; fi
  if [ -n "$SAVED_INPUT" ] && [ "$("$CFAUDIO" get 2>/dev/null)" != "$SAVED_INPUT" ]; then
    "$CFAUDIO" set "$SAVED_INPUT" >/dev/null 2>&1 \
      && log "default input restored" \
      || echo "mac-run: WARNING: could not restore the default input '$SAVED_INPUT'. Set it in System Settings > Sound." >&2
  fi
  "$ADB" emu kill >/dev/null 2>&1 </dev/null
  local end=$((SECONDS + ${E2E_STOP_WAIT:-15}))
  while "$ADB" devices 2>/dev/null </dev/null | grep -q "^$ANDROID_SERIAL"; do
    [ $SECONDS -ge $end ] && break; sleep 1
  done
  log "emulator stopped"
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
trap 'exit 129' HUP

START=$SECONDS

# --- 2. The APK ---
apk_from_ci() { # ref dir: the APK of the latest green release-apk.yml run of the ref (that workflow adds the Vosk model)
  local id
  id="$("$GH" run list --workflow release-apk.yml --branch "$1" --status success --limit 1 --json databaseId --jq '.[0].databaseId' 2>/dev/null)"
  if [ -z "$id" ] || [ "$id" = null ]; then
    echo "mac-run: no green release-apk.yml run for '$1'. The CI APK has no Vosk model. Start one: gh workflow run release-apk.yml --ref $1" >&2
    return 1
  fi
  mkdir -p "$2"
  "$GH" run download "$id" --name call-filter-smoke-apk --dir "$2" >/dev/null 2>&1 || { echo "mac-run: cannot download the APK of release-apk.yml run $id." >&2; return 1; }
  ls "$2"/*.apk 2>/dev/null | head -1
}
apk_from_gradle() {
  (cd "$ROOT" && "$GRADLEW" :phone:assembleDebug) >&2 || return 1
  ls "$ROOT"/phone/build/outputs/apk/debug/*.apk 2>/dev/null | head -1
}
if [ -n "$APK" ]; then log "APK: $APK"
elif [ -n "$REF" ]; then
  log "APK: release-apk.yml run of $REF (has the Vosk model)"
  APK="$(apk_from_ci "$REF" "$RUN_DIR/apk")" || exit 2
else
  log "APK: build with gradle"
  APK="$(apk_from_gradle)" || exit 2
fi
[ -n "$APK" ] && [ -f "$APK" ] || die "no APK found."
python3 -I "$HERE/mac.py" apk-model "$APK" \
  || die "the APK has no assets/vosk-model-small-pl-0.22, so every row that listens would fail with FileNotFoundException: $APK
  Run python3 scripts/vosk_model.py before the build, or use --ref with a release-apk.yml run, or --apk with an APK that has the model."

# --- 3 and 4. The seam rows, then the real microphone rows ---
# The folder that run.sh made for a phase (E2E_OUT/<time>/), with a trailing slash. A phase that never started has none.
phase_dir() { ls -d "$RUN_DIR/$1"/*/ 2>/dev/null | head -1 | grep . || echo "$RUN_DIR/$1/none/"; }
run_phase() { # name log_file command...: the output goes to the screen and to the log file
  local name="$1" file="$2"; shift 2
  "$@" 2>&1 | tee "$file"
  return "${PIPESTATUS[0]}"
}

log "start the emulator (seam run)"
"$EMU_START" "$AVD" || die "the emulator did not start."
log "seam rows"
E2E_OUT="$RUN_DIR/seam" run_phase seam "$RUN_DIR/seam.log" "$RUN_SH" "$APK" ${ROWS[@]+"${ROWS[@]}"}
SEAM_CODE=$?

MIC_ROWS=()
while IFS= read -r name; do [ -n "$name" ] && MIC_ROWS+=("$name"); done \
  < <(python3 -I "$HERE/mac.py" mic-rows "$HERE/scenarios.tsv" "$HERE/uplink.tsv" ${ROWS[@]+"${ROWS[@]}"})
PHASES=("seam=$(phase_dir seam)results.tsv:$SEAM_CODE")
if [ ${#MIC_ROWS[@]} -gt 0 ]; then
  log "restart the emulator with BlackHole as the input; real microphone rows: ${MIC_ROWS[*]}"
  E2E_MIC=blackhole E2E_OUT="$RUN_DIR/mic" run_phase mic "$RUN_DIR/mic.log" "$BLACKHOLE_RUN" "$RUN_SH" "$APK" "${MIC_ROWS[@]}"
  MIC_CODE=$?
  PHASES+=("mic=$(phase_dir mic)results.tsv:$MIC_CODE")
fi

# --- 5. The table ---
ELAPSED=$((SECONDS - START))
python3 -I "$HERE/mac.py" merge --uplink "$HERE/uplink.tsv" --select "${ROWS[*]:-}" --budget "$BUDGET" --elapsed "$ELAPSED" "${PHASES[@]}" > "$RUN_DIR/results.tsv"
python3 -I "$HERE/ui.py" summary "$RUN_DIR/results.tsv" > "$RUN_DIR/summary.md"
echo; cat "$RUN_DIR/summary.md"; echo "total: ${ELAPSED} s"; echo "summary: $RUN_DIR/summary.md"
python3 -I "$HERE/mac.py" failed "$RUN_DIR/results.tsv"
code=$?
exit "$code"
