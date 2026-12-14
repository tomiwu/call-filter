"""Tests for scripts/e2e/mac.py and scripts/e2e/mac-run.sh with fake tools: the host check, the APK, the two phases,
the echo guard, the table and the cleanup. No device, no audio, no network."""

from __future__ import annotations

import importlib.util
import os
import subprocess
import tempfile
import unittest
import zipfile
from pathlib import Path

E2E = Path(__file__).parent / "e2e"
MAC_RUN = E2E / "mac-run.sh"
_spec = importlib.util.spec_from_file_location("e2e_mac", E2E / "mac.py")
mac = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(mac)
_ui_spec = importlib.util.spec_from_file_location("e2e_ui", E2E / "ui.py")
ui = importlib.util.module_from_spec(_ui_spec)
_ui_spec.loader.exec_module(ui)

RESULT_HEADER = "scenario\tkind\texpect\tgot\tresult\tuplink\tseconds\tpeak\tzeroReads\ttranscript\n"
UPLINK_ROWS = {"courier", "sales_finance", "silent_caller", "new_number"}
SCENARIOS = [
    ["contact_rings", "+1", "yes", "yes", "-", "-", "ring"],
    ["silent_caller", "+3", "no", "yes", "-", "-", "pass-ask"],
    ["courier", "+6", "no", "yes", "-", "Kurier", "pass"],
    ["robocall_first", "+8", "no", "yes", "Halo", "Oferta", "drop"],
]


def result_line(name: str, result: str = "PASS", uplink: str = "-") -> str:
    got = "x" if result == "PASS" else "y"
    return f"{name}\tincoming\tx\t{got}\t{result}\t{uplink}\t5\t100\t0\ttext\n"


def table(*lines: str) -> str:
    return RESULT_HEADER + "".join(lines)


MODEL = "assets/vosk-model-small-pl-0.22"


def write_apk(path: Path, with_model: bool = True) -> None:
    """A small zip that stands for an APK. With the model it has the files of the Vosk asset folder."""
    with zipfile.ZipFile(path, "w") as apk:
        apk.writestr("classes.dex", "x")
        if with_model:
            apk.writestr(f"{MODEL}/uuid", "u")
            apk.writestr(f"{MODEL}/am/final.mdl", "m")


class ApkModelTest(unittest.TestCase):
    def setUp(self) -> None:
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.dir = Path(tmp.name)

    def test_an_apk_with_the_model_folder_has_the_model(self) -> None:
        write_apk(self.dir / "a.apk")
        self.assertTrue(mac.apk_has_model(str(self.dir / "a.apk")))

    def test_an_apk_with_no_model_folder_has_no_model(self) -> None:
        write_apk(self.dir / "a.apk", with_model=False)
        self.assertFalse(mac.apk_has_model(str(self.dir / "a.apk")))

    def test_a_file_name_that_only_starts_like_the_model_folder_is_not_the_model(self) -> None:
        with zipfile.ZipFile(self.dir / "a.apk", "w") as apk:
            apk.writestr(f"{MODEL}-other/uuid", "u")
        self.assertFalse(mac.apk_has_model(str(self.dir / "a.apk")))

    def test_a_missing_file_and_a_file_that_is_not_a_zip_have_no_model(self) -> None:
        (self.dir / "bad.apk").write_bytes(b"not a zip")
        self.assertFalse(mac.apk_has_model(str(self.dir / "bad.apk")))
        self.assertFalse(mac.apk_has_model(str(self.dir / "none.apk")))

    def test_the_command_exit_code_follows_the_check(self) -> None:
        write_apk(self.dir / "a.apk")
        write_apk(self.dir / "b.apk", with_model=False)
        self.assertEqual(mac.run(["apk-model", str(self.dir / "a.apk")]), 0)
        self.assertEqual(mac.run(["apk-model", str(self.dir / "b.apk")]), 1)
        self.assertEqual(mac.run(["apk-model"]), 2)


