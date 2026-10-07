"""Adversarial secular fixtures for immutable publisher import; no network or APK builds."""
import importlib.util
import json
from pathlib import Path
import tempfile
import unittest


SCRIPT = Path(__file__).resolve().parents[1] / "acquire_meanings.py"
SPEC = importlib.util.spec_from_file_location("acquire_meanings", SCRIPT)
IMPORTER = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(IMPORTER)


class MeaningAcquisitionTests(unittest.TestCase):
    def payload(self, rows):
        return json.dumps({"result": rows}, ensure_ascii=False).encode()

    def row(self, aya="1"):
        return {"sura": "1", "aya": aya, "translation": "  Secular fixture route.\n", "footnotes": "Footnote fixture."}

    def test_exact_complete_keys_are_accepted_without_text_rewriting(self):
        rows = [self.row("1"), self.row("2")]
        body = self.payload(rows)
        self.assertEqual(2, IMPORTER.validate_chapter(body, 1, 2))
        self.assertEqual("  Secular fixture route.\n", IMPORTER.strict_json(body)["result"][0]["translation"])

    def test_missing_extra_duplicate_and_reordered_keys_are_rejected(self):
        for rows in ([self.row("1")], [self.row("1"), self.row("2"), self.row("3")],
                     [self.row("1"), self.row("1")], [self.row("2"), self.row("1")]):
            with self.subTest(rows=rows), self.assertRaises(IMPORTER.AcquisitionError):
                IMPORTER.validate_chapter(self.payload(rows), 1, 2)

    def test_footnotes_are_required_and_no_empty_meanings_are_accepted(self):
        for mutation in (lambda row: row.pop("footnotes"), lambda row: row.update(translation=" "),
                         lambda row: row.update(translation=None), lambda row: row.update(translation="Secular\x00")):
            row = self.row()
            mutation(row)
            with self.assertRaises(IMPORTER.AcquisitionError):
                IMPORTER.validate_chapter(self.payload([row]), 1, 1)

    def test_numeric_aliases_float_bool_and_foreign_surah_are_rejected(self):
        for bad in ("01", "١", "1.0", 1.0, True, "-1", 0, None):
            with self.subTest(bad=bad), self.assertRaises(IMPORTER.AcquisitionError):
                IMPORTER.validate_chapter(self.payload([self.row(bad)]), 1, 1)
        row = self.row()
        row["sura"] = "2"
        with self.assertRaises(IMPORTER.AcquisitionError):
            IMPORTER.validate_chapter(self.payload([row]), 1, 1)

    def test_duplicate_json_fields_and_nonstandard_numbers_are_rejected(self):
        for payload in (b'{"result": [], "result": []}', b'{"result": NaN}', b'{"result": []} trailing'):
            with self.assertRaises(IMPORTER.AcquisitionError):
                IMPORTER.strict_json(payload)

    def test_publisher_transport_is_https_allowlisted_without_credentials(self):
        self.assertEqual("https://quranenc.com/api/v1/translations/list/ar", IMPORTER.validate_url(
            "https://quranenc.com/api/v1/translations/list/ar"))
        for url in ("http://quranenc.com/file", "https://quranenc.com.evil.test/file",
                    "https://user:pass@quranenc.com/file", "https://quranenc.com:8443/file", "https://quranenc.com/file#part"):
            with self.subTest(url=url), self.assertRaises(IMPORTER.AcquisitionError):
                IMPORTER.validate_url(url)

    def test_official_translation_metadata_must_be_unique_versioned_and_same_language(self):
        row = {"key": "english_rwwad", "language_iso_code": "en", "title": "Secular fixture title",
               "description": "Secular fixture publisher", "version": "1.0.19"}
        valid = json.dumps({"translations": [row]}).encode()
        self.assertEqual("1.0.19", IMPORTER.catalog_record(valid, "english_rwwad", "en")["version"])
        for rows in ([row, row], [], [{**row, "language_iso_code": "ar"}], [{**row, "version": "unversioned"}]):
            with self.assertRaises(IMPORTER.AcquisitionError):
                IMPORTER.catalog_record(json.dumps({"translations": rows}).encode(), "english_rwwad", "en")

    def test_external_xml_entities_are_rejected_before_canonical_parse(self):
        with tempfile.TemporaryDirectory() as directory:
            file = Path(directory) / "fixture.xml"
            file.write_bytes(b'<!DOCTYPE quran [<!ENTITY x SYSTEM "file:///tmp/private">]><quran/>')
            with self.assertRaises(IMPORTER.AcquisitionError):
                IMPORTER.canonical_counts(file)


if __name__ == "__main__":
    unittest.main()
