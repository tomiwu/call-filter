#!/bin/bash
# End-to-end scenarios on a running emulator (see docs/E2E.md).
# Usage: scripts/e2e/run.sh [APK] [SCENARIO_NAME...]
# Target: one emulator only (ANDROID_SERIAL=emulator-NNNN, or exactly one online emulator); real devices are refused.
# Needs: adb (ADB env or on PATH), a booted emulator from an AOSP userdebug image, python3.
set -u
HERE="$(cd "$(dirname "$0")" && pwd)"
ADB="${ADB:-adb}"
# shellcheck source=target.sh
. "$HERE/target.sh"
PKG=io.github.tomiwu.callfilter
APK="${1:-}"; shift || true
ONLY=" $* "
OUT="$HERE/out/$(date +%Y%m%d-%H%M%S)"; mkdir -p "$OUT"
FIX="$HERE/fixtures"
[ -f "$FIX/greeting.wav" ] || python3 "$HERE/make_fixtures.py"

adbs() { "$ADB" shell "$@" </dev/null | tr -d '\r'; }
log() { echo "$(date +%H:%M:%S) $*"; }

"$ADB" wait-for-device
"$ADB" root >/dev/null 2>&1; sleep 2; "$ADB" wait-for-device
if [ -n "$APK" ]; then "$ADB" install -r -g "$APK" | tail -1; fi
adbs cmd role add-role-holder android.app.role.DIALER $PKG 0
adbs settings put secure enabled_accessibility_services $PKG/$PKG.app.dialer.CallAudioAccessibilityService
adbs settings put secure accessibility_enabled 1
adbs pm grant $PKG android.permission.RECORD_AUDIO; adbs pm grant $PKG android.permission.READ_CONTACTS
log "dialer=$(adbs cmd role get-role-holders android.app.role.DIALER)"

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

put_file() { # local_file app_relative_path
  "$ADB" push "$1" /data/local/tmp/e2e.bin >/dev/null </dev/null
  adbs "run-as $PKG sh -c 'mkdir -p \$(dirname $2) && cp /data/local/tmp/e2e.bin $2'"
}
rm_file() { adbs "run-as $PKG rm -f $1"; }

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

check() { # name expect number
  local L="$OUT/$1.log" got
  "$ADB" logcat -d -s CallFilter:V </dev/null > "$L"
  case "$2" in
    ring)
      if grep -q "answer:" "$L"; then got="answered"
      elif [ "$(call_state)" = 1 ] && grep -q "ringer: started" "$L"; then got="ring"
      else got="no-ring(state $(call_state))"; fi ;;
    silent)
      # A screened call: the filter answers, the app plays no ringtone, and no ringtone player is active.
      if ! grep -q "answer:" "$L"; then got="not-answered"
      elif grep -q "ringer: started" "$L"; then got="app-rang"
      elif [ "$(ringtone_players)" != 0 ]; then got="ringtone-playing"
      elif grep -q "ring: decision Silent" "$L"; then got="silent"
      else got="no-decision"; fi ;;
    not-answered)
      grep -q "greeting: not ready" "$L" && ! grep -q "answer:" "$L" && got="not-answered" || got="answered" ;;
    drop)
      grep -q "hang-up:" "$L" && got="drop" || got="no-drop($(grep -oE 'decision [A-Za-z]+|stopped.*' "$L" | head -1))" ;;
    pass)
      if grep -q "screening: decision Pass" "$L" && [ "$(call_state)" = 2 ]; then got="pass"; else got="no-pass($(grep -oE 'decision [A-Za-z]+|stopped.*' "$L" | head -1))"; fi ;;
    pass-word)
      if grep -q "screening: decision Pass" "$L" && grep -qiE 'stt: transcript:.*kurier' "$L" && [ "$(call_state)" = 2 ]; then got="pass-word"
      else got="no-pass-word($(grep -oE 'decision [A-Za-z]+|stt: transcript:.*' "$L" | head -1))"; fi ;;
  esac
  echo "$got"
}

RESULTS="$OUT/results.tsv"; printf "scenario\texpect\tgot\tresult\tseconds\n" > "$RESULTS"
fails=0
while IFS=$'\t' read -r -u 3 name number contact greeting before after expect _after_lead_ms; do
  [[ -z "$name" || "$name" == \#* ]] && continue
  [[ "$ONLY" != "  " && "$ONLY" != *" $name "* ]] && continue
  log "scenario $name ($expect)"
  [ "$contact" = yes ] && add_contact "$number"
  if [ "$greeting" = yes ]; then put_file "$FIX/greeting.wav" files/greeting.wav; else rm_file files/greeting.wav; fi
  for part in before after; do
    if [ -f "$FIX/$name.$part.pcm" ]; then put_file "$FIX/$name.$part.pcm" files/e2e/$part.pcm; else rm_file files/e2e/$part.pcm; fi
  done
  "$ADB" logcat -c </dev/null
  t0=$SECONDS
  "$ADB" emu gsm call "$number" >/dev/null </dev/null
  case "$expect" in
    ring|not-answered) wait_log "screening: (decision|stopped)" 15; sleep 3 ;;
    *) wait_log "screening: (decision|stopped)" 60; sleep 2 ;;
  esac
  got=$(check "$name" "$expect" "$number")
  [ "$got" = "$expect" ] && r=PASS || { r=FAIL; fails=$((fails + 1)); }
  printf "%s\t%s\t%s\t%s\t%s\n" "$name" "$expect" "$got" "$r" "$((SECONDS - t0))" >> "$RESULTS"
  log "  -> $r ($got)"
  "$ADB" emu gsm cancel "$number" >/dev/null 2>&1 </dev/null; sleep 3
done 3< "$HERE/scenarios.tsv"
rm_file files/e2e/before.pcm; rm_file files/e2e/after.pcm
echo; column -t -s $'\t' "$RESULTS"; echo "logs: $OUT"
exit $((fails > 0))
