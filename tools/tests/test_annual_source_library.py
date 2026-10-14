"""Annual reading admission: exact sources, no new religious text or review claims."""
import hashlib
import json
from pathlib import Path
import re
import sys
import unittest
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import build_annual_source_library as subject


class AnnualSourceLibraryTests(unittest.TestCase):
    root = Path(__file__).resolve().parents[2]

    @classmethod
    def setUpClass(cls):
        cls.outputs = subject.build(cls.root)

    def test_full_year_has_unique_references_and_exact_original_text_hashes(self):
        index = json.loads(self.outputs[subject.INDEX])
        rows = index["cards"]
        self.assertEqual(365, len(rows))
        self.assertEqual(365, len({(r["surah"], r["ayah"]) for r in rows}))
        originals = {}
        for line in (self.root / subject.QURAN).read_bytes().decode("utf-8-sig").splitlines():
            if line and not line.startswith("#"):
                s, a, text = line.split("|", 2)
                originals[int(s), int(a)] = text
        for row in rows:
            exact = originals[row["surah"], row["ayah"]].encode("utf-8")
            self.assertEqual(hashlib.sha256(exact).hexdigest(), row["originalArabicSha256"])
        self.assertNotIn("originalArabic", rows[0])

    def test_compiled_chunks_round_trip_without_jvm_constant_overflow_or_changed_bytes(self):
        source = self.outputs[subject.REGISTRATION].decode("utf-8")
        chunk_section = source.split("val INDEX_JSON: String = listOf(\n", 1)[1].split(
            '    ).joinToString("")', 1)[0]
        chunks = [json.loads(line.strip().removesuffix(",")) for line in chunk_section.splitlines()]
        self.assertTrue(all(len(c.encode("utf-8")) < 60000 for c in chunks))
        self.assertEqual(self.outputs[subject.INDEX], "".join(chunks).encode("utf-8"))
        expected = json.loads(self.outputs[subject.INDEX])["cards"]
        refs = [(int(s), int(a)) for s, a in re.findall(r"AyahKey\((\d+), (\d+)\)", source)]
        self.assertEqual([(r["surah"], r["ayah"]) for r in expected], refs)

    def test_owner_approval_does_not_become_fabricated_child_editorial_review(self):
        audit = json.loads(self.outputs[subject.MANIFEST])
        self.assertFalse(audit["ageOrContextSuitabilityAssessed"])
        self.assertEqual(0, audit["humanReviewedChildCardsCreated"])
        self.assertFalse(audit["generatedReligiousWording"])
        self.assertEqual("EXACT_ORIGINAL_SOURCES_ONLY_NOT_REVIEW_OF_NEW_SELECTION",
                         audit["sourceApproval"]["scope"])
        self.assertTrue(all(r["documentPath"] != audit["sourceApproval"]["documentPath"]
                            for r in audit["rights"]))

    def test_changed_original_source_is_rejected_before_generating_registration(self):
        original_read = subject.verify_content.owner_approval_read
        def changed(root, relative):
            body = original_read(root, relative)
            return body + b" " if relative == subject.QURAN else body
        with patch.object(subject.verify_content, "owner_approval_read", side_effect=changed):
            with self.assertRaises(ValueError):
                subject.build(self.root)

    def test_source_bounds_do_not_truncate_or_conflate_missing_and_empty_notes(self):
        valid = {"translation": " unchanged \n", "footnotes": None}
        self.assertTrue(subject.suitable_bounds("text", valid, dict(valid, footnotes="")))
        self.assertFalse(subject.suitable_bounds("text", valid, dict(valid, translation="a" * 4097)))
        self.assertFalse(subject.suitable_bounds("text", valid, dict(valid, footnotes="x" * 16385)))
        self.assertIsNone(subject.row_hash(None))
        self.assertEqual(hashlib.sha256(b"").hexdigest(), subject.row_hash(""))
        self.assertNotEqual(subject.row_hash("word"), subject.row_hash(" word "))


if __name__ == "__main__":
    unittest.main()
