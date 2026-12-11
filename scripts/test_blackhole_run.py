"""Tests for scripts/e2e/mic/blackhole-run.sh with a fake cfaudio helper and a fake adb. No audio, no network."""

from __future__ import annotations

import os
import signal
import subprocess
import tempfile
import time
import unittest
from pathlib import Path

SCRIPT = Path(__file__).parent / "e2e" / "mic" / "blackhole-run.sh"

FAKE_CFAUDIO = """#!/bin/bash
echo "$*" >> "$FAKE_DIR/calls.log"
case "$1" in
  list) printf 'uid-mic\\tBuilt-in Microphone\\n'; [ -f "$FAKE_DIR/no-hole" ] || printf 'uid-hole\\tBlackHole 2ch\\n' ;;
  get) cat "$FAKE_DIR/input" ;;
  set) [ -f "$FAKE_DIR/set-fails" ] && exit 1; printf '%s\\n' "$2" > "$FAKE_DIR/input" ;;
  *) exit 2 ;;
esac
"""

FAKE_ADB = """#!/bin/bash
echo "$*" >> "$FAKE_DIR/adb.log"
[ "$1" = devices ] && printf 'List of devices attached\\nemulator-5554\\tdevice\\n'
exit 0
"""

# Stands for scripts/e2e/emu-start.sh: it records the default input and the audio drivers at the time of the boot.
FAKE_EMU_START = """#!/bin/bash
echo "input=$(cat "$FAKE_DIR/input") in=${QEMU_AUDIO_IN_DRV:-} out=${QEMU_AUDIO_OUT_DRV:-}" >> "$FAKE_DIR/emu.log"
[ -f "$FAKE_DIR/emu-fails" ] && exit 1
exit 0
"""

# Stands for the lookup of the environment of the emulator process.
FAKE_EMU_ENV = """#!/bin/bash
cat "$FAKE_DIR/emu-env"
"""


