#!/bin/bash
# Uplink check of the E2E harness (see docs/E2E.md, "Uplink check").
# It samples the Telecom audio state of the emulator while one scenario runs. The state has the mute flag
# (isMuted) and the audio route. A phase with a wrong value fails the scenario.
#
#   uplink-check.sh start RAW                      start the poller in the background, write the samples to RAW
#   uplink-check.sh stop RAW                       stop that poller
#   uplink-check.sh verdict RAW LOG PHASES TIMELINE [heard]
#                                                  compare RAW with the expected values of each phase (uplink-phases.tsv).
#                                                  Print "ok", or the first wrong phase and its time. Exit 1 on a wrong phase.
#                                                  TIMELINE gets one row per phase. LOG has the CallFilter and Telecom updateCallAudioState lines of `logcat -d -v epoch`.
#
# A sample has the device time, the lines of `dumpsys telecom` with "isMuted:" (the Android 16 emulator has none: the
# verdict then reads the Telecom and app lines of the log) and the telephony call state.
# It holds no audio, no transcript and no phone number. A sample takes one adb call, so the real period is
# the sleep of E2E_UPLINK_INTERVAL (default 0.2 s) plus the time of that call.
# Target: one emulator only (see target.sh).
set -u
HERE="$(cd "$(dirname "$0")" && pwd)"
ADB="${ADB:-adb}"
# shellcheck source=target.sh
. "$HERE/target.sh"
INTERVAL="${E2E_UPLINK_INTERVAL:-0.2}"
# The device runs this text: time, the audio state lines, the call state of the first SIM slot.
DEVICE_SAMPLE='echo T $(date +%s.%N); dumpsys telecom | grep "isMuted:" | head -5; dumpsys telephony.registry | grep -m1 mCallState'

usage() { sed -n '2,/^set -u/p' "$0" | sed '$d' | sed 's/^# \{0,1\}//' >&2; exit 2; }

case "${1:-}" in
  sample) # internal: the loop of the background poller
    [ $# -eq 2 ] || usage
    while :; do
      "$ADB" shell "$DEVICE_SAMPLE" </dev/null 2>/dev/null | tr -d '\r' >> "$2"
      sleep "$INTERVAL"
    done ;;
  start)
    [ $# -eq 2 ] || usage
    : > "$2"
    "$0" sample "$2" </dev/null >/dev/null 2>&1 &
    echo $! > "$2.pid" ;;
  stop)
    [ $# -eq 2 ] || usage
    pid="$(cat "$2.pid" 2>/dev/null)"
    if [ -n "$pid" ]; then
      pkill -P "$pid" 2>/dev/null
      kill "$pid" 2>/dev/null
      wait "$pid" 2>/dev/null
    fi
    rm -f "$2.pid"
    exit 0 ;;
  verdict)
    [ $# -ge 5 ] || usage
    python3 -I "$HERE/uplink.py" verdict "$2" "$3" "$4" "$HERE/uplink-phases.tsv" "$5" "${@:6}" ;;
  *) usage ;;
esac
