#!/usr/bin/env python3
"""Acquire publisher bytes in GitHub Actions; never grant editorial approval.

Outputs are a review artifact, not production assets or provenance approvals.
Only Python's standard library is used. No Quran text is written to stdout.
"""

from __future__ import annotations

import argparse
from concurrent.futures import ThreadPoolExecutor, as_completed
from datetime import datetime, timezone
import hashlib
from html.parser import HTMLParser
import http.cookiejar
import json
import os
from pathlib import Path
import re
import sys
import urllib.error
import urllib.parse
import urllib.request
import xml.etree.ElementTree as ET


TANZIL_DOWNLOAD = "https://tanzil.net/download/"
TANZIL_TERMS = "https://tanzil.net/docs/Text_License"
TANZIL_METADATA = "https://tanzil.net/res/text/metadata/quran-data.xml"
MP3_TERMS = "https://www.mp3quran.net/ar/privacy"
MP3_RECITERS = "https://www.mp3quran.net/api/v3/reciters?language=ar&rewaya=1"
MP3_TIMED_READS = "https://www.mp3quran.net/api/v3/ayat_timing/reads"
SOURCE_HOSTS = {"tanzil.net", "www.tanzil.net", "mp3quran.net", "www.mp3quran.net", "cdn.mp3quran.net"}
MAX_BYTES = 6 * 1024 * 1024
TIMEOUT_SECONDS = 40


class AcquisitionError(Exception):
    """A bounded, content-free diagnostic suitable for CI logs."""


def checked_url(url: str, hosts: set[str] = SOURCE_HOSTS) -> str:
    parsed = urllib.parse.urlsplit(url)
    if (parsed.scheme != "https" or parsed.hostname not in hosts
            or parsed.username or parsed.password or parsed.port not in (None, 443)
            or parsed.fragment):
        raise AcquisitionError("source URL must use HTTPS on an approved publisher host")
    return url


class SafeRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        checked_url(newurl)
        if urllib.parse.urlsplit(req.full_url).hostname.removeprefix("www.") != \
                urllib.parse.urlsplit(newurl).hostname.removeprefix("www."):
            raise AcquisitionError("cross-publisher redirect refused")
        return super().redirect_request(req, fp, code, msg, headers, newurl)


class Fetcher:
    def __init__(self):
        self.opener = urllib.request.build_opener(
            SafeRedirect(), urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))

    def fetch(self, url: str, fields: dict[str, str] | None = None, method: str = "POST"):
        checked_url(url)
        headers = {"User-Agent": "QuranGarden-source-audit/1.0", "Accept-Encoding": "identity"}
        data = None
        if fields is not None:
            encoded = urllib.parse.urlencode(fields)
            if method == "GET":
                separator = "&" if urllib.parse.urlsplit(url).query else "?"
                url += separator + encoded
            elif method == "POST":
                data = encoded.encode("ascii")
                headers["Content-Type"] = "application/x-www-form-urlencoded"
            else:
                raise AcquisitionError("publisher form HTTP method is unsupported")
        request = urllib.request.Request(url, data=data, headers=headers)
        try:
            with self.opener.open(request, timeout=TIMEOUT_SECONDS) as response:
                final_url = checked_url(response.geturl())
                declared = response.headers.get("Content-Length")
                if declared and (not declared.isdecimal() or int(declared) > MAX_BYTES):
                    raise AcquisitionError("source response exceeds the bounded size limit")
                body = response.read(MAX_BYTES + 1)
                if not body or len(body) > MAX_BYTES:
                    raise AcquisitionError("source response is empty or exceeds the bounded size limit")
                if response.headers.get("Content-Encoding", "identity") != "identity":
                    raise AcquisitionError("unexpected compressed source response")
                body.decode("utf-8-sig", errors="strict")
                return body, {"requestedUrl": url, "finalUrl": final_url,
                              "contentType": response.headers.get("Content-Type", ""),
                              "etag": response.headers.get("ETag"),
                              "lastModified": response.headers.get("Last-Modified")}
        except (urllib.error.HTTPError, urllib.error.URLError, TimeoutError, OSError,
                UnicodeError, ValueError) as error:
            # Never include response bodies, credentials, or arbitrary exception text.
            raise AcquisitionError(f"publisher request failed ({type(error).__name__})") from None


