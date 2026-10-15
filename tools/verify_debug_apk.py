#!/usr/bin/env python3
"""Inspect an explicitly requested debug APK using real Android SDK verifiers.

The source commit is supplied by the trusted build context. An APK does not prove
its complete source commit merely by containing matching version or asset bytes.
No signing key, credentials, SDK diagnostics, or application payloads are logged.
"""

from __future__ import annotations

import argparse
from datetime import datetime, timezone
import hashlib
import json
import os
from pathlib import Path
import re
import stat
import subprocess
import sys
import zipfile


PACKAGE = "com.ajilika.qurangarden.debug"
ASSET_COUNT = 463
MAX_APK_BYTES = 256 * 1024 * 1024
MAX_ENTRY_BYTES = 64 * 1024 * 1024
MAX_UNCOMPRESSED_BYTES = 512 * 1024 * 1024
MAX_ENTRIES = 20_000
MAX_SDK_OUTPUT = 1024 * 1024
SDK_TIMEOUT_SECONDS = 60


class ApkVerificationError(Exception):
    """A fixed, non-sensitive diagnostic; never include external SDK output."""


def require(condition, message):
    if not condition:
        raise ApkVerificationError(message)


def digest_stream(stream):
    digest = hashlib.sha256()
    size = 0
    while block := stream.read(64 * 1024):
        size += len(block)
        require(size <= MAX_ENTRY_BYTES, "File exceeds the bounded entry size")
        digest.update(block)
    return digest.hexdigest(), size


def apk_digest(path):
    digest = hashlib.sha256()
    size = 0
    with path.open("rb") as stream:
        while block := stream.read(64 * 1024):
            size += len(block)
            require(size <= MAX_APK_BYTES, "APK exceeds the bounded size")
            digest.update(block)
    return digest.hexdigest(), size


def source_assets(root):
    directory = root / "app/src/main/assets"
    require(directory.is_dir(), "Source assets directory is unavailable")
    current = root
    for part in ("app", "src", "main", "assets"):
        current /= part
        require(not current.is_symlink(), "Source asset symlinks are forbidden")
    result = {}
    for candidate in sorted(directory.rglob("*")):
        require(not candidate.is_symlink(), "Source asset symlinks are forbidden")
        if candidate.is_dir():
            continue
        require(candidate.is_file(), "Source asset must be a regular file")
        with candidate.open("rb") as stream:
            checksum, size = digest_stream(stream)
        result["assets/" + candidate.relative_to(directory).as_posix()] = {"sha256": checksum, "bytes": size}
    require(len(result) == ASSET_COUNT, "Source must contain exactly the admitted 463 assets")
    return result


def source_version(root):
    path = root / "app/build.gradle.kts"
    require(path.is_file() and not path.is_symlink() and path.stat().st_size <= 128 * 1024,
            "Source Android configuration is unavailable")
    text = path.read_text(encoding="utf-8")
    codes = re.findall(r"\bversionCode\s*=\s*([0-9]+)\b", text)
    names = re.findall(r'\bversionName\s*=\s*"([^"\r\n]+)"', text)
    require(len(codes) == len(names) == 1, "Source version must be an unambiguous literal")
    require(0 < int(codes[0]) <= 2_100_000_000 and len(names[0]) <= 120,
            "Source version is invalid")
    return int(codes[0]), names[0] + "-debug"


def safe_zip_name(name):
    if not name or len(name) > 512 or name.startswith("/") or "\\" in name or ":" in name:
        return False
    if any(ord(character) < 32 or ord(character) == 127 for character in name):
        return False
    parts = name[:-1].split("/") if name.endswith("/") else name.split("/")
    return all(part not in ("", ".", "..") for part in parts)


