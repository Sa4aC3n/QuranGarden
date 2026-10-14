#!/usr/bin/env python3
"""Record installed-device acceptance without building, installing, resetting or publishing.

The default ``init`` command is completely offline. ``probe`` only reads an
already connected ADB device. It never marks a functional scenario as passed.
Device serials and full package/logcat dumps are never included in the report.
"""

from __future__ import annotations

import argparse
from datetime import datetime, timezone
import hashlib
import json
from pathlib import Path
import re
import subprocess
import sys

PACKAGE = "com.ajilika.qurangarden"
CASES = {
    "D01": "Fresh install, Arabic/English, parent PIN, two isolated children and lifecycle cancellation",
    "D02": "Upgrade and encrypted restore preserve Room 7/Snapshot 6, deletion and earned credit",
    "D03": "Journeys, recall, exercises, review, garden, achievements and private family challenge",
    "D04": "Both readers, repeat/range, reader/child switch and audio-focus interruption",
    "D05": "Both reader downloads, interrupted transfer, cancellation/deletion and airplane-mode playback",
    "D06": "Bounded companion/bedtime playback, screen off, pause, timer expiry and process death",
    "D07": "TalkBack, large font, Arabic RTL, small screen and landscape",
    "D08": "Measured cold start, memory, responsiveness and battery on the installed candidate",
    "S01": "Real parent Auth confirmation, login, refresh, logout and session revocation",
    "S02": "Two actual devices, offline merge, CAS conflict, duplicate suppression and account isolation",
    "S03": "In-app deletion, public support-request route and verified fulfillment, safe outcomes and old-session denial",
    "P01": "Opt in and install the exact candidate through Google Play internal testing",
}


class AcceptanceError(Exception):
    pass


def utc_now() -> str:
    return datetime.now(timezone.utc).isoformat(timespec="seconds")


