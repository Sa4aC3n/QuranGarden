#!/usr/bin/env python3
"""Keep source verification within the user's current no-APK instruction.

This checks checked-in workflows, an optional Gradle --dry-run task listing,
and optional generated build outputs. It does not launch Gradle or package apps.
The task listing check matters: an innocent-looking requested task can depend
on an Android packaging task. GitHub's workflow text alone cannot prove its
transitive task graph is safe.
"""

from __future__ import annotations

import argparse
from pathlib import Path
import re
import sys


FORBIDDEN_PREFIXES = ("assemble", "package", "bundle", "install", "uninstall", "connected", "device")
FORBIDDEN_AGGREGATES = {"build", "buildneeded", "builddependents", "check", "connectedcheck", "devicecheck"}
# AGP compile dependencies with misleading package/bundle names. These write
# resource intermediates or class JARs, not installable application artifacts.
# Keep exceptions narrow; never allow packageDebug, bundleRelease or APK tasks.
NON_APPLICATION_TASKS = re.compile(
    r"(?:package(?:Debug|Release)(?:AndroidTest)?Resources|"
    r"package(?:Debug|Release)UnitTestForUnitTest|"
    r"bundleLib(?:Compile|Runtime)To(?:Jar|Dir)(?:Debug|Release)|"
    r"bundle(?:Debug|Release)ClassesTo(?:Compile|Runtime)Jar)"
)
TASK_TOKEN = re.compile(r"(?<![\w/.-])(?::[A-Za-z0-9_.-]+:)*[A-Za-z][A-Za-z0-9]*(?![\w/.-])")
TASK_GRAPH = re.compile(r"^\s*((?::[A-Za-z0-9_.-]+)+)\s+(?:SKIPPED|UP-TO-DATE|FROM-CACHE|NO-SOURCE)?\s*$")


def forbidden_task(value: str) -> bool:
    name = value.rsplit(":", 1)[-1]
    if NON_APPLICATION_TASKS.fullmatch(name):
        return False
    task = name.lower()
    return task in FORBIDDEN_AGGREGATES or task.startswith(FORBIDDEN_PREFIXES)


def _opt_in_lines(source: str) -> set[int]:
    """Allow packaging only in jobs guarded by an explicit typed dispatch input.

    A step-level guard is insufficient: dependencies or action setup may still
    package apps. A guard merely testing the input's existence is also unsafe.
    Only a job-level event-name check AND the boolean input are accepted.
    """
    lines = source.splitlines()
    declaration = re.search(r"(?ms)^  workflow_dispatch:\s*\n(?P<body>(?:^    .*\n|^\s*\n)*)", source)
    if not declaration:
        return set()
    body = declaration.group("body")
    field = re.search(r"(?ms)^      build_apk:\s*\n(?P<body>(?:^        .*\n|^\s*\n)*)", body)
    if not field:
        return set()
    field_body = field.group("body")
    if not re.search(r"^        type:\s*boolean\s*$", field_body, re.MULTILINE):
        return set()
    if not re.search(r"^        default:\s*false\s*$", field_body, re.MULTILINE):
        return set()
    jobs_at = next((index for index, line in enumerate(lines) if line == "jobs:"), None)
    if jobs_at is None:
        return set()
    starts = [index for index in range(jobs_at + 1, len(lines))
              if re.fullmatch(r"  [A-Za-z0-9_-]+:", lines[index])]
    accepted = set()
    for index, start in enumerate(starts):
        end = starts[index + 1] if index + 1 < len(starts) else len(lines)
        guards = [line.strip()[3:].strip() for line in lines[start:end]
                  if re.match(r"^    if:", line)]
        if len(guards) != 1:
            continue
        guard = guards[0]
        if guard.startswith("${{") and guard.endswith("}}"):
            guard = guard[3:-2].strip()
        # Parentheses and reversed terms are intentionally not guessed.
        # The workflow has one unambiguous form that can be audited by eye.
        if re.fullmatch(r"github\.event_name\s*==\s*'workflow_dispatch'\s*&&\s*inputs\.build_apk(?:\s*==\s*true)?", guard):
            accepted.update(range(start + 1, end + 1))
    return accepted