class BlackholeRunTest(unittest.TestCase):
    def setUp(self) -> None:
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.dir = Path(tmp.name)
        self.write_exec("cfaudio", FAKE_CFAUDIO)
        self.write_exec("adb", FAKE_ADB)
        self.write_exec("emu-start", FAKE_EMU_START)
        self.write_exec("emu-env.sh", FAKE_EMU_ENV)
        (self.dir / "emu-env").write_text("HOME=/x QEMU_AUDIO_IN_DRV=coreaudio QEMU_AUDIO_OUT_DRV=none PATH=/bin\n")
        (self.dir / "input").write_text("uid-mic\n")
        self.lock = self.dir / "lock"
        self.env = {
            **os.environ,
            "FAKE_DIR": str(self.dir),
            "CFAUDIO": str(self.dir / "cfaudio"),
            "ADB": str(self.dir / "adb"),
            "CF_LOCK_DIR": str(self.lock),
            "TMPDIR": str(self.dir),
            "EMU_START": str(self.dir / "emu-start"),
            "CF_EMU_ENV_CMD": str(self.dir / "emu-env.sh"),
        }
        self.env.pop("ANDROID_SERIAL", None)
        self.env.pop("E2E_MIC", None)
        self.env.pop("MODE", None)

    def write_exec(self, name: str, text: str) -> None:
        path = self.dir / name
        path.write_text(text)
        path.chmod(0o755)

    def run_script(self, *command: str, **env: str) -> subprocess.CompletedProcess[str]:
        return subprocess.run(
            ["bash", str(SCRIPT), *command],
            env={**self.env, **env},
            capture_output=True,
            text=True,
            timeout=120,
        )

    def input_now(self) -> str:
        return (self.dir / "input").read_text().strip()

    def calls(self) -> list[str]:
        log = self.dir / "calls.log"
        return log.read_text().splitlines() if log.exists() else []

    def test_command_runs_with_blackhole_and_input_is_restored(self) -> None:
        seen = self.dir / "seen"
        result = self.run_script("bash", "-c", f'"$CFAUDIO" get > {seen}')
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(seen.read_text().strip(), "uid-hole")
        self.assertEqual(self.input_now(), "uid-mic")
        self.assertFalse(self.lock.exists())

    def test_exit_code_of_the_command_is_kept_and_input_is_restored(self) -> None:
        result = self.run_script("bash", "-c", "exit 7")
        self.assertEqual(result.returncode, 7)
        self.assertEqual(self.input_now(), "uid-mic")
        self.assertFalse(self.lock.exists())

    def test_sigterm_restores_the_input_and_stops_the_command(self) -> None:
        ready = self.dir / "ready"
        proc = subprocess.Popen(
            ["bash", str(SCRIPT), "bash", "-c", f"touch {ready}; exec sleep 30"],
            env=self.env,
            stderr=subprocess.PIPE,
            text=True,
        )
        deadline = time.time() + 10
        while not ready.exists() and time.time() < deadline:
            time.sleep(0.05)
        self.assertTrue(ready.exists())
        self.assertEqual(self.input_now(), "uid-hole")
        proc.send_signal(signal.SIGTERM)
        proc.wait(timeout=10)
        proc.stderr.close()
        self.assertEqual(proc.returncode, 143)
        self.assertEqual(self.input_now(), "uid-mic")
        self.assertFalse(self.lock.exists())

    def test_only_mode_hold_is_accepted(self) -> None:
        result = self.run_script("/bin/true", MODE="play")
        self.assertEqual(result.returncode, 2)
        self.assertIn("MODE=play", result.stderr)
        self.assertEqual(self.calls(), [])

    def test_real_device_is_refused_before_any_audio_change(self) -> None:
        result = self.run_script("/bin/true", ANDROID_SERIAL="R58M123ABC")
        self.assertEqual(result.returncode, 2)
        self.assertEqual(self.calls(), [])

    def test_live_lock_is_refused_and_kept(self) -> None:
        self.lock.mkdir()
        (self.lock / "info").write_text(f"{os.getpid()}\nemulator-5556\n")
        result = self.run_script("/bin/true")
        self.assertEqual(result.returncode, 3)
        self.assertIn("emulator-5556", result.stderr)
        self.assertTrue(self.lock.exists())
        self.assertEqual(self.calls(), [])

    def test_stale_lock_is_replaced(self) -> None:
        self.lock.mkdir()
        (self.lock / "info").write_text("999999999\nemulator-5556\n")
        result = self.run_script("/bin/true")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertFalse(self.lock.exists())

    def test_lock_without_info_is_replaced_after_a_short_wait(self) -> None:
        self.lock.mkdir()
        result = self.run_script("/bin/true")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertFalse(self.lock.exists())

    def test_lock_whose_owner_is_still_writing_is_refused(self) -> None:
        self.lock.mkdir()
        writer = subprocess.Popen(
            [
                "bash",
                "-c",
                (
                    f'sleep 0.5; printf "%s\\nemulator-5556\\n" "$$" > "{self.lock}/info"; '
                    "exec sleep 30"
                ),
            ],
            start_new_session=True,
        )

        def stop_writer() -> None:
            writer.send_signal(signal.SIGTERM)
            writer.wait(timeout=5)

        self.addCleanup(stop_writer)
        result = self.run_script("/bin/true")
        self.assertEqual(result.returncode, 3)
        self.assertTrue(self.lock.exists())

    def test_missing_blackhole_is_refused_and_input_is_unchanged(self) -> None:
        (self.dir / "no-hole").write_text("")
        result = self.run_script("/bin/true")
        self.assertEqual(result.returncode, 2)
        self.assertEqual(self.input_now(), "uid-mic")
        self.assertNotIn("set", [c.split()[0] for c in self.calls()])

    def test_blackhole_as_current_input_is_refused(self) -> None:
        (self.dir / "input").write_text("uid-hole\n")
        result = self.run_script("/bin/true")
        self.assertEqual(result.returncode, 2)
        self.assertIn("already", result.stderr)
        self.assertNotIn("set", [c.split()[0] for c in self.calls()])

    def test_command_does_not_run_when_the_input_cannot_be_set(self) -> None:
        (self.dir / "set-fails").write_text("")
        marker = self.dir / "marker"
        result = self.run_script("touch", str(marker))
        self.assertEqual(result.returncode, 2)
        self.assertFalse(marker.exists())

    def test_helper_is_used_for_input_only(self) -> None:
        self.run_script("/bin/true")
        self.assertEqual({c.split()[0] for c in self.calls()}, {"list", "get", "set"})

    # --- E2E_MIC=blackhole: the script boots the emulator itself (issue #107) ---

    def emu_log(self) -> list[str]:
        log = self.dir / "emu.log"
        return log.read_text().splitlines() if log.exists() else []

    def test_hold_mode_does_not_start_the_emulator(self) -> None:
        self.run_script("/bin/true")
        self.assertEqual(self.emu_log(), [])

    def test_the_emulator_boots_after_blackhole_is_the_input_with_the_driver_settings(self) -> None:
        result = self.run_script("/bin/true", E2E_MIC="blackhole")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(self.emu_log(), ["input=uid-hole in=coreaudio out=none"])
        self.assertEqual(self.input_now(), "uid-mic")

    def test_the_command_gets_the_mode_and_the_helper_path(self) -> None:
        seen = self.dir / "seen"
        self.run_script("bash", "-c", f'echo "$E2E_MIC $CFAUDIO" > {seen}', E2E_MIC="blackhole")
        self.assertEqual(seen.read_text().split(), ["blackhole", str(self.dir / "cfaudio")])

    def test_it_refuses_when_the_output_of_the_emulator_is_not_off(self) -> None:
        marker = self.dir / "marker"
        for env in ("HOME=/x", "QEMU_AUDIO_OUT_DRV=coreaudio", "QEMU_AUDIO_DRV=none"):
            (self.dir / "emu-env").write_text(env + "\n")
            result = self.run_script("touch", str(marker), E2E_MIC="blackhole")
            self.assertEqual(result.returncode, 2, env)
            self.assertIn("output", result.stderr)
            self.assertFalse(marker.exists(), env)
            self.assertEqual(self.input_now(), "uid-mic")
            self.assertFalse(self.lock.exists())
        self.assertIn("emu kill", (self.dir / "adb.log").read_text())

    def test_it_refuses_when_the_environment_of_the_emulator_is_unknown(self) -> None:
        (self.dir / "emu-env").write_text("")
        result = self.run_script("/bin/true", E2E_MIC="blackhole")
        self.assertEqual(result.returncode, 2)

    def test_the_command_does_not_run_when_the_emulator_does_not_start(self) -> None:
        (self.dir / "emu-fails").write_text("")
        marker = self.dir / "marker"
        result = self.run_script("touch", str(marker), E2E_MIC="blackhole")
        self.assertEqual(result.returncode, 2)
        self.assertFalse(marker.exists())
        self.assertEqual(self.input_now(), "uid-mic")

    def test_an_unknown_mic_mode_is_refused_before_any_audio_change(self) -> None:
        result = self.run_script("/bin/true", E2E_MIC="speaker")
        self.assertEqual(result.returncode, 2)
        self.assertIn("E2E_MIC=speaker", result.stderr)
        self.assertEqual(self.calls(), [])

    def test_the_serial_defaults_to_the_emulator_that_the_script_boots(self) -> None:
        (self.dir / "adb").write_text("#!/bin/bash\necho \"$*\" >> \"$FAKE_DIR/adb.log\"\nexit 0\n")
        seen = self.dir / "seen"
        result = self.run_script("bash", "-c", f'echo "$ANDROID_SERIAL" > {seen}', E2E_MIC="blackhole")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(seen.read_text().strip(), "emulator-5554")

    def test_missing_helper_is_refused(self) -> None:
        result = self.run_script("/bin/true", CFAUDIO=str(self.dir / "nope"))
        self.assertEqual(result.returncode, 2)
        self.assertIn("install-blackhole.sh", result.stderr)


if __name__ == "__main__":
    unittest.main()
