#!/bin/bash
# End-to-end scenarios of the :phone app on a running emulator (see docs/E2E.md).
# Usage: scripts/e2e/run.sh [APK] [SCENARIO_NAME...]
#   APK: a path that ends in .apk. Default: phone/build/outputs/apk/debug/*.apk. E2E_SKIP_INSTALL=1 skips the install.
#   Rows: scenarios.tsv (incoming calls) and scenarios-ui.tsv (dial pad, in-call screen, call list).
# Output: scripts/e2e/out/<time>/ with one log per row, results.tsv and summary.md. A row with an uplink check
#   (uplink.tsv) also has <row>.uplink.raw (samples) and <row>.uplink.tsv (phase timeline). A wrong phase fails the row. Exit code 1 on any failure.
# E2E_MIC=blackhole: the real microphone path (docs/E2E.md, issue #107). The harness pushes no before.pcm / after.pcm. It plays
#   <row>.before.wav into BlackHole 2ch when the log shows "mic-timing: microphone open", and <row>.after.wav 0.3 s after
#   "stt: model loaded and microphone open". Run it through scripts/e2e/mic/blackhole-run.sh. The row result also has the
#   peak, the zero reads and the transcript. A row with a WAV whose capture has only zero reads is "no-audio" (one retry).
# Target: one emulator only (ANDROID_SERIAL=emulator-NNNN, or exactly one online emulator); real devices are refused.
# Needs: adb (ADB env or on PATH), a booted emulator from an AOSP userdebug image, python3.
set -u
HERE="$(cd "$(dirname "$0")" && pwd)"
ADB="${ADB:-adb}"
# shellcheck source=target.sh
. "$HERE/target.sh"
MIC="${E2E_MIC:-}"
CFAUDIO="${CFAUDIO:-$HERE/mic/.build/cfaudio}"
BLACKHOLE_NAME="${BLACKHOLE_NAME:-BlackHole 2ch}"
case "$MIC" in
  "") ;;
  blackhole)
    [ -x "$CFAUDIO" ] || { echo "E2E: cfaudio helper missing: $CFAUDIO. Run scripts/e2e/mic/install-blackhole.sh first." >&2; exit 2; }
    # The emulator reads the default input. Never let it read a real microphone.
    hole="$("$CFAUDIO" list | awk -F'\t' -v n="$BLACKHOLE_NAME" '$2 == n { print $1; exit }')"
    [ -n "$hole" ] && [ "$("$CFAUDIO" get)" = "$hole" ] \
      || { echo "E2E: E2E_MIC=blackhole needs '$BLACKHOLE_NAME' as the default input. Run this script through scripts/e2e/mic/blackhole-run.sh." >&2; exit 2; } ;;
  *) echo "E2E: E2E_MIC=$MIC is not supported. Use E2E_MIC=blackhole or leave it unset." >&2; exit 2 ;;
esac
PKG=io.github.tomiwu.callfilter.debug
SERVICE=io.github.tomiwu.callfilter.app.dialer.CallAudioAccessibilityService
PROVIDER="content://$PKG.calllog/entries"
APK=""; case "${1:-}" in *.apk) APK="$1"; shift ;; esac
if [ -z "$APK" ] && [ "${E2E_SKIP_INSTALL:-0}" != 1 ]; then
  APK="$(ls "$HERE"/../../phone/build/outputs/apk/debug/*.apk 2>/dev/null | head -1)"
fi
ONLY=" $* "
# E2E_OUT, E2E_FIXTURES, E2E_SETTLE (seconds to wait after a row) and E2E_NOTE_WAIT (seconds to wait for a note), E2E_DIAL_WAIT and E2E_DIAL_RETRY_WAIT (seconds to wait for the outbound call after the first and the second tap) are seams for scripts/test_e2e_run.py. Leave them unset.
OUT="${E2E_OUT:-$HERE/out}/$(date +%Y%m%d-%H%M%S)"; mkdir -p "$OUT"
FIX="${E2E_FIXTURES:-$HERE/fixtures}"
SETTLE="${E2E_SETTLE:-3}"
NOTE_WAIT="${E2E_NOTE_WAIT:-20}"
UIPY="$HERE/ui.py"
UIDUMP="$OUT/ui.xml"
[ -f "$FIX/greeting.wav" ] || python3 "$HERE/make_fixtures.py" || { echo "E2E: no fixtures" >&2; exit 1; }

adbs() { "$ADB" shell "$@" </dev/null | tr -d '\r'; }
log() { echo "$(date +%H:%M:%S) $*"; }
ui() { python3 -I "$UIPY" "$@"; }

"$ADB" wait-for-device
"$ADB" root >/dev/null 2>&1; sleep 2; "$ADB" wait-for-device
# Install the APK. Keep the full adb output: the last line alone can be empty. `install_out` has the output of the last try.
install_apk() {
  install_out="$("$ADB" install -r -g "$APK" 2>&1 </dev/null | tr -d '\r')"
  [ "$(printf '%s\n' "$install_out" | grep . | tail -1)" = Success ]
}
if [ -n "$APK" ]; then
  if ! install_apk; then
    # A debug build from CI and a local debug build have different signatures. target.sh allows an emulator only, so
    # it is safe to remove the old debug app (its data too: run.sh sets the role, the permissions and the contact again).
    if printf '%s\n' "$install_out" | grep -q INSTALL_FAILED_UPDATE_INCOMPATIBLE; then
      log "install failed: the signature of $PKG on the emulator is different. Output:"; printf '%s\n' "$install_out"
      log "uninstall the old $PKG from $ANDROID_SERIAL and install again"
      "$ADB" uninstall "$PKG" </dev/null 2>&1 | tr -d '\r'
      install_apk
    fi
  fi
  log "install: $(printf '%s\n' "$install_out" | grep . | tail -1)"
  if [ "$(printf '%s\n' "$install_out" | grep . | tail -1)" != Success ]; then
    echo "E2E: install failed: $APK. Full adb output:" >&2
    printf '%s\n' "$install_out" >&2
    exit 1
  fi