def workflow_errors(source: str, name: str = "workflow") -> list[str]:
    errors = []
    # Ignore full-line comments. Do not remove shell strings, where commands
    # passed to bash -c and packaging task names can otherwise disappear.
    opt_in = _opt_in_lines(source)
    lines = [(number, line) for number, line in enumerate(source.splitlines(), 1)
             if line.strip() and not line.lstrip().startswith("#")]
    for number, line in lines:
        if number in opt_in:
            continue
        if re.search(r"\.a(?:pk|ab)\b", line, re.IGNORECASE):
            errors.append(f"{name}:{number}: application package artifact is forbidden")
        if re.search(r"reactivecircus/android-emulator-runner|\badb\s+(?:install|install-multiple|install-multi-package)\b", line, re.IGNORECASE):
            errors.append(f"{name}:{number}: device packaging/install workflow is forbidden")
        # These names are specific enough to reject outside run blocks too,
        # including a script passed through an action's `script:` field.
        invokes_gradle = re.search(r"(?:\./)?gradle(?:w|w\.bat)?\s", line) is not None
        for token in TASK_TOKEN.findall(line):
            task_like = ":" in token or (token[0].islower() and any(character.isupper() for character in token))
            if forbidden_task(token) and (invokes_gradle or task_like):
                errors.append(f"{name}:{number}: forbidden task {token}")
        if invokes_gradle:
            # This wrapper-generation value is an integrity checksum, not a
            # task selector. Other dynamic Gradle command text fails closed.
            dynamic_text = re.sub(r"--gradle-distribution-sha256-sum\s+\"?\$wrapper_distribution_sha256\"?", "", line)
            if re.search(r"\$\{|\$[A-Za-z_]|\$\(", dynamic_text):
                errors.append(f"{name}:{number}: Gradle tasks must be explicit, not dynamically expanded")
            for token in TASK_TOKEN.findall(line):
                if token.lower() in FORBIDDEN_AGGREGATES:
                    errors.append(f"{name}:{number}: aggregate Gradle task {token} may package apps")
    return sorted(set(errors))


def task_graph_errors(source: str) -> list[str]:
    errors = []
    found = False
    for number, line in enumerate(source.splitlines(), 1):
        match = TASK_GRAPH.match(line)
        if not match:
            continue
        found = True
        if forbidden_task(match.group(1)):
            errors.append(f"Gradle task graph:{number}: forbidden dependency {match.group(1)}")
    if not found:
        errors.append("Gradle task graph: no tasks were parsed; a real --dry-run listing is required")
    return errors


def verify(root: Path, task_graph: Path | None = None, outputs: bool = False) -> list[str]:
    errors = []
    workflows = sorted((root / ".github/workflows").glob("*.y*ml"))
    if not workflows:
        errors.append("No GitHub workflow found for the no-APK audit")
    for workflow in workflows:
        if workflow.is_symlink():
            errors.append(f"{workflow.relative_to(root)}: workflow symlinks are forbidden")
            continue
        errors.extend(workflow_errors(workflow.read_text(encoding="utf-8"), workflow.relative_to(root).as_posix()))
    if task_graph:
        errors.extend(task_graph_errors(task_graph.read_text(encoding="utf-8")))
    if outputs:
        for module in (root / "app", root / "core/model"):
            for path in (module / "build").rglob("*"):
                if path.is_file() and path.suffix.lower() in {".apk", ".aab"}:
                    errors.append(f"{path.relative_to(root)}: new application package is forbidden")
    return errors


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, default=Path("."))
    parser.add_argument("--task-graph", type=Path, help="Captured output of Gradle --dry-run, checked before execution")
    parser.add_argument("--outputs", action="store_true", help="Also reject APK/AAB files under generated build outputs")
    args = parser.parse_args()
    try:
        errors = verify(args.root.resolve(), args.task_graph, args.outputs)
    except (OSError, UnicodeError) as failure:
        errors = [f"No-APK audit input cannot be read: {failure}"]
    for error in errors:
        print(f"FAIL: {error}", file=sys.stderr)
    if errors:
        return 1
    print("PASS: no application packaging in the audited workflows/task graph/outputs")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
