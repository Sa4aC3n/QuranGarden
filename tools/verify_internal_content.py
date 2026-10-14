#!/usr/bin/env python3
"""Verify a pinned official-source internal preview without approving production.

This separate policy permits only the existing unmodified, licensed publisher
sources. It retains the legacy pending-review preview and accepts the owner's
actual reported specialist approval only through a separately pinned receipt.
It cannot create a review, admit a new library, download, or authorize promotion.
"""

from __future__ import annotations

import argparse
import hashlib
import json
from pathlib import Path
import re
import sys
import urllib.parse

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
ADDITIONAL_EVIDENCE_PREFIX = "docs/source-evidence/additional-reciter-2026-10-13/"
ADDITIONAL_AUDIO_PREFIX = AUDIO_PREFIX + "readers/read-54/"
ADDITIONAL_RECEIPT = ADDITIONAL_EVIDENCE_PREFIX + "acquisition-manifest.json"
ADDITIONAL_TRANSPORT = ADDITIONAL_EVIDENCE_PREFIX + "transport-index.json"
ADDITIONAL_POLICY = ADDITIONAL_EVIDENCE_PREFIX + "mp3quran-policy.html"
ADDITIONAL_MANIFEST = ADDITIONAL_AUDIO_PREFIX + "mp3quran-manifest.json"

