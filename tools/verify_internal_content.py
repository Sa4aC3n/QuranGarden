#!/usr/bin/env python3
"""Verify a pinned official-source internal preview without approving production.

This separate policy permits only the existing unmodified, licensed publisher
sources whose local editorial review is still pending. It does not alter the
production gate, create an approval, download anything, or authorize promotion.
"""

from __future__ import annotations

import argparse
import hashlib
import json
from pathlib import Path
import sys

import acquire_sources
import import_meanings
import verify_content


QURAN_PREFIX = "app/src/main/assets/quran/"
AUDIO_PREFIX = "app/src/main/assets/audio/"
MEANING_PREFIX = "app/src/main/assets/meanings/"
QURAN_RECEIPT = "docs/source-evidence/2026-10-07/acquisition-manifest.json"
AUDIO_RECEIPT = "docs/source-evidence/2026-10-07-audio/acquisition-manifest.json"
MEANING_RECEIPT = "docs/source-evidence/meanings/acquisition-receipt.json"
SYNC_CONFIG = "app/src/main/assets/sync/supabase.json"

# Independent pins from the already acquired and checked source evidence. Never
# replace these with hashes read from the payload being checked. A source update
# requires a separately reviewed policy/evidence change.
PINS = {
    QURAN_RECEIPT: "80f2d2ba2df9e607b3286a77ad1b240c098454c247d0c7f63c1171daebbd51a7",
    AUDIO_RECEIPT: "34cbb95f739f9b9daf626b06f7aceb3e457d6c8394ffa07c1ce15bf2ed763f25",
    MEANING_RECEIPT: "3af784aa3db8d22a305484da2d97d6add35443994dfa21ef2fc84fa1cc33ee0a",
    QURAN_PREFIX + "manifest.json": "504c10a80249f1c0723c5d51b441fb5b06d9b64b4fb4137ee2c24e5b6d743d62",
    AUDIO_PREFIX + "mp3quran-manifest.json": "98985627b6436968b732df4ce30c38b52efee0b82e375c4e8c93115a83c59b89",
    MEANING_PREFIX + "manifest.json": "a3de6839fbcc54056c3c2cc528fa865fb7569846d2a59c2f4f2f4e9f9b7dd7e1",
    "docs/source-evidence/2026-10-07/tanzil-text-license.html":
        "58fb0159eef82cfcc5b8474d6852d5ceccdf085823aea5074eab9d32a85c461a",
    "docs/source-evidence/2026-10-07-audio/mp3quran-policy.html":
        "1b3694c4cf9eab015095a8b4b8f281d24a1184a87d86a81d997e0b0c2f1d1725",
    "docs/source-evidence/meanings/quranenc-api-and-permission.html":
        "1e8b2b6399579f146ba8db2903583fdd1422e3cbbde8f27107cf8e2b6c85832b",
    SYNC_CONFIG: "8e4e5e18ea2f5aa602aea08f46885a51d6852ef1da759dc30ec7f82a385f8f99",
}

POLICY = {
    "quran-canonical-text": {
        "category": "quran_text", "reference": "https://tanzil.net", "version": "1.1",
        "rights": "docs/source-evidence/2026-10-07/tanzil-text-license.html", "evidence": QURAN_RECEIPT,
        "payloads": {QURAN_PREFIX + name for name in ("manifest.json", "quran-data.xml", "tanzil-uthmani.txt")},
    },
    "recitation-audio": {
        "category": "recitation_audio", "reference": "https://www.mp3quran.net/eng/api/", "version": "timed-read-123",
        "rights": "docs/source-evidence/2026-10-07-audio/mp3quran-policy.html", "evidence": AUDIO_RECEIPT,
        "payloads": {AUDIO_PREFIX + "mp3quran-manifest.json"} |
                    {f"{AUDIO_PREFIX}timings/{number:03}.json" for number in range(1, 115)},
    },
    "trusted-original-meanings": {
        "category": "religious_meanings", "reference": "https://quranenc.com/en/home/api",
        "version": "arabic_mokhtasar-1.0.0+english_rwwad-1.0.19",
        "rights": "docs/source-evidence/meanings/quranenc-api-and-permission.html", "evidence": MEANING_RECEIPT,
        "payloads": {MEANING_PREFIX + "manifest.json"} |
                    {f"{MEANING_PREFIX}{key}/{number:03}.json"
                     for key in ("arabic_mokhtasar", "english_rwwad") for number in range(1, 115)},
    },
}
MISSING_CARD_ID = "reviewed-daily-purpose-cards"
EXPECTED_PAYLOADS = set().union(*(row["payloads"] for row in POLICY.values()))
MAX_BYTES = 6 * 1024 * 1024


class InternalContentBlocked(Exception):
    """Bounded diagnostic containing no religious text or credentials."""