class PublisherHTML(HTMLParser):
    """Extract real form fields and readable evidence, without running scripts."""

    def __init__(self, document: bytes):
        super().__init__(convert_charrefs=True)
        self.forms = []
        self.form = None
        self.select = None
        self.option = None
        self.text = []
        self.links = []
        self.hidden_depth = 0
        self.feed(document.decode("utf-8-sig"))
        self.close()

    def handle_starttag(self, tag, attrs):
        attrs = dict(attrs)
        if tag == "a" and attrs.get("href"):
            self.links.append(attrs["href"])
        if tag in {"script", "style"}:
            self.hidden_depth += 1
        if tag == "form":
            if self.form is not None:
                raise AcquisitionError("nested publisher forms are unsupported")
            self.form = {"attrs": attrs, "inputs": [], "selects": {}}
            self.forms.append(self.form)
        if self.form is None:
            return
        if tag == "input":
            self.form["inputs"].append(attrs)
        elif tag == "select":
            name = attrs.get("name")
            if name in self.form["selects"]:
                raise AcquisitionError("duplicate publisher select names")
            if name:
                self.select = []
                self.form["selects"][name] = self.select
        elif tag == "option" and self.select is not None:
            self.option = {"attrs": attrs, "label": ""}
            self.select.append(self.option)

    def handle_endtag(self, tag):
        if tag in {"script", "style"} and self.hidden_depth:
            self.hidden_depth -= 1
        if tag == "option":
            self.option = None
        elif tag == "select":
            self.select = None
            self.option = None
        elif tag == "form":
            self.form = None

    def handle_data(self, data):
        if self.option is not None:
            self.option["label"] += data
        if not self.hidden_depth:
            self.text.append(data)

    def readable(self):
        return re.sub(r"\s+", " ", " ".join(self.text)).strip()


def download_form(document: bytes, page_url: str):
    parsed = PublisherHTML(document)
    candidates = [form for form in parsed.forms
                  if "quranType" in form["selects"] and "outType" in form["selects"]]
    if len(candidates) != 1:
        raise AcquisitionError("official download form was not uniquely identified; inspect saved HTML")
    form = candidates[0]
    # HTML forms with no method submit by GET. Honor the freshly retrieved
    # publisher form instead of the obsolete unofficial POST downloader.
    method = form["attrs"].get("method", "get").upper()
    if method not in {"GET", "POST"}:
        raise AcquisitionError("official Quran download form uses an unsupported method")
    action = checked_url(urllib.parse.urljoin(page_url, form["attrs"].get("action", "")),
                         {"tanzil.net", "www.tanzil.net"})
    if urllib.parse.urlsplit(action).path not in {"/pub/download/index.php", "/pub/download/download.php"}:
        raise AcquisitionError("unexpected official download form action")
    fields = {}
    for field in form["inputs"]:
        name = field.get("name")
        field_type = field.get("type", "text").lower()
        if not name or "disabled" in field or field_type in {"button", "reset", "file", "submit", "image"}:
            continue
        if field_type in {"checkbox", "radio"} and "checked" not in field:
            continue
        if name in fields:
            raise AcquisitionError("duplicate active publisher input names")
        fields[name] = field.get("value", "on")
    for name, expected in (("quranType", "uthmani"), ("outType", "txt-2")):
        matching = [option for option in form["selects"][name]
                    if option["attrs"].get("value") == expected
                    and "disabled" not in option["attrs"]]
        if len(matching) != 1:
            raise AcquisitionError("official form no longer offers the required source format")
        if name == "quranType" and "uthmani" not in matching[0]["label"].lower():
            raise AcquisitionError("official Uthmani option label does not match its value")
        fields[name] = expected
    agreement = [field for field in form["inputs"] if field.get("name") == "agree"
                 and field.get("type", "").lower() == "checkbox" and "disabled" not in field]
    if len(agreement) != 1:
        raise AcquisitionError("official form agreement control was not identified")
    fields["agree"] = agreement[0].get("value", "on")
    # Preserve the publisher's default symbol options. Never enable its
    # alternate, font-specific tanween encoding or silently normalize text.
    if "me_quran" in fields:
        del fields["me_quran"]
    return action, fields, method