def digest(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            h.update(chunk)
    return h.hexdigest()


def new_report(commit: str, package: str) -> dict:
    if not re.fullmatch(r"[0-9a-f]{40}", commit):
        raise AcceptanceError("Source commit must be a complete 40-character lowercase SHA.")
    if package not in (PACKAGE, PACKAGE + ".debug"):
        raise AcceptanceError("Only the QuranGarden release or debug package is supported.")
    return {
        "schema_version": 1,
        "created_at_utc": utc_now(),
        "candidate": {"source_commit": commit, "package_name": package},
        "device_probes": [],
        "cases": {key: {"description": value, "status": "NOT_RUN", "evidence": []}
                  for key, value in CASES.items()},
        "limitations": [
            "An installed version number or APK fingerprint alone does not prove its source commit.",
            "A probe never establishes accessibility, audio, synchronization or Play acceptance.",
            "PASS entries are explicit operator observations with attached sanitized evidence.",
        ],
    }


def load_report(path: Path) -> dict:
    try:
        if path.stat().st_size > 1024 * 1024:
            raise ValueError()
        value = json.loads(path.read_text(encoding="utf-8"))
        if (value.get("schema_version") != 1 or set(value["cases"]) != set(CASES)
                or value["candidate"]["package_name"] not in (PACKAGE, PACKAGE + ".debug")
                or not re.fullmatch(r"[0-9a-f]{40}", value["candidate"]["source_commit"])):
            raise ValueError()
        return value
    except (OSError, UnicodeError, ValueError, TypeError, KeyError, AttributeError):
        raise AcceptanceError("Invalid acceptance report; no report was changed.") from None


def save_report(path: Path, report: dict) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    temporary = path.with_name(path.name + ".tmp")
    temporary.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    temporary.replace(path)


def attach_observation(report: dict, case: str, status: str, note: str, paths: list[Path]) -> None:
    if case not in CASES or status not in ("PASS", "FAIL", "BLOCKED", "NOT_RUN"):
        raise AcceptanceError("Unsupported scenario or result.")
    if status != "NOT_RUN" and not note.strip():
        raise AcceptanceError("An observed result requires a concise, sanitized operator note.")
    if status == "PASS" and not paths:
        raise AcceptanceError("PASS requires at least one real sanitized evidence file.")
    evidence = []
    for path in paths:
        if not path.is_file() or path.is_symlink() or path.stat().st_size == 0:
            raise AcceptanceError("Evidence must be an existing, nonempty regular file, not a symlink.")
        evidence.append({"file_name": path.name, "bytes": path.stat().st_size, "sha256": digest(path)})
    report["cases"][case].update(status=status, note=note.strip(), evidence=evidence,
                                observed_at_utc=utc_now(), observation_kind="MANUAL_OPERATOR")


def adb_read(adb: str, arguments: list[str], serial: str | None = None) -> str:
    command = [adb] + (["-s", serial] if serial else []) + arguments
    try:
        result = subprocess.run(command, capture_output=True, timeout=12, check=False)
    except (OSError, subprocess.TimeoutExpired):
        raise AcceptanceError("ADB_UNAVAILABLE_OR_TIMEOUT: no device result was established.") from None
    if result.returncode or len(result.stdout) > 512 * 1024:
        # Do not print arbitrary provider output, account names or device paths.
        raise AcceptanceError("ADB_READ_FAILED: no device result was established.")
    return result.stdout.decode("utf-8", errors="replace").strip()


def probe_device(report: dict, adb: str, serial: str | None) -> dict:
    rows = [line.split() for line in adb_read(adb, ["devices"]).splitlines()[1:] if line.strip()]
    selected = [row for row in rows if len(row) >= 2 and (serial is None or row[0] == serial)]
    if len(selected) != 1 or selected[0][1] != "device":
        raise AcceptanceError("ONE_AUTHORIZED_DEVICE_REQUIRED: connect/unlock one device or select its serial.")
    selected_serial = selected[0][0]
    package = report["candidate"]["package_name"]
    sdk = adb_read(adb, ["shell", "getprop", "ro.build.version.sdk"], selected_serial)
    if not re.fullmatch(r"[0-9]{1,3}", sdk):
        raise AcceptanceError("DEVICE_API_UNVERIFIED: no valid API level was returned.")
    dump = adb_read(adb, ["shell", "dumpsys", "package", package], selected_serial)
    version_code = re.search(r"\bversionCode=([0-9]+)\b", dump)
    version_name = re.search(r"\bversionName=([^\r\n]+)", dump)
    if not version_code:
        raise AcceptanceError("APP_NOT_INSTALLED: the selected package/version was not established.")
    apk_lines = adb_read(adb, ["shell", "pm", "path", package], selected_serial).splitlines()
    fingerprints = []
    if not apk_lines or len(apk_lines) > 32:
        raise AcceptanceError("INSTALLED_APK_PATHS_UNVERIFIED: cannot fingerprint the installation.")
    for line in apk_lines:
        path = line.removeprefix("package:")
        if not line.startswith("package:") or not re.fullmatch(r"/data/app/[-A-Za-z0-9_/+=.]+\.apk", path):
            raise AcceptanceError("INSTALLED_APK_PATHS_UNVERIFIED: unexpected installed path.")
        output = adb_read(adb, ["shell", "sha256sum", path], selected_serial)
        match = re.match(r"^([0-9a-f]{64})\s", output)
        if not match:
            raise AcceptanceError("INSTALLED_APK_HASH_UNVERIFIED: cannot fingerprint the installation.")
        fingerprints.append({"name": Path(path).name, "sha256": match[1]})
    return {
        "observed_at_utc": utc_now(), "device_alias": "device-" + hashlib.sha256(selected_serial.encode()).hexdigest()[:12],
        "api_level": int(sdk), "package_name": package, "version_code": int(version_code[1]),
        "version_name": version_name[1].strip()[:100] if version_name else None,
        "debuggable": bool(re.search(r"(?:pkgFlags|flags)=\[[^\]]*\bDEBUGGABLE\b", dump)),
        "installed_apks": fingerprints, "source_commit_binding": "UNVERIFIED",
        "functional_acceptance": "NOT_RUN", "play_installation": "NOT_VERIFIED",
    }


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="command", required=True)
    init = sub.add_parser("init", help="Create a NOT_RUN report offline; never overwrite an existing report.")
    init.add_argument("--source-commit", required=True)
    init.add_argument("--package", choices=[PACKAGE, PACKAGE + ".debug"], default=PACKAGE)
    init.add_argument("--report", type=Path, required=True)
    probe = sub.add_parser("probe", help="Read one already authorized device; no install, reset or screenshots.")
    probe.add_argument("--report", type=Path, required=True)
    probe.add_argument("--adb", default="adb")
    probe.add_argument("--serial")
    record = sub.add_parser("record", help="Attach an actual operator observation; evidence files stay local.")
    record.add_argument("--report", type=Path, required=True)
    record.add_argument("--case", choices=list(CASES), required=True)
    record.add_argument("--result", choices=["PASS", "FAIL", "BLOCKED", "NOT_RUN"], required=True)
    record.add_argument("--note", required=True)
    record.add_argument("--evidence", type=Path, action="append", default=[])
    args = parser.parse_args(argv)
    try:
        if args.command == "init":
            if args.report.exists():
                raise AcceptanceError("Report already exists; refusing to overwrite observed evidence.")
            report = new_report(args.source_commit, args.package)
        else:
            report = load_report(args.report)
            if args.command == "probe":
                report["device_probes"].append(probe_device(report, args.adb, args.serial))
            else:
                attach_observation(report, args.case, args.result, args.note, args.evidence)
        save_report(args.report, report)
        print(json.dumps({"status": "RECORDED", "command": args.command,
                          "candidate_source": report["candidate"]["source_commit"],
                          "automatic_acceptance": False}, indent=2))
        return 0
    except AcceptanceError as error:
        print(str(error), file=sys.stderr)
        return 2
    except OSError:
        print("LOCAL_FILE_OPERATION_FAILED: no acceptance was established.", file=sys.stderr)
        return 2


if __name__ == "__main__":
    raise SystemExit(main())
