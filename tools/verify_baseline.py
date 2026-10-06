#!/usr/bin/env python3
"""Small, dependency-free source and merged-manifest safety gates for Phase 0."""

from __future__ import annotations

import argparse
import os
from pathlib import Path
import re
import sys
import xml.etree.ElementTree as ET


ANDROID = "{http://schemas.android.com/apk/res/android}"
TOOLS = "{http://schemas.android.com/tools}"
STARTUP = "androidx.startup.InitializationProvider"
WORK = "androidx.work.WorkManagerInitializer"
IGNORED = {".git", ".gradle", ".idea", "build", "__pycache__", ".venv"}
SECRET_SUFFIXES = {".jks", ".keystore", ".p12", ".pfx", ".key", ".pk8", ".ppk"}
SECRET_PATTERNS = (
    re.compile(r"-----BEGIN (?:RSA |EC |OPENSSH |DSA |ENCRYPTED |PGP )?PRIVATE KEY(?: BLOCK)?-----"),
    re.compile(r"PuTTY-User-Key-File-\d+:"),
    re.compile(r"\b(?:AKIA|ASIA)[A-Z0-9]{16}\b"),
    re.compile(r"\bgh[pousr]_[A-Za-z0-9]{30,}\b"),
    re.compile(r"\bgithub_pat_[A-Za-z0-9_]{40,}\b"),
)
DESTRUCTIVE = (
    (r"\bfallbackToDestructiveMigration\w*\s*\(", "destructive Room migration"),
    (r"\bclearAllTables\s*\(", "unscoped database clearing"),
    (r"\bdeleteDatabase\s*\(", "database deletion"),
    (r"\bDROP\s+(?:TABLE|DATABASE)\b", "destructive SQL"),
    (r"\bDELETE\s+FROM\s+[\w`\"]+\s*(?:;|\"|$)", "unscoped SQL deletion"),
)


def project_files(root: Path):
    for directory, directories, files in os.walk(root):
        # A Kotlin package or bundled asset directory named 'build' is source,
        # not generated output. Never exempt cache-like names inside src/.
        within_source = "src" in Path(directory).relative_to(root).parts
        directories[:] = sorted(name for name in directories if within_source or name not in IGNORED)
        for name in directories:
            path = Path(directory) / name
            if path.is_symlink():
                yield path
        for name in sorted(files):
            path = Path(directory) / name
            if path.is_file() or path.is_symlink():
                yield path


def production_sources(root: Path):
    for path in project_files(root):
        parts = path.relative_to(root).parts
        if "src" not in parts:
            continue
        index = parts.index("src")
        if len(parts) < index + 2 or parts[index + 1].startswith(("test", "androidTest")):
            continue
        if path.suffix in {".kt", ".java"} and path.is_file() and not path.is_symlink():
            yield path


def without_comments(text: str) -> str:
    # Keep Kotlin/Java strings (including SQL and Kotlin interpolation) intact.
    # Comment-looking bytes inside strings must not hide adjacent executable code.
    result = []
    position = 0
    while position < len(text):
        if text.startswith('"""', position):
            end = text.find('"""', position + 3)
            end = len(text) if end < 0 else end + 3
            result.append(text[position:end])
            position = end
        elif text[position] in {"'", '"'}:
            quote = text[position]
            start = position
            position += 1
            while position < len(text):
                if text[position] == "\\":
                    position += 2
                elif text[position] == quote:
                    position += 1
                    break
                else:
                    position += 1
            result.append(text[start:position])
        elif text.startswith("//", position):
            end = text.find("\n", position + 2)
            position = len(text) if end < 0 else end
            result.append(" ")
        elif text.startswith("/*", position):
            depth = 1
            position += 2
            while position < len(text) and depth:
                if text.startswith("/*", position):
                    depth += 1
                    position += 2
                elif text.startswith("*/", position):
                    depth -= 1
                    position += 2
                else:
                    position += 1
            result.append(" ")
        else:
            result.append(text[position])
            position += 1
    return "".join(result)