class MicRowsTest(unittest.TestCase):
    def test_a_row_with_a_caller_line_or_an_uplink_check_runs_with_the_microphone(self) -> None:
        self.assertEqual(
            mac.mic_rows(SCENARIOS, {"silent_caller"}, []), ["silent_caller", "courier", "robocall_first"]
        )

    def test_a_row_with_no_caller_line_and_no_uplink_check_has_no_microphone_run(self) -> None:
        self.assertNotIn("contact_rings", mac.mic_rows(SCENARIOS, {"silent_caller"}, []))

    def test_chosen_rows_limit_the_microphone_rows(self) -> None:
        self.assertEqual(mac.mic_rows(SCENARIOS, {"silent_caller"}, ["courier", "contact_rings", "dial_out"]), ["courier"])

    def test_the_real_scenario_files_give_microphone_rows(self) -> None:
        scenarios, uplink = mac.read_rows(str(E2E / "scenarios.tsv")), mac.read_rows(str(E2E / "uplink.tsv"))
        rows = mac.mic_rows(scenarios, {f[0] for f in uplink}, [])
        self.assertTrue({f[0] for f in uplink} <= set(rows))
        self.assertNotIn("contact_rings", rows)


class MergeTest(unittest.TestCase):
    def setUp(self) -> None:
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.dir = Path(tmp.name)

    def write(self, name: str, text: str) -> str:
        path = self.dir / name
        path.write_text(text)
        return str(path)

    def merged(self, seam: str, mic: str, select: list[str] | None = None, elapsed: int = 100, mic_code: int = 0) -> list[list[str]]:
        phases = [("seam", self.write("seam.tsv", seam), 0), ("mic", self.write("mic.tsv", mic), mic_code)]
        text = mac.merge(phases, UPLINK_ROWS, select or [], elapsed, 720)
        return [line.split("\t") for line in text.splitlines()]

    def by_name(self, rows: list[list[str]], name: str) -> list[str]:
        return next(r for r in rows if r[1] == name)

    def good_mic(self) -> str:
        return table(*(result_line(n, "PASS", "ok") for n in sorted(UPLINK_ROWS)))

    def test_the_table_has_the_phase_first_and_one_row_for_each_result(self) -> None:
        rows = self.merged(table(result_line("courier")), self.good_mic())
        self.assertEqual(rows[0][:3], ["phase", "scenario", "kind"])
        self.assertEqual([r[0] for r in rows if r[1] == "courier"], ["seam", "mic"])

    def test_the_echo_guard_passes_when_every_uplink_row_is_ok_in_the_microphone_phase(self) -> None:
        guard = self.by_name(self.merged(table(), self.good_mic()), "echo_guard")
        self.assertEqual((guard[4], guard[5]), ("uplink-muted", "PASS"))

    def test_the_echo_guard_fails_for_an_open_uplink_and_names_the_row(self) -> None:
        bad = table(result_line("courier", "FAIL", "phase listen: muted=false, expected muted=true"),
                    *(result_line(n, "PASS", "ok") for n in sorted(UPLINK_ROWS - {"courier"})))
        guard = self.by_name(self.merged(table(), bad), "echo_guard")
        self.assertEqual(guard[5], "FAIL")
        self.assertIn("courier:phase listen: muted=false", guard[4])

    def test_the_echo_guard_fails_for_an_uplink_row_that_did_not_run(self) -> None:
        guard = self.by_name(self.merged(table(), table(result_line("courier", "PASS", "ok"))), "echo_guard")
        self.assertEqual(guard[5], "FAIL")
        self.assertIn("silent_caller:not-run", guard[4])

    def test_the_echo_guard_fails_for_a_row_that_has_no_uplink_check(self) -> None:
        guard = self.by_name(self.merged(table(), table(result_line("courier", "PASS", "-"))), "echo_guard")
        self.assertIn("courier:-", guard[4])

    def test_the_echo_guard_covers_only_the_selected_uplink_rows(self) -> None:
        rows = self.merged(table(), table(result_line("courier", "PASS", "ok")), select=["courier", "dial_out"])
        self.assertEqual(self.by_name(rows, "echo_guard")[5], "PASS")

    def test_no_echo_guard_row_when_no_selected_row_has_an_uplink_check(self) -> None:
        rows = self.merged(table(), table(), select=["dial_out"])
        self.assertNotIn("echo_guard", [r[1] for r in rows])

    def test_a_phase_with_a_setup_error_has_a_fail_row(self) -> None:
        rows = self.merged(table(), "", mic_code=2)
        run = next(r for r in rows if r[0] == "mic" and r[1] == "run")
        self.assertEqual((run[4], run[5]), ("exit-2", "FAIL"))

    def test_a_phase_that_wrote_no_result_file_has_a_fail_row(self) -> None:
        phases = [("seam", str(self.dir / "none.tsv"), 1)]
        rows = [l.split("\t") for l in mac.merge(phases, set(), [], 1, 720).splitlines()]
        self.assertEqual((rows[1][4], rows[1][5]), ("no-results", "FAIL"))

    def test_a_phase_with_exit_0_and_an_empty_table_has_a_fail_row(self) -> None:
        path = self.dir / "empty.tsv"
        path.write_text(table(), encoding="utf-8")
        rows = [l.split("\t") for l in mac.merge([("seam", str(path), 0)], set(), [], 1, 720).splitlines()]
        self.assertEqual((rows[1][4], rows[1][5]), ("no-results", "FAIL"))

    def test_the_time_budget_row_fails_over_the_limit(self) -> None:
        rows = self.merged(table(), self.good_mic(), elapsed=721)
        budget = self.by_name(rows, "time_budget")
        self.assertEqual((budget[4], budget[5], budget[7]), ("721s-over-720s", "FAIL", "721"))

    def test_the_time_budget_row_passes_within_the_limit(self) -> None:
        self.assertEqual(self.by_name(self.merged(table(), self.good_mic(), elapsed=720), "time_budget")[5], "PASS")

    def test_failed_is_true_for_a_fail_row_and_for_an_empty_table(self) -> None:
        header = "\t".join(mac.HEADER) + "\n"
        self.assertFalse(mac.failed(header + "\t".join(mac.row("a", "b", "c", "x", "x")) + "\n"))
        self.assertTrue(mac.failed(header + "\t".join(mac.row("a", "b", "c", "x", "y")) + "\n"))
        self.assertTrue(mac.failed(header))

    def test_the_summary_counts_the_passed_rows_with_the_phase_column(self) -> None:
        text = mac.merge([("seam", self.write("s.tsv", table(result_line("courier"), result_line("bank", "FAIL"))), 1)], set(), [], 1, 720)
        out = ui.summary(text)
        self.assertIn("| Phase | Scenario |", out)
        self.assertIn("2 of 3 passed", out)  # the time budget row passes

    def test_parse_phase_rejects_a_wrong_spec(self) -> None:
        self.assertEqual(mac.parse_phase("seam=a/b.tsv:1"), ("seam", "a/b.tsv", 1))
        self.assertIsNone(mac.parse_phase("seam"))
        self.assertIsNone(mac.parse_phase("seam=a.tsv:x"))

    def test_the_default_budget_fits_a_full_run(self) -> None:
        # Issue #138: a full run took 1234 s (seam 795 s, mic 400 s). The default must pass it with a margin.
        self.assertEqual(mac.DEFAULT_BUDGET_SECONDS, 1800)
        self.assertGreaterEqual(mac.DEFAULT_BUDGET_SECONDS, 1234 * 1.4)

    def test_the_default_budget_is_the_same_in_the_script_the_module_and_the_docs(self) -> None:
        script = MAC_RUN.read_text()
        self.assertIn('BUDGET="${E2E_BUDGET_S:-1800}"', script)
        self.assertIn("E2E_BUDGET_S (default 1800)", script)
        docs = (Path(__file__).parent.parent / "docs" / "E2E.md").read_text()
        self.assertIn("at most 1800 s (30 minutes)", docs)
        self.assertNotIn("720", docs)

    def test_the_merge_command_uses_the_default_budget(self) -> None:
        def budget_got(elapsed: int) -> str:
            path = Path(tempfile.mkdtemp()) / "s.tsv"
            path.write_text(table())
            self.addCleanup(path.unlink)
            text = mac.parse_merge(["--elapsed", str(elapsed), f"seam={path}:0"])
            return next(r[4] for r in (l.split("\t") for l in text.splitlines()) if r[1] == "time_budget")
        self.assertEqual(budget_got(1234), "under-budget")
        self.assertEqual(budget_got(1800), "under-budget")
        self.assertEqual(budget_got(1801), "1801s-over-1800s")

    def test_the_merge_command_rejects_a_wrong_argument(self) -> None:
        self.assertEqual(mac.run(["merge"]), 2)
        self.assertEqual(mac.run(["merge", "--budget", "x", "seam=a:0"]), 2)


