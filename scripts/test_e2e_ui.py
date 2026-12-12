"""Tests for scripts/e2e/ui.py: uiautomator dump search, provider rows and the summary table. No device, no network."""

from __future__ import annotations

import importlib.util
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

SCRIPT = Path(__file__).parent / "e2e" / "ui.py"
_spec = importlib.util.spec_from_file_location("e2e_ui", SCRIPT)
ui = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(ui)

DUMP = """<?xml version='1.0' encoding='UTF-8' standalone='yes' ?>
<hierarchy rotation="0">
  <node text="" resource-id="" class="android.widget.FrameLayout" content-desc="" bounds="[0,0][1080,2400]">
    <node text="+48 111 000 009" resource-id="io.github.tomiwu.callfilter.debug:id/dialpad_input" content-desc="" bounds="[100,200][500,300]" />
    <node text="" resource-id="io.github.tomiwu.callfilter.debug:id/dialpad_call_button" content-desc="Call number" bounds="[400,2000][600,2200]" />
    <node text="Unknown caller: finance offer (dropped)" resource-id="io.github.tomiwu.callfilter.debug:id/item_recents_note" content-desc="" bounds="[10,10][30,30]" />
  </node>
</hierarchy>
"""

ROWS = (
    "Row: 0 direction=dropped_by_filter, number=+48111000004, started_at=1, duration=0, "
    "note=Unknown caller: finance offer (dropped)\n"
    "Row: 1 direction=outgoing, number=+48111000009, started_at=2, duration=3, note=\n"
    "Row: 2 direction=missed, number=+48111000001, started_at=3, duration=0, note=\n"
)


class FindTest(unittest.TestCase):
    def test_center_of_a_node_found_by_the_end_of_its_resource_id(self) -> None:
        self.assertEqual(ui.center(DUMP, "dialpad_call_button"), (500, 2100))

    def test_resource_id_must_match_a_whole_name(self) -> None:
        self.assertIsNone(ui.center(DUMP, "call_button"))

    def test_unknown_id_gives_none(self) -> None:
        self.assertIsNone(ui.center(DUMP, "call_end"))

    def test_a_node_with_bad_bounds_gives_none(self) -> None:
        bad = '<hierarchy><node resource-id="a:id/x" bounds="[1,2]" /></hierarchy>'
        self.assertIsNone(ui.center(bad, "x"))

    def test_dump_with_a_broken_xml_has_no_nodes(self) -> None:
        self.assertIsNone(ui.center("not xml", "x"))
        self.assertFalse(ui.has_text("not xml", "x"))


class TextTest(unittest.TestCase):
    def test_has_text_finds_a_part_of_a_text(self) -> None:
        self.assertTrue(ui.has_text(DUMP, "finance offer (dropped)"))

    def test_has_text_is_false_for_other_text(self) -> None:
        self.assertFalse(ui.has_text(DUMP, "courier"))

    def test_has_digits_ignores_spaces_and_signs(self) -> None:
        self.assertTrue(ui.has_digits(DUMP, "+48111000009"))

    def test_has_digits_is_false_for_another_number(self) -> None:
        self.assertFalse(ui.has_digits(DUMP, "+48111000006"))

    def test_has_digits_finds_a_number_that_has_no_country_code(self) -> None:
        self.assertTrue(ui.has_digits(DUMP.replace("+48 111 000 009", "111000009"), "+48111000009"))


class RowsTest(unittest.TestCase):
    def test_rows_of_a_number_give_direction_and_note(self) -> None:
        self.assertEqual(
            ui.rows_for(ROWS, "+48111000004"),
            [("dropped_by_filter", "Unknown caller: finance offer (dropped)")],
        )

    def test_a_row_with_no_note_gives_an_empty_note(self) -> None:
        self.assertEqual(ui.rows_for(ROWS, "+48111000009"), [("outgoing", "")])

    def test_no_row_for_a_number_that_is_not_there(self) -> None:
        self.assertEqual(ui.rows_for(ROWS, "+48111000099"), [])

    def test_no_rows_text_gives_no_rows(self) -> None:
        self.assertEqual(ui.rows_for("No result found.\n", "+48111000004"), [])