def verify_secrets(root: Path) -> list[str]:
    errors = []
    for path in project_files(root):
        relative = path.relative_to(root)
        name = path.name.lower()
        if path.is_symlink():
            errors.append(f"{relative}: symbolic links are forbidden in the audited project inventory")
            continue
        if (path.suffix.lower() in SECRET_SUFFIXES or name in {"id_rsa", "id_ed25519", "credentials.json"}
                or (name == ".env" or name.startswith(".env.")) and not name.endswith((".example", ".sample"))
                or re.fullmatch(r"service[-_]account.*\.json", name)):
            errors.append(f"{relative}: forbidden credential/signing file")
        # Read every extension in bounded chunks: extensionless/private-key
        # files and embedded ASCII key markers must not escape the scan.
        try:
            with path.open("rb") as stream:
                overlap = b""
                while chunk := stream.read(65536):
                    buffer = overlap + chunk
                    source = buffer.decode("utf-8", errors="ignore")
                    if any(pattern.search(source) for pattern in SECRET_PATTERNS):
                        errors.append(f"{relative}: secret/key material found (value redacted)")
                        break
                    overlap = buffer[-256:]
        except OSError:
            errors.append(f"{relative}: cannot read file for the secret audit")
    return errors


def verify_source_safety(root: Path) -> list[str]:
    errors = []
    for path in production_sources(root):
        source = without_comments(path.read_text(encoding="utf-8"))
        relative = path.relative_to(root)
        for pattern, reason in DESTRUCTIVE:
            if re.search(pattern, source, re.IGNORECASE):
                errors.append(f"{relative}: {reason}")
        if re.search(r"\bWorkManager\s*\.\s*initialize\s*\(|\bConfiguration\s*\.\s*Provider\b|\bgetWorkManagerConfiguration\b", source):
            errors.append(f"{relative}: custom WorkManager initialization conflicts with the default Startup strategy")
        # Catch sample/seed resets in known Android startup implementations.
        if re.search(r"\b(?:onCreate|Initializer|Application)\b", source):
            if re.search(r"\b(?:deleteAll\w*|resetDatabase|resetProgress|seedSamples)\s*\(", source):
                errors.append(f"{relative}: possible destructive/sample reset in startup code; review and remove")
    return errors


def read_xml(path: Path, root: Path, errors: list[str]):
    try:
        return ET.parse(path).getroot()
    except (ET.ParseError, OSError) as error:
        errors.append(f"{path.relative_to(root)}: invalid/missing XML ({error})")
        return None


def verify_workmanager(root: Path, merged_manifest: Path | None = None) -> list[str]:
    errors = []
    manifest_path = root / "app/src/main/AndroidManifest.xml"
    manifest = read_xml(manifest_path, root, errors)
    if manifest is None:
        return errors
    application = manifest.find("application")
    if application is None:
        errors.append("main manifest must define an application")
    else:
        if application.get(ANDROID + "name") not in {None, "android.app.Application"}:
            errors.append("main manifest must use the plain Application for the default WorkManager strategy")
        if application.get(ANDROID + "supportsRtl") != "true":
            errors.append("main manifest must set android:supportsRtl=true")
    dependency_files = [path for path in project_files(root) if not path.is_symlink() and path.is_file() and (path.name.endswith((".gradle.kts", ".gradle")) or path.suffix == ".toml")]
    dependency_text = "\n".join(path.read_text(encoding="utf-8") for path in dependency_files)
    if "work-runtime" not in dependency_text:
        errors.append("WorkManager work-runtime dependency is missing")
    declared_initializers = 0
    for path in root.glob("**/src/*/AndroidManifest.xml"):
        parts = path.relative_to(root).parts
        source_set = parts[parts.index("src") + 1]
        if source_set.startswith(("test", "androidTest")):
            continue
        xml = read_xml(path, root, errors)
        if xml is None:
            continue
        for element in xml.iter():
            name = element.get(ANDROID + "name")
            if name in {STARTUP, WORK} and element.get(TOOLS + "node") in {"remove", "removeAll", "replace"}:
                errors.append(f"{path.relative_to(root)}: default WorkManager Startup must not be removed/replaced")
            if name == WORK:
                declared_initializers += 1
    if declared_initializers > 1:
        errors.append("WorkManager initializer is declared in multiple source manifests")
    if merged_manifest is not None:
        try:
            merged = ET.parse(merged_manifest).getroot()
        except (ET.ParseError, OSError) as error:
            errors.append(f"merged manifest cannot be read: {error}")
            return errors
        providers = [element for element in merged.iter("provider") if element.get(ANDROID + "name") == STARTUP]
        initializers = [element for element in merged.iter("meta-data") if element.get(ANDROID + "name") == WORK]
        if len(providers) != 1 or len(initializers) != 1:
            errors.append("merged manifest must have exactly one AndroidX Startup provider and one WorkManager initializer")
        elif (initializers[0] not in list(providers[0])
              or initializers[0].get(ANDROID + "value") != "androidx.startup"
              or providers[0].get(ANDROID + "exported") != "false"):
            errors.append("merged WorkManager initializer must belong to a non-exported AndroidX Startup provider")
    return errors


