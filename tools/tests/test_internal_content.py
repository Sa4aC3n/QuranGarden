"""Adversarial checks for the separate, read-only internal preview policy."""

from copy import deepcopy
import hashlib
import json
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import verify_content
import verify_internal_content as internal


PROJECT = Path(__file__).resolve().parents[2]


class InternalContentTests(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        self.root = Path(self.directory.name)
        receipt = json.loads((PROJECT / internal.MEANING_RECEIPT).read_text())
        additional = json.loads((PROJECT / internal.ADDITIONAL_TRANSPORT).read_text())
        paths = (internal.EXPECTED_PAYLOADS | set(internal.PINS) | set(receipt["files"]) |
                 {internal.import_meanings.READABLE_PATH, "content/provenance.json"} |
                 {internal.ADDITIONAL_EVIDENCE_PREFIX + entry["path"] for entry in additional["files"]})
        for relative in paths:
            destination = self.root / relative
            destination.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(PROJECT / relative, destination)
        self.ledger = json.loads((self.root / "content/provenance.json").read_text())
        # These adversarial tests deliberately retain the original pending
        # preview scenario. The actual owner's approved snapshot is exercised
        # separately in test_owner_content_approval.py, including receipt pins.
        for row in self.ledger["datasets"]:
            if row["id"] in internal.POLICY:
                row["status"] = "PENDING_REVIEW"
                row.pop("approval", None)
        self.save()

    def save(self, ledger=None):
        (self.root / "content/provenance.json").write_text(json.dumps(ledger or self.ledger), encoding="utf-8")

    def record(self, identifier):
        return next(row for row in self.ledger["datasets"] if row["id"] == identifier)

    def assert_blocked(self, expected=None):
        errors = internal.verify(self.root)
        self.assertTrue(errors)
        if expected is not None:
            self.assertIn(expected, "\n".join(errors))

    def reseal_payload(self, relative):
        for row in self.ledger["datasets"]:
            for payload in row["payloads"]:
                if payload["path"] == relative:
                    payload["sha256"] = hashlib.sha256((self.root / relative).read_bytes()).hexdigest()
        self.save()

    def test_actual_official_snapshot_passes_without_network_or_writes(self):
        before = (self.root / "content/provenance.json").read_bytes()
        with patch("urllib.request.OpenerDirector.open", side_effect=AssertionError("Network forbidden")):
            self.assertEqual([], internal.verify(self.root))
        self.assertEqual(before, (self.root / "content/provenance.json").read_bytes())
        self.assertEqual(462, len(internal.EXPECTED_PAYLOADS))
        self.assertTrue(verify_content.verify(self.root))

    def test_cli_explicitly_reports_preview_and_no_production_approval(self):
        result = subprocess.run([sys.executable, str(PROJECT / "tools/verify_internal_content.py"),
                                 "--root", str(self.root)], capture_output=True, text=True, check=False)
        self.assertEqual(0, result.returncode, result.stderr)
        report = json.loads(result.stdout)
        self.assertEqual("INTERNAL_PREVIEW_SOURCE_VERIFIED", report["status"])
        self.assertEqual([123, 54], report["audio_read_ids"])
        self.assertEqual(228, report["audio_timing_chapters"])
        self.assertEqual(244, report["transported_additional_source_files"])
        self.assertIs(report["recording_mp3_checksums_verified"], False)
        for key in ("human_editorial_approval", "child_adapted_lessons_available", "why_cards_available",
                    "production_promotion_allowed", "network_requested"):
            self.assertIs(report[key], False)

    def test_payload_corruption_is_rejected_even_while_local_review_pending(self):
        path = self.root / (internal.QURAN_PREFIX + "tanzil-uthmani.txt")
        path.write_bytes(path.read_bytes() + b"\n")
        self.assert_blocked("ledger SHA-256 mismatch")

    def test_resealed_tampered_quran_still_fails_independent_acquisition_receipt(self):
        relative = internal.QURAN_PREFIX + "tanzil-uthmani.txt"
        path = self.root / relative
        path.write_bytes(path.read_bytes() + b"\n")
        self.reseal_payload(relative)
        self.assert_blocked("Quran acquisition receipt mismatch")

    def test_resealed_audio_manifest_cannot_change_publisher_endpoint(self):
        relative = internal.AUDIO_PREFIX + "mp3quran-manifest.json"
        path = self.root / relative
        source = json.loads(path.read_text())
        source["chapters"]["1"]["url"] = "https://example.invalid/unknown.mp3"
        path.write_text(json.dumps(source), encoding="utf-8")
        self.reseal_payload(relative)
        self.assert_blocked("pinned source evidence changed")

    def test_resealed_meaning_response_cannot_replace_original_publisher_text(self):
        relative = internal.MEANING_PREFIX + "english_rwwad/001.json"
        path = self.root / relative
        source = json.loads(path.read_text(encoding="utf-8-sig"))
        source["result"][0]["translation"] = "SECULAR TEST FIXTURE: altered original response"
        path.write_text(json.dumps(source), encoding="utf-8")
        self.reseal_payload(relative)
        self.assert_blocked("Publisher response receipt mismatch")

    def test_pending_status_does_not_skip_rights(self):
        self.record("recitation-audio")["rights"]["status"] = "MISSING"
        self.save()
        self.assert_blocked("verified redistribution rights")

    def test_removed_app_distribution_use_is_rejected(self):
        self.record("quran-canonical-text")["rights"]["allowedUses"] = []
        self.save()
        self.assert_blocked("verified redistribution rights")

    def test_permission_evidence_tampering_is_rejected(self):
        path = self.root / internal.POLICY["recitation-audio"]["rights"]
        path.write_bytes(b"SECULAR TEST FIXTURE: replacement permission document")
        self.assert_blocked("pinned source evidence changed")

    def test_unknown_dataset_or_changed_category_is_rejected(self):
        for mutation in ("new_id", "new_category"):
            with self.subTest(mutation=mutation):
                ledger = deepcopy(self.ledger)
                if mutation == "new_id":
                    ledger["datasets"][0]["id"] = "unreviewed-new-source"
                else:
                    ledger["datasets"][0]["category"] = "unreviewed-child-lessons"
                self.save(ledger)
                self.assert_blocked()

    def test_extra_source_set_card_cannot_hide_outside_main_assets(self):
        path = self.root / "app/src/internal/assets/religious/unapproved-card.json"
        path.parent.mkdir(parents=True)
        path.write_text('{"fixture":"secular test only"}', encoding="utf-8")
        self.assert_blocked("unregistered packaged content")

    def test_secular_config_exception_is_exact_and_byte_pinned(self):
        path = self.root / internal.SYNC_CONFIG
        path.write_bytes(path.read_bytes() + b"\n")
        self.assert_blocked("pinned source evidence changed")

    def test_fake_reviewer_or_verified_status_does_not_approve_this_preview(self):
        for mutation in ("name", "date", "status"):
            with self.subTest(mutation=mutation):
                ledger = deepcopy(self.ledger)
                record = ledger["datasets"][0]
                if mutation == "status":
                    record["status"] = "VERIFIED"
                elif mutation == "name":
                    record["reviewer"]["name"] = "SYNTHETIC TEST ONLY"
                else:
                    record["reviewer"]["approvedAt"] = "2026-10-12T00:00:00Z"
                self.save(ledger)
                self.assert_blocked()

    def test_child_adaptation_or_populated_why_card_is_rejected(self):
        for mutation in ("adaptation", "card"):
            with self.subTest(mutation=mutation):
                ledger = deepcopy(self.ledger)
                if mutation == "adaptation":
                    ledger["datasets"][2]["displayScope"]["childReviewStatus"] = "UNREVIEWED_CHILD_ADAPTATION"
                else:
                    ledger["datasets"][3]["payloads"] = [{"path": "app/src/main/assets/why/test.json", "sha256": "0" * 64}]
                self.save(ledger)
                self.assert_blocked()

    def test_duplicate_json_fields_or_dataset_ids_are_rejected(self):
        path = self.root / "content/provenance.json"
        path.write_text('{"schemaVersion":1,"schemaVersion":1,"datasets":[]}', encoding="utf-8")
        self.assert_blocked()
        ledger = deepcopy(self.ledger)
        ledger["datasets"][1]["id"] = ledger["datasets"][0]["id"]
        self.save(ledger)
        self.assert_blocked("Duplicate provenance dataset")

    def test_payload_symlink_is_rejected_even_if_target_is_inside_project(self):
        relative = internal.QURAN_PREFIX + "tanzil-uthmani.txt"
        path = self.root / relative
        target = self.root / "unchanged-test-copy.txt"
        shutil.copyfile(path, target)
        path.unlink()
        path.symlink_to(target)
        self.assert_blocked("symlinks are forbidden")

    def test_internal_verification_cannot_close_the_production_gate(self):
        before = verify_content.verify(self.root)
        self.assertTrue(any("PENDING_REVIEW" in error for error in before))
        self.assertTrue(any("currently MISSING" in error for error in before))
        self.assertEqual([], internal.verify(self.root))
        self.assertEqual(before, verify_content.verify(self.root))
        self.assertIsNone(self.record("quran-canonical-text")["reviewer"]["name"])

    def test_additional_reader_cannot_gain_fake_human_approval_or_skip_rights(self):
        for mutation in ("status", "reviewer", "rights"):
            with self.subTest(mutation=mutation):
                ledger = deepcopy(self.ledger)
                record = next(row for row in ledger["datasets"] if row["id"] == "recitation-audio-sudais-54")
                if mutation == "status":
                    record["status"] = "VERIFIED"
                elif mutation == "reviewer":
                    record["reviewer"] = {"name": "SYNTHETIC TEST ONLY", "approvedAt": "2026-10-13T12:00:00Z"}
                else:
                    record["rights"]["allowedUses"] = []
                self.save(ledger)
                self.assert_blocked()

    def test_removed_additional_reader_or_read_id_swap_is_rejected(self):
        ledger = deepcopy(self.ledger)
        ledger["datasets"] = [row for row in ledger["datasets"] if row["id"] != "recitation-audio-sudais-54"]
        self.save(ledger)
        self.assert_blocked("four pinned official sources")
        ledger = deepcopy(self.ledger)
        record = next(row for row in ledger["datasets"] if row["id"] == "recitation-audio-sudais-54")
        record["version"] = "timed-read-112"
        self.save(ledger)
        self.assert_blocked("source category or version changed")

    def test_resealed_additional_runtime_timing_cannot_replace_original_source(self):
        relative = internal.ADDITIONAL_AUDIO_PREFIX + "timings/001.json"
        path = self.root / relative
        source = json.loads(path.read_text())
        source[0]["start_time"] += 1
        path.write_text(json.dumps(source), encoding="utf-8")
        self.reseal_payload(relative)
        self.assert_blocked("retain the exact acquired canonical source")

    def test_resealed_additional_manifest_cannot_reuse_another_readers_url(self):
        relative = internal.ADDITIONAL_MANIFEST
        path = self.root / relative
        source = json.loads(path.read_text())
        source["chapters"]["1"]["url"] = json.loads((self.root / (internal.AUDIO_PREFIX + "mp3quran-manifest.json"))
                                                   .read_text())["chapters"]["1"]["url"]
        path.write_text(json.dumps(source), encoding="utf-8")
        self.reseal_payload(relative)
        self.assert_blocked("pinned source evidence changed")

    def test_rejected_candidate_originals_are_still_byte_checked(self):
        relative = internal.ADDITIONAL_EVIDENCE_PREFIX + "candidates/read-112/audio/timings/009.json"
        path = self.root / relative
        path.write_bytes(path.read_bytes() + b"\n")
        self.assert_blocked("transported source bytes changed")

    def test_selected_original_timing_archive_is_independently_checked(self):
        relative = internal.ADDITIONAL_EVIDENCE_PREFIX + "candidates/read-54/audio/timings/002.json"
        path = self.root / relative
        path.write_bytes(path.read_bytes() + b"\n")
        self.assert_blocked("transported source bytes changed")

    def test_additional_transport_index_cannot_redeclare_changed_source_bytes(self):
        path = self.root / internal.ADDITIONAL_TRANSPORT
        source = json.loads(path.read_text())
        source["files"][0]["sha256"] = "0" * 64
        path.write_text(json.dumps(source), encoding="utf-8")
        self.assert_blocked("pinned source evidence changed")

    def test_additional_permission_is_pinned_separately_from_mishary(self):
        path = self.root / internal.ADDITIONAL_POLICY
        path.write_bytes(b"SYNTHETIC TEST ONLY replacement permission")
        self.assert_blocked("pinned source evidence changed")

    def test_unregistered_additional_evidence_and_packaged_rejected_candidate_are_rejected(self):
        path = self.root / (internal.ADDITIONAL_EVIDENCE_PREFIX + "unknown-source.json")
        path.write_text('{"fixture":"secular synthetic test only"}')
        self.assert_blocked("Unknown or missing additional reader source evidence")
        path.unlink()
        packaged = self.root / "app/src/main/assets/audio/readers/read-112/timings/001.json"
        packaged.parent.mkdir(parents=True)
        packaged.write_text('[{"fixture":"secular synthetic test only"}]')
        self.assert_blocked("unregistered packaged content")

    def test_additional_archived_source_symlink_is_rejected(self):
        path = self.root / (internal.ADDITIONAL_EVIDENCE_PREFIX + "candidates/read-54/audio/timings/001.json")
        target = self.root / "unchanged-additional-source-test-copy.json"
        shutil.copyfile(path, target)
        path.unlink()
        path.symlink_to(target)
        self.assert_blocked("symlinks are forbidden")

    def test_additional_original_candidate_rejection_cannot_be_erased(self):
        path = self.root / (internal.ADDITIONAL_EVIDENCE_PREFIX + "candidates/read-112/rejection.json")
        path.unlink()
        self.assert_blocked()


if __name__ == "__main__":
    unittest.main()