def validate_text_terms(document: bytes):
    text = PublisherHTML(document).readable().lower()
    required = ("tanzil", "creative commons attribution 3.0", "copy and distribute verbatim copies",
                "changing it is not allowed", "copyright notice", "tanzil.net")
    if not all(value in text for value in required):
        raise AcquisitionError("publisher Quran text permission conditions were not confirmed")


def parse_metadata(document: bytes):
    if b"<!DOCTYPE" in document.upper() or b"<!ENTITY" in document.upper():
        raise AcquisitionError("XML entity/doctype declarations are refused")
    try:
        root = ET.fromstring(document)
    except ET.ParseError:
        raise AcquisitionError("publisher metadata is not valid XML") from None
    if (root.tag != "quran" or root.get("type") != "metadata" or root.get("version") != "1.0"
            or root.get("license", "").lower() != "cc-by"
            or "tanzil" not in root.get("copyright", "").lower()):
        raise AcquisitionError("metadata publisher identity/version/license is unsupported")
    suras = root.findall("./suras/sura")
    if len(suras) != 114:
        raise AcquisitionError("metadata must contain exactly 114 source chapters")
    counts = []
    start = 0
    for expected, sura in enumerate(suras, 1):
        try:
            index, count, actual_start = (int(sura.attrib[key]) for key in ("index", "ayas", "start"))
        except (KeyError, ValueError):
            raise AcquisitionError("metadata chapter numeric fields are invalid") from None
        if index != expected or count <= 0 or actual_start != start:
            raise AcquisitionError("metadata chapter order/count/start offsets are inconsistent")
        if not all(sura.get(key, "").strip() for key in ("name", "tname", "ename")):
            raise AcquisitionError("metadata source chapter names are incomplete")
        counts.append(count)
        start += count
    if start != 6236:
        raise AcquisitionError("metadata total does not match the supported 6,236-verse edition")
    return root.attrib, counts


def validate_quran_text(document: bytes, counts: list[int]):
    text = document.decode("utf-8-sig")
    # Only record delimiters/newlines and comment lines are parsed. The raw
    # bytes are preserved; displayed verse strings must later stay unchanged.
    lines = text.split("\n")
    notice = "\n".join(line for line in lines if line.startswith("#"))
    required = ("Tanzil Quran Text", "Uthmani", "Version 1.1", "Copyright", "Tanzil Project",
                "Creative Commons Attribution 3.0", "CHANGING IT IS NOT ALLOWED")
    if not all(value in notice for value in required):
        raise AcquisitionError("verbatim text lacks the supported publisher edition/copyright notice")
    chapter, verse, total = 1, 1, 0
    for line in lines:
        line = line.removesuffix("\r")
        if not line or line.startswith("#"):
            continue
        match = re.fullmatch(r"([1-9]\d*)\|([1-9]\d*)\|(.+)", line)
        if not match or not match[3].strip():
            raise AcquisitionError("text contains an unsupported or empty verse record")
        if chapter > len(counts) or (int(match[1]), int(match[2])) != (chapter, verse):
            raise AcquisitionError("text verse keys differ from source metadata order/counts")
        total += 1
        verse += 1
        if verse > counts[chapter - 1]:
            chapter += 1
            verse = 1
    if chapter != 115 or verse != 1 or total != 6236:
        raise AcquisitionError("text does not cover all source chapter/verse keys")
    return notice.encode("utf-8"), total


def parse_json(document: bytes):
    def unique_keys(pairs):
        result = {}
        for key, value in pairs:
            if key in result:
                raise AcquisitionError("publisher JSON contains duplicate fields")
            result[key] = value
        return result
    try:
        return json.loads(document.decode("utf-8-sig"), object_pairs_hook=unique_keys,
                          parse_constant=lambda _: (_ for _ in ()).throw(AcquisitionError("nonfinite JSON value")))
    except (ValueError, UnicodeError):
        raise AcquisitionError("publisher API did not return valid JSON") from None


