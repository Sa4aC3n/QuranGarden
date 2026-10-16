"""Secular-only fixtures: no religious approval, source text, or real secrets."""

from copy import deepcopy
import hashlib
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import import_reviewed_cards as importer

PROJECT = Path(__file__).resolve().parents[2]


class ReviewedCardsImportTests(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        self.root = Path(self.directory.name)
        self.write("fixtures/rights.txt", b"SECULAR FIXTURE: no rights for app religious content")
        self.library = {"schemaVersion": 1, "contentVersion": "secular-fixture-v1", "importedAt": "2026-10-11T00:00:00Z",
                        "cards": [self.card()]}
        self.seal(self.library["cards"][0])

    def write(self, relative, body):
        path = self.root / relative
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(body)
        return path

    def card(self, identifier="secular-fixture-1"):
        return {"id": identifier, "type": "REFLECTION", "originalArabic": "SECULAR TEST ONLY",
                "englishTranslation": None, "sourceName": "Secular source fixture", "sourceReference": "fixture:not-religious",
                "sourceUrl": None, "childExplanationAr": "Secular test AR label", "childExplanationEn": "Secular test EN label",
                "ageBandMin": 4, "ageBandMax": 99, "practicalActionAr": "Secular test AR action", "practicalActionEn": "Secular test EN action",
                "verificationStatus": "VERIFIED", "contentVersion": "secular-fixture-v1", "uses": ["WHY", "CLOSING"],
                "ayahReferences": [], "hadithGrade": None, "hadithGradeAuthority": None,
                "rights": {"status": "VERIFIED", "documentPath": "fixtures/rights.txt",
                           "documentSha256": importer.sha256((self.root / "fixtures/rights.txt").read_bytes()),
                           "allowedUses": ["app_distribution"]},
                "reviewer": {"name": "SECULAR TEST FIXTURE REVIEWER", "approvedAt": "2026-10-10T00:00:00Z",
                             "documentPath": "fixtures/review.json", "documentSha256": "0" * 64, "contentSha256": "0" * 64}}

    def seal(self, card):
        """Creates synthetic attestations ONLY inside disposable test fixtures."""
        content_digest = importer.card_content_sha256(card)
        scopes = importer.REVIEW_SCOPES | ({"hadith_authenticity"} if card["type"] == "HADITH" else set())
        review = {"schemaVersion": 1, "decision": "VERIFIED",
                  "reviewer": {name: card["reviewer"][name] for name in ("name", "approvedAt")},
                  "contentSha256": content_digest, "scopes": sorted(scopes)}
        body = importer.canonical_body(review)
        self.write(card["reviewer"]["documentPath"], body)
        card["reviewer"].update(documentSha256=importer.sha256(body), contentSha256=content_digest)

    def validate(self, library=None, **kwargs):
        return importer.validate_bundle(self.root, importer.canonical_body(library or self.library), **kwargs)

    def test_supplied_secular_fixture_validates_read_only_without_network(self):
        before = {str(path.relative_to(self.root)): path.read_bytes() for path in self.root.rglob("*") if path.is_file()}
        with patch("urllib.request.OpenerDirector.open", side_effect=AssertionError("No network")):
            library, evidence, report = self.validate()
        self.assertEqual(self.library, library)
        self.assertEqual(2, len(evidence))
        self.assertFalse(report["generatedReligiousContent"])
        self.assertFalse(report["generatedHumanApproval"])
        self.assertFalse(report["productionAdmissionGranted"])
        self.assertEqual(before, {str(path.relative_to(self.root)): path.read_bytes() for path in self.root.rglob("*") if path.is_file()})

    def test_lesson_records_require_the_same_actual_editorial_and_rights_binding(self):
        card = self.library["cards"][0]
        card["uses"] = ["LESSON"]
        self.seal(card)
        library, _, report = self.validate()
        self.assertEqual(["LESSON"], library["cards"][0]["uses"])
        self.assertEqual(0, report["verifiedWhyCards"])
        self.assertFalse(report["meets365CardTarget"])
        card["childExplanationEn"] += " changed fixture"
        with self.assertRaisesRegex(importer.CardImportBlocked, "does not bind"):
            self.validate()

    def test_cli_defaults_to_dry_run_and_never_adds_android_assets(self):
        self.write("fixtures/input.json", importer.canonical_body(self.library))
        result = subprocess.run([sys.executable, str(PROJECT / "tools/import_reviewed_cards.py"), "--root", str(self.root),
                                 "--input", "fixtures/input.json"], capture_output=True, text=True, check=False)
        self.assertEqual(0, result.returncode, result.stderr)
        report = json.loads(result.stdout)
        self.assertTrue(report["dryRun"])
        self.assertFalse(report["staged"])
        self.assertFalse((self.root / "app").exists())
        self.assertFalse((self.root / "content").exists())

    def test_card_text_changes_invalidate_existing_review_binding(self):
        self.library["cards"][0]["childExplanationEn"] += " altered fixture"
        with self.assertRaisesRegex(importer.CardImportBlocked, "does not bind"):
            self.validate()

    def test_false_verified_without_named_review_or_rights_is_rejected(self):
        for owner, field, value in (("reviewer", "name", "pending"), ("rights", "status", "MISSING"),
                                    ("rights", "allowedUses", ["reference_only"])):
            library = deepcopy(self.library)
            library["cards"][0][owner][field] = value
            with self.subTest(field=field), self.assertRaises(importer.CardImportBlocked):
                self.validate(library)

    def test_every_unapproved_status_is_rejected(self):
        for status in ("DRAFT", "PENDING_REVIEW", "REJECTED", "MISSING"):
            library = deepcopy(self.library)
            library["cards"][0]["verificationStatus"] = status
            with self.subTest(status=status), self.assertRaisesRegex(importer.CardImportBlocked, "Only supplied VERIFIED"):
                self.validate(library)

    def test_reviews_require_all_scopes_and_matching_identity(self):
        card = self.library["cards"][0]
        original = json.loads((self.root / card["reviewer"]["documentPath"]).read_text())
        for mutation in ("scope", "identity", "decision"):
            review = deepcopy(original)
            if mutation == "scope":
                review["scopes"].remove("child_explanation")
            elif mutation == "identity":
                review["reviewer"]["name"] = "DIFFERENT SECULAR FIXTURE REVIEWER"
            else:
                review["decision"] = "PENDING_REVIEW"
            body = importer.canonical_body(review)
            self.write(card["reviewer"]["documentPath"], body)
            card["reviewer"]["documentSha256"] = importer.sha256(body)
            with self.subTest(mutation=mutation), self.assertRaisesRegex(importer.CardImportBlocked, "all required editorial scopes"):
                self.validate()

    def test_tampered_rights_or_review_bytes_are_rejected(self):
        for field in ("rights", "reviewer"):
            library = deepcopy(self.library)
            library["cards"][0][field]["documentSha256"] = "f" * 64
            with self.subTest(field=field), self.assertRaisesRegex(importer.CardImportBlocked, "digest mismatch"):
                self.validate(library)

    def test_invalid_age_language_and_placeholder_fields_fail(self):
        for field, value in (("ageBandMin", 10), ("ageBandMin", True), ("ageBandMax", 100),
                             ("childExplanationEn", ""), ("practicalActionAr", "todo"), ("sourceName", "unknown")):
            library = deepcopy(self.library)
            if field == "ageBandMin" and value == 10:
                library["cards"][0]["ageBandMax"] = 6
            library["cards"][0][field] = value
            with self.subTest(field=field), self.assertRaises(importer.CardImportBlocked):
                self.validate(library)

    def test_duplicate_ids_unknown_fields_and_versions_fail(self):
        for mutation in ("duplicate", "field", "version", "bool-schema"):
            library = deepcopy(self.library)
            if mutation == "duplicate":
                library["cards"].append(deepcopy(library["cards"][0]))
            elif mutation == "field":
                library["cards"][0]["unknown"] = "SECULAR FIXTURE ONLY"
            elif mutation == "version":
                library["cards"][0]["contentVersion"] = "different-fixture"
            else:
                library["schemaVersion"] = True
            with self.subTest(mutation=mutation), self.assertRaises(importer.CardImportBlocked):
                self.validate(library)

    def test_approval_date_timezone_and_import_order_are_required(self):
        for value in ("2026-10-10", "2099-01-01T00:00:00Z", "2026-10-11T01:00:00Z"):
            library = deepcopy(self.library)
            library["cards"][0]["reviewer"]["approvedAt"] = value
            self.seal(library["cards"][0])
            with self.subTest(value=value), self.assertRaises(importer.CardImportBlocked):
                self.validate(library)

    def test_year_release_target_is_not_satisfied_by_single_or_duplicate_card(self):
        with self.assertRaisesRegex(importer.CardImportBlocked, "365 unique"):
            self.validate(require_year_library=True)
        library = deepcopy(self.library)
        library["cards"] *= 365
        with self.assertRaisesRegex(importer.CardImportBlocked, "unique"):
            self.validate(library, require_year_library=True)

    def test_365_distinct_scoped_bilingual_records_satisfy_architecture_target(self):
        library = deepcopy(self.library)
        library["cards"] = []
        for number in range(365):
            card = self.card(f"secular-fixture-{number:03}")
            card["reviewer"]["documentPath"] = f"fixtures/reviews/{number:03}.json"
            self.seal(card)
            library["cards"].append(card)
        _, _, report = self.validate(library, require_year_library=True)
        self.assertEqual(365, report["verifiedWhyCards"])
        self.assertTrue(report["meets365CardTarget"])
        self.assertFalse(report["productionAdmissionGranted"])

    def test_year_target_cannot_substitute_individual_ages_for_eligible_whole_profile_bands(self):
        library = deepcopy(self.library)
        library["cards"] = []
        for number in range(365):
            card = self.card(f"secular-single-age-{number:03}")
            age = 4 + number % 96
            card["ageBandMin"] = age
            card["ageBandMax"] = age
            card["reviewer"]["documentPath"] = f"fixtures/single-age-reviews/{number:03}.json"
            self.seal(card)
            library["cards"].append(card)
        with self.assertRaisesRegex(importer.CardImportBlocked, "whole-band"):
            self.validate(library, require_year_library=True)

    def test_quran_source_text_must_match_canonical_bytes_without_paraphrase(self):
        card = self.library["cards"][0]
        card.update(type="QURAN", ayahReferences=[{"surah": 1, "ayah": 1}])
        self.seal(card)
        self.validate(canonical={(1, 1): "SECULAR TEST ONLY"})
        with self.assertRaisesRegex(importer.CardImportBlocked, "exactly match"):
            self.validate(canonical={(1, 1): "DIFFERENT SECULAR FIXTURE"})

    def test_child_meaning_and_vocabulary_require_real_canonical_references(self):
        card = self.library["cards"][0]
        card["uses"] = ["CHILD_MEANING", "VOCABULARY"]
        self.seal(card)
        with self.assertRaisesRegex(importer.CardImportBlocked, "canonical references"):
            self.validate(canonical={(1, 1): "SECULAR FIXTURE"})
        card["ayahReferences"] = [{"surah": 1, "ayah": 2}]
        self.seal(card)
        with self.assertRaisesRegex(importer.CardImportBlocked, "absent from"):
            self.validate(canonical={(1, 1): "SECULAR FIXTURE"})

    def test_hadith_requires_authenticity_grade_and_dedicated_review_scope(self):
        card = self.library["cards"][0]
        card.update(type="HADITH", hadithGrade="WEAK", hadithGradeAuthority="SECULAR FIXTURE AUTHORITY")
        self.seal(card)
        with self.assertRaisesRegex(importer.CardImportBlocked, "authenticity grade"):
            self.validate()
        card["hadithGrade"] = "SAHIH"
        self.seal(card)
        self.validate()
        review = json.loads((self.root / card["reviewer"]["documentPath"]).read_text())
        review["scopes"].remove("hadith_authenticity")
        body = importer.canonical_body(review)
        self.write(card["reviewer"]["documentPath"], body)
        card["reviewer"]["documentSha256"] = importer.sha256(body)
        with self.assertRaisesRegex(importer.CardImportBlocked, "all required editorial scopes"):
            self.validate()

    def test_traversal_and_symlink_evidence_fail_before_read(self):
        for path in ("../outside.txt", "/tmp/outside.txt", "fixtures/..\\outside.txt"):
            library = deepcopy(self.library)
            library["cards"][0]["rights"]["documentPath"] = path
            with self.subTest(path=path), self.assertRaises(importer.CardImportBlocked):
                self.validate(library)
        original = self.root / "fixtures/rights.txt"
        original.rename(self.root / "fixture-copy.txt")
        original.symlink_to(self.root / "fixture-copy.txt")
        with self.assertRaisesRegex(importer.CardImportBlocked, "symlinks"):
            self.validate()

    def test_atomic_publish_archives_exact_bytes_and_rejects_overwrite(self):
        library, evidence, report = self.validate()
        importer.publish_staging(self.root, "content/reviewed-staging/secular-fixture-v1", library, evidence, report)
        output = self.root / "content/reviewed-staging/secular-fixture-v1"
        self.assertEqual(library, json.loads((output / "library.json").read_text()))
        receipt = json.loads((output / "integrity-receipt.json").read_text())
        for relative, row in receipt["files"].items():
            self.assertEqual(row["sha256"], importer.sha256((output / relative).read_bytes()))
        self.assertFalse((self.root / "app").exists())
        with self.assertRaisesRegex(importer.CardImportBlocked, "already exists"):
            importer.publish_staging(self.root, "content/reviewed-staging/secular-fixture-v1", library, evidence, report)

    def test_publish_failure_exposes_no_partial_version_or_temp_directory(self):
        library, evidence, report = self.validate()
        with patch.object(importer.os, "rename", side_effect=OSError("synthetic interruption")):
            with self.assertRaises(OSError):
                importer.publish_staging(self.root, "content/reviewed-staging/secular-fixture-v1", library, evidence, report)
        self.assertEqual([], list((self.root / "content/reviewed-staging").iterdir()))

    def test_publish_cannot_write_app_assets_or_escape_staging(self):
        library, evidence, report = self.validate()
        for output in ("app/src/main/assets/why", "../outside", "content/reviewed-staging/../outside"):
            with self.subTest(output=output), self.assertRaises(importer.CardImportBlocked):
                importer.publish_staging(self.root, output, library, evidence, report)

    def test_duplicate_nonfinite_and_oversized_json_are_rejected(self):
        for body in (b'{"schemaVersion":1,"schemaVersion":1}', b'{"value":NaN}', b"x" * (importer.MAX_INPUT_BYTES + 1)):
            with self.subTest(length=len(body)), self.assertRaises(importer.CardImportBlocked):
                importer.validate_bundle(self.root, body)


    def test_android_text_contract_rejects_controls_and_utf16_overflow(self):
        for field, value in (
            ("childExplanationAr", "SECULAR\x00FIXTURE"),
            ("childExplanationEn", "SECULAR\x1bFIXTURE"),
            ("practicalActionAr", "SECULAR\x0bFIXTURE"),
            ("sourceName", "\U0001f331" * 121),
            ("childExplanationEn", "\U0001f331" * 2049),
        ):
            library = deepcopy(self.library)
            library["cards"][0][field] = value
            self.seal(library["cards"][0])
            with self.subTest(field=field, length=len(value)), self.assertRaises(importer.CardImportBlocked):
                self.validate(library)

    def test_android_text_contract_preserves_multiline_and_exact_utf16_boundary(self):
        card = self.library["cards"][0]
        card["childExplanationAr"] = "SECULAR\nFIXTURE\r\nWITH\tSPACING"
        card["childExplanationEn"] = "\U0001f331" * 2048
        self.seal(card)
        library, _, _ = self.validate()
        self.assertEqual(card["childExplanationAr"], library["cards"][0]["childExplanationAr"])
        self.assertEqual(card["childExplanationEn"], library["cards"][0]["childExplanationEn"])

    def test_text_rejects_unpaired_surrogates_without_rewriting(self):
        for value in ("SECULAR\ud800", "SECULAR\udfff"):
            with self.subTest(value=ascii(value)):
                self.assertFalse(importer.text(value))

    def test_evidence_read_enforces_limit_after_file_grows(self):
        evidence = self.write("fixtures/growing.txt", b"1234")
        original_stat = Path.stat
        size_checks = 0
        def grow_after_stat(path, *args, **kwargs):
            nonlocal size_checks
            result = original_stat(path, *args, **kwargs)
            if path == evidence and kwargs.get("follow_symlinks", True):
                size_checks += 1
                if size_checks == 2:
                    evidence.write_bytes(b"123456")
            return result
        with patch.object(Path, "stat", grow_after_stat):
            with self.assertRaisesRegex(importer.CardImportBlocked, "oversized"):
                importer.safe_read(self.root, "fixtures/growing.txt", maximum=4)


if __name__ == "__main__":
    unittest.main()
