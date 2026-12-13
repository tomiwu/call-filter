"""Tests for scripts/e2e/run.sh with a fake adb: the UI rows, the summary file and the exit code. No device, no network."""

from __future__ import annotations

import os
import subprocess
import tempfile
import time
import unittest
from pathlib import Path

import test_e2e_uplink as up

RUN = Path(__file__).parent / "e2e" / "run.sh"
SCENARIOS = RUN.parent / "scenarios.tsv"
PKG = "io.github.tomiwu.callfilter.debug"
NUMBER = "+48111000009"

# The fake phone: a tap on the call button starts an outbound call, a tap on the end button ends it.
FAKE_ADB = r"""#!/bin/bash
D="$FAKE_DIR"
echo "$*" >> "$D/calls.log"
case "$1" in
  devices) printf 'List of devices attached\nemulator-5554\tdevice\n'; exit 0 ;;
  exec-out)
    if [ -f "$D/tapped" ] && [ -f "$D/ui-after.xml" ]; then cat "$D/ui-after.xml"
    elif [ -f "$D/answered" ] && [ -f "$D/ui-answered.xml" ]; then cat "$D/ui-answered.xml"
    else cat "$D/ui.xml"; fi
    exit 0 ;;
  emu)
    [ "$2" = gsm ] && [ "$3" = call ] && echo $(( $(cat "$D/gsmcalls" 2>/dev/null || echo 0) + 1 )) > "$D/gsmcalls"
    [ "$2" = gsm ] && [ "$3" = call ] && [ -f "$D/callstate-on-call" ] && { touch "$D/inbound"; cat "$D/callstate-on-call" > "$D/callstate"; }
    [ "$2" = gsm ] && [ "$3" = list ] && [ -f "$D/outbound" ] && echo "outbound to  +48111000009 : active"
    [ "$2" = gsm ] && [ "$3" = list ] && [ -f "$D/inbound" ] && [ ! -f "$D/hangup" ] && echo "inbound from +48111000006 : active"
    [ "$2" = gsm ] && [ "$3" = cancel ] && { rm -f "$D/inbound"; [ -f "$D/callstate" ] && echo 0 > "$D/callstate"; }
    echo OK; exit 0 ;;
  logcat)
    case "$*" in *" -d"*)
      # logcat.N.txt is the log of the Nth emulated call. Without it, logcat.txt is the log of every call.
      f="$D/logcat.$(cat "$D/gsmcalls" 2>/dev/null || echo 0).txt"; [ -f "$f" ] || f="$D/logcat.txt"
      [ -f "$f" ] && cat "$f" ;;
    esac; exit 0 ;;
  install)
    # $D/install-mode: "incompatible" fails while the old app is installed (a signature change), "broken" always fails.
    if [ -f "$D/install-broken" ]; then printf 'Performing Streamed Install\nadb: failed to install x.apk: Failure [INSTALL_FAILED_OLDER_SDK]\n'; exit 1; fi
    if [ -f "$D/old-app" ]; then
      printf 'Performing Streamed Install\nadb: failed to install x.apk: Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE: Existing package signatures do not match]\n'
      exit 1
    fi
    printf 'Performing Streamed Install\nSuccess\r\n'; exit 0 ;;
  uninstall) rm -f "$D/old-app"; echo Success; exit 0 ;;
  shell) shift ;;
  *) exit 0 ;;
esac
case "$1" in
  *"dumpsys telecom"*)
    # The uplink poller. Each poll gives 10 blocks of $D/telecom.raw (the last block repeats at the end).
    n=$(( $(cat "$D/poll" 2>/dev/null || echo 0) + 1 )); echo "$n" > "$D/poll"
    [ -f "$D/telecom.raw" ] && awk -v lo=$(( (n - 1) * 10 + 1 )) -v hi=$(( n * 10 )) \
      '/^T /{k++} {b[k]=b[k] $0 "\n"} END{ for (i = lo; i <= hi; i++) printf "%s", b[(i > k) ? k : i] }' "$D/telecom.raw"
    exit 0 ;;
esac
case "$1 $2" in
  "pm path") echo "package:/data/app/x.apk" ;;
  "cmd role") echo "$FAKE_HOLDER" ;;
  "dumpsys telecom") echo "fake telecom dump" ;;
  "input tap")
    if [ "$3 $4" = "500 2100" ]; then
      touch "$D/tapped"
      if [ -f "$D/ignore-first-tap" ]; then rm -f "$D/ignore-first-tap"; elif [ ! -f "$D/tap-dead" ]; then touch "$D/outbound"; fi
    fi
    if [ "$3 $4" = "500 900" ]; then rm -f "$D/outbound" "$D/inbound"; [ -f "$D/no-row" ] || touch "$D/row"; fi ;;
  "dumpsys activity")
    # The in-call screen is on top only after an intent opened it, or from the start when the test says so.
    [ -f "$D/top" ] && echo "  ACTIVITY io.github.tomiwu.callfilter.debug/org.fossify.phone.activities.CallActivity 1f pid=1" ;;
  "am start")
    case "$*" in *"-n "*CallActivity*) touch "$D/top" ;; esac ;;
  "dumpsys telephony.registry") echo "mCallState=$(cat "$D/callstate" 2>/dev/null || echo 0)" ;;
  "content call") case "$*" in *"--method ring_time"*) echo "Result: Bundle[{ring_time_s=${@: -1}}]" ;; *) echo "Result: Bundle[{answer_delay_s=${@: -1}}]" ;; esac ;;
  "dumpsys audio")
    # The microphone mute line. A swipe to the Answer button makes the microphone live (file "mic").
    echo "- mic mute FromSwitch=false FromRestrictions=false FromApi=$([ "$(cat "$D/mic" 2>/dev/null)" = live ] && echo false || echo true) FromUid=false" ;;
  "input swipe")
    # The handle goes to the Answer button (900 2000) or the Decline button (200 2000).
    if [ "$5 $6" = "900 2000" ]; then echo live > "$D/mic"; touch "$D/answered"; fi
    if [ "$5 $6" = "200 2000" ]; then rm -f "$D/inbound"; touch "$D/declined"; fi ;;
  "content query")
    [ -f "$D/rows" ] && { cat "$D/rows"; exit 0; }
    if [ -f "$D/missed" ]; then echo "Row: 0 direction=missed, number=+48111000012, started_at=1, duration=0, note="; exit 0; fi
    [ -f "$D/row" ] && echo "Row: 0 direction=outgoing, number=+48111000009, started_at=1, duration=3, note=" || echo "No result found." ;;
esac
exit 0
"""