class SummaryTest(unittest.TestCase):
    def test_summary_is_one_table_with_a_total_line(self) -> None:
        tsv = (
            "scenario\tkind\texpect\tgot\tresult\tuplink\tseconds\n"
            "courier\tincoming\tpass\tpass\tPASS\tok\t12\n"
            "dial_out\tdial_out\tx\ty\tFAIL\t-\t30\n"
        )
        md = ui.summary(tsv)
        self.assertIn("| Scenario | Kind | Expected | Got | Result | Uplink | Seconds |", md)
        self.assertIn("| courier | incoming | pass | pass | PASS | ok | 12 |", md)
        self.assertIn("| dial_out | dial_out | x | y | FAIL | - | 30 |", md)
        self.assertIn("1 of 2 passed", md)
        self.assertEqual(md.count("| Scenario |"), 1)

    def test_summary_escapes_a_pipe_in_a_cell(self) -> None:
        md = ui.summary("scenario\tkind\texpect\tgot\tresult\tuplink\tseconds\na\tincoming\tb\tc|d\tFAIL\t-\t1\n")
        self.assertIn("c\\|d", md)

    def test_summary_of_no_rows_says_nothing_ran(self) -> None:
        self.assertIn("0 of 0 passed", ui.summary("scenario\tkind\texpect\tgot\tresult\tuplink\tseconds\n"))

STT_CLOSED = "I/CallFilter( 1): stt: closed after 3100 ms, reads=31 zeroReads=4 peak=13391"
MIC_CLOSED = "I/CallFilter( 1): mic-timing: closed, reads=20 zeroReads=6 peak=9000 fullScaleReads=1 firstFullScaleRead=3"


