#!/usr/bin/env python3
"""Acquire exact additional-reader source evidence in Actions; never import or approve it.

No recording bytes, Android packages, generated ayah boundaries or secrets are acquired.
An optional bounded transport emits original evidence bytes as compressed base64 log chunks.
"""
from __future__ import annotations

import argparse
import base64
from datetime import datetime, timezone
import hashlib
import io
import json
import os
from pathlib import Path, PurePosixPath
import re
import sys
import zipfile

import acquire_sources as source


DEFAULT_CANDIDATES = (112, 54, 53, 74, 31, 5)
EXISTING_READ_ID = 123
MAX_CANDIDATES = 6
MAX_ARTIFACT_BYTES = 128 * 1024 * 1024
MAX_LOG_PAYLOAD_BYTES = 20 * 1024 * 1024
LOG_CHUNK_CHARACTERS = 16 * 1024
CANONICAL_METADATA_SHA256 = "8867c1d88191472adec9db694b3cd9f135b1a2ef580574d32cf888dcb22c5c7a"
REPOSITORY_ROOT = Path(__file__).resolve().parents[1]
AcquisitionError = source.AcquisitionError


def candidate_ids(values):
    identifiers = tuple(values)
    if (not 1 <= len(identifiers) <= MAX_CANDIDATES
            or any(type(value) is not int or not 1 <= value <= 2**31 - 1 for value in identifiers)
            or len(set(identifiers)) != len(identifiers)
            or EXISTING_READ_ID in identifiers):
        raise AcquisitionError("require one to six unique positive additional-read IDs; existing read 123 is excluded")
    return identifiers


def relative_path(value):
    if (not isinstance(value, str) or not value or "\\" in value
            or any(not re.fullmatch(r"[A-Za-z0-9_.-]+", part) or part in (".", "..")
                   for part in value.split("/"))):
        raise AcquisitionError("evidence paths must be safe relative publisher-artifact paths")
    path = PurePosixPath(value)
    if path.is_absolute() or str(path) != value:
        raise AcquisitionError("evidence paths must be safe relative publisher-artifact paths")
    return path


def checked_file(root, name):
    relative = relative_path(name)
    path = root.joinpath(*relative.parts)
    if any(part.is_symlink() for part in (path, *path.parents)) or not path.is_file():
        raise AcquisitionError("evidence file must be a regular nonsymlink file")
    return path


def prepare_output(output):
    output = Path(output)
    if any(part.is_symlink() for part in (output, *output.parents)):
        raise AcquisitionError("artifact output and ancestors must not be symlinks")
    output.mkdir(parents=True, exist_ok=True)
    if any(output.iterdir()):
        raise AcquisitionError("artifact output must be an empty directory")
    return output


class EvidenceWriter:
    def __init__(self, output):
        self.output = output
        self.records = []
        self.names = set()
        self.total_bytes = 0

    def save(self, name, body, request):
        relative = relative_path(name)
        if (name in self.names or not isinstance(body, bytes) or not body
                or self.total_bytes + len(body) > MAX_ARTIFACT_BYTES):
            raise AcquisitionError("evidence is duplicate, empty or exceeds the whole-acquisition size limit")
        destination = self.output.joinpath(*relative.parts)
        if any(part.is_symlink() for part in (destination, *destination.parents)):
            raise AcquisitionError("evidence destination must not contain symlinks")
        destination.parent.mkdir(parents=True, exist_ok=True)
        with destination.open("xb") as stream:
            stream.write(body)
        record = {"path": name, "bytes": len(body), "sha256": hashlib.sha256(body).hexdigest(), **request}
        self.records.append(record)
        self.names.add(name)
        self.total_bytes += len(body)
        return record

    def scoped(self, prefix):
        relative_path(prefix)
        return lambda name, body, request: self.save(prefix + "/" + name, body, request)