fi
adbs pm path $PKG | grep -q package: || { echo "E2E: $PKG is not installed; build :phone:assembleDebug" >&2; exit 1; }

put_file() { # local_file app_relative_path
  "$ADB" push "$1" /data/local/tmp/e2e.bin >/dev/null </dev/null
  adbs "run-as $PKG sh -c 'mkdir -p \$(dirname $2) && cp /data/local/tmp/e2e.bin $2'"
}
rm_file() { adbs "run-as $PKG rm -f $1"; }

# The first-run help screen would cover the call list. Mark it as shown before the app starts.
printf '%s\n' "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>" \
  '<map><boolean name="first_run_shown" value="true" /></map>' > "$OUT/setup-prefs.xml"
put_file "$OUT/setup-prefs.xml" shared_prefs/call_filter_setup.xml

adbs cmd role add-role-holder android.app.role.DIALER $PKG 0
adbs settings put secure enabled_accessibility_services $PKG/$SERVICE
adbs settings put secure accessibility_enabled 1
adbs pm grant $PKG android.permission.RECORD_AUDIO; adbs pm grant $PKG android.permission.READ_CONTACTS
holder="$(adbs cmd role get-role-holders android.app.role.DIALER)"
log "dialer=$holder"
[ "$holder" = "$PKG" ] || { echo "E2E: $PKG did not get the Phone app role" >&2; exit 1; }