class CaptureTest(unittest.TestCase):
    def test_reads_zero_reads_and_peak_are_summed_over_both_capture_windows(self) -> None:
        got = ui.capture("\n".join([MIC_CLOSED, STT_CLOSED, "I/CallFilter( 1): stt: transcript: dzien dobry kurier"]))
        self.assertEqual(got, ui.Capture(reads=51, zero_reads=10, peak=13391, transcript="dzien dobry kurier"))
        self.assertFalse(got.all_zero)

    def test_the_last_transcript_wins(self) -> None:
        log = "stt: transcript: a\nstt: transcript: kurier z paczka\n"
        self.assertEqual(ui.capture(log).transcript, "kurier z paczka")

    def test_a_log_with_no_capture_line_has_no_numbers(self) -> None:
        got = ui.capture("I/CallFilter( 1): screening: decision Drop\n")
        self.assertEqual(got, ui.Capture(reads=0, zero_reads=0, peak=0, transcript=""))
        self.assertFalse(got.all_zero)

    def test_a_capture_of_only_zero_reads_is_all_zero(self) -> None:
        got = ui.capture("stt: closed after 10100 ms, reads=101 zeroReads=101 peak=0\n")
        self.assertTrue(got.all_zero)

    def test_the_command_prints_one_tab_line_with_dashes_for_a_missing_value(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            log = Path(tmp) / "l.log"
            log.write_text(STT_CLOSED + "\n")
            ok = subprocess.run([sys.executable, "-I", str(SCRIPT), "capture", str(log)], capture_output=True, text=True)
            log.write_text("nothing\n")
            none = subprocess.run([sys.executable, "-I", str(SCRIPT), "capture", str(log)], capture_output=True, text=True)
        self.assertEqual(ok.stdout, "31\t4\t13391\t-\n")
        self.assertEqual(none.stdout, "-\t-\t-\t-\n")


class SummaryColumnsTest(unittest.TestCase):
    def test_extra_columns_of_the_header_get_a_title(self) -> None:
        tsv = (
            "scenario\tkind\texpect\tgot\tresult\tuplink\tseconds\tpeak\tzeroReads\ttranscript\n"
            "courier\tincoming\tpass\tpass\tPASS\tok\t12\t13391\t10\tdzien dobry\n"
        )
        md = ui.summary(tsv)
        self.assertIn("| Scenario | Kind | Expected | Got | Result | Uplink | Seconds | Peak | Zero reads | Transcript |", md)
        self.assertIn("| courier | incoming | pass | pass | PASS | ok | 12 | 13391 | 10 | dzien dobry |", md)


class CommandLineTest(unittest.TestCase):
    def run_ui(self, *args: str) -> subprocess.CompletedProcess:
        return subprocess.run([sys.executable, "-I", str(SCRIPT), *args], capture_output=True, text=True)

    def test_tap_point_prints_x_and_y(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            dump = Path(tmp) / "d.xml"
            dump.write_text(DUMP)
            result = self.run_ui("point", str(dump), "dialpad_call_button")
        self.assertEqual((result.returncode, result.stdout.strip()), (0, "500 2100"))

    def test_point_exits_with_1_when_the_id_is_missing(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            dump = Path(tmp) / "d.xml"
            dump.write_text(DUMP)
            self.assertEqual(self.run_ui("point", str(dump), "call_end").returncode, 1)

    def test_text_and_digits_commands_use_the_exit_code(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            dump = Path(tmp) / "d.xml"
            dump.write_text(DUMP)
            self.assertEqual(self.run_ui("text", str(dump), "finance offer").returncode, 0)
            self.assertEqual(self.run_ui("text", str(dump), "courier").returncode, 1)
            self.assertEqual(self.run_ui("digits", str(dump), "+48111000009").returncode, 0)
            self.assertEqual(self.run_ui("digits", str(dump), "+48111000006").returncode, 1)

    def test_rows_command_prints_direction_and_note(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            rows = Path(tmp) / "r.txt"
            rows.write_text(ROWS)
            result = self.run_ui("rows", str(rows), "+48111000004")
        self.assertEqual(result.stdout.strip(), "dropped_by_filter\tUnknown caller: finance offer (dropped)")

    def test_bad_usage_exits_with_2(self) -> None:
        self.assertEqual(self.run_ui("nope").returncode, 2)


if __name__ == "__main__":
    unittest.main()


LOG = (
    "1700000000.100  100  100 I CallFilter: ring: decision Ring, answer after 5000 ms\n"
    "1700000002.500  100  100 I CallFilter: call-state: ACTIVE\n"
    "1700000005.150  100  100 I CallFilter: answer: requested, state RINGING\n"
    "1700000009.000  100  100 I CallFilter: answer: requested, state RINGING\n"
)


class GapTest(unittest.TestCase):
    def test_gap_is_the_time_between_the_first_lines_of_two_texts(self) -> None:
        self.assertAlmostEqual(ui.gap_seconds(LOG, "decision Ring, answer after", "answer: requested"), 5.05, places=2)

    def test_gap_is_none_when_a_line_is_missing(self) -> None:
        self.assertIsNone(ui.gap_seconds(LOG, "decision Ring", "hang-up:"))
        self.assertIsNone(ui.gap_seconds(LOG, "nothing", "answer: requested"))
        self.assertIsNone(ui.gap_seconds("", "a", "b"))

    def test_lines_of_other_tags_are_ignored(self) -> None:
        other = "1700000001.000  1  1 I Other: answer: requested\n" + LOG
        self.assertAlmostEqual(ui.gap_seconds(other, "decision Ring", "answer: requested"), 5.05, places=2)

    def test_the_command_prints_the_gap_and_exits_non_zero_without_it(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "log.txt"
            path.write_text(LOG)
            ok = subprocess.run(
                [sys.executable, "-I", str(SCRIPT), "gap", str(path), "answer after", "answer: requested"],
                capture_output=True,
                text=True,
            )
            missing = subprocess.run(
                [sys.executable, "-I", str(SCRIPT), "gap", str(path), "answer after", "nothing"],
                capture_output=True,
                text=True,
            )
        self.assertEqual((ok.returncode, ok.stdout), (0, "5.05\n"))
        self.assertEqual((missing.returncode, missing.stdout), (1, ""))


AUDIO_MUTED = "- mic mute FromSwitch=false FromRestrictions=false FromApi=true FromUid=false\n"
AUDIO_LIVE = "- mic mute FromSwitch=false FromRestrictions=false FromApi=false FromUid=false\n"


class MicMuteTest(unittest.TestCase):
    """The mic mute state in `dumpsys audio` (issue #68)."""

    def test_a_true_flag_means_muted(self) -> None:
        self.assertEqual(ui.mic_state("x\n" + AUDIO_MUTED + "y\n"), "muted")

    def test_all_flags_false_means_live(self) -> None:
        self.assertEqual(ui.mic_state(AUDIO_LIVE), "live")

    def test_the_old_one_line_format_is_read(self) -> None:
        self.assertEqual(ui.mic_state("Microphone: Muted: true\n"), "muted")
        self.assertEqual(ui.mic_state("Microphone: Muted: false\n"), "live")

    def test_a_dump_with_no_mic_line_has_an_unknown_state(self) -> None:
        self.assertEqual(ui.mic_state("nothing here\n"), "unknown")
        self.assertEqual(ui.mic_state(""), "unknown")

    def test_a_mic_line_with_no_flag_has_an_unknown_state(self) -> None:
        self.assertEqual(ui.mic_state("microphone: muted\n"), "unknown")

    def test_a_muted_line_wins_over_a_live_one(self) -> None:
        self.assertEqual(ui.mic_state(AUDIO_LIVE + AUDIO_MUTED), "muted")

    def test_the_command_prints_the_state(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "audio.txt"
            path.write_text(AUDIO_MUTED)
            done = subprocess.run([sys.executable, "-I", str(SCRIPT), "mic", str(path)], capture_output=True, text=True)
        self.assertEqual((done.returncode, done.stdout), (0, "muted\n"))


class NoteSpecTest(unittest.TestCase):
    """The provider rows of a number and the spec of a note (issue #68)."""

    ROWS_PASS = (
        "Row: 0 direction=missed, number=+48111000006, started_at=1, duration=0, "
        "note=Caller left \u00b7 Known person \u00b7 Marek \u00b7 new number\n"
    )

    def test_a_note_fits_when_it_begins_with_the_start(self) -> None:
        self.assertTrue(ui.note_matches(self.ROWS_PASS, "+48111000006", "Caller left \u00b7 Known person"))

    def test_a_note_does_not_fit_another_number_or_start(self) -> None:
        self.assertFalse(ui.note_matches(self.ROWS_PASS, "+48111000007", "Caller left"))
        self.assertFalse(ui.note_matches(self.ROWS_PASS, "+48111000006", "Passed"))

    def test_each_word_after_the_bar_must_be_in_the_note(self) -> None:
        self.assertTrue(ui.note_matches(self.ROWS_PASS, "+48111000006", "Caller left|new number;Marek"))
        self.assertFalse(ui.note_matches(self.ROWS_PASS, "+48111000006", "Caller left|new number;Anna"))

    def test_a_word_with_a_bang_must_not_be_in_the_note(self) -> None:
        self.assertTrue(ui.note_matches(self.ROWS_PASS, "+48111000006", "Caller left|!Courier"))
        self.assertFalse(ui.note_matches(self.ROWS_PASS, "+48111000006", "Caller left|!Marek"))

    def test_the_command_exits_with_the_answer(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "rows.txt"
            path.write_text(self.ROWS_PASS)
            args = [sys.executable, "-I", str(SCRIPT), "note", str(path), "+48111000006"]
            yes = subprocess.run([*args, "Caller left|new number"], capture_output=True, text=True)
            no = subprocess.run([*args, "Passed"], capture_output=True, text=True)
        self.assertEqual((yes.returncode, no.returncode), (0, 1))
