#!/usr/bin/env python3
"""Validate supplied human-reviewed records; default to a read-only dry run.

No religious text, reviewer approval, rights document, or source is generated.
Publishing creates an immutable, atomic offline staging bundle outside Android
assets. Production admission still requires separate provenance/policy review.
"""

from __future__ import annotations

import argparse
from datetime import datetime, timezone
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import sys
import tempfile
from urllib.parse import urlsplit

import acquire_sources
import verify_content

MAX_INPUT_BYTES = 8 * 1024 * 1024
MAX_EVIDENCE_BYTES = 512 * 1024
MAX_TOTAL_EVIDENCE_BYTES = 32 * 1024 * 1024
MAX_CARDS = 10_000
REVIEW_SCOPES = {"source", "translation", "child_explanation", "practical_action", "age_band", "rights"}
CARD_TYPES = {"QURAN", "HADITH", "SCHOLAR", "REFLECTION"}
USES = {"WHY", "CLOSING", "VOCABULARY", "CHILD_MEANING", "LESSON"}
BASE_CARD_FIELDS = {"id", "type", "originalArabic", "englishTranslation", "sourceName", "sourceReference",
                    "sourceUrl", "childExplanationAr", "childExplanationEn", "ageBandMin", "ageBandMax",
                    "practicalActionAr", "practicalActionEn", "verificationStatus", "reviewer", "rights",
                    "contentVersion", "uses", "ayahReferences", "hadithGrade", "hadithGradeAuthority"}
QURAN_RECEIPT = "docs/source-evidence/2026-10-07/acquisition-manifest.json"
QURAN_RECEIPT_SHA256 = "80f2d2ba2df9e607b3286a77ad1b240c098454c247d0c7f63c1171daebbd51a7"
QURAN_TEXT = "app/src/main/assets/quran/tanzil-uthmani.txt"
QURAN_METADATA = "app/src/main/assets/quran/quran-data.xml"


class CardImportBlocked(Exception):
    """Bounded diagnostics contain field names, never payload text or secrets."""


def require(condition, message):
    if not condition:
        raise CardImportBlocked(message)


def sha256(body: bytes) -> str:
    return hashlib.sha256(body).hexdigest()


def digest(value) -> bool:
    return isinstance(value, str) and re.fullmatch(r"[a-f0-9]{64}", value) is not None


def text(value, maximum=4096) -> bool:
    if not verify_content.meaningful(value):
        return False
    # Android String.length counts UTF-16 units, not Python code points.
    # Reject incompatible input without normalizing any reviewed source bytes.
    try:
        units = len(value.encode("utf-16-le")) // 2
    except UnicodeError:
        return False
    return units <= maximum and all(ord(character) >= 32 or character in "\n\r\t" for character in value)


def canonical_body(value) -> bytes:
    return json.dumps(value, ensure_ascii=False, sort_keys=True, separators=(",", ":"), allow_nan=False).encode("utf-8")


def card_content_sha256(card: dict) -> str:
    """Bind the human decision to every editorial field except the decision itself."""
    return sha256(canonical_body({key: value for key, value in card.items() if key != "reviewer"}))


def strict_json(body: bytes):
    try:
        return json.loads(body.decode("utf-8"), object_pairs_hook=verify_content.unique_keys,
                          parse_constant=lambda _: (_ for _ in ()).throw(ValueError("nonfinite JSON value")))
    except (ValueError, UnicodeError, RecursionError):
        raise CardImportBlocked("Supplied JSON is invalid or has duplicate fields") from None


def timestamp(value):
    require(text(value, 80), "A dated ISO approval/import timestamp is required")
    try:
        result = datetime.fromisoformat(value.replace("Z", "+00:00"))
    except ValueError:
        raise CardImportBlocked("Approval/import timestamp is invalid") from None
    require(result.tzinfo is not None and result <= datetime.now(timezone.utc),
            "Approval/import timestamps require a timezone and cannot be in the future")
    return result


def safe_read(root: Path, relative: str, maximum=MAX_EVIDENCE_BYTES) -> bytes:
    require(text(relative, 512), "A bounded project-relative evidence path is required")
    parts = relative.split("/")
    require(not relative.startswith("/") and "\\" not in relative and ":" not in relative and
            all(part not in ("", ".", "..") for part in parts), "Evidence paths must stay inside the project")
    path = root
    for component in parts:
        path /= component
        require(not path.is_symlink(), "Evidence symlinks are forbidden")
    try:
        require(path.is_file() and 0 < path.stat().st_size <= maximum, "Evidence is absent, empty, or oversized")
        with path.open("rb") as stream:
            body = stream.read(maximum + 1)
        require(0 < len(body) <= maximum, "Evidence is absent, empty, or oversized")
        return body
    except OSError:
        raise CardImportBlocked("Evidence cannot be read") from None


