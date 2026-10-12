#!/usr/bin/env python3
"""Acquire complete original QuranEnc meanings plus rights/editorial evidence; never builds Android.

No religious text is generated, repaired, translated, truncated, or merged. Both language catalogs
are checked again after retrieval so a publisher update cannot silently mix dataset versions.
"""
from __future__ import annotations

import argparse
import hashlib
from html.parser import HTMLParser
import json
from pathlib import Path
import re
import time
import urllib.error
import urllib.parse
import urllib.request
import xml.etree.ElementTree as ET
from datetime import datetime, timezone


MAX_BYTES = 4_194_304
ALLOWED_HOSTS = {"quranenc.com", "mokhtasr.com", "www.mokhtasr.com"}
SOURCES = {
    "ar": {"key": "arabic_mokhtasar", "publisher": "Tafsir Center for Quranic Studies",
           "editorialUrl": "https://mokhtasr.com/ar/about"},
    "en": {"key": "english_rwwad", "publisher": "Rowwad Translation Center",
           "editorialUrl": "https://quranenc.com/en/home"},
}


class AcquisitionError(Exception):
    pass


def sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def validate_url(url: str) -> str:
    parsed = urllib.parse.urlsplit(url)
    if (parsed.scheme != "https" or parsed.hostname not in ALLOWED_HOSTS
            or parsed.username is not None or parsed.password is not None
            or parsed.port not in (None, 443) or parsed.fragment):
        raise AcquisitionError("Only approved HTTPS publisher URLs are permitted")
    return url


class PublisherRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        validate_url(newurl)
        if urllib.parse.urlsplit(req.full_url).hostname.removeprefix("www.") != \
                urllib.parse.urlsplit(newurl).hostname.removeprefix("www."):
            raise AcquisitionError("Cross-publisher redirect refused")
        return super().redirect_request(req, fp, code, msg, headers, newurl)


class Fetcher:
    def __init__(self):
        self.opener = urllib.request.build_opener(PublisherRedirect())

    def get(self, url: str):
        validate_url(url)
        request = urllib.request.Request(url, headers={
            "User-Agent": "QuranGarden-licensed-source-audit/1.0",
            "Accept-Encoding": "identity",
        })
        for attempt in range(3):
            try:
                with self.opener.open(request, timeout=35) as response:
                    final = validate_url(response.geturl())
                    if response.headers.get("Content-Encoding", "identity") != "identity":
                        raise AcquisitionError("Unexpected compressed publisher response")
                    declared = response.headers.get("Content-Length")
                    if declared and (not declared.isdecimal() or int(declared) > MAX_BYTES):
                        raise AcquisitionError("Publisher response exceeds size limit")
                    body = response.read(MAX_BYTES + 1)
                    if not body or len(body) > MAX_BYTES:
                        raise AcquisitionError("Empty or oversized publisher response")
                    body.decode("utf-8-sig", errors="strict")
                    return body, {"requestedUrl": url, "finalUrl": final,
                                  "sha256": sha256(body), "bytes": len(body),
                                  "etag": response.headers.get("ETag"),
                                  "lastModified": response.headers.get("Last-Modified"),
                                  "contentType": response.headers.get("Content-Type")}
            except urllib.error.HTTPError as error:
                if error.code in (429, 500, 502, 503, 504) and attempt < 2:
                    delay = error.headers.get("Retry-After", "")
                    time.sleep(min(20, int(delay)) if delay.isdecimal() else 3 * (attempt + 1))
                    continue
                raise AcquisitionError(f"Publisher request failed: HTTP {error.code}") from None
            except (urllib.error.URLError, TimeoutError, OSError, UnicodeError) as error:
                if attempt < 2:
                    time.sleep(3 * (attempt + 1))
                    continue
                raise AcquisitionError(f"Publisher request failed: {type(error).__name__}") from None
        raise AcquisitionError("Publisher retry budget exhausted")


