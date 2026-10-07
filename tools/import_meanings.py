#!/usr/bin/env python3
"""Import pinned, unchanged publisher acquisition bytes; never builds or installs Android."""
from __future__ import annotations

import argparse
import hashlib
import importlib.util
import json
import os
from pathlib import Path
import re
import tempfile

_spec = importlib.util.spec_from_file_location("qg_meaning_acquisition", Path(__file__).with_name("acquire_meanings.py"))
source = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(source)

ASSET_PREFIX = "app/src/main/assets/meanings/"
EVIDENCE_PREFIX = "docs/source-evidence/meanings/"
MANIFEST_PATH = ASSET_PREFIX + "manifest.json"
RECEIPT_PATH = EVIDENCE_PREFIX + "acquisition-receipt.json"
READABLE_PATH = EVIDENCE_PREFIX + "quranenc-permission-readable.txt"
EXPECTED_VERSIONS = {"ar": "1.0.0", "en": "1.0.19"}
EVIDENCE_URLS = {
    "quranenc-api-and-permission.html": "https://quranenc.com/en/home/api",
    "almokhtasar-editorial-team.html": "https://mokhtasr.com/ar/about",
    "quranenc-publisher-directory.html": "https://quranenc.com/en/home",
    "catalog-ar-before.html": "https://quranenc.com/ar/home",
    "catalog-ar-after.html": "https://quranenc.com/ar/home",
    "catalog-en-before.json": "https://quranenc.com/api/v1/translations/list/en?localization=en",
    "catalog-en-after.json": "https://quranenc.com/api/v1/translations/list/en?localization=en",
}


class ImportBlocked(Exception):
    pass


def require(condition, message):
    if not condition:
        raise ImportBlocked(message)


def sha256(body):
    return hashlib.sha256(body).hexdigest()


def read_inventory(artifact_root: Path):
    require(artifact_root.is_dir() and not artifact_root.is_symlink(), "Acquisition directory is absent or a symlink")
    files, total = {}, 0
    for directory, directories, names in os.walk(artifact_root, followlinks=False):
        for name in directories + names:
            path = Path(directory) / name
            require(not path.is_symlink(), "Acquisition symlinks are forbidden")
        for name in names:
            path = Path(directory) / name
            relative = path.relative_to(artifact_root).as_posix()
            require(relative.startswith((ASSET_PREFIX, EVIDENCE_PREFIX)), "Unexpected acquisition file")
            require(path.is_file() and 0 < path.stat().st_size <= source.MAX_BYTES, "Empty or oversized acquisition file")
            body = path.read_bytes()
            total += len(body)
            require(total <= 64 * 1024 * 1024 and len(files) < 300, "Unexpected acquisition extent")
            files[relative] = body
    return files


def checked_pin(files, path, expected):
    require(isinstance(expected, str) and re.fullmatch(r"[0-9a-f]{64}", expected), "A lowercase SHA-256 pin is required")
    require(path in files and sha256(files[path]) == expected, "Pinned acquisition hash mismatch")
    return source.strict_json(files[path])