# Independent pins from the already acquired and checked source evidence. Never
# replace these with hashes read from the payload being checked. A source update
# requires a separately reviewed policy/evidence change.
PINS = {
    verify_content.OWNER_APPROVAL_RECEIPT: verify_content.OWNER_APPROVAL_RECEIPT_SHA256,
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
    ADDITIONAL_RECEIPT: "e7b495316b90ef1b2392e8c1765027f0faaa276f2c3d95a8a75c504b9dab3b9f",
    ADDITIONAL_TRANSPORT: "461b93f2a0eb6cc712de58839a7a385dff209951b35b993b1b9a4d29dc30afab",
    ADDITIONAL_POLICY: "1de661b7cab9c2d0b192b60af73d1d5c8ff8442b5e70082fd61131a62806ac65",
    ADDITIONAL_MANIFEST: "28c615bcb15c82c4cf2fca29bfaa8e6d120ffa63f3b641e42205a0212e53122b",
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
    "recitation-audio-sudais-54": {
        "category": "recitation_audio", "reference": "https://www.mp3quran.net/eng/api/", "version": "timed-read-54",
        "rights": ADDITIONAL_POLICY, "evidence": ADDITIONAL_RECEIPT,
        "payloads": {ADDITIONAL_MANIFEST} |
                    {f"{ADDITIONAL_AUDIO_PREFIX}timings/{number:03}.json" for number in range(1, 115)},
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
    require(isinstance(records, list) and len(records) == len(POLICY) + 1,
            "Exactly the four pinned official sources and missing WHY record are required")
    by_id = {}
    for row in records:
        require(isinstance(row, dict) and isinstance(row.get("id"), str), "Invalid provenance dataset")
        require(row["id"] not in by_id, "Duplicate provenance dataset id")
        by_id[row["id"]] = row
    require(set(by_id) == set(POLICY) | {MISSING_CARD_ID}, "Unknown or missing internal preview dataset")
    approval_errors = []
    owner_approved = verify_content.verified_owner_approvals(root, records, approval_errors)
    require(not approval_errors, "; ".join(approval_errors))
    for identifier, policy in POLICY.items():
        row = by_id[identifier]
        require(row.get("category") == policy["category"] and row.get("version") == policy["version"],
                f"{identifier}: source category or version changed")
        require((row.get("status") == "PENDING_REVIEW" and "approval" not in row) or
                (row.get("status") == "VERIFIED" and identifier in owner_approved),
                f"{identifier}: preview requires pending review or the exact owner-reported specialist approval")
        require(row.get("reviewer") == {"name": None, "approvedAt": None},
                f"{identifier}: preview must not invent specialist identity or review date")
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


def verify_additional_reader(root: Path):
    """The sole additional reader is admitted from exact acquired bytes, never declaration alone."""
    receipt = strict_json(checked_pin(root, ADDITIONAL_RECEIPT))
    transport = strict_json(checked_pin(root, ADDITIONAL_TRANSPORT))
    policy_body = checked_pin(root, ADDITIONAL_POLICY)
    manifest_body = checked_pin(root, ADDITIONAL_MANIFEST)
    require(isinstance(receipt, dict) and type(receipt.get("schemaVersion")) is int and receipt["schemaVersion"] == 1 and
            receipt.get("status") == "ALL_114_ADDITIONAL_CHAPTER_TIMINGS_VALIDATED" and
            receipt.get("selectedReadId") == 54 and receipt.get("excludedReadIds") == [123] and
            receipt.get("requestedReadIds") == [112, 54, 53, 74, 31, 5] and
            receipt.get("recordingsDownloaded") is False and receipt.get("recordingChecksums") == [] and
            receipt.get("editorialReview") == {"status": "PENDING", "reviewer": None, "approvedAt": None},
            "Additional reader receipt must retain its selected identity and pending review")
    require(isinstance(transport, dict) and type(transport.get("schemaVersion")) is int and transport["schemaVersion"] == 1 and
            transport.get("purpose") == "byte-exact authenticated-log transport; no content approval" and
            isinstance(transport.get("files"), list) and len(transport["files"]) == 244,
            "Complete additional reader transport inventory is required")
    indexed = {}
    for entry in transport["files"]:
        require(isinstance(entry, dict) and set(entry) == {"path", "bytes", "sha256"} and
                isinstance(entry["path"], str) and type(entry["bytes"]) is int and
                0 < entry["bytes"] <= MAX_BYTES and isinstance(entry["sha256"], str) and
                re.fullmatch(r"[a-f0-9]{64}", entry["sha256"]) is not None,
                "Invalid additional reader transport entry")
        relative = entry["path"]
        require(relative not in indexed and not relative.startswith("/") and "\\" not in relative and
                ":" not in relative and all(part not in ("", ".", "..") for part in relative.split("/")),
                "Additional reader transport paths must be unique and project-relative")
        body = read(root, ADDITIONAL_EVIDENCE_PREFIX + relative)
        require(len(body) == entry["bytes"] and sha256(body) == entry["sha256"],
                "Additional reader transported source bytes changed")
        indexed[relative] = entry
    expected_artifacts = {"quran/quran-data.xml", "mp3quran-policy.html", "mp3quran-reciters-hafs.json",
                          "mp3quran-timed-reads.json"}
    for reader_id in (112, 54):
        prefix = f"candidates/read-{reader_id}/"
        expected_artifacts.update(prefix + relative for relative in (
            "mp3quran-selection.json", "audio-preflight/chapter-001.json",
            "mp3quran-audio-directory.html", "mp3quran-timed-chapters.json"))
        expected_artifacts.update(f"{prefix}audio/timings/{number:03}.json" for number in range(1, 115))
    expected_artifacts.update({"candidates/read-54/audio/mp3quran-manifest.json",
                               "candidates/read-112/mp3quran-timing-errors.json", "candidates/read-112/rejection.json"})
    require(set(indexed) == expected_artifacts | {"acquisition-manifest.json"},
            "Additional reader transport must preserve both complete acquired candidate sets")
    actual_files = set()
    evidence_directory = root / ADDITIONAL_EVIDENCE_PREFIX
    for path in evidence_directory.rglob("*"):
        require(not path.is_symlink(), "Additional reader evidence symlinks are forbidden")
        if path.is_file():
            actual_files.add(path.relative_to(evidence_directory).as_posix())
    require(actual_files == set(indexed) | {"transport-index.json"},
            "Unknown or missing additional reader source evidence")
    artifacts = receipt.get("artifacts")
    require(isinstance(artifacts, list) and len(artifacts) == 243 and
            all(isinstance(entry, dict) and isinstance(entry.get("path"), str) for entry in artifacts),
            "Complete additional reader acquisition artifacts are required")
    by_path = {entry["path"]: entry for entry in artifacts}
    require(len(by_path) == len(artifacts) and set(by_path) == expected_artifacts,
            "Additional reader acquisition artifact paths changed")
    for relative, entry in by_path.items():
        require(entry.get("sha256") == indexed[relative]["sha256"] and entry.get("bytes") == indexed[relative]["bytes"],
                "Additional reader acquisition and transported hashes must match")
    metadata = read(root, QURAN_PREFIX + "quran-data.xml")
    require(read(root, ADDITIONAL_EVIDENCE_PREFIX + "quran/quran-data.xml") == metadata,
            "Additional reader canonical metadata must retain the original Quran bytes")
    _, counts = acquire_sources.parse_metadata(metadata)
    require(receipt.get("canonicalMetadata", {}).get("sha256") == sha256(metadata) and
            receipt["canonicalMetadata"].get("chapters") == 114 and receipt["canonicalMetadata"].get("verses") == sum(counts),
            "Additional reader canonical metadata identity changed")
    permission = receipt.get("publisherPermission")
    require(isinstance(permission, dict) and permission.get("status") == "PUBLISHER_REUSE_PERMISSION_CONFIRMED" and
            permission.get("sourceUrl") == acquire_sources.MP3_TERMS and permission.get("documentPath") == "mp3quran-policy.html" and
            permission.get("documentSha256") == PINS[ADDITIONAL_POLICY], "Fresh additional reader permission is required")
    policy_text = acquire_sources.PublisherHTML(policy_body).readable().lower()
    require("visitor or developer" in policy_text and "copy any material or use any link" in policy_text,
            "Fresh audio publisher reuse permission was not confirmed")
    require(by_path["mp3quran-policy.html"].get("requestedUrl") == acquire_sources.MP3_TERMS and
            by_path["mp3quran-policy.html"].get("finalUrl") == acquire_sources.MP3_TERMS,
            "Additional reader permission must retain its official publisher endpoint")
    require(receipt.get("audioRuntimeManifest") == "candidates/read-54/audio/mp3quran-manifest.json" and
            manifest_body == read(root, ADDITIONAL_EVIDENCE_PREFIX + receipt["audioRuntimeManifest"]),
            "Runtime additional reader manifest must equal the acquired source bytes")
    manifest = strict_json(manifest_body)
    require(isinstance(manifest, dict) and type(manifest.get("schemaVersion")) is int and manifest["schemaVersion"] == 1 and
            manifest.get("sourceUrl") == "https://www.mp3quran.net" and isinstance(manifest.get("chapters"), dict) and
            set(manifest["chapters"]) == {str(number) for number in range(1, 115)},
            "The selected additional reader must cover all 114 canonical chapters")
    reciters = read(root, ADDITIONAL_EVIDENCE_PREFIX + "mp3quran-reciters-hafs.json")
    timed_reads = read(root, ADDITIONAL_EVIDENCE_PREFIX + "mp3quran-timed-reads.json")
    for reader_id in (112, 54):
        prefix = f"candidates/read-{reader_id}/"
        selection = strict_json(read(root, ADDITIONAL_EVIDENCE_PREFIX + prefix + "mp3quran-selection.json"))
        require(selection == acquire_sources.audio_selection(reciters, timed_reads, preferred_read_id=reader_id),
                "Additional reader identity must match the exact fresh publisher Hafs and timed-read server")
        chosen = selection["selection"]
        server = acquire_sources.checked_url(chosen["moshaf"]["server"])
        directory = acquire_sources.PublisherHTML(read(root, ADDITIONAL_EVIDENCE_PREFIX + prefix + "mp3quran-audio-directory.html"))
        urls = {}
        for href in directory.links:
            url = urllib.parse.urljoin(server, href)
            parsed = urllib.parse.urlsplit(url)
            filename = parsed.path.rsplit("/", 1)[-1]
            if not re.fullmatch(r"\d{3}\.mp3", filename):
                continue
            chapter = int(filename[:3])
            if 1 <= chapter <= 114:
                acquire_sources.checked_url(url)
                require(url.startswith(server) and not parsed.query and not parsed.fragment and chapter not in urls,
                        "Additional reader directory has conflicting or external links")
                urls[chapter] = url
        require(set(urls) == set(range(1, 115)), "All exact publisher recording links are required")
        available = strict_json(read(root, ADDITIONAL_EVIDENCE_PREFIX + prefix + "mp3quran-timed-chapters.json"))
        require(isinstance(available, list) and len(available) == 114 and all(isinstance(row, dict) for row in available) and
                [row.get("id") for row in available] == list(range(1, 115)) and all(
                    row.get("timing_link") == f"https://www.mp3quran.net/api/v3/ayat_timing?surah={number}&read={reader_id}"
                    for number, row in enumerate(available, 1)), "Additional reader timed chapter identities changed")
        failures = []
        for number, count in enumerate(counts, 1):
            relative = f"{prefix}audio/timings/{number:03}.json"
            body = read(root, ADDITIONAL_EVIDENCE_PREFIX + relative)
            endpoint = f"https://www.mp3quran.net/api/v3/ayat_timing?surah={number}&read={reader_id}"
            require(by_path[relative].get("requestedUrl") == endpoint and by_path[relative].get("finalUrl") == endpoint,
                    "Additional reader timing endpoint changed")
            try:
                validation = acquire_sources.validate_timing(body, count)
            except acquire_sources.AcquisitionError as error:
                if reader_id == 54:
                    raise
                failures.append({"chapter": number, "reason": str(error)})
                continue
            if reader_id == 54:
                runtime_path = f"timings/{number:03}.json"
                chapter = manifest["chapters"][str(number)]
                require(chapter.get("payloadFile") == runtime_path and chapter.get("url") == urls[number] and
                        chapter.get("sha256") == indexed[relative]["sha256"] and chapter.get("validation") == validation and
                        read(root, ADDITIONAL_AUDIO_PREFIX + runtime_path) == body,
                        "Additional runtime timings and links must retain the exact acquired canonical source")
        require(read(root, ADDITIONAL_EVIDENCE_PREFIX + prefix + "audio-preflight/chapter-001.json") ==
                read(root, ADDITIONAL_EVIDENCE_PREFIX + prefix + "audio/timings/001.json"),
                "Additional reader preflight timing identity changed")
        if reader_id == 54:
            require(manifest.get("reciter") == {"id": chosen["reciter"]["id"], "name": chosen["reciter"]["name"],
                    "rewaya": chosen["moshaf"]["name"], "readId": 54} and not failures,
                    "Selected reader metadata must retain the fresh official identity")
        else:
            require(failures == strict_json(read(root, ADDITIONAL_EVIDENCE_PREFIX + prefix + "mp3quran-timing-errors.json")) and
                    [failure["chapter"] for failure in failures] == [9],
                    "Rejected candidate must retain its actual canonical failure without repair")
            require(strict_json(read(root, ADDITIONAL_EVIDENCE_PREFIX + prefix + "rejection.json")) ==
                    receipt["candidateAttempts"][0] and receipt["candidateAttempts"][0].get("readId") == 112 and
                    receipt["candidateAttempts"][0].get("status") == "REJECTED",
                    "Rejected candidate acquisition history changed")
    require(receipt.get("audioEvidence") == {"status": "ALL_114_CHAPTER_TIMINGS_VALIDATED", "chapters": 114,
            "canonicalVerses": sum(counts), "recordingsDownloaded": False,
            "scope": "streaming URLs and source timing metadata; no offline recordings verified"},
            "Timing integrity cannot claim downloaded or verified MP3 recordings")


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
        verify_additional_reader(root)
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
    ledger = strict_json(read(args.root.resolve(), "content/provenance.json"))
    owner_reported = all(any(row.get("id") == identifier and row.get("status") == "VERIFIED" and
                             row.get("approval", {}).get("basis") == verify_content.OWNER_APPROVAL_BASIS
                             for row in ledger["datasets"]) for identifier in POLICY)
    print(json.dumps({"status": "INTERNAL_PREVIEW_SOURCE_VERIFIED", "official_payloads": len(EXPECTED_PAYLOADS),
                      "quran_ayahs": 6236, "meaning_languages": ["ar", "en"], "audio_timing_chapters": 228,
                      "audio_read_ids": [123, 54], "transported_additional_source_files": 244,
                      "recording_mp3_checksums_verified": False,
                      "human_editorial_approval": owner_reported,
                      "human_editorial_approval_basis": verify_content.OWNER_APPROVAL_BASIS if owner_reported else "PENDING_REVIEW",
                      "owner_approval_receipt_sha256": verify_content.OWNER_APPROVAL_RECEIPT_SHA256 if owner_reported else None,
                      "specialist_identities_independently_verified": False,
                      "child_adapted_lessons_available": False,
                      "why_cards_available": False, "production_promotion_allowed": False,
                      "network_requested": False}, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