def canonical_verses(root: Path) -> dict[tuple[int, int], str]:
    """Use only the unchanged, independently pinned original Quran acquisition."""
    receipt_body = safe_read(root, QURAN_RECEIPT)
    require(sha256(receipt_body) == QURAN_RECEIPT_SHA256, "Canonical Quran acquisition evidence changed")
    receipt = strict_json(receipt_body)
    try:
        artifacts = {row["path"]: row for row in receipt["artifacts"]}
        metadata = safe_read(root, QURAN_METADATA)
        body = safe_read(root, QURAN_TEXT, 6 * 1024 * 1024)
        for name, source in (("quran-data.xml", metadata), ("tanzil-uthmani.txt", body)):
            require(artifacts["quran/" + name]["sha256"] == sha256(source), "Canonical Quran payload changed")
        _, counts = acquire_sources.parse_metadata(metadata)
        acquire_sources.validate_quran_text(body, counts)
        return {(int(surah), int(ayah)): value for line in body.decode("utf-8").splitlines()
                if line and not line.startswith("#")
                for surah, ayah, value in [line.split("|", 2)]}
    except (KeyError, TypeError, ValueError, acquire_sources.AcquisitionError):
        raise CardImportBlocked("Canonical Quran evidence is unavailable or invalid") from None