def placeholders(text: str) -> tuple[str, ...]:
    # Preserve indices and conversions while allowing translators to reorder indexed arguments.
    return tuple(sorted(re.findall(r"%(?:\d+\$)?[-#+ 0,(]*\d*(?:\.\d+)?[a-zA-Z]", text.replace("%%", ""))))


def resource_table(directory: Path, root: Path, errors: list[str]):
    result = {}
    for path in sorted(directory.glob("*.xml")):
        xml = read_xml(path, root, errors)
        if xml is None:
            continue
        for element in xml:
            if element.tag not in {"string", "plurals", "string-array"}:
                continue
            name = element.get("name")
            if not name:
                errors.append(f"{path.relative_to(root)}: unnamed localized resource")
                continue
            key = (element.tag, name)
            if key in result:
                errors.append(f"{path.relative_to(root)}: duplicate localized resource {name}")
            if element.tag == "string":
                value = "".join(element.itertext())
                signature = placeholders(value)
            elif element.tag == "string-array":
                signature = tuple(placeholders("".join(item.itertext())) for item in element.findall("item"))
            else:
                # Arabic has additional valid plural categories; require 'other', validate common categories later.
                signature = {item.get("quantity"): placeholders("".join(item.itertext())) for item in element.findall("item")}
                if "other" not in signature:
                    errors.append(f"{path.relative_to(root)}: plural {name} has no 'other' category")
            if not "".join(element.itertext()).strip():
                errors.append(f"{path.relative_to(root)}: empty localized resource {name}")
            result[key] = (signature, element.get("translatable") != "false")
    return result


def verify_localization(root: Path) -> list[str]:
    errors = []
    resources = root / "app/src/main/res"
    baseline = resource_table(resources / "values", root, errors)
    if not baseline:
        errors.append("default localized resources are missing")
    for language in ("ar", "en"):
        table = resource_table(resources / f"values-{language}", root, errors)
        if not table:
            errors.append(f"explicit {language} localized resources are missing")
        expected = {key for key, (_, translatable) in baseline.items() if translatable}
        missing = expected - table.keys()
        extra = table.keys() - baseline.keys()
        for key in sorted(missing):
            errors.append(f"values-{language}: missing {key[0]} {key[1]}")
        for key in sorted(extra):
            errors.append(f"values-{language}: unexpected {key[0]} {key[1]}")
        for key in sorted(expected & table.keys()):
            original = baseline[key][0]
            translated = table[key][0]
            if key[0] == "plurals":
                comparable = all(original[quantity] == translated[quantity] for quantity in original.keys() & translated.keys())
                comparable = comparable and all(value == original["other"] for quantity, value in translated.items() if quantity not in original)
            else:
                comparable = original == translated
            if not comparable:
                errors.append(f"values-{language}: format/array mismatch for {key[1]}")
    return errors


def verify(root: Path, merged_manifest: Path | None = None) -> list[str]:
    if not root.is_dir():
        return [f"project root does not exist: {root}"]
    return (verify_secrets(root) + verify_source_safety(root)
            + verify_workmanager(root, merged_manifest) + verify_localization(root))


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, required=True)
    parser.add_argument("--merged-manifest", type=Path)
    args = parser.parse_args()
    errors = verify(args.root.resolve(), args.merged_manifest)
    if errors:
        print("BASELINE SAFETY GATE: FAIL", file=sys.stderr)
        for error in errors:
            print(f"- {error}", file=sys.stderr)
        return 1
    print("BASELINE SAFETY GATE: PASS" + (" (merged manifest checked)" if args.merged_manifest else " (source checks; merged manifest not supplied)"))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