contact_exists() { adbs content query --uri content://com.android.contacts/data/phones --projection data1 | grep -q -- "$1"; }
add_contact() {
  contact_exists "$1" && return
  adbs content insert --uri content://com.android.contacts/raw_contacts --bind account_name:s:e2e --bind account_type:s:e2e
  local id; id=$(adbs content query --uri content://com.android.contacts/raw_contacts --projection _id --where "account_name=\'e2e\'" | sed -n 's/.*_id=\([0-9]*\).*/\1/p' | tail -1)
  adbs content insert --uri content://com.android.contacts/data --bind raw_contact_id:i:$id \
    --bind mimetype:s:vnd.android.cursor.item/name --bind data1:s:E2E_Contact
  adbs content insert --uri content://com.android.contacts/data --bind raw_contact_id:i:$id \
    --bind mimetype:s:vnd.android.cursor.item/phone_v2 --bind data1:s:$1 --bind data2:i:2
}

# Telephony call state: 0 idle, 1 ringing, 2 off hook (answered).
call_state() { adbs dumpsys telephony.registry | sed -n 's/.*mCallState=\([0-9]\).*/\1/p' | head -1; }

# Ringtone players that are started now. Telecom or the app would show one here (usage NOTIFICATION_RINGTONE).
ringtone_players() { adbs dumpsys audio | grep -c 'state:started.*USAGE_NOTIFICATION_RINGTONE'; }

wait_log() { # pattern seconds
  local end=$((SECONDS + $2))
  while [ $SECONDS -lt $end ]; do
    "$ADB" logcat -d -s CallFilter:V </dev/null | grep -qE "$1" && return 0
    sleep 0.5
  done
  return 1
}

# The calls of the emulator modem: lines with "inbound" or "outbound".
gsm_calls() { "$ADB" emu gsm list </dev/null 2>/dev/null | tr -d '\r' | grep -E 'inbound|outbound'; }
gsm_wait() { # present|gone pattern seconds
  local end=$((SECONDS + $3))
  while :; do
    if gsm_calls | grep -q "$2"; then [ "$1" = present ] && return 0; else [ "$1" = gone ] && return 0; fi
    [ $SECONDS -ge $end ] && return 1
    sleep 1
  done
}
idle_wait() { # seconds: wait until the telephony state is idle
  local end=$((SECONDS + $1))
  while [ "$(call_state)" != 0 ]; do [ $SECONDS -ge $end ] && return 1; sleep 1; done
}

# --- UI helpers: uiautomator dump, tap by resource id. Parsing is in ui.py. ---
ui_dump() { # file: the dump can fail while the screen moves, so try 3 times
  local i
  for i in 1 2 3; do
    adbs uiautomator dump /data/local/tmp/e2e-ui.xml >/dev/null 2>&1
    "$ADB" exec-out cat /data/local/tmp/e2e-ui.xml </dev/null > "$1" 2>/dev/null
    grep -q "<hierarchy" "$1" && return 0
    sleep 1
  done
  return 1
}
ui_wait() { # seconds command arg...: wait until "ui.py command DUMP arg..." succeeds; the dump stays in $UIDUMP
  local end=$((SECONDS + $1)); shift
  local cmd="$1"; shift
  while :; do
    ui_dump "$UIDUMP" && ui "$cmd" "$UIDUMP" "$@" >/dev/null && return 0
    [ $SECONDS -ge $end ] && return 1
    sleep 1
  done
}
ui_tap() { # resource_id seconds
  ui_wait "$2" point "$1" || return 1
  local xy; xy="$(ui point "$UIDUMP" "$1")"
  adbs input tap $xy
}

# --- Call list helpers: the debug provider of the app. ---
provider_rows() { "$ADB" shell content query --uri "$PROVIDER" </dev/null 2>/dev/null | tr -d '\r' > "$OUT/rows.txt"; ui rows "$OUT/rows.txt" "$1"; }
rows_wait() { # number seconds: wait for the first row of the number; the rows stay in ROWS
  local end=$((SECONDS + $2))
  while :; do
    ROWS="$(provider_rows "$1")"
    [ -n "$ROWS" ] && return 0
    [ $SECONDS -ge $end ] && return 1
    sleep 1
  done
}
# The provider rows of ROWS on one line, with no tab: a result cell must not break the TSV.
flat_rows() { printf '%s' "$ROWS" | tr '\t\n' ' ;'; }
clear_call_log() { adbs content delete --uri content://call_log/calls >/dev/null; }

# The ring delay ("Answer after") in seconds. The debug provider stores it and answers with the stored value.
# The rows of scenarios.tsv run with 0, so the filter answers at once as before.
set_delay() { # seconds
  local reply
  reply="$("$ADB" shell content call --uri "$PROVIDER" --method answer_delay --arg "$1" </dev/null 2>&1 | tr -d '\r')"
  case "$reply" in *"answer_delay_s=$1"*) return 0 ;; esac
  log "ring delay not set to $1: $reply"; return 1
}

set_ring_time() { # seconds: how long the phone rings for the owner after a pass (debug provider)
  local reply
  reply="$("$ADB" shell content call --uri "$PROVIDER" --method ring_time --arg "$1" </dev/null 2>&1 | tr -d '\r')"
  case "$reply" in *"ring_time_s=$1"*) return 0 ;; esac
  log "ring time not set to $1: $reply"; return 1
}

# --- Real microphone path (E2E_MIC=blackhole): play the caller WAV into BlackHole while the app listens. ---
FEEDERS=""
play_wav() { # file: the helper plays to the BlackHole output only and refuses any other device
  if [ -n "${E2E_MIC_VOLUME:-}" ]; then "$CFAUDIO" play-blackhole "$1" "$E2E_MIC_VOLUME"; else "$CFAUDIO" play-blackhole "$1"; fi
}
feed_part() { # name part pattern delay_seconds: when the log shows the pattern, play <name>.<part>.wav
  [ -f "$FIX/$1.$2.wav" ] || return 0
  (
    wait_log "$3" 60 || exit 0
    [ "$4" = 0 ] || sleep "$4"
    play_wav "$FIX/$1.$2.wav"
  ) >> "$OUT/$1.feed.log" 2>&1 </dev/null &
  FEEDERS="$FEEDERS $!"
}
feed_blackhole() { # name: start the two feeders. The log was cleared just before.
  [ "$MIC" = blackhole ] || return 0
  feed_part "$1" before "mic-timing: microphone open" 0
  feed_part "$1" after "stt: model loaded and microphone open" 0.3
}
stop_feeders() {
  local pid
  for pid in $FEEDERS; do
    pkill -P "$pid" 2>/dev/null; kill "$pid" 2>/dev/null; wait "$pid" 2>/dev/null; pkill -P "$pid" 2>/dev/null
  done
  FEEDERS=""
}
has_wav() { [ -f "$FIX/$1.before.wav" ] || [ -f "$FIX/$1.after.wav" ]; }

# --- Incoming call rows (scenarios.tsv) ---
# The first decision line of the screening engine. Not "ring: decision Silent": that line is about the ringer.
first_decision() { grep -oE 'screening: (decision [A-Za-z]+|stopped.*)' "$1" | head -1 | sed 's/^screening: //'; }
# The limit of the decision time in ms: from the final result (or the early partial result) to the action call.
# The log line is `timing: decision_ms=<n> early=<true|false> category=<name> p=<0.xx>`. It has no words. The S9 value comes from issue #15.
DECISION_MS_MAX="${E2E_DECISION_MS_MAX:-300}"
# "ok", or why the time is wrong: no-timing-line, slow-decision(<ms>ms). A row that never listened has no timing line (a robocall drop).
decision_ms_verdict() { # logfile
  local worst
  grep -q "stt: model loaded and microphone open" "$1" || { echo ok; return; }
  worst="$(grep -oE 'decision_ms=[0-9]+' "$1" | cut -d= -f2 | sort -n | tail -1)"
  if [ -z "$worst" ]; then echo no-timing-line
  elif [ "$worst" -gt "$DECISION_MS_MAX" ]; then echo "slow-decision(${worst}ms)"
  else echo ok; fi
}
check() { # name expect number
  local L="$OUT/$1.log" got verdict
  "$ADB" logcat -d -s CallFilter:V </dev/null > "$L"
  case "$2" in
    ring)
      # A contact call: the engine does not take it, the app does not answer, and the phone rings.
      if grep -q "answer:" "$L"; then got="answered"
      elif [ "$(call_state)" = 1 ] && grep -q "screening: decision Ring" "$L"; then got="ring"
      else got="no-ring(state $(call_state))"; fi ;;
    silent)
      # A screened call that the filter does not pass: the filter answers, the app plays no ringtone, and no ringtone player is active.
      # A passed call rings for the owner (issues #66, #67), so the row must use a dropped line.
      if ! grep -q "answer:" "$L"; then got="not-answered"
      elif [ "$(ringtone_players)" != 0 ]; then got="ringtone-playing"
      elif grep -q "ring: decision Silent" "$L"; then got="silent"
      else got="no-decision"; fi ;;
    not-answered)
      grep -q "greeting: not ready" "$L" && ! grep -q "answer:" "$L" && got="not-answered" || got="answered" ;;
    drop)
      grep -q "hang-up:" "$L" && got="drop" || got="no-drop($(first_decision "$L"))" ;;
    pass)
      if grep -q "screening: decision Pass" "$L" && [ "$(call_state)" = 2 ]; then got="pass"; else got="no-pass($(first_decision "$L"))"; fi ;;
    pass-word)
      if grep -q "screening: decision Pass" "$L" && grep -qiE 'stt: transcript:.*kurier' "$L" && [ "$(call_state)" = 2 ]; then got="pass-word"
      else got="no-pass-word($(first_decision "$L"))"; fi ;;
    pass-ask)
      # An unclear caller: the ask clip plays once (the uplink is live for it), then the call passes.
      if grep -q "screening: decision Pass" "$L" && grep -q "uplink: live for the ask clip" "$L" && [ "$(call_state)" = 2 ]; then got="pass-ask"
      else got="no-pass-ask($(first_decision "$L"))"; fi ;;
  esac
  # A right result with a wrong decision time is a failure (issue #64: at most 300 ms on the emulator).
  if [ "$got" = "$2" ]; then verdict="$(decision_ms_verdict "$L")"; [ "$verdict" = ok ] || got="$verdict"; fi
  echo "$got"
}