def audio_selection(document: bytes, timed_document: bytes, preferred_read_id: int = 123):
    parsed = parse_json(document)
    reads = parse_json(timed_document)
    reciters = parsed.get("reciters") if isinstance(parsed, dict) else None
    if not isinstance(reciters, list) or not reciters:
        raise AcquisitionError("official audio reciter list is missing")
    if not isinstance(reads, list):
        raise AcquisitionError("official timed-read list is unsupported")
    eligible = []
    for reciter in reciters:
        if not isinstance(reciter, dict) or not isinstance(reciter.get("name"), str):
            continue
        for moshaf in reciter.get("moshaf", []):
            if not isinstance(moshaf, dict) or not isinstance(moshaf.get("name"), str):
                continue
            if not ("حفص" in moshaf["name"] or "hafs" in moshaf["name"].lower()):
                continue
            server = moshaf.get("server")
            if not isinstance(server, str):
                continue
            url = urllib.parse.urlsplit(server)
            if (url.scheme != "https" or not url.hostname or not url.hostname.endswith(".mp3quran.net")
                    or url.username or url.password or url.query or url.fragment
                    or url.port not in (None, 443) or not url.path.endswith("/")):
                continue
            try:
                chapters = [int(value) for value in moshaf.get("surah_list", "").split(",")]
            except (TypeError, ValueError):
                continue
            if chapters != list(range(1, 115)) or moshaf.get("surah_total") != 114:
                continue
            matched = [read for read in reads if isinstance(read, dict)
                       and read.get("folder_url", "").rstrip("/") == server.rstrip("/")]
            eligible.append({"reciter": reciter, "moshaf": moshaf,
                             "timedReadsMatchingServer": matched})
    if not eligible:
        raise AcquisitionError("no complete official HTTPS Hafs recitation metadata was identified")
    # The preferred ID was observed in the official response; it is still
    # required to exist in today's source and match the complete Hafs server.
    # Names/editions/URLs are always copied from the fresh publisher JSON.
    preferred = [row for row in eligible
                 if any(read.get("id") == preferred_read_id for read in row["timedReadsMatchingServer"])]
    if len(preferred) != 1:
        raise AcquisitionError("preferred official timed read lacks a unique complete Hafs server match")
    preferred[0]["timedReadsMatchingServer"] = [read for read in preferred[0]["timedReadsMatchingServer"]
                                                if read.get("id") == preferred_read_id]
    return {"status": "SOURCE_PERMISSION_EVIDENCE_ACQUIRED", "selection": preferred[0],
            "selectionMethod": "explicit preferred publisher read ID, complete HTTPS Hafs source and exact timed-read server match",
            "recordingsDownloaded": False, "recordingChecksums": [],
            "editorialReview": {"status": "PENDING", "reviewer": None, "approvedAt": None},
            "scope": "publisher permission and reciter metadata only; no audio payload verified"}


def validate_timing(document: bytes, expected_count: int):
    rows = parse_json(document)
    if not isinstance(rows, list):
        raise AcquisitionError("publisher timing response must be an array")
    expected = 1
    previous_end = 0
    intro_count = 0
    for row in rows:
        if not isinstance(row, dict) or type(row.get("ayah")) is not int:
            raise AcquisitionError("publisher timing verse number must be an integer")
        if row["ayah"] == 0:
            intro_count += 1
            if intro_count > 1 or expected != 1:
                raise AcquisitionError("unexpected introductory timing record")
            continue
        start, end = row.get("start_time"), row.get("end_time")
        if (row["ayah"] != expected or type(start) is not int or type(end) is not int
                or not 0 <= start < end <= 2**63 - 1 or start < previous_end):
            raise AcquisitionError("publisher timings have missing/duplicate keys, invalid milliseconds or overlapping ranges")
        expected += 1
        previous_end = end
    if expected != expected_count + 1:
        raise AcquisitionError("publisher timings do not cover the canonical chapter verse count")
    return {"canonicalVerses": expected_count, "introductoryRowsExcluded": intro_count,
            "lastEndMilliseconds": previous_end}