def require(condition, message):
    if not condition:
        raise InternalContentBlocked(message)


def read(root: Path, relative: str) -> bytes:
    errors = []
    path = verify_content.safe_file(root, relative, relative, errors)
    require(path is not None, errors[0] if errors else f"{relative}: unavailable")
    candidate = root
    for part in Path(relative).parts:
        candidate /= part
        require(not candidate.is_symlink(), f"{relative}: symlinks are forbidden")
    require(path.stat().st_size <= MAX_BYTES, f"{relative}: file exceeds the bounded size limit")
    return path.read_bytes()


def strict_json(body: bytes):
    return json.loads(body.decode("utf-8-sig"), object_pairs_hook=verify_content.unique_keys,
                      parse_constant=lambda _: (_ for _ in ()).throw(ValueError("nonfinite JSON value")))


def sha256(body: bytes) -> str:
    return hashlib.sha256(body).hexdigest()


def checked_pin(root: Path, relative: str) -> bytes:
    body = read(root, relative)
    require(sha256(body) == PINS[relative], f"{relative}: pinned source evidence changed")
    return body


def verify_ledger(root: Path):
    ledger = strict_json(read(root, "content/provenance.json"))
    require(isinstance(ledger, dict) and type(ledger.get("schemaVersion")) is int and ledger["schemaVersion"] == 1,
            "Internal preview provenance schema must be 1")
    records = ledger.get("datasets")
    require(isinstance(records, list) and len(records) == 4, "Exactly the three official sources and missing WHY record are required")
    by_id = {}
    for row in records:
        require(isinstance(row, dict) and isinstance(row.get("id"), str), "Invalid provenance dataset")
        require(row["id"] not in by_id, "Duplicate provenance dataset id")
        by_id[row["id"]] = row
    require(set(by_id) == set(POLICY) | {MISSING_CARD_ID}, "Unknown or missing internal preview dataset")
    for identifier, policy in POLICY.items():
        row = by_id[identifier]
        require(row.get("category") == policy["category"] and row.get("version") == policy["version"],
                f"{identifier}: source category or version changed")
        require(row.get("status") == "PENDING_REVIEW", f"{identifier}: local review must remain explicitly PENDING_REVIEW")
        require(row.get("reviewer") == {"name": None, "approvedAt": None},
                f"{identifier}: this preview does not record a human approval")
        source = row.get("source")
        require(isinstance(source, dict) and verify_content.meaningful(source.get("name")) and
                source.get("reference") == policy["reference"], f"{identifier}: official source reference is required")
        require(verify_content.valid_date(row.get("importedAt")), f"{identifier}: valid import date is required")
        rights = row.get("rights")
        require(isinstance(rights, dict) and rights.get("status") == "VERIFIED" and
                rights.get("documentPath") == policy["rights"] and rights.get("allowedUses") == ["app_distribution"],
                f"{identifier}: verified redistribution rights and original evidence are required")
        integrity = row.get("integrity")
        require(isinstance(integrity, dict) and integrity.get("status") == "VERIFIED" and
                verify_content.meaningful(integrity.get("method")) and integrity.get("evidencePath") == policy["evidence"],
                f"{identifier}: verified integrity and original receipt are required")
        payloads = row.get("payloads")
        require(isinstance(payloads, list) and all(isinstance(item, dict) and isinstance(item.get("path"), str)
                                                 for item in payloads), f"{identifier}: invalid payload list")
        paths = [item["path"] for item in payloads]
        require(len(paths) == len(set(paths)) and set(paths) == policy["payloads"],
                f"{identifier}: complete, unique, unchanged source payload paths are required")
        for payload in payloads:
            require(payload.get("sha256") == sha256(read(root, payload["path"])),
                    f"{payload['path']}: ledger SHA-256 mismatch")
    require(by_id["trusted-original-meanings"].get("displayScope") == {
        "reviewScope": "ORIGINAL_PUBLISHER_CONTENT", "childReviewStatus": "NOT_CHILD_ADAPTED",
        "ageGuidance": "PARENT_GUIDED_GENERAL_SOURCE",
    }, "Original meanings must remain unadapted, for parent-guided general-source reading")
    card = by_id[MISSING_CARD_ID]
    require(card.get("category") == "daily_purpose_cards" and card.get("status") == "MISSING" and
            card.get("payloads") == [] and card.get("version") is None and card.get("importedAt") is None and
            card.get("source") == {"name": None, "reference": None} and
            card.get("reviewer") == {"name": None, "approvedAt": None} and
            card.get("rights") == {"status": "MISSING", "documentPath": None, "allowedUses": []} and
            card.get("integrity") == {"status": "MISSING", "method": None, "evidencePath": None},
            "Unreviewed WHY cards must remain missing, empty, and unavailable")
    errors = []
    inventory = verify_content.production_inventory(root, errors)
    require(not errors, "; ".join(errors))
    require(inventory == EXPECTED_PAYLOADS, "Unknown, missing, or unregistered packaged content")
    # The sole nonreligious exception is a byte-pinned public service config,
    # not a generic directory/extension exclusion from the content inventory.
    strict_json(checked_pin(root, SYNC_CONFIG))
    config_errors = []
    require(verify_content.verified_public_sync_config(root, config_errors),
            "; ".join(config_errors) or "The pinned public configuration is unavailable")