# Place the incoming call of a scenarios.tsv row and wait for the decision.
# It sets S_NUMBER and S_EXPECT. The call stays up: the caller must cancel it (cancel_call).
start_incoming() { # name
  local row name contact greeting before after lead
  row="$(awk -F'\t' -v n="$1" '$1 == n { print; exit }' "$HERE/scenarios.tsv")"
  [ -n "$row" ] || { log "no scenario named $1"; return 1; }
  IFS=$'\t' read -r name S_NUMBER contact greeting before after S_EXPECT lead <<< "$row"
  [ "$contact" = yes ] && add_contact "$S_NUMBER"
  if [ "$greeting" = yes ]; then put_file "$FIX/greeting.wav" files/greeting.wav; else rm_file files/greeting.wav; fi
  for part in before after; do
    if [ "$MIC" = blackhole ]; then rm_file files/e2e/$part.pcm  # the real microphone path: no PCM seam
    elif [ -f "$FIX/$name.$part.pcm" ]; then put_file "$FIX/$name.$part.pcm" files/e2e/$part.pcm; else rm_file files/e2e/$part.pcm; fi
  done
  # The ask clip (the extra clip of issue #65) is the invented test voice. Without the file the flow asks no second question.
  if [ -f "$FIX/ask_again.wav" ]; then put_file "$FIX/ask_again.wav" files/ask_again.wav; else rm_file files/ask_again.wav; fi
  set_delay 0 || return 1
  "$ADB" logcat -c </dev/null
  feed_blackhole "$name"
  "$ADB" emu gsm call "$S_NUMBER" >/dev/null </dev/null
  case "$S_EXPECT" in
    ring|not-answered) wait_log "screening: (decision|stopped)" 15; sleep 3 ;;
    *) wait_log "screening: (decision|stopped)" 60; sleep 2 ;;
  esac
}
cancel_call() { # number
  "$ADB" emu gsm cancel "$1" >/dev/null 2>&1 </dev/null
  adbs input keyevent KEYCODE_HOME
  sleep "$SETTLE"
}

# --- Uplink check (docs/E2E.md): the mute flag and the audio route of Telecom, sampled while a row runs. ---
UPLINK="$HERE/uplink-check.sh"
# A poller must not outlive the run (Ctrl-C, or a failed setup).
trap 'stop_feeders; for pidfile in "$OUT"/*.uplink.raw.pid; do [ -f "$pidfile" ] && "$UPLINK" stop "${pidfile%.pid}"; done' EXIT
# The phases of a row of scenarios.tsv (uplink.tsv), or nothing when the row has no uplink check.
uplink_phases() { awk -F'\t' -v n="$1" '$1 == n { print $2; exit }' "$HERE/uplink.tsv"; }
# "heard" when the caller says a phrase after the greeting: the muted app must still hear it.
uplink_heard() { awk -F'\t' -v n="$1" '$1 == n && $6 != "-" { print "heard"; exit }' "$HERE/scenarios.tsv"; }
uplink_verdict() { # name phases: stop the poller and print "ok" or the first wrong phase and its time
  "$UPLINK" stop "$OUT/$1.uplink.raw"
  # The lines of the app and the Telecom audio state lines (the emulator dump has no isMuted line, issue #116).
  # Only those lines go to the file: it holds no other text of the device log.
  "$ADB" logcat -d -v epoch </dev/null | grep -E 'CallFilter *:|updateCallAudioState' > "$OUT/$1.epoch.log" || true
  "$UPLINK" verdict "$OUT/$1.uplink.raw" "$OUT/$1.epoch.log" "$2" "$OUT/$1.uplink.tsv" $(uplink_heard "$1")
}

RESULTS="$OUT/results.tsv"; printf "scenario\tkind\texpect\tgot\tresult\tuplink\tseconds\tpeak\tzeroReads\ttranscript\n" > "$RESULTS"
fails=0; ran=0
record() { # name kind expect got start_seconds [uplink [peak zeroReads transcript]]: uplink is "-" (no check), "ok" or the first wrong phase
  local r=PASS up="${6:--}"
  [ "$4" = "$3" ] || r=FAIL
  case "$up" in -|ok) ;; *) r=FAIL; log "  uplink: $up" ;; esac
  [ "$r" = PASS ] || fails=$((fails + 1))
  ran=$((ran + 1))
  printf "%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s\n" "$1" "$2" "$3" "$4" "$r" "$up" "$((SECONDS - $5))" "${7:--}" "${8:--}" "${9:--}" >> "$RESULTS"
  [ -f "$UIDUMP" ] && mv "$UIDUMP" "$OUT/$1.ui.xml"
  log "  -> $r ($4)"
  [ "${7:--}" = - ] || log "  capture: peak=$7 zeroReads=$8 transcript: \"$9\""
}
selected() { [[ "$ONLY" == "  " || "$ONLY" == *" $1 "* ]]; }

