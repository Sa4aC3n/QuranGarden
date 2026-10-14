#!/usr/bin/env python3
"""Fail closed unless required production religious content has reviewed provenance."""

from __future__ import annotations

import argparse
from datetime import datetime
import hashlib
import json
import os
from pathlib import Path
import re
import sys
from urllib.parse import urlsplit


REQUIRED_CATEGORIES = {"quran_text", "recitation_audio", "religious_meanings", "daily_purpose_cards"}
TEST_SOURCE_SETS = {"test", "androidTest", "testFixtures"}
IGNORED = {".git", ".gradle", ".idea", "build", "__pycache__", ".venv"}
VISUAL_ASSET_SUFFIXES = {".png", ".jpg", ".jpeg", ".webp", ".gif", ".avif", ".svg", ".ttf", ".otf"}
PLACEHOLDERS = {"missing", "pending", "unknown", "not supplied", "not verified", "not approved", "todo", "tbd"}
# The only secular data exception is this previously reviewed public client
# configuration. A change requires a separately reviewed pin update, never a
# directory/extension exemption or a hash read from the payload itself.
PUBLIC_SYNC_CONFIG = "app/src/main/assets/sync/supabase.json"
PUBLIC_SYNC_CONFIG_SHA256 = "8e4e5e18ea2f5aa602aea08f46885a51d6852ef1da759dc30ec7f82a385f8f99"
PUBLIC_SYNC_URL = "https://xdcizsngjmdcqnajsdwk.supabase.co"
OWNER_APPROVAL_BASIS = "OWNER_ATTESTED_SPECIALIST_REVIEW"
OWNER_APPROVAL_RECEIPT = "content/owner-reported-approval-2026-10-14.json"
# Owner's explicit statement was captured separately from unknown expert names
# and review dates. This independently reviewed pin admits only its exact four
# supplied source versions and 462 payloads; a payload cannot approve itself.
OWNER_APPROVAL_RECEIPT_SHA256 = "d38757314107a9bae8fc9bfa8acb140be8a72be4b93b6e87f353fd4089ac0372"
OWNER_APPROVAL_SOURCES = {
    "quran-canonical-text": ("quran_text", "1.1", 3),
    "recitation-audio": ("recitation_audio", "timed-read-123", 115),
    "trusted-original-meanings": ("religious_meanings", "arabic_mokhtasar-1.0.0+english_rwwad-1.0.19", 229),
    "recitation-audio-sudais-54": ("recitation_audio", "timed-read-54", 115),
}


def unique_keys(pairs):
    result = {}
    for key, value in pairs:
        if key in result:
            raise ValueError(f"duplicate JSON field: {key}")
        result[key] = value
    return result


def meaningful(value) -> bool:
    return isinstance(value, str) and bool(value.strip()) and value.strip().lower() not in PLACEHOLDERS


def valid_date(value) -> bool:
    if not meaningful(value):
        return False
    try:
        datetime.fromisoformat(value.replace("Z", "+00:00"))
        return True
    except ValueError:
        return False


def safe_file(root: Path, value, label: str, errors: list[str]) -> Path | None:
    if not meaningful(value):
        errors.append(f"{label}: a nonempty project-relative file path is required")
        return None
    relative = Path(value)
    if not relative.parts or relative.is_absolute() or ".." in relative.parts or "\\" in value or ":" in relative.parts[0]:
        errors.append(f"{label}: path must stay inside the project")
        return None
    path = (root / relative).resolve()
    if not path.is_relative_to(root) or not path.is_file() or path.stat().st_size == 0:
        errors.append(f"{label}: file is absent, empty or outside the project")
        return None
    return path


def production_source_path(relative: Path) -> tuple[str, ...] | None:
    """Return the path inside any Android production source set, including flavors."""
    parts = relative.parts
    if "src" not in parts:
        return None
    index = parts.index("src")
    if len(parts) < index + 2 or parts[index + 1] in TEST_SOURCE_SETS:
        return None
    # Conventional variant-specific test source sets are never production.
    if parts[index + 1].startswith(("test", "androidTest")):
        return None
    return parts[index + 2:]


def production_payload(relative: Path) -> bool:
    inside = production_source_path(relative)
    if not inside:
        return False
    if inside[0] == "assets":
        # Religious illustrations still require provenance. Ordinary visual/font
        # assets outside religious/ are not religious datasets in this gate.
        return "religious" in inside[1:] or relative.suffix.lower() not in VISUAL_ASSET_SUFFIXES
    return len(inside) > 1 and inside[0] == "res" and (inside[1] == "raw" or inside[1].startswith("raw-"))