def canonical_metadata(root):
    path = checked_file(Path(root), "app/src/main/assets/quran/quran-data.xml")
    body = path.read_bytes()
    if hashlib.sha256(body).hexdigest() != CANONICAL_METADATA_SHA256:
        raise AcquisitionError("canonical metadata differs from the established original Tanzil bytes")
    attributes, counts = source.parse_metadata(body)
    return body, attributes, counts


def exact_selection(reciters, timed, identifier):
    selection = source.audio_selection(reciters, timed, preferred_read_id=identifier)
    chosen = selection["selection"]
    matches = chosen["timedReadsMatchingServer"]
    if len(matches) != 1:
        raise AcquisitionError("exact additional read must have one unambiguous publisher timing identity")
    read = matches[0]
    reciter, moshaf = chosen["reciter"], chosen["moshaf"]
    rewaya = read.get("rewaya")
    if (type(read.get("id")) is not int or read["id"] != identifier
            or type(read.get("soar_count")) is not int or read["soar_count"] != 114
            or not isinstance(rewaya, str) or not ("حفص" in rewaya or "hafs" in rewaya.lower())
            or read.get("folder_url") != moshaf["server"]
            or type(reciter.get("id")) is not int or reciter["id"] <= 0
            or type(moshaf.get("id")) is not int or moshaf["id"] <= 0
            or not reciter["name"].strip() or not isinstance(read.get("name"), str)
            or not read["name"].strip()):
        raise AcquisitionError("additional read identity must be complete Hafs with exact fresh publisher IDs and server")
    return selection