# --- Rows of scenarios.tsv ---
# One try of a row. It sets GOT, UP (uplink verdict), PEAK, ZERO, HEARD and NO_AUDIO. The call stays up: the caller cancels it.
incoming_try() { # name expect number
  local phases reads
  phases="$(uplink_phases "$1")"
  [ -n "$phases" ] && "$UPLINK" start "$OUT/$1.uplink.raw"
  start_incoming "$1"
  GOT="$(check "$1" "$2" "$3")"
  UP="-"; [ -n "$phases" ] && UP="$(uplink_verdict "$1" "$phases")"
  stop_feeders
  IFS=$'\t' read -r reads ZERO PEAK HEARD < <(ui capture "$OUT/$1.log")
  NO_AUDIO=0
  # Only a row that plays a WAV can lose it. A silent caller has only zero reads by design.
  if [ "$MIC" = blackhole ] && has_wav "$1" && [ "$reads" != - ] && [ "$reads" = "$ZERO" ]; then NO_AUDIO=1; fi
}

while IFS=$'\t' read -r -u 3 name number _contact _greeting _before _after expect _lead; do
  [[ -z "$name" || "$name" == \#* ]] && continue
  selected "$name" || continue
  log "scenario $name ($expect)"
  t0=$SECONDS
  incoming_try "$name" "$expect" "$number"
  if [ "$NO_AUDIO" = 1 ]; then
    # The caller WAV did not reach the app (issue #107). The result of this try says nothing: try once more.
    log "  no-audio: every read was zero. Try again once."
    mv "$OUT/$name.log" "$OUT/$name.attempt1.log"
    cancel_call "$number"
    incoming_try "$name" "$expect" "$number"
    [ "$NO_AUDIO" = 1 ] && GOT="no-audio"
  fi
  record "$name" incoming "$expect" "$GOT" $t0 "$UP" "$PEAK" "$ZERO" "$HEARD"
  cancel_call "$number"
done 3< "$HERE/scenarios.tsv"

# --- Rows of scenarios-ui.tsv. Each kind is one function that sets GOT. ---
GOT=""

# The wait for the outbound call. Each poll adds the raw `adb emu gsm list` answer to dial_out.gsm.txt, so a call that
# starts and ends at once still shows in the evidence.
dial_wait_outbound() { # seconds
  local end=$((SECONDS + $1)) snap
  while :; do
    snap="$("$ADB" emu gsm list </dev/null 2>&1 | tr -d '\r')"
    { date +%H:%M:%S; printf '%s\n' "$snap"; } >> "$OUT/dial_out.gsm.txt"
    printf '%s\n' "$snap" | grep -q outbound && return 0
    [ $SECONDS -ge $end ] && return 1
    sleep 0.5
  done
}

# Why no outbound call came (issue #135): "pad-still-open" (the tap did nothing or the call failed at once) or "pad-closed".
# The UI dump after the wait stays in dial_out.ui-after-tap.xml.
dial_pad_hint() { # number
  ui_dump "$OUT/dial_out.ui-after-tap.xml" || { echo no-ui; return; }
  if ui digits "$OUT/dial_out.ui-after-tap.xml" "$1" >/dev/null; then echo pad-still-open; else echo pad-closed; fi
}

# The evidence of the row, saved on every result: the full device log (all tags), the Telecom state, and the modem samples.
# A later failure shows its cause in these files. The emulator holds no personal data and the number is invented.
dial_out_evidence() {
  "$ADB" logcat -d -v threadtime </dev/null > "$OUT/dial_out.logcat.txt" 2>&1
  adbs dumpsys telecom > "$OUT/dial_out.telecom.txt" 2>&1
}

# Open the dial pad with a number, tap the call button, find the outbound call, end it from the in-call screen.
# An outgoing call is never screened: no answer, no greeting, no note.
# When no call starts, the tap may have been lost: tap once more if the pad is still open. Wait 20 s in all (8 s, then 12 s).
dial_out_steps() { # number
  local hint
  clear_call_log
  adbs input keyevent KEYCODE_HOME
  "$ADB" logcat -c </dev/null
  : > "$OUT/dial_out.gsm.txt"
  adbs am start -p $PKG -a android.intent.action.DIAL -d "tel:$1" >/dev/null
  ui_wait 15 digits "$1" || { GOT="pad-no-number"; return; }
  ui_tap dialpad_call_button 10 || { GOT="no-call-button"; return; }
  if ! dial_wait_outbound "${E2E_DIAL_WAIT:-8}"; then
    hint="$(dial_pad_hint "$1")"
    if [ "$hint" = pad-still-open ]; then
      log "  no outbound call and the dial pad is open: tap again"
      ui_tap dialpad_call_button 10 || { GOT="no-call-button"; return; }
    fi
    dial_wait_outbound "${E2E_DIAL_RETRY_WAIT:-12}" || { GOT="no-outbound-call($hint)"; return; }
  fi
  ui_tap call_end 15 || { GOT="no-end-button"; return; }
  gsm_wait gone outbound 15 || { GOT="call-not-ended"; return; }
  "$ADB" logcat -d -s CallFilter:V </dev/null > "$OUT/dial_out.log"
  grep -qE "screening: started|answer:|greeting: playing" "$OUT/dial_out.log" && { GOT="outgoing-screened"; return; }
  rows_wait "$1" 15 || { GOT="no-log-row"; return; }
  [ "$ROWS" = "$(printf 'outgoing\t')" ] || { GOT="bad-log-row($(flat_rows))"; return; }
  GOT="outgoing-unscreened"
}
kind_dial_out() { # number
  dial_out_steps "$1"
  dial_out_evidence
}

# Run the base scenario, check its own result, and keep the call up. It sets S_NUMBER or GOT.
base_call() { # base
  start_incoming "$1" || { GOT="no-base"; return 1; }
  local got; got="$(check "$1" "$S_EXPECT" "$S_NUMBER")"
  [ "$got" = "$S_EXPECT" ] || { GOT="base-$1:$got"; return 1; }
}

# The in-call activity of the app. `dumpsys activity top` names the activity that is on top.
INCALL_ACTIVITY=org.fossify.phone.activities.CallActivity
incall_on_top() { adbs dumpsys activity top | grep -q "ACTIVITY .*$INCALL_ACTIVITY"; }
incall_wait() { # seconds
  local end=$((SECONDS + $1))
  while ! incall_on_top; do [ $SECONDS -ge $end ] && return 1; sleep 0.5; done
}
# Wait for the in-call screen. When it is not on top (the answer came first, issue #108), open it with an intent.
incall_front() {
  incall_wait "${E2E_INCALL_WAIT:-6}" && return 0
  log "in-call screen is not on top: open it with an intent"
  adbs am start -n "$PKG/$INCALL_ACTIVITY" >/dev/null
  incall_wait 10
}

# After a pass the phone rings for the owner (the caller hears nothing). Nobody answers: the ring time ends, the
# log has "pass: timeout" and the call ends. The answer and the decline need a person: see the S9 check (#15).
kind_ring_timeout() { # base ring_seconds
  set_ring_time "$2" || { GOT="no-ring-time"; return; }
  base_call "$1" || return
  wait_log "pass: ringing" 20 || { GOT="no-ring"; return; }
  wait_log "pass: timeout" $(($2 + 15)) || { GOT="no-timeout"; return; }
  gsm_wait gone inbound 15 || { GOT="call-not-ended"; return; }
  set_ring_time 20 >/dev/null 2>&1 || true
  GOT="ring-timeout-hangup"
}

# After a drop: one provider row with the note, and the call list shows the note.
kind_calllog_note() { # base note
  clear_call_log
  base_call "$1" || return
  rows_wait "$S_NUMBER" 20 || { GOT="no-log-row"; return; }
  [ "$(printf '%s\n' "$ROWS" | grep -c .)" = 1 ] || { GOT="rows=$(printf '%s\n' "$ROWS" | grep -c .)"; return; }
  # The note has the category and the slots of the classifier (ADR 0008). Vosk may write other words than the spoken line,
  # so only the start of the note is fixed: the outcome and the category.
  case "$ROWS" in "$(printf 'dropped_by_filter\t%s' "$2")"*) ;; *) GOT="bad-log-row($(flat_rows))"; return ;; esac
  adbs am start -p $PKG -a android.intent.action.VIEW -t vnd.android.cursor.dir/calls >/dev/null
  ui_wait 20 text "$2" || { GOT="note-not-on-screen"; return; }
  GOT="note-listed"
}

