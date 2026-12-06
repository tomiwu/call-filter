"""Privacy guards: manifest backup rules and no call-audio files on app storage."""

from __future__ import annotations

import xml.etree.ElementTree as ET
from pathlib import Path

ANDROID_NS = "{http://schemas.android.com/apk/res/android}"

CALL_AUDIO_EXTENSIONS = frozenset({".wav", ".pcm", ".ogg", ".m4a", ".mp3"})

BACKUP_SECTIONS = ("cloud-backup", "device-transfer")
BACKUP_DOMAINS = ("root", "file", "database", "sharedpref", "external")


def find_call_audio_files(storage_root: Path) -> list[Path]:
    found: list[Path] = []
    for path in storage_root.rglob("*"):
        if path.is_file() and path.suffix.lower() in CALL_AUDIO_EXTENSIONS:
            found.append(path)
    return sorted(found)


def assert_no_call_audio_files(storage_root: Path) -> None:
    files = find_call_audio_files(storage_root)
    if files:
        joined = ", ".join(str(path) for path in files)
        raise AssertionError(f"call-audio extensions found under {storage_root}: {joined}")


def run_fake_call_session(storage_root: Path) -> None:
    """Writes only non-audio session metadata, like the app after a screened call."""
    session_dir = storage_root / "files" / "callfilter"
    session_dir.mkdir(parents=True, exist_ok=True)
    (session_dir / "last_event.txt").write_text("screened-unknown-fake", encoding="utf-8")


def manifest_backup_errors(manifest_path: Path, data_rules_path: Path) -> list[str]:
    errors: list[str] = []
    errors.extend(_application_backup_errors(manifest_path))
    errors.extend(_data_extraction_errors(data_rules_path))
    return errors


def _application_backup_errors(manifest_path: Path) -> list[str]:
    root = ET.parse(manifest_path).getroot()
    application = root.find("application")
    if application is None:
        return [f"{manifest_path}: missing <application>"]
    errors: list[str] = []
    for attr in ("allowBackup", "fullBackupContent"):
        value = application.get(f"{ANDROID_NS}{attr}")
        if value != "false":
            errors.append(f"{manifest_path}: application @{attr} must be false (got {value!r})")
    rules = application.get(f"{ANDROID_NS}dataExtractionRules")
    if not rules:
        errors.append(f"{manifest_path}: application must set dataExtractionRules")
    return errors


def _data_extraction_errors(data_rules_path: Path) -> list[str]:
    root = ET.parse(data_rules_path).getroot()
    errors: list[str] = []
    for section in BACKUP_SECTIONS:
        section_el = root.find(section)
        if section_el is None:
            errors.append(f"{data_rules_path}: missing <{section}>")
            continue
        excluded = {el.get("domain") for el in section_el.findall("exclude")}
        for domain in BACKUP_DOMAINS:
            if domain not in excluded:
                errors.append(f"{data_rules_path}: <{section}> must exclude domain {domain!r}")
    return errors