def validate_bundle(root: Path, body: bytes, require_year_library=False,
                    canonical: dict[tuple[int, int], str] | None = None):
    """Return validated input and immutable evidence bytes, without changing files.

    `canonical` is an injectable secular fixture seam for unit tests. CLI always
    obtains references from independently pinned canonical publisher files.
    """
    root = root.resolve()
    require(0 < len(body) <= MAX_INPUT_BYTES, "Card input is empty or exceeds the bounded size limit")
    library = strict_json(body)
    require(isinstance(library, dict) and set(library) == {"schemaVersion", "contentVersion", "importedAt", "cards"},
            "Card library fields are missing or unknown")
    require(type(library["schemaVersion"]) is int and library["schemaVersion"] == 1,
            "Card library schemaVersion must be 1")
    require(text(library["contentVersion"], 120), "A bounded library contentVersion is required")
    imported_at = timestamp(library["importedAt"])
    cards = library["cards"]
    require(isinstance(cards, list) and 1 <= len(cards) <= MAX_CARDS, "A nonempty, bounded card collection is required")
    identifiers = set()
    evidence = {}
    total_evidence = 0
    why_count = 0
    age_coverage = set()
    eligible_age_bands = set()

    def evidence_read(path):
        nonlocal total_evidence
        require(text(path, 512), "A bounded project-relative evidence path is required")
        if path not in evidence:
            payload = safe_read(root, path)
            total_evidence += len(payload)
            require(total_evidence <= MAX_TOTAL_EVIDENCE_BYTES, "Total review evidence exceeds the bounded size limit")
            evidence[path] = payload
        return evidence[path]

    for card in cards:
        require(isinstance(card, dict) and set(card) == BASE_CARD_FIELDS, "Card fields are missing or unknown")
        identifier = card["id"]
        require(isinstance(identifier, str) and re.fullmatch(r"[a-zA-Z0-9][a-zA-Z0-9._-]{0,127}", identifier),
                "A bounded portable card id is required")
        require(identifier not in identifiers, "Card ids must be unique")
        identifiers.add(identifier)
        require(isinstance(card["type"], str) and card["type"] in CARD_TYPES, "Card type is unsupported")
        require(card["verificationStatus"] == "VERIFIED", "Only supplied VERIFIED human-reviewed records may be imported")
        require(card["contentVersion"] == library["contentVersion"], "Card and library contentVersion must match")
        for field in ("originalArabic", "childExplanationAr", "childExplanationEn", "practicalActionAr", "practicalActionEn"):
            require(text(card[field]), f"Card {field} is empty, a placeholder, or oversized")
        for field, maximum in (("sourceName", 240), ("sourceReference", 1024)):
            require(text(card[field], maximum), f"Card {field} is required and bounded")
        require(card["englishTranslation"] is None or text(card["englishTranslation"]),
                "Card englishTranslation must be null or supplied bounded text")
        if card["sourceUrl"] is not None:
            require(text(card["sourceUrl"], 1024), "Card sourceUrl must be null or a bounded HTTPS source URL")
            url = urlsplit(card["sourceUrl"])
            require(url.scheme == "https" and url.hostname and url.username is None and url.password is None and
                    not url.fragment, "Card sourceUrl must be a public HTTPS source without credentials")
        low, high = card["ageBandMin"], card["ageBandMax"]
        require(type(low) is int and type(high) is int and 4 <= low <= high <= 99, "Card age range is invalid")
        uses = card["uses"]
        require(isinstance(uses, list) and 1 <= len(uses) <= len(USES) and all(isinstance(use, str) for use in uses) and
                len(uses) == len(set(uses)) and set(uses) <= USES, "Card uses must be unique supported values")
        if "WHY" in uses:
            why_count += 1
            age_coverage.update(age for age in range(4, 100) if low <= age <= high)
            eligible_age_bands.update(index for index, (band_low, band_high) in enumerate(
                ((4, 6), (7, 9), (10, 12), (13, 99))) if low <= band_low and high >= band_high)
        refs = card["ayahReferences"]
        require(isinstance(refs, list) and len(refs) <= 286, "Card ayahReferences must be bounded")
        keys = []
        for ref in refs:
            require(isinstance(ref, dict) and set(ref) == {"surah", "ayah"} and
                    type(ref["surah"]) is int and type(ref["ayah"]) is int and
                    1 <= ref["surah"] <= 114 and ref["ayah"] > 0, "Card ayah reference is invalid")
            keys.append((ref["surah"], ref["ayah"]))
        require(len(keys) == len(set(keys)), "Card ayah references must be unique")
        if card["type"] == "QURAN" or set(uses) & {"VOCABULARY", "CHILD_MEANING"}:
            require(bool(keys), "Quran, vocabulary and child meaning records require canonical references")
        if keys:
            if canonical is None:
                canonical = canonical_verses(root)
            require(all(key in canonical for key in keys), "Card reference is absent from the canonical Quran source")
        if card["type"] == "QURAN":
            require(keys == sorted(keys), "Original Quran references require canonical ordering")
            require(card["originalArabic"] == "\n".join(canonical[key] for key in keys),
                    "Original Quran text must exactly match the supplied canonical source")
        if card["type"] == "HADITH":
            require(isinstance(card["hadithGrade"], str) and card["hadithGrade"] in {"SAHIH", "HASAN"} and text(card["hadithGradeAuthority"], 240),
                    "Hadith requires supplied authenticity grade and grading authority")
        else:
            require(card["hadithGrade"] is None and card["hadithGradeAuthority"] is None,
                    "Non-hadith records must not carry hadith grading metadata")
        rights = card["rights"]
        require(isinstance(rights, dict) and set(rights) == {"status", "documentPath", "documentSha256", "allowedUses"},
                "Card rights fields are missing or unknown")
        allowed = rights["allowedUses"]
        require(rights["status"] == "VERIFIED" and isinstance(allowed, list) and 1 <= len(allowed) <= 8 and
                all(text(use, 80) for use in allowed) and len(allowed) == len(set(allowed)) and
                "app_distribution" in allowed, "Verified app redistribution rights are required")
        require(digest(rights["documentSha256"]), "Rights document requires a SHA-256 digest")
        require(sha256(evidence_read(rights["documentPath"])) == rights["documentSha256"], "Rights document digest mismatch")
        reviewer = card["reviewer"]
        require(isinstance(reviewer, dict) and set(reviewer) == {"name", "approvedAt", "documentPath", "documentSha256", "contentSha256"},
                "Named, dated, content-bound reviewer fields are required")
        require(text(reviewer["name"], 160), "A named human reviewer is required")
        require(timestamp(reviewer["approvedAt"]) <= imported_at, "Human approval cannot follow the import timestamp")
        require(digest(reviewer["documentSha256"]) and digest(reviewer["contentSha256"]),
                "Review document and content SHA-256 digests are required")
        review_body = evidence_read(reviewer["documentPath"])
        require(sha256(review_body) == reviewer["documentSha256"], "Human review document digest mismatch")
        require(reviewer["contentSha256"] == card_content_sha256(card), "Human approval does not bind the supplied card content")
        review = strict_json(review_body)
        require(isinstance(review, dict) and set(review) == {"schemaVersion", "decision", "reviewer", "contentSha256", "scopes"},
                "Human review attestation fields are missing or unknown")
        expected_scopes = REVIEW_SCOPES | ({"hadith_authenticity"} if card["type"] == "HADITH" else set())
        scopes = review["scopes"]
        require(type(review["schemaVersion"]) is int and review["schemaVersion"] == 1 and review["decision"] == "VERIFIED" and
                review["reviewer"] == {"name": reviewer["name"], "approvedAt": reviewer["approvedAt"]} and
                review["contentSha256"] == reviewer["contentSha256"] and isinstance(scopes, list) and
                all(isinstance(scope, str) for scope in scopes) and len(scopes) == len(set(scopes)) and
                set(scopes) == expected_scopes, "Human review attestation must approve all required editorial scopes")
    if require_year_library:
        require(why_count >= 365, "The release target requires at least 365 unique VERIFIED WHY cards")
        require(age_coverage == set(range(4, 100)), "The release library must cover every declared profile age band")
        require(eligible_age_bands == set(range(4)),
                "The release library requires an eligible whole-band WHY card for every profile age band")
    report = {"status": "SUPPLIED_HUMAN_RECORDS_VALIDATED", "cards": len(cards), "verifiedWhyCards": why_count,
              "meets365CardTarget": why_count >= 365, "contentVersion": library["contentVersion"],
              "languages": ["ar", "en"], "evidenceFiles": len(evidence), "evidenceBytes": total_evidence,
              "generatedReligiousContent": False, "generatedHumanApproval": False,
              "productionAdmissionGranted": False}
    return library, evidence, report