# A contact calls and nobody answers: the call is missed and has no note.
kind_missed_contact() { # base
  clear_call_log
  base_call "$1" || return
  "$ADB" emu gsm cancel "$S_NUMBER" >/dev/null 2>&1 </dev/null
  idle_wait 15 || { GOT="call-not-ended"; return; }
  rows_wait "$S_NUMBER" 20 || { GOT="no-log-row"; return; }
  [ "$ROWS" = "$(printf 'missed\t')" ] || { GOT="bad-log-row($(flat_rows))"; return; }
  GOT="missed-no-note"
}

# --- Pass-through rows (issue #68). After a pass the phone rings for the owner and the caller hears nothing. ---
# The microphone mute state in `dumpsys audio`. Only the mic lines are kept: the file has no other text of the device.
mic_state() { "$ADB" shell dumpsys audio </dev/null 2>/dev/null | tr -d '\r' | grep -iE 'mic(rophone)?[ :-]*mute' > "$OUT/audio-mic.txt"; ui mic "$OUT/audio-mic.txt"; }
mic_wait() { # muted|live seconds: wait for the mute state. MIC_SEEN has the last state when it never comes.
  local end=$((SECONDS + $2))
  while :; do
    MIC_SEEN="$(mic_state)"
    [ "$MIC_SEEN" = "$1" ] && return 0
    [ $SECONDS -ge $end ] && return 1
    sleep 1
  done
}

# The clips of a pass-through row: no `connecting` clip (the ring starts at once) and `cannot_talk` imported (the decline plays it).
pass_clips() {
  rm_file files/connecting.wav
  put_file "$FIX/greeting.wav" files/cannot_talk.wav
}

# Run the base scenario with a ring time of $2 seconds and wait for the ring of the owner.
pass_start() { # base ring_seconds
  pass_clips
  set_ring_time "$2" || { GOT="no-ring-time"; return 1; }
  base_call "$1" || return 1
  wait_log "pass: ringing" 20 || { GOT="no-ring"; return 1; }
}

# The ring screen of the app: swipe the handle to the Answer or the Decline button. With the setting "no swipe to answer" tap it.
ring_press() { # accept|decline
  incall_front || return 1
  ui_wait 15 point "call_$1" || return 1
  local target handle; target="$(ui point "$UIDUMP" "call_$1")"
  if handle="$(ui point "$UIDUMP" call_draggable)"; then adbs input swipe $handle $target 400; else adbs input tap $target; fi
}