class VisibleText(HTMLParser):
    def __init__(self, body: bytes):
        super().__init__(convert_charrefs=True)
        self.parts = []
        self.hidden = 0
        self.feed(body.decode("utf-8-sig"))

    def handle_starttag(self, tag, attrs):
        if tag in ("script", "style"):
            self.hidden += 1

    def handle_endtag(self, tag):
        if tag in ("script", "style") and self.hidden:
            self.hidden -= 1

    def handle_data(self, data):
        if not self.hidden:
            self.parts.append(data)

    def text(self):
        return re.sub(r"\s+", " ", " ".join(self.parts)).strip()


class PublisherNode:
    def __init__(self, tag, attrs=None, parent=None):
        self.tag, self.attrs, self.parent = tag, dict(attrs or []), parent
        self.children = []

    def walk(self):
        yield self
        for child in self.children:
            if isinstance(child, PublisherNode):
                yield from child.walk()

    def text(self):
        parts = [child.text() if isinstance(child, PublisherNode) else child for child in self.children]
        return re.sub(r"\s+", " ", " ".join(parts)).strip()


class PublisherDirectory(HTMLParser):
    """Parse only observed publisher source-card metadata when Arabic tafsir is omitted from API lists."""
    VOID_TAGS = {"area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta", "param", "source", "track", "wbr"}

    def __init__(self, body: bytes):
        super().__init__(convert_charrefs=True)
        self.root = PublisherNode("root")
        self.stack = [self.root]
        self.feed(body.decode("utf-8-sig"))
        self.close()

    def handle_starttag(self, tag, attrs):
        node = PublisherNode(tag, attrs, self.stack[-1])
        self.stack[-1].children.append(node)
        if tag not in self.VOID_TAGS:
            self.stack.append(node)

    def handle_endtag(self, tag):
        for index in range(len(self.stack) - 1, 0, -1):
            if self.stack[index].tag == tag:
                del self.stack[index:]
                break

    def handle_data(self, data):
        self.stack[-1].children.append(data)

    @staticmethod
    def has_class(node, name):
        return name in node.attrs.get("class", "").split()

    def record(self, key: str, language: str, metadata_url: str = "https://quranenc.com/en/home"):
        # Arabic tafsir is intentionally absent from the translations-only API directory.
        # Its official, versioned card remains available in the publisher's Arabic directory.
        if metadata_url not in ("https://quranenc.com/en/home", "https://quranenc.com/ar/home"):
            raise AcquisitionError("Only observed official publisher directories are permitted")
        interface_language = urllib.parse.urlsplit(metadata_url).path.split("/")[1]
        cards = []
        for card in self.root.walk():
            if not self.has_class(card, "tab_card"):
                continue
            links = [node for node in card.walk() if node.tag == "a" and
                     node.attrs.get("href") == f"https://quranenc.com/{interface_language}/browse/{key}"]
            if links:
                cards.append(card)
        if len(cards) != 1:
            raise AcquisitionError("Official directory source card not uniquely identified")
        card = cards[0]
        ancestor = card.parent
        while ancestor is not None and "data-lang" not in ancestor.attrs:
            ancestor = ancestor.parent
        if ancestor is None or ancestor.attrs["data-lang"].split("|")[0] != language:
            raise AcquisitionError("Official directory source language does not match")
        bodies = [node for node in card.walk() if self.has_class(node, "tab_card_body")]
        headers = [node for node in card.walk() if self.has_class(node, "tab_card_header")]
        if len(bodies) != 1 or len(headers) != 1:
            raise AcquisitionError("Official directory metadata structure changed")
        titles = [node.text() for node in bodies[0].walk() if node.tag == "h2"]
        descriptions = [node.text() for node in bodies[0].walk() if node.tag == "small"]
        versions = re.findall(r"\b([0-9]{2}/[0-9]{2}/[0-9]{4})\s+-\s+V([0-9]+(?:\.[0-9]+){1,3})\b", headers[0].text())
        if len(titles) != 1 or not titles[0] or len(descriptions) != 1 or not descriptions[0] or len(versions) != 1:
            raise AcquisitionError("Official directory source title/version incomplete")
        return {"key": key, "language_iso_code": language, "title": titles[0], "description": descriptions[0],
                "version": versions[0][1], "publicationDate": versions[0][0],
                "metadataSource": metadata_url, "metadataFormat": "OFFICIAL_SOURCE_CARD"}