def publish_staging(root: Path, output: str, library, evidence, report):
    """Validate first, then rename one complete immutable directory atomically."""
    root = root.resolve()
    parts = output.split("/")
    require(len(parts) == 3 and parts[:2] == ["content", "reviewed-staging"] and
            re.fullmatch(r"[a-zA-Z0-9][a-zA-Z0-9._-]{0,119}", parts[2]),
            "Output must be a new immutable content/reviewed-staging/<version> directory")
    parent = root
    for component in parts[:2]:
        parent /= component
        require(not parent.is_symlink(), "Staging directory symlinks are forbidden")
        parent.mkdir(exist_ok=True)
    target = parent / parts[2]
    require(not target.exists() and not target.is_symlink(), "Staging output already exists; use a new reviewed version")
    temporary = Path(tempfile.mkdtemp(prefix=".cards-staging-", dir=parent))
    try:
        files = {"library.json": json.dumps(library, ensure_ascii=False, sort_keys=True, indent=2).encode("utf-8") + b"\n"}
        files.update({"evidence/" + path: body for path, body in evidence.items()})
        receipt = dict(report, schemaVersion=1, files={name: {"sha256": sha256(body), "bytes": len(body)}
                                                     for name, body in sorted(files.items())})
        files["integrity-receipt.json"] = json.dumps(receipt, sort_keys=True, indent=2).encode() + b"\n"
        for relative, body in files.items():
            path = temporary / relative
            path.parent.mkdir(parents=True, exist_ok=True)
            with path.open("xb") as stream:
                stream.write(body)
                stream.flush()
                os.fsync(stream.fileno())
        require(all((temporary / relative).read_bytes() == body for relative, body in files.items()),
                "Staging bytes failed post-write integrity verification")
        os.rename(temporary, target)
    finally:
        if temporary.exists():
            shutil.rmtree(temporary)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", required=True, type=Path)
    parser.add_argument("--input", required=True, help="Project-relative JSON library supplied by human editors")
    parser.add_argument("--require-year-library", action="store_true", help="Require 365 WHY records and full age-band coverage")
    parser.add_argument("--publish", action="store_true", help="Atomically stage supplied records outside Android assets")
    parser.add_argument("--output", help="New content/reviewed-staging/<version> directory; required with --publish")
    args = parser.parse_args()
    try:
        require(bool(args.output) == args.publish, "--output is required only with explicit --publish")
        root = args.root.resolve()
        body = safe_read(root, args.input, MAX_INPUT_BYTES)
        library, evidence, report = validate_bundle(root, body, args.require_year_library)
        if args.publish:
            publish_staging(root, args.output, library, evidence, report)
        print(json.dumps(dict(report, dryRun=not args.publish, staged=args.publish), indent=2))
        return 0
    except (CardImportBlocked, OSError, ValueError, TypeError, KeyError) as error:
        print("HUMAN CONTENT IMPORT: BLOCKED", file=sys.stderr)
        print(str(error) if isinstance(error, CardImportBlocked) else "Supplied input or staging is unavailable or invalid", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