# Answer on the ring screen and wait for the log line of the answer. It sets GOT when it fails.
ring_answer() {
  ring_press accept || { GOT="no-answer-button"; return 1; }
  wait_log "pass: answered" 15 || { GOT="not-answered"; return 1; }
}

# The call ended. Wait for a provider row of the number whose note fits SPEC (ui.py note) and, when given, has the direction.
note_wait() { # number spec [direction]
  local end=$((SECONDS + NOTE_WAIT))
  while :; do
    ROWS="$(provider_rows "$1")"
    if [ -n "$ROWS" ] && ui note "$OUT/rows.txt" "$1" "$2" && { [ -z "${3:-}" ] || printf '%s\n' "$ROWS" | grep -q "^$3$(printf '\t')"; }; then return 0; fi
    [ $SECONDS -ge $end ] && return 1
    sleep 1
  done
}
# The caller hangs up. The note of the call must fit SPEC.
caller_hangs_up() { # spec [direction]
  "$ADB" emu gsm cancel "$S_NUMBER" >/dev/null 2>&1 </dev/null
  idle_wait 15 || { GOT="call-not-ended"; return 1; }
  note_wait "$S_NUMBER" "$@" || { GOT="bad-log-row($(flat_rows))"; return 1; }
}

# Answer: the phone rang with the mic muted, the harness presses Answer, the mic is live, the call stays up.
kind_pass_answer() { # base spec
  clear_call_log
  pass_start "$1" 20 || return
  mic_wait muted 5 || { GOT="mic-$MIC_SEEN-while-ringing"; return; }
  ring_answer || return
  mic_wait live 10 || { GOT="mic-$MIC_SEEN-after-answer"; return; }
  [ "$(call_state)" = 2 ] || { GOT="call-not-active"; return; }
  caller_hangs_up "$2" || return
  GOT="answered-unmuted"
}

# After a pass the ring screen shows, not the in-call screen (issues #66, #67). The harness answers on the ring screen. Then the
# in-call screen has the number and a hang-up button. Tap it: the call ends.
# The tap starts only when the in-call screen is on top (it was flaky before: 2 of 4 runs).
kind_incall_pass() { # base
  pass_start "$1" 20 || return
  ring_answer || return
  incall_front || { GOT="no-incall-screen"; return; }
  ui_wait 15 digits "$S_NUMBER" || { GOT="no-number-on-screen"; return; }
  ui_tap call_end 10 || { GOT="no-hang-up-button"; return; }
  gsm_wait gone inbound 15 || { GOT="call-not-ended"; return; }
  GOT="call-ended"
}

# Decline: `cannot_talk` plays, the call ends, the note has the outcome.
kind_pass_decline() { # base spec
  clear_call_log
  pass_start "$1" 20 || return
  ring_press decline || { GOT="no-decline-button"; return; }
  wait_log "pass: declined" 15 || { GOT="not-declined"; return; }
  wait_log "route: cannot-talk-start" 10 || { GOT="no-cannot-talk"; return; }
  gsm_wait gone inbound 20 || { GOT="call-not-ended"; return; }
  note_wait "$S_NUMBER" "$2" || { GOT="bad-log-row($(flat_rows))"; return; }
  GOT="declined-cannot-talk"
}

# Nobody answers: the ring ends after the short ring time ($3 seconds), the call ends, the note has the outcome.
kind_pass_no_answer() { # base spec ring_seconds
  clear_call_log
  pass_start "$1" "$3" || return
  wait_log "pass: timeout" $(($3 + 15)) || { GOT="no-timeout"; return; }
  gsm_wait gone inbound 20 || { GOT="call-not-ended"; return; }
  note_wait "$S_NUMBER" "$2" || { GOT="bad-log-row($(flat_rows))"; return; }
  set_ring_time 20 >/dev/null 2>&1 || true
  GOT="timeout-no-answer"
}

# The caller hangs up while the phone rings: the call list shows a missed call with the note.
kind_pass_caller_left() { # base spec
  clear_call_log
  pass_start "$1" 20 || return
  "$ADB" emu gsm cancel "$S_NUMBER" >/dev/null 2>&1 </dev/null
  wait_log "pass: caller_left" 15 || { GOT="no-caller-left"; return; }
  idle_wait 15 || { GOT="call-not-ended"; return; }
  note_wait "$S_NUMBER" "$2" missed || { GOT="bad-log-row($(flat_rows))"; return; }
  GOT="caller-left-missed"
}

# A passed call that rings and ends: the call list has a note that fits SPEC. The caller hangs up while it rings.
kind_pass_note() { # base spec
  clear_call_log
  pass_start "$1" 20 || return
  caller_hangs_up "$2" || return
  GOT="note-listed"
}

# --- Ring delay rows. An unknown caller (no contact, a greeting) rings first and the filter answers later. ---
# Place the call with a delay of $2 seconds and wait until the engine logs the start of the ring.
ring_call() { # number delay_seconds
  clear_call_log
  put_file "$FIX/greeting.wav" files/greeting.wav
  rm_file files/e2e/before.pcm; rm_file files/e2e/after.pcm
  set_delay "$2" || { GOT="delay-not-set"; return 1; }
  "$ADB" logcat -c </dev/null
  "$ADB" emu gsm call "$1" >/dev/null </dev/null
  wait_log "ring: decision Ring, answer after ${2}000 ms" 15 || { GOT="no-ring-line"; return 1; }
}

