"""Tests for scripts/e2e/uplink.py: the samples of `dumpsys telecom`, the phase windows and the verdict. No device."""

from __future__ import annotations

import importlib.util
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

E2E = Path(__file__).parent / "e2e"
SCRIPT = E2E / "uplink.py"
_spec = importlib.util.spec_from_file_location("e2e_uplink", SCRIPT)
uplink = importlib.util.module_from_spec(_spec)
sys.modules["e2e_uplink"] = uplink  # dataclasses look the module up here
_spec.loader.exec_module(uplink)

BASE = 1700000000.0
STATE = "[AudioState isMuted: {muted}, route: {route}, supportedRouteMask: EARPIECE, SPEAKER]"


def raw_sample(at: float, muted: str, route: str, call: int) -> str:
    return f"T {BASE + at:.3f}\n{STATE.format(muted=muted, route=route)}\nmCallState={call}\n"


def raw_run(*parts: tuple[float, float, str, str, int]) -> str:
    """Samples every 0.2 s. A part is (from, to, muted, route, call)."""
    out = []
    for start, stop, muted, route, call in parts:
        steps = int(round((stop - start) / 0.2))
        out.extend(raw_sample(start + 0.2 * i, muted, route, call) for i in range(steps))
    return "".join(out)


def log_line(at: float, text: str) -> str:
    return f"{BASE + at:.3f}  100  100 I CallFilter: {text}\n"


def telecom_line(at: float, muted: str, route: str) -> str:
    """The Telecom line of the Android 16 emulator (a different tag than CallFilter)."""
    state = f"[AudioState isMuted: {muted}, route: {route}, supportedRouteMask: SPEAKER]"
    return f"{BASE + at:.3f}  500  520 D Telecom: CallAudioRouteStateMachine: updateCallAudioState: {state}\n"


def app_audio_line(at: float, muted: str, route: str) -> str:
    return log_line(at, f"audio: muted={muted} route={route}")


def bare_run(start: float, stop: float, call: int) -> str:
    """Samples every 0.2 s with no audio line: `dumpsys telecom` of the emulator has no isMuted line."""
    steps = int(round((stop - start) / 0.2))
    return "".join(f"T {BASE + start + 0.2 * i:.3f}\nmCallState={call}\n" for i in range(steps))


# Fixed times: the greeting plays from 2 s to 6 s, the listen runs to 10 s, the decision comes at 10 s.
PASS_LOG = (
    log_line(1.0, "answer: requested, state RINGING")
    + log_line(2.0, "greeting: playing 4000 ms of the imported greeting")
    + log_line(6.0, "greeting: finished")
    + log_line(6.01, "uplink: muted")
    + log_line(10.0, "uplink: released route=EARPIECE confirmed=true")
    + log_line(10.1, "screening: decision Pass")
    + log_line(10.2, "stt: transcript: dzien dobry kurier")
)
DROP_LOG = (
    log_line(2.0, "greeting: playing 4000 ms of the imported greeting")
    + log_line(6.0, "greeting: finished")
    + log_line(6.01, "uplink: muted")
    + log_line(10.0, "hang-up: uplink muted, disconnect requested")
    + log_line(10.1, "screening: decision Drop")
    + log_line(10.2, "stt: transcript: oferta kredytu")
)
GOOD_PASS = raw_run(
    (0.0, 2.0, "false", "SPEAKER", 2),
    (2.0, 6.0, "false", "SPEAKER", 2),
    (6.0, 10.0, "true", "SPEAKER", 2),
    (10.0, 13.0, "false", "EARPIECE", 2),
)
GOOD_DROP = raw_run(
    (2.0, 6.0, "false", "SPEAKER", 2),
    (6.0, 10.0, "true", "SPEAKER", 2),
    (10.0, 10.4, "true", "SPEAKER", 2),
    (10.4, 13.0, "false", "EARPIECE", 0),
)
EXPECT = uplink.read(str(E2E / "uplink-phases.tsv"))


def verdict(raw: str, log: str, phases: str, heard: bool = False) -> uplink.Verdict:
    return uplink.judge(raw, log, phases.split(","), uplink.parse_expect(EXPECT), heard)