FAKE_ADB = r"""#!/bin/bash
echo "adb $*" >> "$FAKE_DIR/calls.log"
case "$1" in
  devices) printf 'List of devices attached\n'; [ -f "$FAKE_DIR/killed" ] || printf 'emulator-5554\tdevice\n' ;;
  emu) [ "$2" = kill ] && touch "$FAKE_DIR/killed" ;;
esac
exit 0
"""

FAKE_CFAUDIO = r"""#!/bin/bash
echo "cfaudio $*" >> "$FAKE_DIR/calls.log"
case "$1" in
  list) printf 'uid-mic\tBuilt-in Microphone\n'; [ -f "$FAKE_DIR/no-hole" ] || printf 'uid-hole\tBlackHole 2ch\n' ;;
  get) cat "$FAKE_DIR/input" ;;
  set) printf '%s\n' "$2" > "$FAKE_DIR/input" ;;
esac
exit 0
"""

FAKE_EMULATOR = "#!/bin/bash\n[ \"$1\" = -list-avds ] && echo callfilter36\nexit 0\n"
FAKE_EMU_START = "#!/bin/bash\necho \"emu-start $*\" >> \"$FAKE_DIR/calls.log\"\nexit 0\n"

# Stands for run.sh: one PASS row for each row name (all rows of the two TSV files when none is given).
FAKE_RUN = r"""#!/bin/bash
phase=seam; [ "${E2E_MIC:-}" = blackhole ] && phase=mic
echo "run.sh $phase mic=${E2E_MIC:-} $*" >> "$FAKE_DIR/calls.log"
apk="$1"; shift
rows="$*"
[ -n "$rows" ] || rows="$(grep -hv '^#' "$E2E_DIR/scenarios.tsv" "$E2E_DIR/scenarios-ui.tsv" | cut -f1)"
out="$E2E_OUT/20260101-000000"; mkdir -p "$out"
printf 'scenario\tkind\texpect\tgot\tresult\tuplink\tseconds\tpeak\tzeroReads\ttranscript\n' > "$out/results.tsv"
for name in $rows; do
  up=-; case " courier sales_finance silent_caller new_number " in *" $name "*) up=ok ;; esac
  [ "$phase" = mic ] || up=-
  r=PASS; got=x
  case " $FAKE_FAIL " in *" $phase:$name "*) r=FAIL; got=y ;; esac
  case " $FAKE_BAD_UPLINK " in *" $name "*) [ "$phase" = mic ] && up="phase listen: muted=false, expected muted=true" ;; esac
  printf '%s\tincoming\tx\t%s\t%s\t%s\t5\t100\t0\ttext\n' "$name" "$got" "$r" "$up" >> "$out/results.tsv"
done
[ -f "$FAKE_DIR/exit.$phase" ] && exit "$(cat "$FAKE_DIR/exit.$phase")"
grep -q FAIL "$out/results.tsv" && exit 1
exit 0
"""