def verify_quran_and_audio(root: Path):
    for relative in (QURAN_RECEIPT, AUDIO_RECEIPT,
                     QURAN_PREFIX + "manifest.json", AUDIO_PREFIX + "mp3quran-manifest.json",
                     POLICY["quran-canonical-text"]["rights"], POLICY["recitation-audio"]["rights"]):
        checked_pin(root, relative)
    acquire_sources.validate_text_terms(read(root, POLICY["quran-canonical-text"]["rights"]))
    _, counts = acquire_sources.parse_metadata(read(root, QURAN_PREFIX + "quran-data.xml"))
    acquire_sources.validate_quran_text(read(root, QURAN_PREFIX + "tanzil-uthmani.txt"), counts)
    quran_receipt = strict_json(read(root, QURAN_RECEIPT))
    quran_artifacts = {row["path"]: row for row in quran_receipt["artifacts"]}
    for name in ("quran-data.xml", "tanzil-uthmani.txt", "manifest.json"):
        body = read(root, QURAN_PREFIX + name)
        row = quran_artifacts["quran/" + name]
        require(row["sha256"] == sha256(body) and row["bytes"] == len(body), "Quran acquisition receipt mismatch")
    audio_receipt = strict_json(read(root, AUDIO_RECEIPT))
    audio_artifacts = {row["path"]: row for row in audio_receipt["artifacts"]}
    audio = strict_json(read(root, AUDIO_PREFIX + "mp3quran-manifest.json"))
    require(set(audio["chapters"]) == {str(n) for n in range(1, 115)}, "All 114 canonical audio chapters are required")
    for number, count in enumerate(counts, 1):
        chapter = audio["chapters"][str(number)]
        name = f"timings/{number:03}.json"
        body = read(root, AUDIO_PREFIX + name)
        receipt = audio_artifacts["audio/" + name]
        require(chapter["payloadFile"] == name and chapter["sha256"] == receipt["sha256"] == sha256(body) and
                receipt["bytes"] == len(body), "Original audio timing receipt mismatch")
        acquire_sources.checked_url(chapter["url"])
        require(chapter["validation"] == acquire_sources.validate_timing(body, count), "Canonical audio timing validation changed")


def verify_meanings(root: Path):
    for relative in (MEANING_RECEIPT, MEANING_PREFIX + "manifest.json", POLICY["trusted-original-meanings"]["rights"]):
        checked_pin(root, relative)
    receipt = strict_json(read(root, MEANING_RECEIPT))
    paths = set(receipt["files"]) | {import_meanings.MANIFEST_PATH, import_meanings.RECEIPT_PATH,
                                   import_meanings.READABLE_PATH}
    files = {relative: read(root, relative) for relative in paths}
    # Read-only importer verification: never call install(), acquire(), or any
    # publisher HTTP operation. The existing validator checks every original
    # response, all 6,236 keys/language, permission and editorial evidence.
    import_meanings.verify(files, root, PINS[MEANING_PREFIX + "manifest.json"], PINS[MEANING_RECEIPT])


def verify(root: Path) -> list[str]:
    root = root.resolve()
    try:
        verify_ledger(root)
        verify_quran_and_audio(root)
        verify_meanings(root)
    except (InternalContentBlocked, acquire_sources.AcquisitionError, import_meanings.ImportBlocked) as error:
        return [str(error)]
    except (OSError, UnicodeError, ValueError, TypeError, KeyError, AttributeError):
        return ["Internal preview provenance, evidence, or payload is unavailable or invalid"]
    return []


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, required=True)
    args = parser.parse_args()
    errors = verify(args.root)
    if errors:
        print("INTERNAL PREVIEW CONTENT GATE: BLOCKED", file=sys.stderr)
        for error in errors:
            print(f"- {error}", file=sys.stderr)
        return 1
    print(json.dumps({"status": "INTERNAL_PREVIEW_SOURCE_VERIFIED", "official_payloads": len(EXPECTED_PAYLOADS),
                      "quran_ayahs": 6236, "meaning_languages": ["ar", "en"], "audio_timing_chapters": 114,
                      "human_editorial_approval": False, "child_adapted_lessons_available": False,
                      "why_cards_available": False, "production_promotion_allowed": False,
                      "network_requested": False}, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
