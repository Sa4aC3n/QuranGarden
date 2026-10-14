#!/usr/bin/env python3
"""Build/check a parent-guided annual reference schedule over exact approved sources.

No religious wording is generated, copied into Kotlin, or changed. This schedule
does not attest that its selection is age-adapted or editorially reviewed.
"""
import argparse
import hashlib
import json
from pathlib import Path

import acquire_sources
import verify_content

VERSION = "annual-original-source-2026-10-14-v1"
REGISTRATION = "app/src/main/java/com/qurangarden/app/content/AnnualSourceReadingRegistration.kt"
MANIFEST = "content/annual-source-library/manifest.json"
INDEX = "content/annual-source-library/index.json"
QURAN = "app/src/main/assets/quran/tanzil-uthmani.txt"
METADATA = "app/src/main/assets/quran/quran-data.xml"
MEANINGS = "app/src/main/assets/meanings/manifest.json"


def digest(body):
    return hashlib.sha256(body).hexdigest()


def encoded(value):
    return (json.dumps(value, ensure_ascii=True, separators=(",", ":")) + "\n").encode("utf-8")


def utf16_size(text):
    return len(text.encode("utf-16-le")) // 2


def suitable_bounds(original, ar, en):
    """Transport/display bounds only; never an age/context suitability judgment."""
    return (isinstance(original, str) and original.strip() and utf16_size(original) <= 4096 and
            all(isinstance(row.get("translation"), str) and row["translation"].strip() and
                utf16_size(row["translation"]) <= 4096 and
                (row.get("footnotes") is None or isinstance(row["footnotes"], str) and
                 utf16_size(row["footnotes"]) <= 16384) for row in (ar, en)))


def row_hash(text):
    return None if text is None else digest(text.encode("utf-8"))