# The helper of the real microphone path: it lists the inputs, says which one is the default, and records each play.
FAKE_CFAUDIO = r"""#!/bin/bash
echo "$(python3 -c 'import time; print(time.time())') $*" >> "$FAKE_DIR/audio.log"
case "$1" in
  list) printf 'uid-mic\tBuilt-in Microphone\nuid-hole\tBlackHole 2ch\n' ;;
  get) cat "$FAKE_DIR/input" ;;
  play-blackhole)
    [ "$(cat "$FAKE_DIR/output" 2>/dev/null || echo uid-hole)" = uid-hole ] \
      || { echo "cfaudio: refusing to play: output is not BlackHole 2ch" >&2; exit 1; }
    ;;
esac
exit 0
"""

DUMP = """<?xml version='1.0' encoding='UTF-8' standalone='yes' ?>
<hierarchy rotation="0">
  <node text="+48 111 000 009" resource-id="PKG:id/dialpad_input" bounds="[100,200][500,300]" />
  <node text="" resource-id="PKG:id/dialpad_call_button" bounds="[400,2000][600,2200]" />
  <node text="" resource-id="PKG:id/call_end" bounds="[400,800][600,1000]" />
</hierarchy>
""".replace("PKG", PKG)


def ring_log(answer_after: float | None, extra: str = "") -> str:
    """CallFilter lines in `logcat -v epoch` format. The ring starts at 1700000000.0."""
    lines = ["1700000000.000  1  1 I CallFilter: ring: decision Ring, answer after 5000 ms"]
    if answer_after is not None:
        lines.append(f"{1700000000.0 + answer_after:.3f}  1  1 I CallFilter: answer: requested, state RINGING")
    return "\n".join([*lines, extra]) + "\n"


def drop_run(listen_muted: str) -> str:
    """Samples of a drop: the greeting, the listen (muted or not), then the call ends."""
    return up.raw_run(
        (2.0, 6.0, "false", "SPEAKER", 2),
        (6.0, 10.0, listen_muted, "SPEAKER", 2),
        (10.0, 10.4, listen_muted, "SPEAKER", 2),
        (10.4, 13.0, "false", "EARPIECE", 0),
    )