def inspect_zip(apk, expected_assets):
    try:
        with zipfile.ZipFile(apk) as archive:
            infos = archive.infolist()
            require(1 <= len(infos) <= MAX_ENTRIES, "APK ZIP entry count is invalid")
            names = [item.filename for item in infos]
            require(len(names) == len(set(names)), "Duplicate APK ZIP entries are forbidden")
            declared_total = 0
            regular = {}
            for item in infos:
                require(item.orig_filename == item.filename and safe_zip_name(item.filename), "Unsafe APK ZIP entry path")
                mode = item.external_attr >> 16
                kind = stat.S_IFMT(mode)
                require(kind in (0, stat.S_IFREG, stat.S_IFDIR), "APK ZIP links or special files are forbidden")
                require(not item.flag_bits & 1, "Encrypted APK ZIP entries are forbidden")
                require(item.compress_type in (zipfile.ZIP_STORED, zipfile.ZIP_DEFLATED),
                        "Unsupported APK ZIP compression")
                require(0 <= item.file_size <= MAX_ENTRY_BYTES, "APK ZIP entry is oversized")
                declared_total += item.file_size
                require(declared_total <= MAX_UNCOMPRESSED_BYTES, "APK uncompressed size is oversized")
                if not item.is_dir():
                    regular[item.filename] = item
            require("AndroidManifest.xml" in regular and regular["AndroidManifest.xml"].file_size > 0,
                    "APK must contain a nonempty Android manifest")
            require("classes.dex" in regular and regular["classes.dex"].file_size >= 8,
                    "APK must contain application DEX")
            actual_assets = {name for name in regular if name.startswith("assets/")}
            require(actual_assets == set(expected_assets), "APK asset names differ from exact source inventory")
            actual_total = 0
            for name, item in regular.items():
                with archive.open(item) as stream:
                    checksum, size = digest_stream(stream)
                actual_total += size
                require(size == item.file_size and actual_total <= MAX_UNCOMPRESSED_BYTES,
                        "APK uncompressed entry size is inconsistent")
                if name in expected_assets:
                    require(expected_assets[name] == {"sha256": checksum, "bytes": size},
                            "APK asset bytes differ from the source")
            with archive.open("classes.dex") as stream:
                require(stream.read(4) == b"dex\n", "APK application DEX header is invalid")
            return {"entries": len(infos), "uncompressedBytes": actual_total}
    except ApkVerificationError:
        raise
    except (OSError, ValueError, RuntimeError, zipfile.BadZipFile, NotImplementedError):
        raise ApkVerificationError("APK ZIP is invalid or damaged") from None


def run_sdk(arguments):
    try:
        result = subprocess.run(arguments, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL,
                                timeout=SDK_TIMEOUT_SECONDS, check=False, shell=False)
    except (OSError, subprocess.TimeoutExpired):
        raise ApkVerificationError("Android SDK verifier could not complete") from None
    require(result.returncode == 0, "Android SDK verifier rejected the APK")
    require(isinstance(result.stdout, bytes) and len(result.stdout) <= MAX_SDK_OUTPUT,
            "Android SDK output is invalid or oversized")
    try:
        return result.stdout.decode("utf-8", errors="strict")
    except UnicodeError:
        raise ApkVerificationError("Android SDK output is invalid") from None


def badging_identity(text, expected_version):
    require(isinstance(text, str) and len(text) <= MAX_SDK_OUTPUT, "Invalid Android package inspection")
    packages = re.findall(r"^package:\s*(.+)$", text, re.MULTILINE)
    # SDK 36 aapt2 uses minSdkVersion; earlier aapt2 versions used sdkVersion.
    # Collect both spellings together so duplicate or conflicting declarations fail.
    minimum = re.findall(r"^(?:minSdkVersion|sdkVersion):'([0-9]+)'\s*$", text, re.MULTILINE)
    target = re.findall(r"^targetSdkVersion:'([0-9]+)'\s*$", text, re.MULTILINE)
    require(len(packages) == len(minimum) == len(target) == 1, "Ambiguous Android package identity")
    attributes = re.findall(r"([A-Za-z0-9_]+)='([^']*)'", packages[0])
    require(len(attributes) == len(dict(attributes)), "Duplicate Android package attributes")
    values = dict(attributes)
    require(values.get("name") == PACKAGE, "APK is not the requested debug package")
    code, name = expected_version
    require(values.get("versionCode") == str(code) and values.get("versionName") == name,
            "APK version does not match the source debug version")
    require(minimum == ["26"] and target == ["36"], "APK SDK range must be API 26 through target 36")
    require(len(re.findall(r"^application-debuggable\s*$", text, re.MULTILINE)) == 1,
            "APK must be debuggable")
    return {"package": PACKAGE, "versionCode": code, "versionName": name,
            "minSdk": 26, "targetSdk": 36, "debuggable": True}