def strict_json(body: bytes):
    def pairs(rows):
        result = {}
        for key, value in rows:
            if key in result:
                raise AcquisitionError("Duplicate publisher JSON field")
            result[key] = value
        return result
    try:
        return json.loads(body.decode("utf-8-sig"), object_pairs_hook=pairs,
                          parse_constant=lambda value: (_ for _ in ()).throw(AcquisitionError("Invalid JSON number")))
    except (ValueError, UnicodeError) as error:
        raise AcquisitionError("Invalid publisher JSON") from error


def canonical_counts(metadata: Path):
    raw = metadata.read_bytes()
    if re.search(br"<!\s*(?:DOCTYPE|ENTITY)", raw, flags=re.I):
        raise AcquisitionError("External XML declarations are forbidden")
    try:
        surahs = ET.fromstring(raw).find("suras")
        if surahs is None:
            raise AcquisitionError("Missing source surahs")
        counts = [int(row.attrib["ayas"]) for row in surahs]
        numbers = [int(row.attrib["index"]) for row in surahs]
        if numbers != list(range(1, 115)) or sum(counts) != 6236 or any(c < 1 for c in counts):
            raise AcquisitionError("Non-canonical Quran metadata")
        return counts
    except (ET.ParseError, KeyError, ValueError) as error:
        raise AcquisitionError("Invalid Quran metadata") from error


def catalog_record(payload: bytes, key: str, language: str):
    root = strict_json(payload)
    rows = root.get("translations") if isinstance(root, dict) else None
    if not isinstance(rows, list):
        raise AcquisitionError("Translation list has no translations array")
    found = [row for row in rows if isinstance(row, dict) and row.get("key") == key]
    if len(found) != 1:
        raise AcquisitionError("Requested official translation is not uniquely available")
    row = found[0]
    if (row.get("language_iso_code") != language or
            not isinstance(row.get("title"), str) or not row["title"].strip() or
            not isinstance(row.get("description"), str) or not row["description"].strip() or
            not isinstance(row.get("version"), str) or
            not re.fullmatch(r"[0-9]+(?:\.[0-9]+){1,3}", row["version"])):
        raise AcquisitionError("Requested translation metadata is incomplete")
    return row


def publisher_number(value):
    if type(value) is int and value > 0:
        return value
    if isinstance(value, str) and re.fullmatch(r"[1-9][0-9]{0,2}", value):
        return int(value)
    raise AcquisitionError("Non-canonical source reference")


def validate_chapter(payload: bytes, surah: int, count: int, nullable_footnotes: bool = False):
    root = strict_json(payload)
    rows = root.get("result") if isinstance(root, dict) else None
    if not isinstance(rows, list) or len(rows) != count:
        raise AcquisitionError("Missing or extra source meanings")
    for index, row in enumerate(rows):
        if (not isinstance(row, dict) or publisher_number(row.get("sura")) != surah or
                publisher_number(row.get("aya")) != index + 1):
            raise AcquisitionError("Duplicated, reordered, or invalid source ayah reference")
        text, notes = row.get("translation"), row.get("footnotes")
        if (not isinstance(text, str) or not text.strip() or "footnotes" not in row or
                not (isinstance(notes, str) or nullable_footnotes and notes is None)):
            raise AcquisitionError("Missing meaning text or footnotes")
        if any(ord(c) < 32 and c not in "\n\r\t" for c in text + (notes or "")):
            raise AcquisitionError("Invalid control character in source text")
    return len(rows)