def verified_public_sync_config(root: Path, errors: list[str]) -> bool:
    """Validate an exact public configuration without emitting any key/body."""
    candidate = root
    for component in Path(PUBLIC_SYNC_CONFIG).parts:
        candidate /= component
        if candidate.is_symlink():
            errors.append(f"{PUBLIC_SYNC_CONFIG}: public configuration symlinks are forbidden")
            return False
    try:
        if not candidate.is_file() or not 1 <= candidate.stat().st_size <= 4096:
            errors.append(f"{PUBLIC_SYNC_CONFIG}: public configuration is absent or invalid")
            return False
        body = candidate.read_bytes()
        pinned = hashlib.sha256(body).hexdigest() == PUBLIC_SYNC_CONFIG_SHA256
        config = json.loads(body.decode("utf-8"), object_pairs_hook=unique_keys,
                            parse_constant=lambda _: (_ for _ in ()).throw(ValueError("nonfinite JSON value")))
        safe = isinstance(config, dict) and set(config) == {"url", "publishableKey"}
        if safe:
            url = config.get("url")
            key = config.get("publishableKey")
            parsed = urlsplit(url) if isinstance(url, str) else None
            safe = (url == PUBLIC_SYNC_URL and parsed is not None and parsed.scheme == "https" and
                    parsed.username is None and parsed.password is None and parsed.port is None and
                    parsed.path == "" and parsed.query == "" and parsed.fragment == "" and
                    isinstance(key, str) and re.fullmatch(r"sb_publishable_[A-Za-z0-9_-]{20,128}", key) is not None)
        if not pinned or not safe:
            errors.append(f"{PUBLIC_SYNC_CONFIG}: pinned source evidence changed or public configuration is invalid")
            return False
        return True
    except (OSError, UnicodeError, ValueError, TypeError):
        errors.append(f"{PUBLIC_SYNC_CONFIG}: public configuration is unavailable or invalid")
        return False


def production_inventory(root: Path, errors: list[str]) -> set[str]:
    inventory = set()
    for directory, directories, files in os.walk(root):
        within_source = "src" in Path(directory).relative_to(root).parts
        directories[:] = sorted(name for name in directories if within_source or name not in IGNORED)
        for name in directories + sorted(files):
            path = Path(directory) / name
            relative = path.relative_to(root)
            if path.is_symlink() and production_source_path(relative) is not None:
                errors.append(f"production source symlink is forbidden: {relative}")
            if path.is_file() and production_payload(relative):
                if relative.as_posix() == PUBLIC_SYNC_CONFIG and verified_public_sync_config(root, errors):
                    continue
                inventory.add(relative.as_posix())
    return inventory


def object_field(record: dict, name: str, identifier: str, errors: list[str]) -> dict:
    value = record.get(name)
    if not isinstance(value, dict):
        errors.append(f"{identifier}: {name} must be an object")
        return {}
    return value


class OwnerApprovalBlocked(ValueError):
    """Bounded metadata diagnostic; never include source text or statement bodies."""


def owner_require(condition, message):
    if not condition:
        raise OwnerApprovalBlocked(message)


def owner_approval_read(root: Path, relative, limit=6 * 1024 * 1024) -> bytes:
    """Read bounded project files without accepting any symlink component."""
    errors = []
    path = safe_file(root, relative, "Owner approval evidence", errors)
    owner_require(path is not None, "owner approval evidence is absent or unsafe")
    candidate = root
    for part in Path(relative).parts:
        candidate /= part
        owner_require(not candidate.is_symlink(), "owner approval evidence symlinks are forbidden")
    owner_require(path.stat().st_size <= limit, "owner approval evidence exceeds the size limit")
    return path.read_bytes()