def verify(files, root, manifest_pin, receipt_pin):
    manifest = checked_pin(files, MANIFEST_PATH, manifest_pin)
    receipt = checked_pin(files, RECEIPT_PATH, receipt_pin)
    require(isinstance(manifest, dict) and isinstance(receipt, dict), "Acquisition metadata must be objects")
    require(type(manifest.get("schemaVersion")) is int and type(receipt.get("schemaVersion")) is int and
            manifest.get("schemaVersion") == receipt.get("schemaVersion") == 1 and
            manifest.get("verseCount") == 6236 and manifest.get("sourceUrl") == "https://quranenc.com",
            "Unsupported acquisition scope")
    require(receipt.get("manifestSha256") == manifest_pin, "Receipt manifest pin mismatch")
    metadata = root / "app/src/main/assets/quran/quran-data.xml"
    require(metadata.is_file() and receipt.get("canonicalMetadataSha256") == sha256(metadata.read_bytes()),
            "Canonical Quran metadata changed")
    counts = source.canonical_counts(metadata)
    translations = manifest.get("translations")
    require(isinstance(translations, dict) and set(translations) == {"ar", "en"}, "Both complete languages are required")
    expected_urls = {EVIDENCE_PREFIX + path: url for path, url in EVIDENCE_URLS.items()}
    for language, selected in source.SOURCES.items():
        for surah in range(1, 115):
            expected_urls[f"{ASSET_PREFIX}{selected['key']}/{surah:03}.json"] = (
                f"https://quranenc.com/api/v1/translation/sura/{selected['key']}/{surah}")
    receipts = receipt.get("files")
    require(isinstance(receipts, dict) and set(receipts) == set(expected_urls), "Missing or unexpected publisher receipt")
    require(set(files) == set(expected_urls) | {MANIFEST_PATH, RECEIPT_PATH, READABLE_PATH},
            "Missing or unreceipted acquisition file")
    for path, url in expected_urls.items():
        row = receipts[path]
        require(isinstance(row, dict) and row.get("requestedUrl") == url and
                row.get("sha256") == sha256(files[path]) and row.get("bytes") == len(files[path]),
                "Publisher response receipt mismatch")
        source.validate_url(row["requestedUrl"])
        source.validate_url(row.get("finalUrl", ""))
    readable = source.VisibleText(files[EVIDENCE_PREFIX + "quranenc-api-and-permission.html"]).text() + "\n"
    require(files[READABLE_PATH] == readable.encode("utf-8"), "Permission transcript changed")
    for language, selected in source.SOURCES.items():
        record = translations[language]
        require(isinstance(record, dict) and record.get("sourceKey") == selected["key"] and
                record.get("language") == language and record.get("publisher") == selected["publisher"] and
                record.get("verificationStatus") == "VERIFIED" and record.get("reviewScope") == "ORIGINAL_PUBLISHER_CONTENT" and
                record.get("childReviewStatus") == "NOT_CHILD_ADAPTED" and
                record.get("ageGuidance") == "PARENT_GUIDED_GENERAL_SOURCE" and
                record.get("rightsUrl") == EVIDENCE_URLS["quranenc-api-and-permission.html"] and
                record.get("editorialEvidenceUrl") == selected["editorialUrl"] and
                record.get("sourceUrl") == f"https://quranenc.com/{language}/browse/{selected['key']}" and
                record.get("contentVersion") == EXPECTED_VERSIONS[language], "Publisher identity, version, or display scope changed")
        if language == "ar":
            before = source.PublisherDirectory(files[EVIDENCE_PREFIX + "catalog-ar-before.html"]).record(
                selected["key"], language, EVIDENCE_URLS["catalog-ar-before.html"])
            after = source.PublisherDirectory(files[EVIDENCE_PREFIX + "catalog-ar-after.html"]).record(
                selected["key"], language, EVIDENCE_URLS["catalog-ar-after.html"])
        else:
            before = source.catalog_record(files[EVIDENCE_PREFIX + "catalog-en-before.json"], selected["key"], language)
            after = source.catalog_record(files[EVIDENCE_PREFIX + "catalog-en-after.json"], selected["key"], language)
        require(before == after == record.get("publisherCatalogRecord") and
                record.get("title") == before["title"] and record.get("description") == before["description"] and
                record.get("contentVersion") == before["version"], "Publisher metadata changed during acquisition")
        chapters = record.get("chapters")
        require(isinstance(chapters, dict) and set(chapters) == {str(number) for number in range(1, 115)},
                "The source must contain all 114 chapters")
        total = 0
        for surah, count in enumerate(counts, 1):
            path = f"{ASSET_PREFIX}{selected['key']}/{surah:03}.json"
            chapter = chapters[str(surah)]
            require(isinstance(chapter, dict) and chapter.get("payloadFile") == path.removeprefix(ASSET_PREFIX) and
                    chapter.get("url") == expected_urls[path] and chapter.get("ayahCount") == count and
                    chapter.get("sha256") == sha256(files[path]), "Chapter manifest mismatch")
            total += source.validate_chapter(files[path], surah, count, nullable_footnotes=language == "ar")
        require(total == 6236, "Incomplete canonical meaning catalog")
    require(receipt.get("acquiredAt") == manifest.get("acquiredAt"), "Acquisition timestamps differ")
    return manifest