class ParseTest(unittest.TestCase):
    def test_a_sample_has_time_mute_route_and_call_state(self) -> None:
        samples = uplink.parse_raw(raw_sample(1.5, "true", "SPEAKER", 2))
        self.assertEqual(samples, [uplink.Sample(BASE + 1.5, "true", "SPEAKER", "active")])

    def test_call_states_have_names(self) -> None:
        names = [uplink.parse_raw(raw_sample(0, "false", "EARPIECE", state))[0].call for state in (0, 1, 2)]
        self.assertEqual(names, ["ended", "ringing", "active"])

    def test_a_sample_with_no_audio_line_has_unknown_values(self) -> None:
        sample = uplink.parse_raw(f"T {BASE + 1:.3f}\nmCallState=2\n")[0]
        self.assertEqual((sample.muted, sample.route, sample.call), ("?", "?", "active"))

    def test_a_loose_line_is_used_when_the_audio_state_has_no_brackets(self) -> None:
        sample = uplink.parse_raw(f"T {BASE + 1:.3f}\n  isMuted: true\n  route: SPEAKER\nmCallState=2\n")[0]
        self.assertEqual((sample.muted, sample.route), ("true", "SPEAKER"))

    def test_the_audio_state_wins_over_an_earlier_loose_line(self) -> None:
        raw = f"T {BASE + 1:.3f}\nold event isMuted: false\n{STATE.format(muted='true', route='SPEAKER')}\n"
        self.assertEqual(uplink.parse_raw(raw)[0].muted, "true")

    def test_text_before_the_first_time_line_is_ignored(self) -> None:
        self.assertEqual(uplink.parse_raw("noise\nmCallState=2\n"), [])

    def test_a_broken_time_line_is_ignored(self) -> None:
        self.assertEqual(uplink.parse_raw("T not-a-time\n" + STATE.format(muted="true", route="SPEAKER")), [])


class WindowTest(unittest.TestCase):
    def test_a_pass_has_greeting_listen_and_pass_windows(self) -> None:
        windows = uplink.windows(PASS_LOG, ["greeting", "listen", "pass"], BASE + 13.0)
        self.assertEqual([(w.phase, w.start, w.end) for w in windows if w.found], [
            ("greeting", BASE + 2.0, BASE + 6.0),
            ("listen", BASE + 6.0, BASE + 10.0),
            ("pass", BASE + 10.0, BASE + 13.0),
        ])

    def test_a_drop_has_a_drop_window_from_the_hang_up(self) -> None:
        windows = uplink.windows(DROP_LOG, ["listen", "drop"], BASE + 13.0)
        self.assertEqual((windows[1].start, windows[1].end), (BASE + 10.0, BASE + 13.0))

    def test_the_listen_of_a_build_with_no_release_ends_at_the_decision(self) -> None:
        old = log_line(6.0, "greeting: finished") + log_line(9.0, "screening: decision Pass")
        windows = uplink.windows(old, ["listen", "pass"], BASE + 13.0)
        self.assertEqual(windows[0].end, BASE + 9.0)
        self.assertEqual(windows[1].start, BASE + 9.0 + uplink.PASS_FALLBACK_S)

    def test_a_missing_start_line_is_named(self) -> None:
        windows = uplink.windows(log_line(1.0, "answer: requested"), ["greeting"], BASE + 5.0)
        self.assertFalse(windows[0].found)
        self.assertIn("greeting: playing", windows[0].missing)

    def test_lines_of_other_tags_are_ignored(self) -> None:
        other = "1700000001.000  1  1 I Other: greeting: finished\n" + PASS_LOG
        self.assertEqual(uplink.windows(other, ["listen"], BASE + 13.0)[0].start, BASE + 6.0)