def verified_owner_approvals(root: Path, records: list, errors: list[str]) -> set[str]:
    """Accept the captured owner report only for its exact complete source set.

    A real, owner-reported specialist review is separate from independently
    identifying those specialists. Unknown names and review dates remain null.
    The existing named-review path remains available for separately reviewed
    future content; no record can borrow this receipt for a new source/library.
    """
    claims = [row for row in records if isinstance(row, dict) and "approval" in row]
    if not claims:
        return set()
    try:
        root = root.resolve()
        body = owner_approval_read(root, OWNER_APPROVAL_RECEIPT, 512 * 1024)
        owner_require(hashlib.sha256(body).hexdigest() == OWNER_APPROVAL_RECEIPT_SHA256,
                      "pinned owner approval receipt changed")
        receipt = json.loads(body.decode("utf-8"), object_pairs_hook=unique_keys,
                             parse_constant=lambda _: (_ for _ in ()).throw(ValueError("nonfinite JSON")))
        owner_require(isinstance(receipt, dict) and set(receipt) == {
            "schemaVersion", "basis", "ownerStatement", "reportedBy", "recordedAt", "specialists", "scope",
            "supersededLedgerSha256", "payloadCount", "datasets", "evidence"}, "invalid owner approval receipt schema")
        owner_require(type(receipt["schemaVersion"]) is int and receipt["schemaVersion"] == 1 and
                      receipt["basis"] == OWNER_APPROVAL_BASIS and receipt["reportedBy"] == "PROJECT_OWNER" and
                      meaningful(receipt["ownerStatement"]) and meaningful(receipt["scope"]) and
                      receipt["specialists"] == {"names": None, "approvedAt": None},
                      "owner report must preserve its actual basis and unknown specialist metadata")
        reported_at = receipt["recordedAt"]
        owner_require(isinstance(reported_at, str) and reported_at.endswith("Z") and valid_date(reported_at),
                      "owner report requires a UTC recording timestamp, not an invented review date")
        owner_require(receipt["supersededLedgerSha256"] ==
                      "6f428ceea4f877dc95eb176a3e7e24fc38433428f8fde52b4bc3d615ce27f180" and
                      type(receipt["payloadCount"]) is int and receipt["payloadCount"] == 462,
                      "owner report must bind the supplied original source inventory")
        supplied = receipt["datasets"]
        owner_require(isinstance(supplied, list) and len(supplied) == 4 and
                      all(isinstance(row, dict) and isinstance(row.get("id"), str) for row in supplied),
                      "owner report requires exactly four original sources")
        by_id = {row["id"]: row for row in supplied}
        owner_require(set(by_id) == set(OWNER_APPROVAL_SOURCES), "owner report source identities changed")
        owner_require(len(claims) == 4 and {row.get("id") for row in claims} == set(by_id),
                      "owner approval cannot admit an unknown, missing, duplicate or new library source")
        seen = set()
        evidence_paths = set()
        expected_approval = {"basis": OWNER_APPROVAL_BASIS, "documentPath": OWNER_APPROVAL_RECEIPT,
                             "documentSha256": OWNER_APPROVAL_RECEIPT_SHA256}
        for row in claims:
            identifier = row["id"]
            original = by_id[identifier]
            category, version, count = OWNER_APPROVAL_SOURCES[identifier]
            owner_require(original.get("category") == category and original.get("version") == version,
                          "owner report original source category or version changed")
            owner_require(set(row) == set(original) | {"status", "reviewer", "approval"} and
                          {key: value for key, value in row.items() if key not in {"status", "reviewer", "approval"}} == original,
                          "owner approval source metadata or payload inventory changed")
            owner_require(row["status"] == "VERIFIED" and row["approval"] == expected_approval and
                          row["reviewer"] == {"name": None, "approvedAt": None},
                          "owner approval must retain its exact receipt and unknown specialist identity/date")
            payloads = original.get("payloads")
            owner_require(isinstance(payloads, list) and len(payloads) == count,
                          "owner approval requires every original payload")
            for payload in payloads:
                owner_require(isinstance(payload, dict) and set(payload) == {"path", "sha256"} and
                              isinstance(payload["path"], str) and isinstance(payload["sha256"], str) and
                              re.fullmatch(r"[a-f0-9]{64}", payload["sha256"]) is not None,
                              "owner approval payload inventory is invalid")
                path = payload["path"]
                owner_require(path not in seen and production_payload(Path(path)),
                              "owner approval payload paths must be unique production content")
                seen.add(path)
                owner_require(hashlib.sha256(owner_approval_read(root, path)).hexdigest() == payload["sha256"],
                              "owner-approved original payload changed")
            evidence_paths.update((original["rights"]["documentPath"], original["integrity"]["evidencePath"]))
        owner_require(len(seen) == receipt["payloadCount"], "owner approval payload count changed")
        evidence = receipt["evidence"]
        owner_require(isinstance(evidence, list) and len(evidence) == len(evidence_paths) and
                      all(isinstance(item, dict) and set(item) == {"path", "bytes", "sha256"} and
                          isinstance(item["path"], str) for item in evidence) and
                      {item["path"] for item in evidence} == evidence_paths,
                      "owner approval requires the exact original rights and acquisition evidence")
        for item in evidence:
            data = owner_approval_read(root, item["path"])
            owner_require(type(item["bytes"]) is int and item["bytes"] == len(data) and
                          item["sha256"] == hashlib.sha256(data).hexdigest(),
                          "owner-approved rights or acquisition evidence changed")
        return set(by_id)
    except OwnerApprovalBlocked as error:
        errors.append(f"{OWNER_APPROVAL_BASIS}: {error}")
    except (OSError, UnicodeError, ValueError, TypeError, KeyError, AttributeError):
        errors.append(f"{OWNER_APPROVAL_BASIS}: invalid or unavailable approval evidence")
    return set()