def provenance(manifest, files):
    return {
        "id": "trusted-original-meanings", "category": "religious_meanings", "status": "PENDING_REVIEW",
        "source": {"name": "QuranEnc: Al-Mukhtasar (Tafsir Center) and English Rowwad Translation Center",
                   "reference": "https://quranenc.com/en/home/api"},
        "version": "arabic_mokhtasar-1.0.0+english_rwwad-1.0.19", "importedAt": manifest["acquiredAt"],
        "rights": {"status": "VERIFIED", "documentPath": EVIDENCE_PREFIX + "quranenc-api-and-permission.html",
                   "allowedUses": ["app_distribution"]},
        "reviewer": {"name": None, "approvedAt": None},
        "integrity": {"status": "VERIFIED", "method":
            "Pinned original publisher responses; 114 chapters and 6236 canonical meanings per language; "
            "unchanged original text/footnotes, including Arabic null notes; before/after version equality; "
            "SHA-256 receipts. Original publisher editorial evidence does not approve a child adaptation. "
            "Local named/dated source approval remains pending.", "evidencePath": RECEIPT_PATH},
        "payloads": [{"path": path, "sha256": sha256(body)} for path, body in sorted(files.items()) if path.startswith(ASSET_PREFIX)],
        "displayScope": {"reviewScope": "ORIGINAL_PUBLISHER_CONTENT", "childReviewStatus": "NOT_CHILD_ADAPTED",
                         "ageGuidance": "PARENT_GUIDED_GENERAL_SOURCE"},
    }


def destination(root, relative):
    target = root / relative
    require(target.resolve().is_relative_to(root), "Destination escaped repository")
    for item in [target, *target.parents]:
        if item == root.parent:
            break
        require(not item.is_symlink(), "Repository content symlinks are forbidden")
    return target


def install(artifact_root, root, manifest_pin, receipt_pin):
    root = root.resolve()
    files = read_inventory(artifact_root)
    manifest = verify(files, root, manifest_pin, receipt_pin)
    ledger_path = destination(root, "content/provenance.json")
    ledger = source.strict_json(ledger_path.read_bytes())
    require(isinstance(ledger, dict) and type(ledger.get("schemaVersion")) is int and
            ledger.get("schemaVersion") == 1 and isinstance(ledger.get("datasets"), list),
            "Unsupported provenance ledger")
    require(all(isinstance(row, dict) for row in ledger["datasets"]), "Invalid provenance dataset")
    indexes = [index for index, row in enumerate(ledger["datasets"]) if row.get("category") == "religious_meanings"]
    require(len(indexes) == 1, "Expected exactly one meaning category to replace")
    ledger["datasets"][indexes[0]] = provenance(manifest, files)
    ledger_body = (json.dumps(ledger, ensure_ascii=False, indent=2) + "\n").encode("utf-8")
    targets = {relative: destination(root, relative) for relative in files}
    for relative, target in targets.items():
        require(not target.exists() or target.is_file() and target.read_bytes() == files[relative],
                "Existing source bytes differ; immutable data cannot be overwritten")
    for relative, target in targets.items():
        if not target.exists():
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_bytes(files[relative])
        require(target.read_bytes() == files[relative], "Imported source bytes changed")
    # Only the ledger is replaced. Sources remain byte-exact and existing unrelated records remain intact.
    with tempfile.NamedTemporaryFile(dir=ledger_path.parent, prefix=".meanings-provenance-", delete=False) as temporary:
        temporary.write(ledger_body)
        temporary.flush()
        os.fsync(temporary.fileno())
        temporary_path = Path(temporary.name)
    try:
        os.chmod(temporary_path, 0o644)
        os.replace(temporary_path, ledger_path)
    finally:
        temporary_path.unlink(missing_ok=True)
    return {"files": len(files), "manifestSha256": manifest_pin, "receiptSha256": receipt_pin,
            "versions": EXPECTED_VERSIONS, "meaningsPerLanguage": 6236, "reviewStatus": "PENDING_REVIEW"}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--artifact-root", type=Path, required=True)
    parser.add_argument("--root", type=Path, required=True)
    parser.add_argument("--expected-manifest-sha256", required=True)
    parser.add_argument("--expected-receipt-sha256", required=True)
    args = parser.parse_args()
    try:
        result = install(args.artifact_root, args.root, args.expected_manifest_sha256, args.expected_receipt_sha256)
        print(json.dumps(result, sort_keys=True))
    except (ImportBlocked, source.AcquisitionError, OSError, KeyError, TypeError, ValueError) as error:
        print(f"Meaning import blocked: {error}")
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