class VerdictTest(unittest.TestCase):
    def test_a_good_pass_is_ok(self) -> None:
        result = verdict(GOOD_PASS, PASS_LOG, "greeting,listen,pass", heard=True)
        self.assertTrue(result.ok, result.message)
        self.assertEqual(result.message, "ok")

    def test_a_good_drop_is_ok(self) -> None:
        result = verdict(GOOD_DROP, DROP_LOG, "greeting,listen,drop", heard=True)
        self.assertTrue(result.ok, result.message)

    def test_an_open_microphone_in_the_listen_phase_fails_with_the_phase_and_the_time(self) -> None:
        # The build before #102: the uplink stays live while the app listens.
        raw = raw_run((2.0, 6.0, "false", "SPEAKER", 2), (6.0, 10.0, "false", "SPEAKER", 2), (10.0, 13.0, "false", "SPEAKER", 2))
        result = verdict(raw, PASS_LOG, "greeting,listen,pass")
        self.assertFalse(result.ok)
        self.assertIn("phase listen", result.message)
        self.assertIn("muted=false", result.message)
        self.assertIn("expected muted=true", result.message)
        self.assertIn("+", result.message)

    def test_the_first_wrong_phase_is_the_one_that_is_reported(self) -> None:
        raw = raw_run((2.0, 6.0, "true", "SPEAKER", 2), (6.0, 10.0, "false", "SPEAKER", 2), (10.0, 13.0, "false", "SPEAKER", 2))
        message = verdict(raw, PASS_LOG, "greeting,listen,pass").message
        self.assertIn("phase greeting", message)
        self.assertNotIn("phase listen", message)

    def test_the_speaker_after_a_pass_fails(self) -> None:
        raw = raw_run((2.0, 6.0, "false", "SPEAKER", 2), (6.0, 10.0, "true", "SPEAKER", 2), (10.0, 13.0, "false", "SPEAKER", 2))
        result = verdict(raw, PASS_LOG, "greeting,listen,pass")
        self.assertFalse(result.ok)
        self.assertIn("phase pass", result.message)
        self.assertIn("route=SPEAKER", result.message)

    def test_a_short_unmuted_speaker_after_the_decision_fails_even_inside_the_grace_time(self) -> None:
        # Issue #113: the unmute came before the route change. The state lasts 0.4 s only, the grace time hides it.
        raw = raw_run((2.0, 6.0, "false", "SPEAKER", 2), (6.0, 10.0, "true", "SPEAKER", 2),
                      (10.0, 10.4, "false", "SPEAKER", 2), (10.4, 13.0, "false", "EARPIECE", 2))
        result = verdict(raw, PASS_LOG, "greeting,listen,pass")
        self.assertFalse(result.ok)
        self.assertIn("unmuted on the speaker after the decision", result.message)

    def test_an_unmuted_speaker_after_the_call_ended_is_not_an_echo(self) -> None:
        samples = uplink.parse_raw(GOOD_PASS + raw_run((13.0, 14.0, "false", "SPEAKER", 0)))
        self.assertEqual(uplink.echo_after_decision(samples, PASS_LOG), "")

    BLOCKED_LOG = PASS_LOG.replace("uplink: released route=EARPIECE confirmed=true", "uplink: release blocked route=SPEAKER")

    def test_a_blocked_release_on_the_speaker_with_the_mute_kept_is_ok(self) -> None:
        # Issue #116: the emulator supports the speaker only. The app keeps the uplink muted. That is right.
        raw = raw_run((2.0, 6.0, "false", "SPEAKER", 2), (6.0, 13.0, "true", "SPEAKER", 2))
        result = verdict(raw, self.BLOCKED_LOG, "greeting,listen,pass")
        self.assertTrue(result.ok, result.message)

    def test_a_blocked_release_ends_the_listen_phase(self) -> None:
        windows = uplink.windows(self.BLOCKED_LOG, ["listen"], BASE + 13.0)
        self.assertEqual(windows[0].end, BASE + 10.0)

    def test_a_mute_with_no_blocked_release_fails_the_pass(self) -> None:
        raw = raw_run((2.0, 6.0, "false", "SPEAKER", 2), (6.0, 13.0, "true", "SPEAKER", 2))
        result = verdict(raw, PASS_LOG, "greeting,listen,pass")
        self.assertFalse(result.ok)
        self.assertIn("phase pass", result.message)
        self.assertIn("muted=true", result.message)

    def test_a_blocked_release_does_not_excuse_an_unmuted_speaker(self) -> None:
        raw = raw_run((2.0, 6.0, "false", "SPEAKER", 2), (6.0, 10.0, "true", "SPEAKER", 2), (10.0, 13.0, "false", "SPEAKER", 2))
        result = verdict(raw, self.BLOCKED_LOG, "greeting,listen,pass")
        self.assertFalse(result.ok)
        self.assertIn("route=SPEAKER", result.message)

    def test_a_blocked_release_excuses_the_mute_only_after_the_blocked_line(self) -> None:
        # The pass phase of a build with no release line starts 1.5 s after the decision, so the blocked line comes first.
        late = PASS_LOG.replace("uplink: released route=EARPIECE confirmed=true", "uplink: muted")
        late += log_line(12.8, "uplink: release blocked route=SPEAKER")
        raw = raw_run((2.0, 6.0, "false", "SPEAKER", 2), (6.0, 13.0, "true", "SPEAKER", 2))
        self.assertFalse(verdict(raw, late, "greeting,listen,pass").ok)

    def test_a_mute_that_stays_on_after_a_pass_fails(self) -> None:
        raw = raw_run((2.0, 6.0, "false", "SPEAKER", 2), (6.0, 10.0, "true", "SPEAKER", 2), (10.0, 13.0, "true", "EARPIECE", 2))
        self.assertIn("muted=true", verdict(raw, PASS_LOG, "greeting,listen,pass").message)

    def test_a_call_that_is_still_up_after_a_drop_fails(self) -> None:
        raw = raw_run((2.0, 6.0, "false", "SPEAKER", 2), (6.0, 10.0, "true", "SPEAKER", 2), (10.0, 13.0, "true", "SPEAKER", 2))
        result = verdict(raw, DROP_LOG, "greeting,listen,drop")
        self.assertFalse(result.ok)
        self.assertIn("phase drop", result.message)
        self.assertIn("call=active", result.message)

    def test_the_call_may_need_time_to_end_after_a_drop(self) -> None:
        # Only the last sample of the drop phase must show the ended call.
        self.assertTrue(verdict(GOOD_DROP, DROP_LOG, "drop").ok)

    def test_a_short_wrong_value_in_the_middle_of_a_phase_is_found(self) -> None:
        raw = raw_run((2.0, 6.0, "false", "SPEAKER", 2), (6.0, 8.0, "true", "SPEAKER", 2), (8.0, 8.2, "false", "SPEAKER", 2),
                      (8.2, 10.0, "true", "SPEAKER", 2), (10.0, 13.0, "false", "EARPIECE", 2))
        self.assertFalse(verdict(raw, PASS_LOG, "greeting,listen,pass").ok)

    def test_the_change_at_the_phase_border_is_not_a_failure(self) -> None:
        # The mute comes 0.2 s late and the unmute 0.2 s early: both are inside the grace of the border.
        raw = raw_run((2.0, 6.2, "false", "SPEAKER", 2), (6.2, 9.8, "true", "SPEAKER", 2), (9.8, 13.0, "false", "EARPIECE", 2))
        result = verdict(raw, PASS_LOG, "greeting,listen,pass")
        self.assertTrue(result.ok, result.message)

    def test_no_samples_in_a_phase_fails(self) -> None:
        result = verdict(raw_run((2.0, 6.0, "false", "SPEAKER", 2)), PASS_LOG, "greeting,listen")
        self.assertFalse(result.ok)
        self.assertIn("phase listen: no samples", result.message)

    def test_no_samples_at_all_fails(self) -> None:
        result = verdict("", PASS_LOG, "greeting")
        self.assertFalse(result.ok)
        self.assertIn("no samples", result.message)

    def test_an_unreadable_dump_fails_and_does_not_pass(self) -> None:
        raw = "".join(f"T {BASE + 2.0 + 0.2 * i:.3f}\nmCallState=2\n" for i in range(20))
        result = verdict(raw, PASS_LOG, "greeting")
        self.assertFalse(result.ok)
        self.assertIn("muted=?", result.message)

    def test_a_missing_log_line_fails_with_its_name(self) -> None:
        result = verdict(GOOD_PASS, log_line(1.0, "answer: requested"), "greeting")
        self.assertFalse(result.ok)
        self.assertIn("log line 'greeting: playing'", result.message)

    def test_a_caller_phrase_that_was_not_heard_fails_when_one_is_expected(self) -> None:
        log = PASS_LOG.replace("stt: transcript: dzien dobry kurier", "stt: closed after 4000 ms")
        result = verdict(GOOD_PASS, log, "greeting,listen,pass", heard=True)
        self.assertFalse(result.ok)
        self.assertIn("deaf", result.message)

    def test_no_transcript_is_needed_when_the_caller_says_nothing(self) -> None:
        log = DROP_LOG.replace("stt: transcript: oferta kredytu", "stt: closed after 4000 ms")
        self.assertTrue(verdict(GOOD_DROP, log, "greeting,listen,drop", heard=False).ok)

    def test_an_unknown_phase_fails(self) -> None:
        self.assertIn("unknown phase", verdict(GOOD_PASS, PASS_LOG, "nothing").message)


