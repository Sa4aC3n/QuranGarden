"""Owner-report scope and tamper checks; never create religious text or approvals."""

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
import verify_content as content
import verify_internal_content as internal

PROJECT = Path(__file__).resolve().parents[2]


class OwnerContentApprovalTests(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        self.root = Path(self.directory.name)
        meanings = json.loads((PROJECT / internal.MEANING_RECEIPT).read_text())
        transport = json.loads((PROJECT / internal.ADDITIONAL_TRANSPORT).read_text())
        paths = (internal.EXPECTED_PAYLOADS | set(internal.PINS) | set(meanings["files"]) |
                 {internal.import_meanings.READABLE_PATH, "content/provenance.json"} |
                 {internal.ADDITIONAL_EVIDENCE_PREFIX + item["path"] for item in transport["files"]})
        for relative in paths:
            path = self.root / relative
            path.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(PROJECT / relative, path)
        self.ledger = json.loads((self.root / "content/provenance.json").read_text())
        self.original = deepcopy(self.ledger)
        self.receipt_path = self.root / content.OWNER_APPROVAL_RECEIPT
        self.receipt = json.loads(self.receipt_path.read_text())

    def save(self):
        (self.root / "content/provenance.json").write_text(json.dumps(self.ledger), encoding="utf-8")

    def approved(self):
        errors = []
        result = content.verified_owner_approvals(self.root, self.ledger["datasets"], errors)
        return result, errors

    def assert_blocked(self, expected=None):
        result, errors = self.approved()
        self.assertEqual(set(), result)
        self.assertTrue(errors)
        if expected:
            self.assertIn(expected, "\n".join(errors))

    def reseal_receipt(self, receipt=None):
        """Simulate a candidate code-pin change to exercise schema/scope checks."""
        body = (json.dumps(receipt or self.receipt, ensure_ascii=False) + "\n").encode()
        self.receipt_path.write_bytes(body)
        digest = hashlib.sha256(body).hexdigest()
        for row in self.ledger["datasets"]:
            if "approval" in row:
                row["approval"]["documentSha256"] = digest
        self.save()
        return patch.object(content, "OWNER_APPROVAL_RECEIPT_SHA256", digest)

    def test_actual_owner_report_accepts_only_four_originals_and_leaves_missing_library_blocked(self):
        before = self.receipt_path.read_bytes()
        with patch("urllib.request.OpenerDirector.open", side_effect=AssertionError("Network forbidden")):
            self.assertEqual((set(content.OWNER_APPROVAL_SOURCES), []), self.approved())
            self.assertEqual([], internal.verify(self.root))
            self.assertEqual(["reviewed-daily-purpose-cards: status must be VERIFIED (currently MISSING)"],
                             content.verify(self.root))
        self.assertEqual(before, self.receipt_path.read_bytes())
        self.assertEqual(462, sum(len(row["payloads"]) for row in self.receipt["datasets"]))
        self.assertEqual({"names": None, "approvedAt": None}, self.receipt["specialists"])
        self.assertTrue(self.receipt["recordedAt"].endswith("Z"))

    def test_cli_distinguishes_actual_owner_report_from_independent_expert_identification(self):
        result = subprocess.run([sys.executable, str(PROJECT / "tools/verify_internal_content.py"),
                                 "--root", str(self.root)], capture_output=True, text=True, check=False)
        self.assertEqual(0, result.returncode, result.stderr)
        report = json.loads(result.stdout)
        self.assertIs(report["human_editorial_approval"], True)
        self.assertEqual(content.OWNER_APPROVAL_BASIS, report["human_editorial_approval_basis"])
        self.assertEqual(content.OWNER_APPROVAL_RECEIPT_SHA256, report["owner_approval_receipt_sha256"])
        for key in ("specialist_identities_independently_verified", "child_adapted_lessons_available",
                    "why_cards_available", "recording_mp3_checksums_verified", "production_promotion_allowed"):
            self.assertIs(report[key], False)

    def test_modified_receipt_cannot_self_approve_by_redeclaring_its_hash_in_ledger(self):
        self.receipt_path.write_bytes(self.receipt_path.read_bytes() + b"\n")
        digest = hashlib.sha256(self.receipt_path.read_bytes()).hexdigest()
        for row in self.ledger["datasets"]:
            if "approval" in row:
                row["approval"]["documentSha256"] = digest
        self.save()
        self.assert_blocked("pinned owner approval receipt changed")

    def test_missing_receipt_is_blocked(self):
        self.receipt_path.unlink()
        self.assert_blocked("absent or unsafe")

    def test_receipt_symlink_cannot_borrow_unchanged_bytes(self):
        target = self.root / "unchanged-owner-report.json"
        self.receipt_path.rename(target)
        self.receipt_path.symlink_to(target)
        self.assert_blocked("symlinks are forbidden")

    def test_payload_symlink_is_rejected_even_with_matching_source_bytes(self):
        relative = self.receipt["datasets"][0]["payloads"][0]["path"]
        path = self.root / relative
        target = self.root / "unchanged-source-copy.json"
        path.rename(target)
        path.symlink_to(target)
        self.assert_blocked("symlinks are forbidden")

    def test_source_bytes_cannot_change_under_the_original_owner_report(self):
        path = self.root / self.receipt["datasets"][0]["payloads"][0]["path"]
        path.write_bytes(path.read_bytes() + b"\n")
        self.assert_blocked("owner-approved original payload changed")

    def test_resealing_tampered_payload_in_ledger_does_not_extend_approval(self):
        payload = self.ledger["datasets"][0]["payloads"][0]
        path = self.root / payload["path"]
        path.write_bytes(path.read_bytes() + b"\n")
        payload["sha256"] = hashlib.sha256(path.read_bytes()).hexdigest()
        self.save()
        self.assert_blocked("metadata or payload inventory changed")

    def test_rights_and_acquisition_evidence_are_pinned_together_with_source_bytes(self):
        for entry in self.receipt["evidence"]:
            with self.subTest(path=entry["path"]):
                path = self.root / entry["path"]
                before = path.read_bytes()
                path.write_bytes(before + b"\n")
                self.assert_blocked("rights or acquisition evidence changed")
                path.write_bytes(before)

    def test_changed_version_identity_reference_or_child_scope_cannot_inherit_report(self):
        for key, value in (("version", "new-unreviewed-version"), ("id", "new-source"),
                           ("source", {"name": "SYNTHETIC TEST ONLY", "reference": "https://example.invalid"}),
                           ("displayScope", {"childReviewStatus": "CHILD_ADAPTED"})):
            with self.subTest(key=key):
                self.ledger = deepcopy(self.original)
                self.ledger["datasets"][0][key] = value
                self.save()
                self.assert_blocked()

    def test_claimed_specialist_name_or_recorded_time_as_review_date_is_not_invented(self):
        for reviewer in ({"name": "SYNTHETIC TEST ONLY", "approvedAt": None},
                         {"name": None, "approvedAt": self.receipt["recordedAt"]}):
            with self.subTest(reviewer=reviewer):
                self.ledger = deepcopy(self.original)
                self.ledger["datasets"][0]["reviewer"] = reviewer
                self.save()
                self.assert_blocked("unknown specialist identity/date")

    def test_unknown_approval_branch_and_removed_or_partial_claims_are_blocked(self):
        for operation in ("basis", "missing", "pending", "partial"):
            with self.subTest(operation=operation):
                self.ledger = deepcopy(self.original)
                row = self.ledger["datasets"][0]
                if operation == "basis":
                    row["approval"]["basis"] = "SELF_DECLARED_VERIFIED"
                elif operation == "missing":
                    self.ledger["datasets"].pop(0)
                elif operation == "pending":
                    row["status"] = "PENDING_REVIEW"
                else:
                    row.pop("approval")
                self.save()
                self.assert_blocked()

    def test_new_library_cannot_masquerade_as_an_owner_approved_original(self):
        card = next(row for row in self.ledger["datasets"] if row["category"] == "daily_purpose_cards")
        card["approval"] = deepcopy(self.ledger["datasets"][0]["approval"])
        card["status"] = "VERIFIED"
        self.save()
        self.assert_blocked("new library source")
        self.assertTrue(internal.verify(self.root))

    def test_new_production_payload_still_requires_independent_content_admission(self):
        path = self.root / "app/src/release/assets/religious/unreviewed-card.json"
        path.parent.mkdir(parents=True)
        path.write_text('{"fixture":"SYNTHETIC SECULAR TEST ONLY"}')
        self.assertTrue(any("unregistered production content" in error for error in content.verify(self.root)))
        self.assertTrue(any("unregistered packaged content" in error for error in internal.verify(self.root)))

    def test_duplicate_fields_are_rejected_even_during_a_candidate_pin_update(self):
        body = self.receipt_path.read_bytes().replace(b'"schemaVersion": 1', b'"schemaVersion": 1, "schemaVersion": 1', 1)
        self.receipt_path.write_bytes(body)
        digest = hashlib.sha256(body).hexdigest()
        with patch.object(content, "OWNER_APPROVAL_RECEIPT_SHA256", digest):
            self.assert_blocked("invalid or unavailable")

    def test_receipt_cannot_invent_specialist_metadata_even_with_candidate_pin_change(self):
        for metadata in ({"names": ["SYNTHETIC TEST ONLY"], "approvedAt": None},
                         {"names": None, "approvedAt": self.receipt["recordedAt"]}):
            with self.subTest(metadata=metadata):
                receipt = deepcopy(self.receipt)
                receipt["specialists"] = metadata
                with self.reseal_receipt(receipt):
                    self.assert_blocked("unknown specialist metadata")

    def test_truncated_or_duplicated_source_inventory_is_not_a_valid_new_receipt(self):
        receipt = deepcopy(self.receipt)
        receipt["datasets"][0]["payloads"].pop()
        self.ledger["datasets"][0]["payloads"].pop()
        with self.reseal_receipt(receipt):
            self.assert_blocked("every original payload")
        self.ledger = deepcopy(self.original)
        receipt = deepcopy(self.receipt)
        receipt["datasets"][1]["payloads"][0] = deepcopy(receipt["datasets"][0]["payloads"][0])
        self.ledger["datasets"][1]["payloads"][0] = deepcopy(receipt["datasets"][0]["payloads"][0])
        with self.reseal_receipt(receipt):
            self.assert_blocked("unique production content")

    def test_receipt_recording_date_is_not_mislabeled_as_expert_review_date(self):
        receipt = deepcopy(self.receipt)
        receipt["recordedAt"] = "unknown"
        with self.reseal_receipt(receipt):
            self.assert_blocked("recording timestamp")


if __name__ == "__main__":
    unittest.main()