# Stands for blackhole-run.sh: it sets BlackHole as the input and, like a killed script, does not restore it.
FAKE_BLACKHOLE = r"""#!/bin/bash
echo "blackhole-run $*" >> "$FAKE_DIR/calls.log"
printf 'uid-hole\n' > "$FAKE_DIR/input"
"$@"
"""

FAKE_GH = r"""#!/bin/bash
echo "gh $*" >> "$FAKE_DIR/calls.log"
case "$2" in
  list) [ -f "$FAKE_DIR/no-run" ] && echo null || echo 4242 ;;
  download)
    while [ $# -gt 0 ]; do [ "$1" = --dir ] && dir="$2"; shift; done
    mkdir -p "$dir"
    if [ -f "$FAKE_DIR/no-model" ]; then cp "$FAKE_DIR/plain.apk" "$dir/phone-debug.apk"; else cp "$FAKE_DIR/model.apk" "$dir/phone-debug.apk"; fi ;;
esac
exit 0
"""


class MacRunTest(unittest.TestCase):
    def setUp(self) -> None:
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.dir = Path(tmp.name)
        for name, text in {
            "adb": FAKE_ADB, "cfaudio": FAKE_CFAUDIO, "emulator": FAKE_EMULATOR, "emu-start": FAKE_EMU_START,
            "run.sh": FAKE_RUN, "blackhole-run": FAKE_BLACKHOLE, "gh": FAKE_GH, "gradlew": "#!/bin/bash\necho \"gradlew $*\" >> \"$FAKE_DIR/calls.log\"\nexit ${FAKE_GRADLE_CODE:-0}\n",
        }.items():
            self.write_exec(name, text)
        (self.dir / "input").write_text("uid-mic\n")
        write_apk(self.dir / "model.apk")
        write_apk(self.dir / "plain.apk", with_model=False)
        write_apk(self.dir / "my.apk")
        self.env = {
            **os.environ,
            "FAKE_DIR": str(self.dir), "E2E_DIR": str(E2E), "FAKE_FAIL": "", "FAKE_BAD_UPLINK": "",
            "ADB": str(self.dir / "adb"), "CFAUDIO": str(self.dir / "cfaudio"), "EMULATOR_BIN": str(self.dir / "emulator"),
            "EMU_START": str(self.dir / "emu-start"), "RUN_SH": str(self.dir / "run.sh"),
            "BLACKHOLE_RUN": str(self.dir / "blackhole-run"), "GH": str(self.dir / "gh"), "GRADLEW": str(self.dir / "gradlew"),
            "E2E_OUT": str(self.dir / "out"), "E2E_STOP_WAIT": "1",
        }
        for name in ("ANDROID_SERIAL", "E2E_MIC", "E2E_BUDGET_S", "EMU_AVD"):
            self.env.pop(name, None)

    def write_exec(self, name: str, text: str) -> None:
        path = self.dir / name
        path.write_text(text)
        path.chmod(0o755)

    def run_script(self, *args: str, **env: str) -> subprocess.CompletedProcess[str]:
        return subprocess.run(["bash", str(MAC_RUN), *args], env={**self.env, **env}, capture_output=True, text=True, timeout=120)

    def calls(self) -> list[str]:
        path = self.dir / "calls.log"
        return path.read_text().splitlines() if path.exists() else []

    def summary(self) -> str:
        return next((self.dir / "out").glob("mac-*/summary.md")).read_text()

    def test_a_green_run_prints_one_table_and_exits_0(self) -> None:
        result = self.run_script("--apk", str(self.dir / "my.apk"))
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn("| seam | courier | incoming |", result.stdout)
        self.assertIn("| mic | courier | incoming |", result.stdout)
        self.assertIn("| check | echo_guard | echo_guard | uplink-muted | uplink-muted | PASS |", result.stdout)
        self.assertIn("| check | time_budget |", self.summary())
        self.assertRegex(self.summary(), r"\d+ of \d+ passed")

    def test_the_seam_run_comes_first_and_the_emulator_restarts_for_the_microphone_run(self) -> None:
        self.run_script("--apk", str(self.dir / "my.apk"))
        calls = self.calls()
        seam = next(i for i, c in enumerate(calls) if c.startswith("run.sh seam mic="))
        mic = next(i for i, c in enumerate(calls) if c.startswith("run.sh mic mic=blackhole"))
        start = [i for i, c in enumerate(calls) if c.startswith("emu-start")]
        self.assertEqual(len(start), 1)  # the second boot is made by blackhole-run.sh
        self.assertLess(start[0], seam)
        self.assertLess(seam, mic)
        self.assertLess(next(i for i, c in enumerate(calls) if c.startswith("blackhole-run")), mic)

    def test_the_seam_run_has_all_rows_and_the_microphone_run_has_only_rows_with_a_caller_line(self) -> None:
        self.run_script("--apk", str(self.dir / "my.apk"))
        seam = next(c for c in self.calls() if c.startswith("run.sh seam")).split()
        mic = next(c for c in self.calls() if c.startswith("run.sh mic")).split()
        self.assertEqual(seam[3:], [str(self.dir / "my.apk")])  # no row name: run.sh runs all rows
        self.assertIn("sales_finance", mic)
        self.assertIn("silent_caller", mic)
        self.assertNotIn("contact_rings", mic)
        self.assertNotIn("dial_out", mic)

    def test_a_failed_row_gives_exit_code_1(self) -> None:
        result = self.run_script("--apk", str(self.dir / "my.apk"), FAKE_FAIL="seam:courier")
        self.assertEqual(result.returncode, 1, result.stdout)
        self.assertIn("| seam | courier | incoming | x | y | FAIL |", result.stdout)

    def test_an_open_uplink_fails_the_run_through_the_echo_guard(self) -> None:
        result = self.run_script("--apk", str(self.dir / "my.apk"), FAKE_BAD_UPLINK="silent_caller")
        self.assertEqual(result.returncode, 1, result.stdout)
        self.assertRegex(result.stdout, r"\| check \| echo_guard \| echo_guard \| uplink-muted \| silent_caller:phase listen: muted=false")

    def test_a_microphone_phase_with_a_setup_error_fails_the_run(self) -> None:
        (self.dir / "exit.mic").write_text("2\n")
        result = self.run_script("--apk", str(self.dir / "my.apk"))
        self.assertEqual(result.returncode, 1, result.stdout)
        self.assertIn("| mic | run |", result.stdout)

    def test_the_default_input_is_restored_and_the_emulator_is_stopped(self) -> None:
        self.run_script("--apk", str(self.dir / "my.apk"))
        self.assertEqual((self.dir / "input").read_text().strip(), "uid-mic")
        self.assertTrue((self.dir / "killed").exists())

    def test_the_default_input_is_restored_after_a_failed_run(self) -> None:
        self.run_script("--apk", str(self.dir / "my.apk"), FAKE_FAIL="mic:courier")
        self.assertEqual((self.dir / "input").read_text().strip(), "uid-mic")
        self.assertTrue((self.dir / "killed").exists())

    def test_chosen_rows_go_to_the_seam_run_and_the_microphone_run_gets_only_its_rows(self) -> None:
        result = self.run_script("--apk", str(self.dir / "my.apk"), "courier", "dial_out")
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        seam = next(c for c in self.calls() if c.startswith("run.sh seam")).split()
        mic = next(c for c in self.calls() if c.startswith("run.sh mic")).split()
        self.assertEqual(seam[4:], ["courier", "dial_out"])
        self.assertEqual(mic[4:], ["courier"])
        self.assertIn("| echo_guard |", result.stdout)

    def test_a_ui_row_alone_has_no_microphone_run_and_no_echo_guard(self) -> None:
        result = self.run_script("--apk", str(self.dir / "my.apk"), "dial_out")
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertFalse([c for c in self.calls() if c.startswith("blackhole-run")])
        self.assertNotIn("echo_guard", result.stdout)

    def test_a_missing_host_tool_is_named_and_nothing_starts(self) -> None:
        (self.dir / "no-hole").touch()
        result = self.run_script("--apk", str(self.dir / "my.apk"), EMULATOR_BIN=str(self.dir / "missing"), CFAUDIO=str(self.dir / "nocfaudio"))
        self.assertEqual(result.returncode, 2, result.stderr)
        self.assertIn("emulator:", result.stderr)
        self.assertIn("cfaudio:", result.stderr)
        self.assertFalse([c for c in self.calls() if c.startswith(("emu-start", "run.sh"))])

    def test_a_missing_blackhole_driver_is_named(self) -> None:
        (self.dir / "no-hole").touch()
        result = self.run_script("--apk", str(self.dir / "my.apk"))
        self.assertEqual(result.returncode, 2)
        self.assertIn("BlackHole 2ch: the audio driver is missing", result.stderr)

    def test_a_missing_avd_is_named(self) -> None:
        result = self.run_script("--apk", str(self.dir / "my.apk"), EMU_AVD="other")
        self.assertEqual(result.returncode, 2)
        self.assertIn("AVD other", result.stderr)

    def test_a_default_input_that_is_already_blackhole_is_refused(self) -> None:
        (self.dir / "input").write_text("uid-hole\n")
        result = self.run_script("--apk", str(self.dir / "my.apk"))
        self.assertEqual(result.returncode, 2)
        self.assertIn("already BlackHole 2ch", result.stderr)

    def test_a_missing_adb_is_named(self) -> None:
        result = self.run_script("--apk", str(self.dir / "my.apk"), ADB=str(self.dir / "no-adb"))
        self.assertEqual(result.returncode, 2)
        self.assertIn("adb:", result.stderr)

    def test_a_missing_apk_file_is_refused(self) -> None:
        self.assertEqual(self.run_script("--apk", str(self.dir / "none.apk")).returncode, 2)

    def test_an_apk_and_a_ref_together_are_refused(self) -> None:
        result = self.run_script("--apk", str(self.dir / "my.apk"), "--ref", "main")
        self.assertEqual(result.returncode, 2)
        self.assertIn("not both", result.stderr)

    def test_a_real_device_serial_is_refused(self) -> None:
        self.assertEqual(self.run_script("--apk", str(self.dir / "my.apk"), ANDROID_SERIAL="R58M123").returncode, 2)

    def test_ref_downloads_the_apk_of_the_release_apk_run_that_has_the_model(self) -> None:
        result = self.run_script("--ref", "main")
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        calls = self.calls()
        self.assertTrue(any(c.startswith("gh run list") and "--workflow release-apk.yml" in c and "--branch main" in c for c in calls))
        self.assertTrue(any(c.startswith("gh run download 4242") and "--name call-filter-smoke-apk" in c for c in calls))
        self.assertFalse(any("ci.yml" in c or "call-filter-debug" in c for c in calls))
        seam = next(c for c in calls if c.startswith("run.sh seam"))
        self.assertIn("/apk/phone-debug.apk", seam)

    def test_ref_with_no_green_run_stops_before_the_emulator_starts_and_names_the_workflow(self) -> None:
        (self.dir / "no-run").touch()
        result = self.run_script("--ref", "main")
        self.assertEqual(result.returncode, 2)
        self.assertIn("no green release-apk.yml run for 'main'", result.stderr)
        self.assertIn("gh workflow run release-apk.yml --ref main", result.stderr)
        self.assertFalse([c for c in self.calls() if c.startswith("emu-start")])

    def test_ref_with_an_apk_that_has_no_model_stops_and_names_the_model(self) -> None:
        (self.dir / "no-model").touch()
        result = self.run_script("--ref", "main")
        self.assertEqual(result.returncode, 2)
        self.assertIn("vosk-model-small-pl-0.22", result.stderr)
        self.assertFalse([c for c in self.calls() if c.startswith("emu-start") or c.startswith("run.sh")])

    def test_an_apk_file_with_no_model_is_refused_before_the_emulator_starts(self) -> None:
        result = self.run_script("--apk", str(self.dir / "plain.apk"))
        self.assertEqual(result.returncode, 2)
        self.assertIn("assets/vosk-model-small-pl-0.22", result.stderr)
        self.assertIn("scripts/vosk_model.py", result.stderr)
        self.assertFalse([c for c in self.calls() if c.startswith("emu-start")])

    def test_without_apk_or_ref_the_apk_is_built_with_gradle(self) -> None:
        result = self.run_script()
        self.assertTrue(any(c == "gradlew :phone:assembleDebug" for c in self.calls()), self.calls())
        self.assertIn(result.returncode, (0, 2))  # the fake gradle makes no file: 2 when the real build folder has no APK

    def test_a_failed_gradle_build_stops_the_run(self) -> None:
        result = self.run_script(FAKE_GRADLE_CODE="1")
        self.assertEqual(result.returncode, 2)
        self.assertFalse([c for c in self.calls() if c.startswith("emu-start")])

    def test_the_logs_of_both_phases_are_kept(self) -> None:
        self.run_script("--apk", str(self.dir / "my.apk"))
        folder = next((self.dir / "out").glob("mac-*"))
        self.assertTrue((folder / "seam.log").exists() and (folder / "mic.log").exists())
        self.assertTrue((folder / "results.tsv").exists())


if __name__ == "__main__":
    unittest.main()