class LogcatStateTest(unittest.TestCase):
    """Issue #116: the Android 16 emulator has no isMuted line in `dumpsys telecom`. The state comes from logcat."""

    def test_a_telecom_line_gives_the_mute_and_the_route_to_a_sample_with_none(self) -> None:
        log = telecom_line(1.0, "false", "SPEAKER") + telecom_line(6.0, "true", "SPEAKER")
        samples = uplink.fill_from_log(uplink.parse_raw(bare_run(2.0, 8.0, 2)), log)
        self.assertEqual({(s.muted, s.route) for s in samples if s.time < BASE + 6.0}, {("false", "SPEAKER")})
        self.assertEqual({(s.muted, s.route) for s in samples if s.time >= BASE + 6.0}, {("true", "SPEAKER")})

    def test_a_sample_before_every_event_stays_unknown(self) -> None:
        samples = uplink.fill_from_log(uplink.parse_raw(bare_run(0.0, 1.0, 2)), telecom_line(5.0, "true", "SPEAKER"))
        self.assertEqual({(s.muted, s.route) for s in samples}, {("?", "?")})

    def test_the_app_audio_line_gives_the_mute_and_the_route(self) -> None:
        samples = uplink.fill_from_log(uplink.parse_raw(bare_run(2.0, 3.0, 2)), app_audio_line(1.0, "true", "SPEAKER"))
        self.assertEqual({(s.muted, s.route) for s in samples}, {("true", "SPEAKER")})

    def test_the_uplink_lines_of_the_app_give_the_mute(self) -> None:
        log = (telecom_line(1.0, "false", "SPEAKER") + log_line(6.0, "uplink: muted")
               + log_line(10.0, "uplink: released route=EARPIECE confirmed=true"))
        samples = {s.time - BASE: s.muted for s in uplink.fill_from_log(uplink.parse_raw(bare_run(2.0, 12.0, 2)), log)}
        self.assertEqual((samples[3.0], samples[8.0], samples[11.0]), ("false", "true", "false"))

    def test_a_blocked_release_keeps_the_mute(self) -> None:
        log = telecom_line(1.0, "true", "SPEAKER") + log_line(10.0, "uplink: release blocked route=SPEAKER")
        samples = uplink.fill_from_log(uplink.parse_raw(bare_run(11.0, 12.0, 2)), log)
        self.assertEqual({s.muted for s in samples}, {"true"})

    def test_a_hang_up_line_gives_the_mute(self) -> None:
        log = telecom_line(1.0, "false", "SPEAKER") + log_line(10.0, "hang-up: uplink muted, disconnect requested")
        samples = uplink.fill_from_log(uplink.parse_raw(bare_run(11.0, 12.0, 2)), log)
        self.assertEqual({s.muted for s in samples}, {"true"})

    def test_a_value_from_dumpsys_wins_over_the_log(self) -> None:
        samples = uplink.fill_from_log(uplink.parse_raw(raw_sample(2.0, "false", "EARPIECE", 2)), telecom_line(1.0, "true", "SPEAKER"))
        self.assertEqual((samples[0].muted, samples[0].route), ("false", "EARPIECE"))

    def test_a_value_from_the_log_fills_only_the_missing_field(self) -> None:
        raw = f"T {BASE + 2.0:.3f}\n  isMuted: true\nmCallState=2\n"
        samples = uplink.fill_from_log(uplink.parse_raw(raw), telecom_line(1.0, "false", "SPEAKER"))
        self.assertEqual((samples[0].muted, samples[0].route), ("true", "SPEAKER"))

    def test_lines_of_the_log_in_any_order_are_used_by_time(self) -> None:
        log = telecom_line(6.0, "true", "SPEAKER") + telecom_line(1.0, "false", "SPEAKER")
        samples = uplink.fill_from_log(uplink.parse_raw(bare_run(2.0, 3.0, 2)), log)
        self.assertEqual({s.muted for s in samples}, {"false"})

    def test_a_telecom_line_with_no_state_is_ignored(self) -> None:
        log = f"{BASE + 1.0:.3f}  5  5 D Telecom: updateCallAudioState: nothing here\n"
        samples = uplink.fill_from_log(uplink.parse_raw(bare_run(2.0, 3.0, 2)), log)
        self.assertEqual({s.muted for s in samples}, {"?"})

    def test_a_good_emulator_pass_with_a_blocked_release_is_ok(self) -> None:
        log = (telecom_line(1.0, "false", "SPEAKER") + PASS_LOG.replace("uplink: released route=EARPIECE confirmed=true",
               "uplink: release blocked route=SPEAKER") + telecom_line(6.1, "true", "SPEAKER"))
        result = verdict(bare_run(0.0, 13.0, 2), log, "greeting,listen,pass", heard=True)
        self.assertTrue(result.ok, result.message)

    def test_a_good_emulator_drop_is_ok(self) -> None:
        log = telecom_line(1.0, "false", "SPEAKER") + DROP_LOG + telecom_line(6.1, "true", "SPEAKER")
        raw = bare_run(0.0, 10.4, 2) + bare_run(10.4, 13.0, 0)
        result = verdict(raw, log, "greeting,listen,drop", heard=True)
        self.assertTrue(result.ok, result.message)

    def test_the_build_before_115_fails_on_the_emulator(self) -> None:
        # c944fd1: the release unmutes although the route is the speaker. Telecom shows unmuted plus speaker.
        log = (telecom_line(1.0, "false", "SPEAKER") + telecom_line(6.1, "true", "SPEAKER")
               + PASS_LOG.replace("route=EARPIECE", "route=SPEAKER") + telecom_line(10.05, "false", "SPEAKER"))
        result = verdict(bare_run(0.0, 13.0, 2), log, "greeting,listen,pass")
        self.assertFalse(result.ok)
        self.assertIn("route=SPEAKER", result.message)

    def test_no_state_in_the_dump_and_the_log_fails_with_unknown_values(self) -> None:
        result = verdict(bare_run(0.0, 13.0, 2), PASS_LOG, "greeting")
        self.assertFalse(result.ok)
        self.assertIn("muted=?", result.message)

    def test_the_timeline_shows_the_values_from_the_log(self) -> None:
        log = telecom_line(1.0, "false", "SPEAKER") + DROP_LOG + telecom_line(6.1, "true", "SPEAKER")
        row = verdict(bare_run(0.0, 10.4, 2) + bare_run(10.4, 13.0, 0), log, "greeting,listen,drop").timeline.splitlines()[2]
        self.assertEqual(row.split("\t")[4:7], ["true", "SPEAKER", "active"])