# The filter answers about $2 seconds after the ring began, and not before. The log has epoch times.
kind_answer_delay() { # number delay_seconds
  ring_call "$1" "$2" || return
  wait_log "answer: requested" $(($2 + 15)) || { GOT="no-answer"; return; }
  "$ADB" logcat -d -v epoch -s CallFilter:V </dev/null > "$OUT/answer_delay.log"
  local gap; gap="$(ui gap "$OUT/answer_delay.log" "ring: decision Ring, answer after" "answer: requested")" || { GOT="no-gap"; return; }
  # Not before the delay (0.2 s for the rounding of the log), and not later than 3 s after it.
  if awk -v g="$gap" -v d="$2" 'BEGIN { exit !(g >= d - 0.2 && g <= d + 3) }'; then GOT="answered-after-delay"
  else GOT="answered-at-${gap}s"; fi
}

# The caller hangs up after $3 seconds, before the delay of $2 seconds ends: no answer, no screening, no note.
kind_hangup_during_delay() { # number delay_seconds hangup_seconds
  ring_call "$1" "$2" || return
  sleep "$3"
  "$ADB" emu gsm cancel "$1" >/dev/null 2>&1 </dev/null
  idle_wait 15 || { GOT="call-not-ended"; return; }
  sleep "$2"
  "$ADB" logcat -d -s CallFilter:V </dev/null > "$OUT/hangup_during_delay.log"
  grep -qE "answer:|screening: started|greeting: playing" "$OUT/hangup_during_delay.log" && { GOT="answered"; return; }
  rows_wait "$1" 20 || { GOT="no-log-row"; return; }
  [ "$ROWS" = "$(printf 'missed\t')" ] || { GOT="bad-log-row($(flat_rows))"; return; }
  GOT="no-answer-no-note"
}

# --- Clip rows. The settings screen shows one status for each extra clip (docs/E2E.md, "Clips"). ---
SETTINGS_ACTIVITY=io.github.tomiwu.callfilter.screening.ScreeningSettingsActivity
CLIP_FILES="connecting.wav ask_again.wav cannot_talk.wav"
# The status text of a clip with no file. The words are the rule for a missing clip (ClipSlot.whenMissing).
CLIP_MISSING_TEXTS=("mutes the caller and rings you with no message" "asks no second question" "hangs up with no message")

# Scroll the settings screen to the top, then down until $1 is on the screen. Fails when it never shows.
settings_find() { # text
  local i
  for i in 1 2 3; do adbs input swipe 500 600 500 1800 200; done
  for i in 1 2 3 4 5 6; do
    ui_dump "$UIDUMP" && ui text "$UIDUMP" "$1" && return 0
    adbs input swipe 500 1800 500 700 300; sleep 1
  done
  return 1
}

# All three clips are imported: each status shows the file. None is imported: each status shows its rule.
kind_clips_settings() { # all|none
  local file text
  for file in $CLIP_FILES; do
    if [ "$1" = all ]; then put_file "$FIX/greeting.wav" "files/$file"; else rm_file "files/$file"; fi
  done
  adbs am start -n "$PKG/$SETTINGS_ACTIVITY" >/dev/null
  sleep 2
  if [ "$1" = all ]; then
    for file in $CLIP_FILES; do
      settings_find "$file" || { GOT="clip-not-shown($file)"; return; }
    done
    GOT="clips-all-imported"
  else
    for text in "${CLIP_MISSING_TEXTS[@]}"; do
      settings_find "$text" || { GOT="rule-not-shown($text)"; return; }
    done
    GOT="clips-none-imported"
  fi
}

while IFS=$'\t' read -r -u 3 name kind number base expect arg; do
  [[ -z "$name" || "$name" == \#* ]] && continue
  selected "$name" || continue
  log "scenario $name ($kind: $expect)"
  t0=$SECONDS
  rm -f "$UIDUMP"
  case "$kind" in
    dial_out) kind_dial_out "$number" ;;
    incall_pass) kind_incall_pass "$base" ;;
    ring_timeout) kind_ring_timeout "$base" "$arg" ;;
    calllog_note) kind_calllog_note "$base" "$arg" ;;
    missed_contact) kind_missed_contact "$base" ;;
    pass_answer) kind_pass_answer "$base" "$arg" ;;
    pass_decline) kind_pass_decline "$base" "$arg" ;;
    pass_no_answer) kind_pass_no_answer "$base" "${arg%%@*}" "${arg##*@}" ;;
    pass_caller_left) kind_pass_caller_left "$base" "$arg" ;;
    pass_note) kind_pass_note "$base" "$arg" ;;
    answer_delay) kind_answer_delay "$number" "$arg" ;;
    hangup_during_delay) kind_hangup_during_delay "$number" "${arg%%,*}" "${arg##*,}" ;;
    clips_settings) kind_clips_settings "$arg" ;;
    *) GOT="unknown-kind" ;;
  esac
  record "$name" "$kind" "$expect" "$GOT" $t0
  target="$number"; [ "$target" = - ] && target="${S_NUMBER:-}"
  [ -n "$target" ] && "$ADB" emu gsm cancel "$target" >/dev/null 2>&1 </dev/null
  adbs input keyevent KEYCODE_HOME; sleep "$SETTLE"
done 3< "$HERE/scenarios-ui.tsv"

rm_file files/e2e/before.pcm; rm_file files/e2e/after.pcm
rm_file files/cannot_talk.wav  # the pass-through rows import it (a later run starts with no extra clip)
set_delay 0 >/dev/null 2>&1 || true
ui summary "$RESULTS" > "$OUT/summary.md"
echo; { column -t -s $'\t' "$RESULTS" 2>/dev/null || cat "$RESULTS"; }; echo "summary: $OUT/summary.md"; echo "logs: $OUT"
[ "$ran" -gt 0 ] || { echo "E2E: no row ran (check the scenario names)" >&2; exit 1; }
exit $((fails > 0))