def verified_signature(text):
    require(isinstance(text, str) and len(text) <= MAX_SDK_OUTPUT, "Invalid APK signature inspection")
    require(len(re.findall(r"^Verifies\s*$", text, re.MULTILINE)) == 1,
            "APK signature verification did not confirm success")
    require(re.findall(r"^Number of signers:\s*([0-9]+)\s*$", text, re.MULTILINE) == ["1"],
            "Expected exactly one debug APK signer")
    certificates = re.findall(r"^Signer #([0-9]+) certificate SHA-256 digest:\s*([a-fA-F0-9:]+)\s*$",
                              text, re.MULTILINE)
    require(len(certificates) == 1 and certificates[0][0] == "1", "APK signer fingerprint is ambiguous")
    fingerprint = certificates[0][1].replace(":", "").lower()
    require(re.fullmatch(r"[a-f0-9]{64}", fingerprint) is not None, "APK signer SHA256 is invalid")
    schemes = re.findall(r"^Verified using v([0-9.]+) scheme [^\r\n:]+:\s*(true|false)\s*$",
                         text, re.MULTILINE)
    require(len(schemes) == len(dict(schemes)) and any(
        version in ("2", "3", "3.1") and valid == "true" for version, valid in schemes),
        "APK requires a verified modern Android signature")
    return {"verified": True, "signerCertificateSha256": fingerprint,
            "schemes": {version: valid == "true" for version, valid in schemes}}


def verify(root, apk, aapt2, apksigner, source_commit, runner=run_sdk):
    require(re.fullmatch(r"[a-f0-9]{40}", source_commit) is not None, "A full source commit SHA is required")
    root = Path(root).resolve()
    apk = Path(apk)
    require(apk.is_file() and not apk.is_symlink() and 0 < apk.stat().st_size <= MAX_APK_BYTES,
            "APK must be a nonempty bounded regular file")
    apk = apk.resolve()
    for executable in (aapt2, apksigner):
        require(Path(executable).is_file() and os.access(executable, os.X_OK), "Android SDK executable is unavailable")
    expected = source_assets(root)
    before_hash, before_size = apk_digest(apk)
    inventory = inspect_zip(apk, expected)
    identity = badging_identity(runner([str(aapt2), "dump", "badging", str(apk)]), source_version(root))
    signature = verified_signature(runner([str(apksigner), "verify", "--verbose", "--print-certs", str(apk)]))
    require((before_hash, before_size) == apk_digest(apk), "APK changed during verification")
    return {"schemaVersion": 1, "status": "DEBUG_APK_VERIFIED",
            "verifiedAtUtc": datetime.now(timezone.utc).isoformat(),
            "sourceCommit": source_commit,
            "sourceAssociation": {"basis": "SUPPLIED_BUILD_CONTEXT", "independentlyRecoveredFromApk": False},
            "apkSha256": before_hash, "apkBytes": before_size, "identity": identity,
            "signature": signature, "zip": inventory,
            "assets": {"count": len(expected), "exactNamesAndBytes": True, "inventory": expected},
            "deviceAcceptance": "NOT_RUN", "playAcceptance": "NOT_RUN"}


def output_receipt(root, output, receipt):
    root = Path(root).resolve()
    output = Path(output).absolute()
    for candidate in (output, *output.parents):
        require(not candidate.is_symlink(), "Receipt output symlinks are forbidden")
    resolved = output.resolve()
    require(resolved.suffix == ".json" and (not resolved.is_relative_to(root) or any(
        resolved.is_relative_to(root / directory) for directory in ("artifacts", "build"))),
        "Project receipts must be JSON outside application source, under artifacts or build")
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_text(json.dumps(receipt, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    for argument in ("root", "apk", "aapt2", "apksigner", "output"):
        parser.add_argument("--" + argument, required=True, type=Path)
    parser.add_argument("--source-commit", required=True)
    args = parser.parse_args(argv)
    try:
        receipt = verify(args.root, args.apk, args.aapt2, args.apksigner, args.source_commit)
        output_receipt(args.root, args.output, receipt)
        print("DEBUG_APK_VERIFIED: identity, signature and exact source assets checked; source SHA supplied by build context")
        return 0
    except (ApkVerificationError, OSError, UnicodeError, ValueError):
        # SDK/provider diagnostics, paths and application contents never enter logs.
        print("DEBUG_APK_VERIFICATION_FAILED: APK, source identity, assets, signature or receipt output was rejected", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