class TimelineTest(unittest.TestCase):
    def test_the_timeline_has_one_row_per_phase_and_no_audio_or_text(self) -> None:
        result = verdict(GOOD_PASS, PASS_LOG, "greeting,listen,pass")
        rows = [row.split("\t") for row in result.timeline.splitlines()]
        self.assertEqual(rows[0], ["phase", "from_s", "to_s", "samples", "muted", "route", "call", "result"])
        self.assertEqual([row[0] for row in rows[1:]], ["greeting", "listen", "pass"])
        listen = rows[2]
        self.assertEqual((listen[4], listen[5], listen[6], listen[7]), ("true", "SPEAKER", "active", "ok"))
        self.assertNotIn("kurier", result.timeline)

    def test_a_wrong_phase_is_marked_in_the_timeline(self) -> None:
        raw = raw_run((2.0, 6.0, "false", "SPEAKER", 2), (6.0, 10.0, "false", "SPEAKER", 2))
        self.assertIn("FAIL", verdict(raw, PASS_LOG, "greeting,listen").timeline.splitlines()[2])


class ExpectTest(unittest.TestCase):
    def test_the_table_has_the_four_phases_of_the_issue(self) -> None:
        table = uplink.parse_expect(EXPECT)
        self.assertEqual((table["greeting"].muted, table["greeting"].route), ("false", "speaker"))
        self.assertEqual(table["listen"].muted, "true")
        self.assertEqual((table["pass"].muted, table["pass"].route), ("released", "not-speaker"))
        self.assertEqual(table["drop"].call, "ended")

    def test_comments_and_blank_lines_are_skipped(self) -> None:
        self.assertEqual(list(uplink.parse_expect("# x\n\nlisten\ttrue\tany\tany\talways\n")), ["listen"])