def verify(root: Path) -> list[str]:
    root = root.resolve()
    errors = []
    ledger_path = safe_file(root, "content/provenance.json", "content/provenance.json", errors)
    if ledger_path is None:
        return errors
    try:
        ledger = json.loads(ledger_path.read_text(encoding="utf-8"), object_pairs_hook=unique_keys)
    except (OSError, UnicodeError, ValueError) as error:
        return [f"content/provenance.json is missing or invalid: {error}"]
    if not isinstance(ledger, dict) or type(ledger.get("schemaVersion")) is not int or ledger.get("schemaVersion") != 1:
        return ["content/provenance.json: unsupported/missing schemaVersion (expected 1)"]
    records = ledger.get("datasets")
    if not isinstance(records, list):
        return ["content/provenance.json: datasets must be a list"]
    owner_approved = verified_owner_approvals(root, records, errors)
    categories = set()
    identifiers = set()
    registered = set()
    for index, record in enumerate(records):
        if not isinstance(record, dict):
            errors.append(f"datasets[{index}]: expected an object")
            continue
        identifier = record.get("id")
        if not meaningful(identifier):
            errors.append(f"datasets[{index}]: missing id")
            identifier = f"datasets[{index}]"
        if identifier in identifiers:
            errors.append(f"{identifier}: duplicate dataset id")
        identifiers.add(identifier)
        category = record.get("category")
        if not meaningful(category):
            errors.append(f"{identifier}: missing category")
        else:
            categories.add(category)
        if record.get("status") != "VERIFIED":
            errors.append(f"{identifier}: status must be VERIFIED (currently {record.get('status', 'MISSING')})")
            continue
        source = object_field(record, "source", identifier, errors)
        for field in ("name", "reference"):
            if not meaningful(source.get(field)):
                errors.append(f"{identifier}: source.{field} is missing")
        if not meaningful(record.get("version")):
            errors.append(f"{identifier}: version is missing")
        if not valid_date(record.get("importedAt")):
            errors.append(f"{identifier}: importedAt must be an ISO date/time")
        rights = object_field(record, "rights", identifier, errors)
        if rights.get("status") != "VERIFIED":
            errors.append(f"{identifier}: redistribution rights must be VERIFIED")
        uses = rights.get("allowedUses")
        if not isinstance(uses, list) or "app_distribution" not in uses or not all(meaningful(value) for value in uses):
            errors.append(f"{identifier}: rights.allowedUses must explicitly include app_distribution")
        safe_file(root, rights.get("documentPath"), f"{identifier} rights document", errors)
        reviewer = object_field(record, "reviewer", identifier, errors)
        if "approval" in record:
            if identifier not in owner_approved:
                errors.append(f"{identifier}: owner-reported approval is absent, changed or out of scope")
        elif not meaningful(reviewer.get("name")) or not valid_date(reviewer.get("approvedAt")):
            errors.append(f"{identifier}: named reviewer and dated approval are required")
        integrity = object_field(record, "integrity", identifier, errors)
        if integrity.get("status") != "VERIFIED" or not meaningful(integrity.get("method")):
            errors.append(f"{identifier}: verified integrity method is required")
        safe_file(root, integrity.get("evidencePath"), f"{identifier} integrity evidence", errors)
        payloads = record.get("payloads")
        if not isinstance(payloads, list) or not payloads:
            errors.append(f"{identifier}: no production payloads registered")
            continue
        for number, payload in enumerate(payloads):
            label = f"{identifier} payload[{number}]"
            if not isinstance(payload, dict):
                errors.append(f"{label}: expected an object")
                continue
            path = safe_file(root, payload.get("path"), label, errors)
            if path is not None:
                relative = path.relative_to(root).as_posix()
                if not production_payload(Path(relative)):
                    errors.append(f"{label}: religious payload must be under an audited production content root")
                if relative in registered:
                    errors.append(f"{label}: payload registered more than once")
                registered.add(relative)
            checksum = payload.get("sha256")
            if not isinstance(checksum, str) or not re.fullmatch(r"[a-fA-F0-9]{64}", checksum):
                errors.append(f"{label}: SHA-256 checksum is missing/invalid")
            elif path is not None:
                try:
                    digest = hashlib.sha256()
                    with path.open("rb") as stream:
                        while chunk := stream.read(1048576):
                            digest.update(chunk)
                    if digest.hexdigest() != checksum.lower():
                        errors.append(f"{label}: SHA-256 mismatch")
                except OSError:
                    errors.append(f"{label}: cannot read payload for SHA-256 verification")
    for category in sorted(REQUIRED_CATEGORIES - categories):
        errors.append(f"required production category is missing: {category}")
    for relative in sorted(production_inventory(root, errors) - registered):
        errors.append(f"unregistered production content: {relative}")
    return errors


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, required=True)
    args = parser.parse_args()
    errors = verify(args.root)
    if errors:
        print("PRODUCTION CONTENT GATE: BLOCKED", file=sys.stderr)
        for error in errors:
            print(f"- {error}", file=sys.stderr)
        return 1
    print("PRODUCTION CONTENT GATE: PASS")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
