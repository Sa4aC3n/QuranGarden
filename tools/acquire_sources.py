#!/usr/bin/env python3
"""Acquire publisher bytes in GitHub Actions; never grant editorial approval.

Outputs are a review artifact, not production assets or provenance approvals.
Only Python's standard library is used. No Quran text is written to stdout.
"""

from __future__ import annotations

import argparse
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
SOURCE_HOSTS = {"tanzil.net", "www.tanzil.net", "mp3quran.net", "www.mp3quran.net"}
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
        self.hidden_depth = 0
        self.feed(document.decode("utf-8-sig"))
        self.close()

    def handle_starttag(self, tag, attrs):
        attrs = dict(attrs)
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


def audio_selection(document: bytes, timed_document: bytes):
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
    # Prefer source rows that have an exact timed-read server match. All names,
    # IDs, editions and URLs below are copied from the publisher JSON.
    eligible.sort(key=lambda row: not bool(row["timedReadsMatchingServer"]))
    return {"status": "SOURCE_PERMISSION_EVIDENCE_ACQUIRED", "selection": eligible[0],
            "selectionMethod": "first complete HTTPS Hafs source row, preferring exact timed-read server match",
            "recordingsDownloaded": False, "recordingChecksums": [],
            "editorialReview": {"status": "PENDING", "reviewer": None, "approvedAt": None},
            "scope": "publisher permission and reciter metadata only; no audio payload verified"}


def acquire(output: Path):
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
        selection = audio_selection(reciters, timed)
        selected = json.dumps(selection, ensure_ascii=False, indent=2).encode("utf-8") + b"\n"
        save("mp3quran-selection.json", selected, {"derivedFrom": ["mp3quran-reciters-hafs.json", "mp3quran-timed-reads.json"]})
        manifest["audioEvidence"] = {"status": selection["status"], "recordingsDownloaded": False,
                                     "scope": selection["scope"]}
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
    args = parser.parse_args()
    if os.environ.get("GITHUB_ACTIONS") != "true":
        print("ACQUISITION BLOCKED: execute only in GitHub Actions", file=sys.stderr)
        return 2
    try:
        acquire(args.output)
        return 0
    except (AcquisitionError, OSError, ValueError, TypeError) as error:
        detail = str(error) if isinstance(error, AcquisitionError) else type(error).__name__
        print(f"ACQUISITION BLOCKED: {detail}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