# Issue #66: after a pass the connecting clip plays (uplink live), then the phone rings for the owner (uplink muted).
# Nobody answers: at 30 s the ring time ends, the cannot_talk clip plays (uplink live) and the call ends.
RING_LOG = (
    log_line(2.0, "greeting: playing 4000 ms of the imported greeting")
    + log_line(6.0, "greeting: finished")
    + log_line(6.01, "uplink: muted")
    + log_line(9.0, "uplink: live for the ask clip")
    + log_line(10.0, "uplink: muted")
    + log_line(10.1, "pass: ringing")
    + log_line(10.2, "screening: decision Pass")
    + log_line(10.3, "stt: transcript: dzien dobry kurier")
    + log_line(30.0, "pass: timeout")
    + log_line(30.1, "uplink: live for the ask clip")
    + log_line(32.0, "hang-up: uplink muted, disconnect requested")
)
GOOD_RING = raw_run(
    (2.0, 6.0, "false", "SPEAKER", 2),
    (6.0, 9.0, "true", "SPEAKER", 2),
    (9.0, 10.0, "false", "SPEAKER", 2),
    (10.0, 30.0, "true", "SPEAKER", 2),
    (30.0, 32.0, "false", "SPEAKER", 2),
    (32.0, 34.0, "true", "SPEAKER", 0),
)