def preflight_audio_selection(fetcher, reciters, timed, counts, save, preferred_read_id):
    reads = parse_json(timed)
    if not isinstance(reads, list):
        raise AcquisitionError("official timed-read candidate list must be an array")
    source_ids = [read["id"] for read in reads if isinstance(read, dict)
                  and type(read.get("id")) is int and read["id"] > 0
                  and read.get("soar_count") == 114
                  and isinstance(read.get("rewaya"), str)
                  and ("حفص" in read["rewaya"] or "hafs" in read["rewaya"].lower())]
    candidate_ids = [preferred_read_id] + [identifier for identifier in source_ids if identifier != preferred_read_id]
    failures = []
    # A small bounded preflight catches a source's incompatible Fatihah
    # numbering before requesting every chapter. It does not renumber ayahs.
    for identifier in candidate_ids[:12]:
        try:
            selection = audio_selection(reciters, timed, preferred_read_id=identifier)
            raw, request = fetcher.fetch(
                f"https://www.mp3quran.net/api/v3/ayat_timing?surah=1&read={identifier}")
            save(f"audio-preflight/read-{identifier}-chapter-001.json", raw, request)
            validate_timing(raw, counts[0])
            save("mp3quran-audio-preflight.json", json.dumps(
                {"preferredReadId": preferred_read_id, "selectedReadId": identifier,
                 "selectionCondition": "fresh complete Hafs server match and source Fatihah keys/ranges match canonical metadata",
                 "rejectedCandidates": failures}, ensure_ascii=False, indent=2).encode("utf-8") + b"\n",
                 {"purpose": "source candidate integrity evidence; no source values repaired"})
            return selection
        except AcquisitionError as error:
            failures.append({"readId": identifier, "reason": str(error)})
    save("mp3quran-audio-preflight.json", json.dumps(
        {"preferredReadId": preferred_read_id, "selectedReadId": None, "rejectedCandidates": failures},
        indent=2).encode("utf-8") + b"\n", {"purpose": "source candidate failures"})
    raise AcquisitionError("bounded official audio preflight found no complete canonical Fatihah mapping")