def acquire(output, identifiers=DEFAULT_CANDIDATES, root=REPOSITORY_ROOT):
    identifiers = candidate_ids(identifiers)
    output = prepare_output(output)
    writer = EvidenceWriter(output)
    manifest = {
        "schemaVersion": 1,
        "retrievedAt": datetime.now(timezone.utc).isoformat(),
        "purpose": "additional-reader review artifact; no runtime asset import or provenance approval",
        "status": "INCOMPLETE",
        "requestedReadIds": list(identifiers),
        "excludedReadIds": [EXISTING_READ_ID],
        "selectedReadId": None,
        "candidateAttempts": [],
        "recordingsDownloaded": False,
        "recordingChecksums": [],
        "editorialReview": {"status": "PENDING", "reviewer": None, "approvedAt": None},
        "artifacts": writer.records,
    }
    try:
        metadata, attributes, counts = canonical_metadata(root)
        record = writer.save("quran/quran-data.xml", metadata, {
            "sourceUrl": source.TANZIL_METADATA,
            "acquisitionScope": "existing original metadata; pinned bytes, not a fresh publisher response"})
        manifest["canonicalMetadata"] = {"attributes": attributes, "sha256": record["sha256"],
                                         "chapters": len(counts), "verses": sum(counts)}
        fetcher = source.Fetcher()
        policy, request = fetcher.fetch(source.MP3_TERMS)
        policy_record = writer.save("mp3quran-policy.html", policy, request)
        policy_text = source.PublisherHTML(policy).readable().lower()
        if ("visitor or developer" not in policy_text
                or "copy any material or use any link" not in policy_text):
            raise AcquisitionError("fresh audio publisher reuse permission was not confirmed")
        manifest["publisherPermission"] = {
            "status": "PUBLISHER_REUSE_PERMISSION_CONFIRMED",
            "sourceUrl": source.MP3_TERMS,
            "documentPath": policy_record["path"],
            "documentSha256": policy_record["sha256"],
            "limit": "publisher statement; no named Creative Commons licence or independent recording-rights approval"}
        reciters, request = fetcher.fetch(source.MP3_RECITERS)
        writer.save("mp3quran-reciters-hafs.json", reciters, request)
        timed, request = fetcher.fetch(source.MP3_TIMED_READS)
        writer.save("mp3quran-timed-reads.json", timed, request)
        for identifier in identifiers:
            attempt = {"readId": identifier, "status": "REJECTED", "stage": "SOURCE_IDENTITY"}
            manifest["candidateAttempts"].append(attempt)
            prefix = f"candidates/read-{identifier}"
            save = writer.scoped(prefix)
            try:
                # Exact candidate only. The original preferred-read fallback is deliberately unused.
                selection = exact_selection(reciters, timed, identifier)
                save("mp3quran-selection.json", json.dumps(
                    selection, ensure_ascii=False, indent=2).encode("utf-8") + b"\n", {
                        "derivedFrom": ["mp3quran-reciters-hafs.json", "mp3quran-timed-reads.json"]})
                attempt["stage"] = "CANONICAL_FATIHAH"
                raw, request = fetcher.fetch(
                    f"https://www.mp3quran.net/api/v3/ayat_timing?surah=1&read={identifier}")
                save("audio-preflight/chapter-001.json", raw, request)
                source.validate_timing(raw, counts[0])
                attempt["stage"] = "ALL_CANONICAL_CHAPTERS"
                evidence = source.acquire_audio_timings(fetcher, selection, counts, save)
                if (evidence.get("status") != "ALL_114_CHAPTER_TIMINGS_VALIDATED"
                        or evidence.get("chapters") != 114 or evidence.get("canonicalVerses") != 6236
                        or evidence.get("recordingsDownloaded") is not False):
                    raise AcquisitionError("complete original additional-reader evidence was not established")
                attempt.update(status="VALIDATED", stage="ALL_CANONICAL_CHAPTERS")
                manifest.update(status="ALL_114_ADDITIONAL_CHAPTER_TIMINGS_VALIDATED", selectedReadId=identifier,
                                audioEvidence=evidence, audioRuntimeManifest=f"{prefix}/audio/mp3quran-manifest.json")
                break
            except AcquisitionError as error:
                attempt["reason"] = str(error)
                save("rejection.json", json.dumps(attempt, indent=2).encode("utf-8") + b"\n", {
                    "purpose": "rejected original source; no source numbering or boundaries were repaired"})
        if manifest["selectedReadId"] is None:
            manifest["reason"] = "all explicit additional-reader candidates were rejected; existing read 123 was never considered"
    except AcquisitionError as error:
        manifest["reason"] = str(error)
    except (OSError, ValueError, TypeError) as error:
        # Do not echo arbitrary filesystem/request exception strings into public logs.
        manifest["reason"] = f"acquisition failed ({type(error).__name__})"
    manifest_bytes = json.dumps(manifest, ensure_ascii=False, indent=2).encode("utf-8") + b"\n"
    with (output / "acquisition-manifest.json").open("xb") as stream:
        stream.write(manifest_bytes)
    return manifest


