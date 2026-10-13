#!/usr/bin/env python3
"""Emit bounded compiler/test evidence through CI logs, without secrets or build packages."""
import base64
import hashlib
import json
import os
import re
from pathlib import Path
import xml.etree.ElementTree as ET


def main():
    root = Path(__file__).resolve().parents[1]
    groups = []
    identities = []
    failures = []
    for module, pattern in (
        ("app", "app/build/test-results/testDebugUnitTest/TEST-*.xml"),
        ("core", "core/model/build/test-results/test/TEST-*.xml"),
    ):
        paths = sorted(root.glob(pattern))
        if len(paths) > 200:
            raise ValueError("Unexpected number of test reports")
        for path in paths:
            if path.is_symlink() or path.stat().st_size > 8_000_000:
                raise ValueError("Unexpected test report")
            suite = ET.parse(path).getroot()
            cases = list(suite.iter("testcase"))
            if len(cases) > 20_000:
                raise ValueError("Unexpected test case count")
            groups.append({"module": module, "name": suite.get("name"),
                **{name: int(suite.get(name, "0")) for name in ("tests", "failures", "errors", "skipped")}})
            for case in cases:
                identities.append([case.get("classname"), case.get("name")])
                for failure in case.findall("failure") + case.findall("error"):
                    failures.append({"class": case.get("classname"), "name": case.get("name"),
                        "message": failure.get("message", "")[:3000]})
    database_source = root / "app/src/main/java/com/qurangarden/app/data/QuranGardenDatabase.java"
    versions = re.findall(r"\bversion\s*=\s*(\d+)\s*,\s*exportSchema\s*=\s*true", database_source.read_text())
    if len(versions) != 1:
        raise ValueError("Cannot identify the exported Room version")
    version = int(versions[0])
    schema_path = root / f"app/schemas/com.qurangarden.app.data.QuranGardenDatabase/{version}.json"
    schema = None
    if schema_path.is_file() and not schema_path.is_symlink():
        data = schema_path.read_bytes()
        if len(data) > 512_000:
            raise ValueError("Unexpected generated schema size")
        value = json.loads(data)
        if value["database"]["version"] != version:
            raise ValueError("Unexpected generated Room version")
        schema = {"version": version, "path": schema_path.relative_to(root).as_posix(), "sha256": hashlib.sha256(data).hexdigest(),
            "base64": base64.b64encode(data).decode("ascii")}
    lint = []
    for variant in ("debug", "release"):
        path = root / f"app/build/reports/lint-results-{variant}.xml"
        if path.is_file() and not path.is_symlink():
            if path.stat().st_size > 8_000_000:
                raise ValueError("Unexpected lint report size")
            issues = list(ET.parse(path).getroot().iter("issue"))
            severities = sorted({issue.get("severity", "Unknown") for issue in issues} |
                {"Fatal", "Error", "Warning", "Informational"})
            lint.append({"variant": variant, "counts": {
                severity: sum(issue.get("severity", "Unknown") == severity for issue in issues)
                for severity in severities}})
    report = {"source_sha": os.environ.get("GITHUB_SHA"), "groups": groups,
        "identities": identities, "failure_messages": failures, "room_schema": schema, "lint": lint,
        "totals": {name: sum(group[name] for group in groups) for name in ("tests", "failures", "errors", "skipped")}}
    payload = base64.b64encode(json.dumps(report, ensure_ascii=False, separators=(",", ":")).encode()).decode()
    chunks = [payload[i:i+6000] for i in range(0, len(payload), 6000)]
    for index, chunk in enumerate(chunks):
        print(f"QG_EVIDENCE_PART {index+1}/{len(chunks)} {chunk}")
    print("QG_EVIDENCE_TOTALS " + json.dumps(report["totals"]))


if __name__ == "__main__":
    main()