def acquire_audio_timings(fetcher, selection, counts, save):
    chosen = selection["selection"]
    matches = chosen["timedReadsMatchingServer"]
    if not matches or type(matches[0].get("id")) is not int or matches[0]["id"] <= 0:
        raise AcquisitionError("no exact publisher timed-read/server match is available")
    read = matches[0]
    read_id = read["id"]
    server = checked_url(chosen["moshaf"]["server"])
    # Obtain exact publisher MP3 links from its actual directory listing.
    # No audio bytes are downloaded and no unverified filename is invented.
    directory, request = fetcher.fetch(server)
    save("mp3quran-audio-directory.html", directory, request)
    audio_urls = {}
    for href in PublisherHTML(directory).links:
        url = urllib.parse.urljoin(server, href)
        parsed = urllib.parse.urlsplit(url)
        filename = parsed.path.rsplit("/", 1)[-1]
        if not re.fullmatch(r"\d{3}\.mp3", filename):
            continue
        chapter = int(filename[:3])
        if 1 <= chapter <= 114:
            checked_url(url)
            if not url.startswith(server) or parsed.query or chapter in audio_urls:
                raise AcquisitionError("publisher directory has conflicting or external chapter audio links")
            audio_urls[chapter] = url
    if set(audio_urls) != set(range(1, 115)):
        raise AcquisitionError("publisher directory does not expose all 114 exact MP3 links")
    available, request = fetcher.fetch(
        f"https://www.mp3quran.net/api/v3/ayat_timing/soar?read={read_id}")
    save("mp3quran-timed-chapters.json", available, request)
    rows = parse_json(available)
    if (not isinstance(rows, list) or any(not isinstance(row, dict) or type(row.get("id")) is not int for row in rows)
            or [row["id"] for row in rows] != list(range(1, 115))):
        raise AcquisitionError("publisher timed-read chapter list is incomplete or unordered")
    chapters = {}
    errors = []

    def fetch_chapter(chapter):
        url = f"https://www.mp3quran.net/api/v3/ayat_timing?surah={chapter}&read={read_id}"
        document, request = Fetcher().fetch(url)
        return chapter, document, request

    # Bounded concurrency keeps source acquisition practical and avoids an
    # unbounded burst. Each response has the same timeout and byte ceiling.
    with ThreadPoolExecutor(max_workers=4) as executor:
        futures = {executor.submit(fetch_chapter, chapter): chapter for chapter in range(1, 115)}
        for future in as_completed(futures):
            chapter = futures[future]
            try:
                _, document, request = future.result()
                record = save(f"audio/timings/{chapter:03}.json", document, request)
                checked = validate_timing(document, counts[chapter - 1])
                chapters[str(chapter)] = {"url": audio_urls[chapter],
                                          "payloadFile": f"timings/{chapter:03}.json",
                                          "sha256": record["sha256"],
                                          "validation": checked}
            except AcquisitionError as error:
                errors.append({"chapter": chapter, "reason": str(error)})
    if errors:
        save("mp3quran-timing-errors.json", json.dumps(errors, indent=2).encode("utf-8") + b"\n",
             {"purpose": "source failures; never replace absent timing with generated values"})
        raise AcquisitionError(f"canonical timing validation failed for {len(errors)} chapters; inspect evidence artifact")
    runtime = {"schemaVersion": 1, "sourceUrl": "https://www.mp3quran.net",
               "reciter": {"id": chosen["reciter"]["id"], "name": chosen["reciter"]["name"],
                           "rewaya": chosen["moshaf"]["name"], "readId": read_id},
               "chapters": {str(chapter): chapters[str(chapter)] for chapter in range(1, 115)}}
    save("audio/mp3quran-manifest.json", json.dumps(runtime, ensure_ascii=False, indent=2).encode("utf-8") + b"\n",
         {"derivedFrom": ["mp3quran-selection.json", "mp3quran-audio-directory.html", "mp3quran-timed-chapters.json"],
          "purpose": "publisher URLs and canonical source timing integrity; not recording byte verification"})
    return {"status": "ALL_114_CHAPTER_TIMINGS_VALIDATED", "chapters": 114, "canonicalVerses": sum(counts),
            "recordingsDownloaded": False, "scope": "streaming URLs and source timing metadata; no offline recordings verified"}