def json_write(path: Path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def diagnose(output: Path):
    """Read actual publisher responses to resolve empty/changed catalogs without inventing keys."""
    if output.exists() and any(output.iterdir()):
        raise AcquisitionError("Diagnostic output must be empty")
    output.mkdir(parents=True, exist_ok=True)
    fetcher = Fetcher()
    targets = {
        "catalog-all.json": "https://quranenc.com/api/v1/translations/list?localization=en",
        "catalog-ar-slash.json": "https://quranenc.com/api/v1/translations/list/ar/?localization=en",
        "catalog-en.json": "https://quranenc.com/api/v1/translations/list/en?localization=en",
        "languages.json": "https://quranenc.com/api/v1/translations/languages",
        "isocodes.json": "https://quranenc.com/api/v1/translations/isocodes",
        "arabic-mokhtasar-001.json": "https://quranenc.com/api/v1/translation/sura/arabic_mokhtasar/1",
        "english-rwwad-001.json": "https://quranenc.com/api/v1/translation/sura/english_rwwad/1",
        "arabic-mokhtasar-browse.html": "https://quranenc.com/ar/browse/arabic_mokhtasar/1",
        "arabic-directory.html": "https://quranenc.com/ar/home",
    }
    receipts = {}
    for filename, url in targets.items():
        try:
            body, receipt = fetcher.get(url)
            (output / filename).write_bytes(body)
            receipts[filename] = receipt
            if filename.endswith(".json"):
                value = strict_json(body)
                shape = {key: len(item) if isinstance(item, (list, dict)) else type(item).__name__
                         for key, item in value.items()} if isinstance(value, dict) else type(value).__name__
                print(f"Publisher diagnostic {filename}: {shape}", flush=True)
            else:
                print(f"Publisher diagnostic {filename}: {len(body)} original bytes", flush=True)
        except AcquisitionError as error:
            receipts[filename] = {"requestedUrl": url, "error": str(error)}
            print(f"Publisher diagnostic {filename}: {error}", flush=True)
        time.sleep(0.2)
    json_write(output / "diagnostic-receipt.json", receipts)


def acquire(output: Path, metadata: Path):
    if output.exists() and any(output.iterdir()):
        raise AcquisitionError("Output must be an empty directory; existing evidence is immutable")
    output.mkdir(parents=True, exist_ok=True)
    counts = canonical_counts(metadata)
    asset = output / "app/src/main/assets/meanings"
    evidence = output / "docs/source-evidence/meanings"
    evidence.mkdir(parents=True, exist_ok=True)
    asset.mkdir(parents=True, exist_ok=True)
    fetcher = Fetcher()
    receipts = {}

    def save(url: str, destination: Path):
        body, receipt = fetcher.get(url)
        destination.parent.mkdir(parents=True, exist_ok=True)
        destination.write_bytes(body)
        receipts[destination.relative_to(output).as_posix()] = receipt
        return body

    rights_url = "https://quranenc.com/en/home/api"
    rights = save(rights_url, evidence / "quranenc-api-and-permission.html")
    rights_text = VisibleText(rights).text()
    lowered = rights_text.lower()
    required = ("downloaded", "re-published", "no modification", "publisher", "version", "updating")
    if not all(term in lowered for term in required):
        raise AcquisitionError("Official republication terms changed; review saved original evidence")
    (evidence / "quranenc-permission-readable.txt").write_text(rights_text + "\n", encoding="utf-8")
    ar_edit = save(SOURCES["ar"]["editorialUrl"], evidence / "almokhtasar-editorial-team.html")
    ar_edit_text = VisibleText(ar_edit).text()
    if not all(term in ar_edit_text for term in ("اللجنة العلمية", "لجنة المراجعة", "مساعد", "الطيار")):
        raise AcquisitionError("Arabic publisher review committee evidence unavailable")
    en_edit = save(SOURCES["en"]["editorialUrl"], evidence / "quranenc-publisher-directory.html")
    en_edit_text = VisibleText(en_edit).text()
    if not all(term in en_edit_text for term in ("Rowwad Translation Center", "Translated by the team")):
        raise AcquisitionError("English publisher team evidence unavailable")

    manifest = {"schemaVersion": 1, "sourceUrl": "https://quranenc.com", "verseCount": 6236,
                "acquiredAt": datetime.now(timezone.utc).isoformat(), "translations": {}}
    for language, source in SOURCES.items():
        if language == "ar":
            url = "https://quranenc.com/ar/home"
            catalog = save(url, evidence / "catalog-ar-before.html")
            record = PublisherDirectory(catalog).record(source["key"], language, url)
        else:
            url = f"https://quranenc.com/api/v1/translations/list/{language}?localization=en"
            catalog = save(url, evidence / f"catalog-{language}-before.json")
            record = catalog_record(catalog, source["key"], language)
        if language == "ar" and not any(term in record["description"] for term in ("Tafsir", "تفسير")):
            raise AcquisitionError("Arabic publisher identity changed")
        if language == "en" and "Rowwad" not in record["description"] + record["title"]:
            raise AcquisitionError("English publisher identity changed")
        chapters, total = {}, 0
        for surah, count in enumerate(counts, 1):
            chapter_url = f"https://quranenc.com/api/v1/translation/sura/{source['key']}/{surah}"
            payload_file = f"{source['key']}/{surah:03}.json"
            body = save(chapter_url, asset / payload_file)
            # The observed original Arabic tafsir JSON explicitly uses null for absent notes.
            # Keep those bytes and that null value intact; never synthesize an empty footnote.
            total += validate_chapter(body, surah, count, nullable_footnotes=language == "ar")
            chapters[str(surah)] = {"url": chapter_url, "payloadFile": payload_file, "sha256": sha256(body),
                                    "ayahCount": count}
            time.sleep(0.2)
        if language == "ar":
            after = PublisherDirectory(save(url, evidence / "catalog-ar-after.html")).record(source["key"], language, url)
        else:
            after = catalog_record(save(url, evidence / f"catalog-{language}-after.json"), source["key"], language)
        if after != record or total != 6236:
            raise AcquisitionError("Publisher metadata changed during acquisition; retry as one complete version")
        manifest["translations"][language] = {
            "sourceKey": source["key"], "language": language, "title": record["title"],
            "publisher": source["publisher"], "contentVersion": record["version"],
            "description": record["description"], "publisherCatalogRecord": record,
            "sourceUrl": f"https://quranenc.com/{language}/browse/{source['key']}",
            "rightsUrl": rights_url, "editorialEvidenceUrl": source["editorialUrl"],
            "verificationStatus": "VERIFIED", "reviewScope": "ORIGINAL_PUBLISHER_CONTENT",
            "childReviewStatus": "NOT_CHILD_ADAPTED", "ageGuidance": "PARENT_GUIDED_GENERAL_SOURCE",
            "chapters": chapters,
        }
        print(f"Acquired {source['key']} v{record['version']}: 114 surahs, {total} unchanged meanings", flush=True)
    json_write(asset / "manifest.json", manifest)
    json_write(evidence / "acquisition-receipt.json", {
        "schemaVersion": 1, "acquiredAt": manifest["acquiredAt"], "canonicalMetadataSha256": sha256(metadata.read_bytes()),
        "manifestSha256": sha256((asset / "manifest.json").read_bytes()), "files": receipts,
        "editorialScope": "Original published source only. No QuranGarden child explanation was created or approved.",
        "rights": "Publisher permission with conditions, not Creative Commons. Preserve originals and version; show attribution; track updates.",
    })
    print("Original meanings and licensing/editorial evidence saved; no Android build or APK was requested.", flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", required=True, type=Path)
    parser.add_argument("--diagnose", action="store_true", help="Save bounded original publisher responses only")
    parser.add_argument("--quran-metadata", type=Path,
                        default=Path(__file__).resolve().parents[1] / "app/src/main/assets/quran/quran-data.xml")
    args = parser.parse_args()
    try:
        if args.diagnose:
            diagnose(args.output)
        else:
            acquire(args.output, args.quran_metadata)
    except AcquisitionError as error:
        print(f"Meaning acquisition blocked: {error}", flush=True)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