def build(root):
    root = root.resolve(strict=True)
    ledger_body = verify_content.owner_approval_read(root, "content/provenance.json")
    ledger = acquire_sources.parse_json(ledger_body)
    errors = []
    approved = verify_content.verified_owner_approvals(root, ledger["datasets"], errors)
    if errors or approved != set(verify_content.OWNER_APPROVAL_SOURCES):
        raise ValueError("Exact owner-reported original-source approval and all source byte pins are required")
    sources = {row["id"]: row for row in ledger["datasets"]}
    pins = {item["path"]: item["sha256"] for row in ledger["datasets"] for item in row["payloads"]}
    quran_body = verify_content.owner_approval_read(root, QURAN)
    _, counts = acquire_sources.parse_metadata(verify_content.owner_approval_read(root, METADATA))
    acquire_sources.validate_quran_text(quran_body, counts)
    manifest = acquire_sources.parse_json(verify_content.owner_approval_read(root, MEANINGS))
    cache = {}
    rows = []
    excluded = []
    for line in quran_body.decode("utf-8-sig").split("\n"):
        line = line.removesuffix("\r")
        if not line or line.startswith("#"):
            continue
        chapter, ayah, original = line.split("|", 2)
        chapter, ayah = int(chapter), int(ayah)
        meanings = []
        for language in ("ar", "en"):
            key = language, chapter
            if key not in cache:
                item = manifest["translations"][language]["chapters"][str(chapter)]
                relative = "app/src/main/assets/meanings/" + item["payloadFile"]
                body = verify_content.owner_approval_read(root, relative)
                if digest(body) != pins[relative] or item["sha256"] != pins[relative]:
                    raise ValueError("Meaning pin differs from original approved bytes")
                records = acquire_sources.parse_json(body)["result"]
                if [(int(r["sura"]), int(r["aya"])) for r in records] != [
                        (chapter, i) for i in range(1, counts[chapter - 1] + 1)]:
                    raise ValueError("Original meaning references are incomplete")
                cache[key] = records
            meanings.append(cache[key][ayah - 1])
        ar, en = meanings
        if not suitable_bounds(original, ar, en):
            excluded.append({"surah": chapter, "ayah": ayah, "reason": "UNCHANGED_TEXT_EXCEEDS_DISPLAY_BOUNDS"})
            continue
        rows.append({"surah": chapter, "ayah": ayah,
                     "originalArabicSha256": row_hash(original),
                     "arabicMeaningSha256": row_hash(ar["translation"]),
                     "englishMeaningSha256": row_hash(en["translation"]),
                     "arabicFootnotesSha256": row_hash(ar["footnotes"]),
                     "englishFootnotesSha256": row_hash(en["footnotes"])})
        if len(rows) == 365:
            break
    if len(rows) != 365:
        raise ValueError("365 unchanged bounded original readings are required")
    index = encoded({"schemaVersion": 1, "contentVersion": VERSION,
                     "ownerApprovalSha256": verify_content.OWNER_APPROVAL_RECEIPT_SHA256, "cards": rows})
    text = index.decode("ascii")
    chunks = [text[i:i + 12000] for i in range(0, len(text), 12000)]
    # Runtime joining avoids the JVM 65,535-byte per-string constant limit.
    kotlin = ("// Generated by tools/build_annual_source_library.py; do not edit.\n"
              "// References and byte hashes only; no new religious wording or child-review attestation.\n"
              "package com.qurangarden.app.content\n\n"
              "import com.qurangarden.core.model.AyahKey\n\n"
              "internal object AnnualSourceReadingRegistration {\n"
              f'    const val CONTENT_VERSION = "{VERSION}"\n'
              f'    const val OWNER_APPROVAL_SHA256 = "{verify_content.OWNER_APPROVAL_RECEIPT_SHA256}"\n'
              f'    const val INDEX_SHA256 = "{digest(index)}"\n'
              "    val INDEX_JSON: String = listOf(\n" +
              "".join("        " + json.dumps(chunk, ensure_ascii=True) + ",\n" for chunk in chunks) +
              '    ).joinToString("")\n'
              "    val references: List<AyahKey> = java.util.Collections.unmodifiableList(listOf(\n" +
              "".join(f'        AyahKey({r["surah"]}, {r["ayah"]}),\n' for r in rows) +
              "    ))\n}\n").encode("utf-8")
    audit = {
        "schemaVersion": 1, "contentVersion": VERSION,
        "mode": "PARENT_GUIDED_UNCHANGED_ORIGINAL_SOURCE",
        "readings": 365, "uses": ["WHY", "CLOSING"],
        "selection": "FIRST_365_CANONICAL_REFERENCES_WITHIN_DISPLAY_BOUNDS",
        "ageOrContextSuitabilityAssessed": False, "childAdaptationsCreated": 0,
        "humanReviewedChildCardsCreated": 0, "generatedReligiousWording": False,
        "sourceApproval": {"basis": verify_content.OWNER_APPROVAL_BASIS,
                           "documentPath": verify_content.OWNER_APPROVAL_RECEIPT,
                           "documentSha256": verify_content.OWNER_APPROVAL_RECEIPT_SHA256,
                           "scope": "EXACT_ORIGINAL_SOURCES_ONLY_NOT_REVIEW_OF_NEW_SELECTION"},
        "originalSourceProvenanceSha256": digest(ledger_body),
        "index": {"path": INDEX, "bytes": len(index), "sha256": digest(index)},
        "registration": {"path": REGISTRATION, "bytes": len(kotlin), "sha256": digest(kotlin)},
        "excludedReferences": excluded,
        "sourceVersions": {key: sources[key]["version"] for key in (
            "quran-canonical-text", "trusted-original-meanings")},
        "rights": [{"sourceId": key, **sources[key]["rights"],
                    "documentSha256": digest(verify_content.owner_approval_read(
                        root, sources[key]["rights"]["documentPath"]))}
                   for key in ("quran-canonical-text", "trusted-original-meanings")],
    }
    return {INDEX: index, REGISTRATION: kotlin,
            MANIFEST: (json.dumps(audit, ensure_ascii=False, indent=2) + "\n").encode("utf-8")}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, default=Path(__file__).resolve().parents[1])
    parser.add_argument("--check", action="store_true", help="Validate exact generated files without changing them")
    args = parser.parse_args()
    try:
        outputs = build(args.root)
        for relative, body in outputs.items():
            path = args.root / relative
            if path.is_symlink() or any(p.is_symlink() for p in path.parents):
                raise ValueError("Output symlinks are forbidden")
            if args.check:
                if path.read_bytes() != body:
                    raise ValueError("Generated annual source index differs: " + relative)
            else:
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_bytes(body)
    except (OSError, ValueError, KeyError, TypeError, acquire_sources.AcquisitionError) as error:
        parser.exit(1, "Annual source library not admitted: " + str(error) + "\n")
    print(json.dumps({"status": "CHECKED" if args.check else "GENERATED", "readings": 365,
                      "humanReviewedChildCardsCreated": 0, "files": len(outputs)}))


if __name__ == "__main__":
    main()