def acquire(output: Path, audio_read_id: int = 123):
    output.mkdir(parents=True, exist_ok=True)
    if output.is_symlink() or any(output.iterdir()):
        raise AcquisitionError("artifact output must be an empty nonsymlink directory")
    fetcher = Fetcher()
    manifest = {"schemaVersion": 1, "retrievedAt": datetime.now(timezone.utc).isoformat(),
                "purpose": "review artifact; not production provenance approval", "artifacts": [],
                "editorialReview": {"status": "PENDING", "reviewer": None, "approvedAt": None}}

    def save(name, body, request):
        destination = output / name
        destination.parent.mkdir(parents=True, exist_ok=True)
        destination.write_bytes(body)
        record = {"path": name, "bytes": len(body), "sha256": hashlib.sha256(body).hexdigest(), **request}
        manifest["artifacts"].append(record)
        return record

    document, request = fetcher.fetch(TANZIL_DOWNLOAD)
    save("tanzil-download.html", document, request)
    action, fields, method = download_form(document, request["finalUrl"])
    manifest["downloadForm"] = {"action": action, "method": method, "fields": fields,
                                "selection": "publisher Uthmani option; numbered plain text; source defaults"}
    terms, request = fetcher.fetch(TANZIL_TERMS)
    save("tanzil-text-license.html", terms, request)
    validate_text_terms(terms)
    metadata, request = fetcher.fetch(TANZIL_METADATA)
    metadata_record = save("quran/quran-data.xml", metadata, request)
    metadata_attributes, counts = parse_metadata(metadata)
    quran, request = fetcher.fetch(action, fields, method=method)
    record = save("quran/tanzil-uthmani.txt", quran, request)
    notice, total = validate_quran_text(quran, counts)
    save("tanzil-text-notice.txt", notice, {"derivedFrom": "quran/tanzil-uthmani.txt",
                                         "purpose": "publisher copyright lines extracted without editing"})
    runtime_manifest = {"schemaVersion": 1, "contentVersion": "1.1", "sourceUrl": "https://tanzil.net",
                        "verseCount": total,
                        "files": {"tanzil-uthmani.txt": {"sha256": record["sha256"]},
                                  "quran-data.xml": {"sha256": metadata_record["sha256"]}}}
    save("quran/manifest.json", json.dumps(runtime_manifest, indent=2).encode("utf-8") + b"\n",
         {"derivedFrom": ["quran/tanzil-uthmani.txt", "quran/quran-data.xml"],
          "purpose": "runtime byte identity; not editorial approval"})
    manifest["quran"] = {"source": "Tanzil Project", "textVersion": "1.1", "script": "Uthmani",
                         "metadataAttributes": metadata_attributes, "chapters": len(counts), "verses": total,
                         "chapterCountsFromOfficialXML": counts, "textSHA256": record["sha256"],
                         "integrity": "ordered unique nonempty verse keys and exact per-chapter counts match official XML",
                         "authenticityLimit": "publisher-reviewed source; local checks establish structure and acquired-byte identity, not an independent scholarly review",
                         "textPermission": "publisher conditions confirmed; preserve verbatim text, notice, source attribution and update link"}
    try:
        policy, request = fetcher.fetch(MP3_TERMS)
        save("mp3quran-policy.html", policy, request)
        text = PublisherHTML(policy).readable().lower()
        if "visitor or developer" not in text or "copy any material or use any link" not in text:
            raise AcquisitionError("audio publisher reuse permission was not confirmed")
        reciters, request = fetcher.fetch(MP3_RECITERS)
        save("mp3quran-reciters-hafs.json", reciters, request)
        timed, request = fetcher.fetch(MP3_TIMED_READS)
        save("mp3quran-timed-reads.json", timed, request)
        selection = preflight_audio_selection(fetcher, reciters, timed, counts, save, audio_read_id)
        selected = json.dumps(selection, ensure_ascii=False, indent=2).encode("utf-8") + b"\n"
        save("mp3quran-selection.json", selected, {"derivedFrom": ["mp3quran-reciters-hafs.json", "mp3quran-timed-reads.json"]})
        manifest["audioEvidence"] = acquire_audio_timings(fetcher, selection, counts, save)
    except AcquisitionError as error:
        manifest["audioEvidence"] = {"status": "INCOMPLETE", "recordingsDownloaded": False,
                                     "reason": str(error)}
    (output / "acquisition-manifest.json").write_text(
        json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"ACQUIRED: Tanzil Uthmani v1.1; chapters={len(counts)}; verses={total}; sha256={record['sha256']}")
    print(f"Audio evidence={manifest['audioEvidence']['status']}; recordings downloaded=false; editorial review=PENDING")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path, default=Path("/tmp/source-artifacts"))
    parser.add_argument("--audio-read", type=int, default=123,
                        help="preferred publisher timed-read ID; must match fresh complete Hafs metadata")
    args = parser.parse_args()
    if os.environ.get("GITHUB_ACTIONS") != "true":
        print("ACQUISITION BLOCKED: execute only in GitHub Actions", file=sys.stderr)
        return 2
    try:
        if args.audio_read <= 0:
            raise AcquisitionError("preferred audio read ID must be positive")
        acquire(args.output, audio_read_id=args.audio_read)
        return 0
    except (AcquisitionError, OSError, ValueError, TypeError) as error:
        detail = str(error) if isinstance(error, AcquisitionError) else type(error).__name__
        print(f"ACQUISITION BLOCKED: {detail}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