class RunTest(unittest.TestCase):
    def setUp(self) -> None:
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.dir = Path(tmp.name)
        adb = self.dir / "adb"
        adb.write_text(FAKE_ADB)
        adb.chmod(0o755)
        (self.dir / "ui.xml").write_text(DUMP)
        cfaudio = self.dir / "cfaudio"
        cfaudio.write_text(FAKE_CFAUDIO)
        cfaudio.chmod(0o755)
        (self.dir / "input").write_text("uid-hole\n")
        (self.dir / "fix").mkdir()
        (self.dir / "fix" / "greeting.wav").write_bytes(b"")
        self.env = {
            **os.environ,
            "ADB": str(adb),
            "FAKE_DIR": str(self.dir),
            "FAKE_HOLDER": PKG,
            "E2E_SKIP_INSTALL": "1",
            "E2E_SETTLE": "0",
            "E2E_NOTE_WAIT": "1",
            "E2E_OUT": str(self.dir / "out"),
            "E2E_FIXTURES": str(self.dir / "fix"),
            "E2E_UPLINK_INTERVAL": "0.01",
            "E2E_INCALL_WAIT": "1",
            "E2E_DIAL_WAIT": "1",
            "E2E_DIAL_RETRY_WAIT": "1",
            "CFAUDIO": str(cfaudio),
        }
        self.env.pop("E2E_MIC", None)
        self.env.pop("ANDROID_SERIAL", None)

    def run_script(self, *args: str) -> subprocess.CompletedProcess:
        return subprocess.run(["bash", str(RUN), *args], env=self.env, capture_output=True, text=True, timeout=600)

    def summary(self) -> str:
        return next((self.dir / "out").glob("*/summary.md")).read_text()

    def install_run(self, *files: str) -> subprocess.CompletedProcess:
        for name in files:
            (self.dir / name).touch()
        del self.env["E2E_SKIP_INSTALL"]
        apk = self.dir / "new.apk"
        apk.write_bytes(b"")
        return self.run_script(str(apk), "dial_out")

    def adb_install_calls(self) -> list[str]:
        log = self.dir / "calls.log"
        calls = log.read_text().splitlines() if log.exists() else []
        return [c for c in calls if c.startswith("install") or c.startswith("uninstall")]

    def test_a_good_install_runs_once_and_does_not_uninstall(self) -> None:
        result = self.install_run()
        self.assertIn("install: Success", result.stdout)
        self.assertEqual(self.adb_install_calls(), [f"install -r -g {self.dir}/new.apk"])

    def test_a_failed_install_prints_the_full_adb_output_and_exits_1(self) -> None:
        result = self.install_run("install-broken")
        self.assertEqual(result.returncode, 1)
        for text in ("Performing Streamed Install", "INSTALL_FAILED_OLDER_SDK"):
            self.assertIn(text, result.stdout + result.stderr)
        self.assertIn("E2E: install failed", result.stderr)
        self.assertEqual(len(self.adb_install_calls()), 1)  # another error is not repaired with an uninstall

    def test_a_signature_mismatch_uninstalls_the_old_debug_app_and_installs_again(self) -> None:
        result = self.install_run("old-app")
        self.assertEqual(self.adb_install_calls(), [
            f"install -r -g {self.dir}/new.apk", f"uninstall {PKG}", f"install -r -g {self.dir}/new.apk"])
        self.assertIn("INSTALL_FAILED_UPDATE_INCOMPATIBLE", result.stdout)  # the first error stays visible
        self.assertIn("install: Success", result.stdout)
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)

    def test_a_signature_mismatch_uses_the_pinned_emulator_serial(self) -> None:
        self.env["ANDROID_SERIAL"] = "emulator-5554"
        self.install_run("old-app")
        self.assertEqual(len(self.adb_install_calls()), 3)

    def test_a_real_device_is_refused_before_any_install_or_uninstall(self) -> None:
        self.env["ANDROID_SERIAL"] = "R58M123"
        result = self.install_run("old-app")
        self.assertEqual(result.returncode, 2)
        self.assertEqual(self.adb_install_calls(), [])

    def test_dial_out_passes_and_the_summary_has_one_pass_row(self) -> None:
        result = self.run_script("dial_out")
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn("| dial_out | dial_out | outgoing-unscreened | outgoing-unscreened | PASS |", self.summary())
        self.assertIn("1 of 1 passed", self.summary())

    def test_dial_out_clears_the_call_log_first(self) -> None:
        self.run_script("dial_out")
        calls = (self.dir / "calls.log").read_text().splitlines()
        delete = next(i for i, line in enumerate(calls) if "content delete --uri content://call_log/calls" in line)
        dial = next(i for i, line in enumerate(calls) if "android.intent.action.DIAL" in line)
        self.assertLess(delete, dial)

    def test_a_missing_call_button_fails_the_row_and_the_run(self) -> None:
        (self.dir / "ui.xml").write_text(DUMP.replace("dialpad_call_button", "other"))
        result = self.run_script("dial_out")
        self.assertEqual(result.returncode, 1, result.stdout + result.stderr)
        self.assertIn("| dial_out | dial_out | outgoing-unscreened | no-call-button | FAIL |", self.summary())

    def out_file(self, name: str) -> Path:
        return next((self.dir / "out").glob("*/" + name))

    def test_dial_out_saves_the_full_logcat_the_telecom_dump_and_the_modem_samples(self) -> None:
        (self.dir / "logcat.txt").write_text("12-12 18:00:00.000  1  1 I Telecom: placeCall fake\n")
        self.run_script("dial_out")
        self.assertIn("Telecom: placeCall fake", self.out_file("dial_out.logcat.txt").read_text())
        self.assertIn("fake telecom dump", self.out_file("dial_out.telecom.txt").read_text())
        self.assertIn("outbound to", self.out_file("dial_out.gsm.txt").read_text())
        self.assertIn("-v threadtime", (self.dir / "calls.log").read_text())

    def test_a_dead_tap_fails_with_the_evidence_and_the_hint_that_the_pad_is_still_open(self) -> None:
        (self.dir / "tap-dead").touch()
        (self.dir / "logcat.txt").write_text("12-12 18:00:00.000  1  1 W Telecom: fake line\n")
        result = self.run_script("dial_out")
        self.assertEqual(result.returncode, 1, result.stdout + result.stderr)
        self.assertIn("| dial_out | dial_out | outgoing-unscreened | no-outbound-call(pad-still-open) | FAIL |", self.summary())
        self.assertIn("Telecom: fake line", self.out_file("dial_out.logcat.txt").read_text())
        self.assertTrue(self.out_file("dial_out.ui-after-tap.xml").exists())
        taps = [line for line in (self.dir / "calls.log").read_text().splitlines() if line.endswith("input tap 500 2100")]
        self.assertEqual(len(taps), 2)

    def test_a_swallowed_first_tap_is_tried_once_more_and_the_row_passes(self) -> None:
        (self.dir / "ignore-first-tap").touch()
        result = self.run_script("dial_out")
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn("| dial_out | dial_out | outgoing-unscreened | outgoing-unscreened | PASS |", self.summary())
        self.assertIn("tap again", result.stdout)

    def test_a_closed_pad_with_no_call_is_reported_as_pad_closed_and_the_tap_is_not_repeated(self) -> None:
        (self.dir / "tap-dead").touch()
        (self.dir / "ui-after.xml").write_text(DUMP.replace("+48 111 000 009", ""))
        result = self.run_script("dial_out")
        self.assertEqual(result.returncode, 1)
        self.assertIn("no-outbound-call(pad-closed)", self.summary())
        taps = [line for line in (self.dir / "calls.log").read_text().splitlines() if line.endswith("input tap 500 2100")]
        self.assertEqual(len(taps), 1)

    def test_a_missing_log_row_fails_the_row(self) -> None:
        (self.dir / "no-row").touch()
        result = self.run_script("dial_out")
        self.assertEqual(result.returncode, 1)
        self.assertIn("no-log-row", self.summary())

    def test_answer_delay_passes_when_the_answer_comes_after_the_delay(self) -> None:
        (self.dir / "logcat.txt").write_text(ring_log(5.12))
        result = self.run_script("answer_delay")
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn("| answer_delay | answer_delay | answered-after-delay | answered-after-delay | PASS |", self.summary())
        self.assertIn("--method answer_delay --arg 5", (self.dir / "calls.log").read_text())

    def test_answer_delay_fails_when_the_answer_comes_before_the_delay(self) -> None:
        (self.dir / "logcat.txt").write_text(ring_log(2.0))
        result = self.run_script("answer_delay")
        self.assertEqual(result.returncode, 1)
        self.assertIn("answered-at-2.00s | FAIL", self.summary())

    def test_answer_delay_fails_when_the_answer_comes_much_too_late(self) -> None:
        (self.dir / "logcat.txt").write_text(ring_log(9.5))
        self.assertEqual(self.run_script("answer_delay").returncode, 1)

    def test_hangup_during_delay_passes_with_no_answer_and_a_missed_row_with_no_note(self) -> None:
        (self.dir / "logcat.txt").write_text(ring_log(None, "1700000002.500  1  1 I CallFilter: delay: the call ended"))
        (self.dir / "missed").touch()
        result = self.run_script("hangup_during_delay")
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn("no-answer-no-note | no-answer-no-note | PASS |", self.summary())

    def test_hangup_during_delay_fails_when_the_filter_answered(self) -> None:
        (self.dir / "logcat.txt").write_text(ring_log(5.1))
        (self.dir / "missed").touch()
        result = self.run_script("hangup_during_delay")
        self.assertEqual(result.returncode, 1)
        self.assertIn("answered | FAIL", self.summary())

    def results(self) -> list[list[str]]:
        text = next((self.dir / "out").glob("*/results.tsv")).read_text()
        return [line.split("\t") for line in text.splitlines()]

    def drop_scenario(self, listen_muted: str, scenario: str = "sales_finance") -> subprocess.CompletedProcess:
        (self.dir / "logcat.txt").write_text(up.DROP_LOG)
        (self.dir / "telecom.raw").write_text(drop_run(listen_muted))
        return self.run_script(scenario)

    def test_a_drop_with_the_uplink_muted_while_listening_passes_with_uplink_ok(self) -> None:
        result = self.drop_scenario("true")
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertEqual(self.results()[1][:6], ["sales_finance", "incoming", "drop", "drop", "PASS", "ok"])
        self.assertIn("| sales_finance | incoming | drop | drop | PASS | ok |", self.summary())

    def test_the_uplink_check_writes_the_timeline_to_the_run_folder(self) -> None:
        self.drop_scenario("true")
        timeline = next((self.dir / "out").glob("*/sales_finance.uplink.tsv")).read_text()
        self.assertEqual([row.split("\t")[0] for row in timeline.splitlines()], ["phase", "greeting", "listen", "drop"])

    def test_an_open_uplink_while_listening_fails_the_row_and_the_run(self) -> None:
        # The build before #102: the scenario result is right, but the uplink is live while the app listens.
        result = self.drop_scenario("false")
        self.assertEqual(result.returncode, 1, result.stdout + result.stderr)
        row = self.results()[1]
        self.assertEqual((row[3], row[4]), ("drop", "FAIL"))
        self.assertIn("phase listen: muted=false, expected muted=true", row[5])
        self.assertIn("phase listen: muted=false", result.stdout)
        self.assertIn("FAIL", next((self.dir / "out").glob("*/sales_finance.uplink.tsv")).read_text())

    def test_an_emulator_with_no_ismuted_line_in_the_dump_passes_with_the_state_from_logcat(self) -> None:
        # Issue #116: `dumpsys telecom` of the Android 16 emulator has no isMuted line. Telecom logcat lines give the state.
        telecom = (up.telecom_line(1.0, "false", "SPEAKER") + up.telecom_line(6.1, "true", "SPEAKER"))
        noise = "1700000003.000  9  9 I Other: call from +48111000004 secret text\n"
        (self.dir / "logcat.txt").write_text(up.DROP_LOG + telecom + noise)
        (self.dir / "telecom.raw").write_text(up.bare_run(0.0, 10.4, 2) + up.bare_run(10.4, 13.0, 0))
        result = self.run_script("sales_finance")
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertEqual(self.results()[1][:6], ["sales_finance", "incoming", "drop", "drop", "PASS", "ok"])
        epoch = next((self.dir / "out").glob("*/sales_finance.epoch.log")).read_text()
        self.assertIn("updateCallAudioState", epoch)
        self.assertNotIn("secret text", epoch)

    def test_a_scenario_with_no_uplink_check_has_a_dash(self) -> None:
        (self.dir / "logcat.txt").write_text("1700000000.000  1  1 I CallFilter: greeting: not ready\n")
        result = self.run_script("no_greeting")
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn("| no_greeting | incoming | not-answered | not-answered | PASS | - |", self.summary())
        self.assertNotIn("dumpsys telecom", (self.dir / "calls.log").read_text())

    def test_the_poller_is_stopped_when_the_row_ends(self) -> None:
        self.drop_scenario("true")
        polls = (self.dir / "poll").read_text()
        time.sleep(0.3)
        self.assertEqual((self.dir / "poll").read_text(), polls)

    # --- incall_pass: answer on the ring screen, then hang up on the in-call screen (issues #108, #134) ---

    PASS_LOG = (
        "1700000000.000  1  1 I CallFilter: screening: decision Pass\n"
        "1700000000.100  1  1 I CallFilter: timing: decision_ms=120 early=false category=courier p=0.95\n"
        "1700000000.200  1  1 I CallFilter: pass: ringing\n"
        "1700000000.300  1  1 I CallFilter: pass: answered\n"
    )

    def pass_call(self, on_top: bool, log: str = PASS_LOG) -> subprocess.CompletedProcess:
        (self.dir / "logcat.txt").write_text(log)
        (self.dir / "callstate-on-call").write_text("2\n")
        # The ring screen shows first. After the swipe the in-call screen shows the number and the hang-up button.
        (self.dir / "ui.xml").write_text(self.RING_DUMP)
        (self.dir / "ui-answered.xml").write_text(DUMP.replace("+48 111 000 009", "+48 111 000 006"))
        if on_top:
            (self.dir / "top").touch()
        return self.run_script("incall_pass")

    def adb_calls(self) -> list[str]:
        return (self.dir / "calls.log").read_text().splitlines()

    def test_incall_pass_answers_on_the_ring_screen_then_taps_hang_up(self) -> None:
        result = self.pass_call(on_top=True)
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn("| incall_pass | incall_pass | call-ended | call-ended | PASS |", self.summary())
        self.assertFalse([c for c in self.adb_calls() if "am start -n" in c and "CallActivity" in c])
        calls = self.adb_calls()
        swipe = next(i for i, c in enumerate(calls) if "input swipe 550 2000 900 2000" in c)
        tap = next(i for i, c in enumerate(calls) if "input tap 500 900" in c)
        self.assertLess(swipe, tap)

    def test_incall_pass_opens_the_in_call_screen_with_an_intent_when_it_is_not_on_top(self) -> None:
        result = self.pass_call(on_top=False)
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        calls = self.adb_calls()
        start = next(i for i, c in enumerate(calls) if "am start -n" in c and f"{PKG}/org.fossify.phone.activities.CallActivity" in c)
        tap = next(i for i, c in enumerate(calls) if "input tap 500 900" in c)
        self.assertLess(start, tap)
        self.assertIn("| incall_pass | incall_pass | call-ended | call-ended | PASS |", self.summary())

    def test_incall_pass_checks_the_top_activity_before_the_tap(self) -> None:
        self.pass_call(on_top=True)
        calls = self.adb_calls()
        top = next(i for i, c in enumerate(calls) if "dumpsys activity top" in c)
        tap = next(i for i, c in enumerate(calls) if "input tap 500 900" in c)
        self.assertLess(top, tap)

    def test_incall_pass_fails_when_the_app_does_not_log_the_answer(self) -> None:
        result = self.pass_call(on_top=True, log=self.PASS_LOG.replace("pass: answered", "pass: other"))
        self.assertEqual(result.returncode, 1)
        self.assertIn("| incall_pass | incall_pass | call-ended | not-answered | FAIL |", self.summary())
        self.assertFalse([c for c in self.adb_calls() if "input tap 500 900" in c])

    def test_incall_pass_fails_when_the_ring_screen_has_no_answer_button(self) -> None:
        (self.dir / "logcat.txt").write_text(self.PASS_LOG)
        (self.dir / "callstate-on-call").write_text("2\n")
        (self.dir / "ui.xml").write_text(DUMP.replace("+48 111 000 009", "+48 111 000 006"))
        (self.dir / "top").touch()
        result = self.run_script("incall_pass")
        self.assertEqual(result.returncode, 1)
        self.assertIn("no-answer-button | FAIL", self.summary())

    # --- E2E_MIC=blackhole: the caller WAV goes into BlackHole, the app reads it as its microphone (issue #107) ---

    MIC_OPEN = "I/CallFilter( 1): mic-timing: microphone open for the silence window\n"
    STT_OPEN = "I/CallFilter( 1): stt: model loaded and microphone open\n"
    HEARD = "I/CallFilter( 1): stt: transcript: oferta kredytu\n"
    TIMING = "I/CallFilter( 1): timing: decision_ms=120 early=false category=finance p=0.95\n"
    HANG_UP = (
        TIMING + "I/CallFilter( 1): hang-up: uplink muted, disconnect requested\n"
        "I/CallFilter( 1): screening: decision Drop\n"
    )

    def capture_log(self, stt: str = "reads=40 zeroReads=3 peak=12000") -> str:
        return (
            self.MIC_OPEN + self.STT_OPEN + self.HEARD + f"I/CallFilter( 1): stt: closed after 4000 ms, {stt}\n" + self.HANG_UP
        )

    def mic_fixtures(self, *rows: str) -> None:
        wanted = set(rows)
        for line in SCENARIOS.read_text().splitlines():
            if not line or line.startswith("#"):
                continue
            parts = line.split("\t")
            if len(parts) < 7 or parts[0] not in wanted:
                continue
            name, before, after = parts[0], parts[4], parts[5]  # see scenarios.tsv header
            if before != "-":
                (self.dir / "fix" / f"{name}.before.wav").write_bytes(b"")
            if after != "-":
                (self.dir / "fix" / f"{name}.after.wav").write_bytes(b"")

    def mic_run(self, *rows: str) -> subprocess.CompletedProcess:
        self.env["E2E_MIC"] = "blackhole"
        self.mic_fixtures(*rows)
        return self.run_script(*rows)

    def plays(self) -> list[tuple[float, str]]:
        """(time, file name) of each play-blackhole call of the fake helper."""
        lines = (self.dir / "audio.log").read_text().splitlines() if (self.dir / "audio.log").exists() else []
        found = []
        for line in lines:
            at, command, *rest = line.split()
            if command == "play-blackhole":
                found.append((float(at), Path(rest[0]).name))
        return found

    def test_blackhole_plays_the_after_wav_and_pushes_no_pcm(self) -> None:
        (self.dir / "logcat.txt").write_text(self.capture_log())
        (self.dir / "fix" / "sales_insurance.after.pcm").write_bytes(b"")
        result = self.mic_run("sales_insurance")
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertEqual([name for _, name in self.plays()], ["sales_insurance.after.wav"])
        calls = (self.dir / "calls.log").read_text()
        pushes = [line for line in calls.splitlines() if line.startswith("push ")]
        self.assertTrue(all(".pcm" not in line for line in pushes), pushes)
        self.assertIn("rm -f files/e2e/after.pcm", calls)
        self.assertIn("rm -f files/e2e/before.pcm", calls)

    def test_blackhole_plays_before_at_mic_open_and_after_0_3_s_after_the_stt_line(self) -> None:
        (self.dir / "logcat.txt").write_text(self.capture_log())
        result = self.mic_run("robocall_first")
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        (first, first_name), (second, second_name) = self.plays()
        self.assertEqual((first_name, second_name), ("robocall_first.before.wav", "robocall_first.after.wav"))
        self.assertGreaterEqual(second - first, 0.25)

    def test_blackhole_waits_for_the_stt_line_before_it_plays_the_after_wav(self) -> None:
        (self.dir / "logcat.txt").write_text(self.MIC_OPEN + self.HANG_UP)
        result = self.mic_run("robocall_first")
        self.assertEqual([name for _, name in self.plays()], ["robocall_first.before.wav"])
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)

    def test_the_row_result_has_peak_zero_reads_and_the_transcript(self) -> None:
        (self.dir / "logcat.txt").write_text(self.capture_log())
        self.mic_run("sales_insurance")
        header, row = self.results()
        self.assertEqual(header[7:], ["peak", "zeroReads", "transcript"])
        self.assertEqual(row[:5], ["sales_insurance", "incoming", "drop", "drop", "PASS"])
        self.assertEqual(row[7:], ["12000", "3", "oferta kredytu"])
        self.assertIn("| 12000 | 3 | oferta kredytu |", self.summary())

    # --- The decision time (issue #64): at most 300 ms from the final result to the action call ---

    def timing_result(self, log: str) -> list[str]:
        (self.dir / "logcat.txt").write_text(log)
        self.mic_run("sales_insurance")
        return self.results()[1]

    def test_a_right_result_with_a_slow_decision_fails_with_the_time(self) -> None:
        slow = self.capture_log().replace("decision_ms=120", "decision_ms=450")
        row = self.timing_result(slow)
        self.assertEqual(row[2:5], ["drop", "slow-decision(450ms)", "FAIL"])

    def test_a_decision_at_the_limit_passes(self) -> None:
        at_limit = self.capture_log().replace("decision_ms=120", "decision_ms=300")
        self.assertEqual(self.timing_result(at_limit)[2:5], ["drop", "drop", "PASS"])

    def test_the_slowest_timing_line_counts(self) -> None:
        two = self.capture_log().replace(self.TIMING, self.TIMING + self.TIMING.replace("120", "301"))
        self.assertEqual(self.timing_result(two)[3], "slow-decision(301ms)")

    def test_a_row_that_listened_and_has_no_timing_line_fails(self) -> None:
        no_timing = self.capture_log().replace(self.TIMING, "")
        self.assertEqual(self.timing_result(no_timing)[2:5], ["drop", "no-timing-line", "FAIL"])

    def test_the_limit_can_be_set_with_the_environment(self) -> None:
        self.env["E2E_DECISION_MS_MAX"] = "100"
        self.assertEqual(self.timing_result(self.capture_log())[3], "slow-decision(120ms)")

    def test_the_transcript_is_printed_for_a_row_with_audio(self) -> None:
        (self.dir / "logcat.txt").write_text(self.capture_log())
        result = self.mic_run("sales_insurance")
        self.assertIn('transcript: "oferta kredytu"', result.stdout)

    def test_a_row_with_only_zero_reads_is_no_audio_and_is_retried_once(self) -> None:
        (self.dir / "logcat.txt").write_text(self.capture_log("reads=101 zeroReads=101 peak=0"))
        result = self.mic_run("sales_insurance")
        self.assertEqual(result.returncode, 1, result.stdout + result.stderr)
        self.assertEqual(self.results()[1][3:5], ["no-audio", "FAIL"])
        self.assertEqual((self.dir / "gsmcalls").read_text().strip(), "2")
        self.assertEqual(len(self.plays()), 2)
        self.assertTrue(next((self.dir / "out").glob("*/sales_insurance.attempt1.log")).exists())

    def test_the_retry_of_a_no_audio_row_can_pass(self) -> None:
        (self.dir / "logcat.1.txt").write_text(self.capture_log("reads=101 zeroReads=101 peak=0"))
        (self.dir / "logcat.2.txt").write_text(self.capture_log())
        result = self.mic_run("sales_insurance")
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertEqual(self.results()[1][3:5], ["drop", "PASS"])
        self.assertEqual((self.dir / "gsmcalls").read_text().strip(), "2")

    def test_a_row_with_no_wav_is_not_no_audio_when_all_reads_are_zero(self) -> None:
        (self.dir / "logcat.txt").write_text(
            "I/CallFilter( 1): greeting: not ready\nI/CallFilter( 1): stt: closed after 4000 ms, reads=40 zeroReads=40 peak=0\n"
        )
        self.env["E2E_MIC"] = "blackhole"
        result = self.run_script("no_greeting")
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertEqual((self.dir / "gsmcalls").read_text().strip(), "1")
        self.assertEqual(self.plays(), [])

    def test_a_good_capture_is_not_retried(self) -> None:
        (self.dir / "logcat.txt").write_text(self.capture_log())
        self.mic_run("sales_insurance")
        self.assertEqual((self.dir / "gsmcalls").read_text().strip(), "1")

    def test_blackhole_is_refused_when_the_default_input_is_not_blackhole(self) -> None:
        (self.dir / "input").write_text("uid-mic\n")
        result = self.mic_run("sales_insurance")
        self.assertEqual(result.returncode, 2)
        self.assertIn("BlackHole", result.stderr)
        self.assertFalse((self.dir / "gsmcalls").exists())
        self.assertEqual(self.plays(), [])

    def test_blackhole_is_refused_when_the_helper_is_missing(self) -> None:
        self.env["CFAUDIO"] = str(self.dir / "nope")
        result = self.mic_run("sales_insurance")
        self.assertEqual(result.returncode, 2)
        self.assertIn("install-blackhole.sh", result.stderr)

    def test_an_unknown_mic_mode_is_refused(self) -> None:
        self.env["E2E_MIC"] = "speaker"
        result = self.run_script("sales_insurance")
        self.assertEqual(result.returncode, 2)
        self.assertIn("E2E_MIC=speaker", result.stderr)
        self.assertFalse((self.dir / "gsmcalls").exists())

    def test_play_blackhole_refuses_when_the_output_is_not_blackhole(self) -> None:
        wav = self.dir / "fix" / "probe.wav"
        wav.write_bytes(b"")
        (self.dir / "output").write_text("uid-speakers\n")
        result = subprocess.run(
            [str(self.dir / "cfaudio"), "play-blackhole", str(wav)],
            env={"FAKE_DIR": str(self.dir)},
            capture_output=True,
            text=True,
        )
        self.assertEqual(result.returncode, 1)
        self.assertIn("refusing to play", result.stderr)

    def test_the_default_mode_still_pushes_the_pcm_and_plays_nothing(self) -> None:
        (self.dir / "logcat.txt").write_text(self.capture_log())
        (self.dir / "fix" / "sales_insurance.after.pcm").write_bytes(b"")
        (self.dir / "fix" / "sales_insurance.after.wav").write_bytes(b"")
        self.run_script("sales_insurance")
        self.assertIn("sales_insurance.after.pcm", (self.dir / "calls.log").read_text())
        self.assertEqual(self.plays(), [])

    def test_the_decision_of_a_failed_row_is_the_screening_one_not_the_ring_one(self) -> None:
        (self.dir / "logcat.txt").write_text(
            "I/CallFilter( 1): ring: decision Silent\nI/CallFilter( 1): screening: decision Drop\n"
        )
        result = self.run_script("courier")
        self.assertIn("no-pass(decision Drop)", result.stdout)

    def clips_dump(self, *texts: str) -> None:
        nodes = "".join(f'<node text="{text}" resource-id="PKG:id/clip_summary" bounds="[0,0][1,1]" />' for text in texts)
        (self.dir / "ui.xml").write_text(f"<hierarchy>{nodes}</hierarchy>".replace("PKG", PKG))

    def test_clips_all_pushes_three_files_and_passes_when_each_status_shows_its_file(self) -> None:
        self.clips_dump("connecting.wav (1.2 s)", "ask_again.wav (1.4 s)", "cannot_talk.wav (1.6 s)")
        result = self.run_script("clips_all")
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn("| clips_all | clips_settings | clips-all-imported | clips-all-imported | PASS |", self.summary())
        calls = (self.dir / "calls.log").read_text()
        for name in ("connecting.wav", "ask_again.wav", "cannot_talk.wav"):
            self.assertIn(f"files/{name}", calls)
        self.assertIn("ScreeningSettingsActivity", calls)

    def test_clips_all_fails_when_one_status_is_missing(self) -> None:
        self.clips_dump("connecting.wav", "cannot_talk.wav")
        result = self.run_script("clips_all")
        self.assertEqual(result.returncode, 1)
        self.assertIn("clip-not-shown(ask_again.wav) | FAIL", self.summary())

    def test_clips_none_removes_the_files_and_passes_when_each_status_shows_its_rule(self) -> None:
        self.clips_dump(
            "Not imported. The app mutes the caller and rings you with no message.",
            "Not imported. The app asks no second question and passes an unclear call.",
            "Not imported. The app hangs up with no message.",
        )
        result = self.run_script("clips_none")
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn("| clips_none | clips_settings | clips-none-imported | clips-none-imported | PASS |", self.summary())
        self.assertIn("rm -f files/ask_again.wav", (self.dir / "calls.log").read_text())

    def test_clips_none_fails_when_a_clip_still_shows_as_imported(self) -> None:
        self.clips_dump("connecting.wav", "Not imported. The app asks no second question.", "x")
        result = self.run_script("clips_none")
        self.assertEqual(result.returncode, 1)
        self.assertIn("rule-not-shown(mutes the caller and rings you with no message) | FAIL", self.summary())

    # --- Pass-through rows (issue #68): the phone rings again, the harness answers or declines, the note has the outcome ---

    RING_DUMP = """<?xml version='1.0' encoding='UTF-8' standalone='yes' ?>
<hierarchy rotation="0">
  <node text="+48 111 000 006" resource-id="PKG:id/caller_number" bounds="[100,200][500,300]" />
  <node text="" resource-id="PKG:id/call_decline" bounds="[100,1900][300,2100]" />
  <node text="" resource-id="PKG:id/call_draggable" bounds="[450,1900][650,2100]" />
  <node text="" resource-id="PKG:id/call_accept" bounds="[800,1900][1000,2100]" />
</hierarchy>
""".replace("PKG", PKG)
    COURIER_NOTE = "\u00b7 Courier \u00b7 DPD \u00b7 parcel 582124"

    def pass_log(self, *words: str) -> str:
        lines = ["screening: decision Pass", "timing: decision_ms=120 early=false category=courier p=0.95", "pass: ringing", *words]
        return "".join(f"1700000000.{i:03d}  1  1 I CallFilter: {line}\n" for i, line in enumerate(lines))

    def rows(self, direction: str, outcome: str) -> None:
        (self.dir / "rows").write_text(
            f"Row: 0 direction={direction}, number=+48111000006, started_at=1, duration=3, note={outcome} {self.COURIER_NOTE}\n"
        )

    def ring_phone(self, *words: str) -> None:
        (self.dir / "logcat.txt").write_text(self.pass_log(*words))
        (self.dir / "callstate-on-call").write_text("2\n")
        (self.dir / "ui.xml").write_text(self.RING_DUMP)
        (self.dir / "top").touch()

    def test_pass_answer_swipes_to_answer_and_checks_the_mic_before_and_after(self) -> None:
        self.ring_phone("pass: answered")
        self.rows("incoming", "Answered by you")
        result = self.run_script("pass_answer")
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn("| pass_answer | pass_answer | answered-unmuted | answered-unmuted | PASS |", self.summary())
        self.assertTrue((self.dir / "answered").exists())
        calls = self.adb_calls()
        self.assertIn("--method ring_time --arg 20", "\n".join(calls))
        swipe = next(i for i, c in enumerate(calls) if "input swipe 550 2000 900 2000" in c)
        audio = [i for i, c in enumerate(calls) if "dumpsys audio" in c]
        self.assertTrue(any(i < swipe for i in audio) and any(i > swipe for i in audio), calls)

    def test_pass_answer_fails_when_the_mic_is_live_while_the_phone_rings(self) -> None:
        self.ring_phone("pass: answered")
        self.rows("incoming", "Answered by you")
        (self.dir / "mic").write_text("live\n")
        result = self.run_script("pass_answer")
        self.assertEqual(result.returncode, 1)
        self.assertIn("mic-live-while-ringing | FAIL", self.summary())

    def test_pass_answer_fails_when_the_note_has_another_outcome(self) -> None:
        self.ring_phone("pass: answered")
        self.rows("incoming", "Caller left")
        result = self.run_script("pass_answer")
        self.assertEqual(result.returncode, 1)
        self.assertIn("bad-log-row(incoming Caller left", self.summary())

    def test_pass_decline_swipes_to_decline_and_needs_the_cannot_talk_clip_and_the_end_of_the_call(self) -> None:
        self.ring_phone("pass: declined", "route: cannot-talk-start route=SPEAKER state=ACTIVE mode=IN_CALL")
        self.rows("incoming", "Declined by you")
        result = self.run_script("pass_decline")
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn("| pass_decline | pass_decline | declined-cannot-talk | declined-cannot-talk | PASS |", self.summary())
        self.assertTrue((self.dir / "declined").exists())
        self.assertIn("push", "\n".join(self.adb_calls()))  # the clip cannot_talk is imported

    def test_pass_no_answer_sets_the_short_ring_time_and_waits_for_the_timeout(self) -> None:
        self.ring_phone("pass: timeout")
        self.rows("incoming", "No answer")
        (self.dir / "hangup").touch()  # the app ends the call at the end of the ring time
        result = self.run_script("pass_no_answer")
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn("| pass_no_answer | pass_no_answer | timeout-no-answer | timeout-no-answer | PASS |", self.summary())
        calls = "\n".join(self.adb_calls())
        self.assertIn("--method ring_time --arg 10", calls)
        self.assertIn("--method ring_time --arg 20", calls)  # the default again at the end

    def test_pass_caller_left_needs_a_missed_row_with_the_note(self) -> None:
        self.ring_phone("pass: caller_left")
        self.rows("missed", "Caller left")
        result = self.run_script("pass_caller_left")
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn("| pass_caller_left | pass_caller_left | caller-left-missed | caller-left-missed | PASS |", self.summary())

    def test_pass_caller_left_fails_when_the_row_is_not_missed(self) -> None:
        self.ring_phone("pass: caller_left")
        self.rows("incoming", "Caller left")
        result = self.run_script("pass_caller_left")
        self.assertEqual(result.returncode, 1)
        self.assertIn("bad-log-row(incoming", self.summary())

    def test_a_known_person_note_needs_the_words_new_number(self) -> None:
        self.ring_phone()
        (self.dir / "rows").write_text(
            "Row: 0 direction=missed, number=+48111000007, started_at=1, duration=0, "
            "note=Caller left \u00b7 Known person \u00b7 Marek \u00b7 new number\n"
        )
        (self.dir / "logcat.txt").write_text(self.pass_log().replace("category=courier", "category=known_person"))
        result = self.run_script("note_new_number")
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn("| note_new_number | pass_note | note-listed | note-listed | PASS |", self.summary())

    def test_an_unclear_note_has_no_category(self) -> None:
        (self.dir / "rows").write_text(
            "Row: 0 direction=missed, number=+48111000014, started_at=1, duration=0, note=Caller left \u00b7 Courier\n"
        )
        (self.dir / "callstate-on-call").write_text("2\n")
        (self.dir / "logcat.txt").write_text(
            self.pass_log("uplink: live for the ask clip")
        )
        result = self.run_script("note_unclear")
        self.assertEqual(result.returncode, 1, result.stdout + result.stderr)
        self.assertIn("bad-log-row(missed Caller left", self.summary())

    def test_a_name_that_matches_no_row_exits_non_zero(self) -> None:
        self.assertEqual(self.run_script("no_such_row").returncode, 1)

    def test_the_run_stops_when_the_app_has_no_phone_role(self) -> None:
        self.env["FAKE_HOLDER"] = "other.app"
        result = self.run_script("dial_out")
        self.assertEqual(result.returncode, 1)
        self.assertIn("did not get the Phone app role", result.stderr)

    def test_a_real_device_is_refused(self) -> None:
        self.env["ANDROID_SERIAL"] = "R58M123"
        self.assertEqual(self.run_script("dial_out").returncode, 2)


class ScenarioRowsTest(unittest.TestCase):
    """The rows of scenarios.tsv. No device."""

    @staticmethod
    def rows() -> dict[str, list[str]]:
        found = {}
        for line in SCENARIOS.read_text(encoding="utf-8").splitlines():
            if line and not line.startswith("#"):
                parts = line.split("\t")
                found[parts[0]] = parts
        return found

    def test_screened_silent_uses_a_line_that_the_filter_drops(self) -> None:
        # A passed call rings for the owner (issues #66, #67). The silent row must use a dropped line.
        rows = self.rows()
        after = rows["screened_silent"][5]
        dropped = {r[5] for r in rows.values() if r[6] == "drop"}
        passed = {r[5] for r in rows.values() if r[6].startswith("pass")}
        self.assertEqual(rows["screened_silent"][6], "silent")
        self.assertIn(after, dropped)
        self.assertNotIn(after, passed)


if __name__ == "__main__":
    unittest.main()