class RingingTest(unittest.TestCase):
    def test_the_ringing_window_runs_from_the_ring_to_the_end_of_the_ring(self) -> None:
        windows = uplink.windows(RING_LOG, ["greeting", "listen", "ringing"], BASE + 34.0)
        self.assertEqual([(w.phase, w.start, w.end) for w in windows if w.found], [
            ("greeting", BASE + 2.0, BASE + 6.0),
            ("listen", BASE + 6.0, BASE + 9.0),
            ("ringing", BASE + 10.1, BASE + 30.0),
        ])

    def test_each_end_line_of_the_pass_through_ends_the_ring(self) -> None:
        for word in ("answered", "declined", "timeout", "caller_left", "failed"):
            log = log_line(10.1, "pass: ringing") + log_line(20.0, f"pass: {word}")
            self.assertEqual(uplink.windows(log, ["ringing"], BASE + 34.0)[0].end, BASE + 20.0, word)

    def test_a_ring_with_no_end_line_runs_to_the_last_sample(self) -> None:
        log = log_line(10.1, "pass: ringing")
        self.assertEqual(uplink.windows(log, ["ringing"], BASE + 34.0)[0].end, BASE + 34.0)

    def test_a_muted_ring_that_times_out_passes_with_the_clip_after_the_ring(self) -> None:
        result = verdict(GOOD_RING, RING_LOG, "greeting,listen,ringing", heard=True)
        self.assertTrue(result.ok, result.message)

    def test_an_open_uplink_during_the_ring_fails(self) -> None:
        raw = raw_run(
            (2.0, 6.0, "false", "SPEAKER", 2),
            (6.0, 9.0, "true", "SPEAKER", 2),
            (9.0, 10.0, "false", "SPEAKER", 2),
            (10.0, 14.0, "true", "SPEAKER", 2),
            (14.0, 16.0, "false", "SPEAKER", 2),
            (16.0, 30.0, "true", "SPEAKER", 2),
        )
        result = verdict(raw, RING_LOG, "greeting,listen,ringing")
        self.assertFalse(result.ok)
        self.assertIn("phase ringing", result.message)
        self.assertIn("muted=false", result.message)

    def test_a_ring_that_never_started_fails_with_the_missing_line(self) -> None:
        result = verdict(GOOD_RING, PASS_LOG, "ringing")
        self.assertFalse(result.ok)
        self.assertIn("pass: ringing", result.message)

    def test_the_live_uplink_of_a_clip_is_read_from_the_log(self) -> None:
        self.assertEqual(uplink.app_event("uplink: live for the ask clip"), ("false", None))
        self.assertEqual(uplink.app_event("uplink: muted"), ("true", None))

    def test_the_table_has_the_ringing_phase(self) -> None:
        row = uplink.parse_expect(EXPECT)["ringing"]
        self.assertEqual((row.muted, row.route, row.call, row.check), ("true", "any", "active", "always"))