def transport_archive(output):
    """Verify every saved byte/hash before producing a bounded, deterministic transport ZIP."""
    output = Path(output)
    manifest_path = checked_file(output, "acquisition-manifest.json")
    manifest_bytes = manifest_path.read_bytes()
    manifest = source.parse_json(manifest_bytes)
    if not isinstance(manifest, dict) or not isinstance(manifest.get("artifacts"), list):
        raise AcquisitionError("transport requires a recorded acquisition manifest")
    records = []
    names = set()
    total = 0
    contents = []
    for record in manifest["artifacts"]:
        if not isinstance(record, dict):
            raise AcquisitionError("transport artifact record is invalid")
        name = record.get("path")
        path = checked_file(output, name)
        if name in names or name in ("acquisition-manifest.json", "transport-index.json"):
            raise AcquisitionError("transport artifact path is duplicate or reserved")
        body = path.read_bytes()
        total += len(body)
        if (not body or total > MAX_ARTIFACT_BYTES or type(record.get("bytes")) is not int
                or len(body) != record["bytes"] or hashlib.sha256(body).hexdigest() != record.get("sha256")):
            raise AcquisitionError("transport artifact bytes differ from acquisition evidence")
        names.add(name)
        records.append({"path": name, "bytes": len(body), "sha256": record["sha256"]})
        contents.append((name, body))
    records.append({"path": "acquisition-manifest.json", "bytes": len(manifest_bytes),
                    "sha256": hashlib.sha256(manifest_bytes).hexdigest()})
    contents.append(("acquisition-manifest.json", manifest_bytes))
    total += len(manifest_bytes)
    index = {"schemaVersion": 1, "purpose": "byte-exact authenticated-log transport; no content approval", "files": records}
    index_bytes = json.dumps(index, ensure_ascii=False, indent=2).encode("utf-8") + b"\n"
    contents.append(("transport-index.json", index_bytes))
    total += len(index_bytes)
    if total > MAX_ARTIFACT_BYTES:
        raise AcquisitionError("complete uncompressed evidence transport exceeds the 128 MiB size limit")
    buffer = io.BytesIO()
    with zipfile.ZipFile(buffer, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=9) as archive:
        for name, body in sorted(contents):
            info = zipfile.ZipInfo(name, date_time=(1980, 1, 1, 0, 0, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            info.external_attr = 0o100644 << 16
            archive.writestr(info, body, compress_type=zipfile.ZIP_DEFLATED, compresslevel=9)
    payload = buffer.getvalue()
    encoded_size = 4 * ((len(payload) + 2) // 3)
    if encoded_size > MAX_LOG_PAYLOAD_BYTES:
        raise AcquisitionError("complete evidence transport exceeds the 20 MiB base64 log payload limit")
    metadata = {"schemaVersion": 1, "archiveFormat": "zip-deflate", "archiveBytes": len(payload),
                "base64Characters": encoded_size, "archiveSha256": hashlib.sha256(payload).hexdigest(),
                "uncompressedBytes": total, "files": len(contents), "status": manifest.get("status"),
                "selectedReadId": manifest.get("selectedReadId")}
    return payload, metadata


def emit_transport(output, stream=None):
    if stream is None:
        stream = sys.stdout
    payload, metadata = transport_archive(output)
    encoded = base64.b64encode(payload).decode("ascii")
    chunks = [encoded[offset:offset + LOG_CHUNK_CHARACTERS]
              for offset in range(0, len(encoded), LOG_CHUNK_CHARACTERS)]
    metadata["parts"] = len(chunks)
    print("QG_ADDITIONAL_RECITER_TRANSPORT " + json.dumps(metadata, sort_keys=True), file=stream)
    for index, chunk in enumerate(chunks, 1):
        print(f"QG_ADDITIONAL_RECITER_PART {index}/{len(chunks)} {chunk}", file=stream)
    print("QG_ADDITIONAL_RECITER_END " + metadata["archiveSha256"], file=stream)
    return metadata


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path, default=Path("/tmp/additional-reciter-artifacts"))
    parser.add_argument("--candidate-read", type=int, action="append", help="explicit additional timed-read ID; one to six, in order")
    parser.add_argument("--emit-log-payload", action="store_true", help="emit complete byte-exact evidence as bounded compressed base64")
    args = parser.parse_args(argv)
    if os.environ.get("GITHUB_ACTIONS") != "true":
        print("ADDITIONAL RECITER BLOCKED: execute only in GitHub Actions", file=sys.stderr)
        return 2
    try:
        manifest = acquire(args.output, identifiers=args.candidate_read or DEFAULT_CANDIDATES)
        print("QG_ADDITIONAL_RECITER_RESULT " + json.dumps({
            "status": manifest["status"], "selectedReadId": manifest["selectedReadId"],
            "attempts": manifest["candidateAttempts"], "recordingsDownloaded": False,
            "editorialReview": "PENDING", "reason": manifest.get("reason")}, sort_keys=True))
        if args.emit_log_payload:
            emit_transport(args.output)
        return 0 if manifest["selectedReadId"] is not None else 1
    except (AcquisitionError, OSError, ValueError, TypeError) as error:
        detail = str(error) if isinstance(error, AcquisitionError) else type(error).__name__
        print(f"ADDITIONAL RECITER BLOCKED: {detail}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