class CommandLineTest(unittest.TestCase):
    def run_cli(self, raw: str, log: str, phases: str, heard: str = "") -> tuple[subprocess.CompletedProcess, str]:
        with tempfile.TemporaryDirectory() as tmp:
            base = Path(tmp)
            (base / "raw.txt").write_text(raw)
            (base / "log.txt").write_text(log)
            args = [sys.executable, "-I", str(SCRIPT), "verdict", str(base / "raw.txt"), str(base / "log.txt"), phases,
                    str(E2E / "uplink-phases.tsv"), str(base / "timeline.tsv")]
            result = subprocess.run([*args, *([heard] if heard else [])], capture_output=True, text=True)
            timeline = (base / "timeline.tsv").read_text() if (base / "timeline.tsv").exists() else ""
            return result, timeline

    def test_ok_prints_ok_and_writes_the_timeline(self) -> None:
        result, timeline = self.run_cli(GOOD_PASS, PASS_LOG, "greeting,listen,pass", "heard")
        self.assertEqual((result.returncode, result.stdout.strip()), (0, "ok"), result.stderr)
        self.assertIn("listen", timeline)

    def test_a_wrong_phase_exits_with_1_and_prints_the_message(self) -> None:
        raw = raw_run((2.0, 6.0, "false", "SPEAKER", 2), (6.0, 10.0, "false", "SPEAKER", 2))
        result, timeline = self.run_cli(raw, PASS_LOG, "greeting,listen")
        self.assertEqual(result.returncode, 1)
        self.assertIn("phase listen", result.stdout)
        self.assertIn("FAIL", timeline)

    def test_the_scenario_table_lists_the_four_seam_rows(self) -> None:
        rows = {
            line.split("\t")[0]: line.split("\t")[1].strip()
            for line in (E2E / "uplink.tsv").read_text().splitlines()
            if line.strip() and not line.startswith("#")
        }
        self.assertEqual(
            rows,
            {
                "courier": "greeting,listen,ringing",
                "sales_finance": "greeting,listen,drop",
                "silent_caller": "greeting,listen,ringing",
                "new_number": "greeting,listen,ringing",
            },
        )

    def test_bad_usage_exits_with_2(self) -> None:
        self.assertEqual(subprocess.run([sys.executable, "-I", str(SCRIPT)], capture_output=True).returncode, 2)


if __name__ == "__main__":
    unittest.main()
