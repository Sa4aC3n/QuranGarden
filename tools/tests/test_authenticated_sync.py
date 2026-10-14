"""Read-only preflight boundaries; these are local mocks, never live evidence."""
import base64
import json
from pathlib import Path
import sys
import unittest
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import verify_authenticated_sync as subject
from verify_supabase_http import PublicProject


def token(session):
    body = base64.urlsafe_b64encode(json.dumps({"session_id": session}).encode()).decode().rstrip("=")
    return "synthetic." + body + ".not-a-valid-signature"


class AuthenticatedSyncPreflightTests(unittest.TestCase):
    project = PublicProject("https://example.supabase.co", "sb_publishable_synthetic")
    parent = {"id": "synthetic-owner", "is_anonymous": False,
              "email_confirmed_at": "2026-10-14T00:00:00Z", "email": "DO_NOT_REPORT_EMAIL"}

    def test_repeated_session_rejected_before_network(self):
        with patch.object(subject, "session_get") as request:
            report = subject.verify_sessions(self.project, [token("same"), token("same")])
        request.assert_not_called()
        self.assertEqual("two_independent_sessions_required", report["error"])

    def test_two_verified_parent_sessions_read_metadata_only(self):
        with patch.object(subject, "session_get", side_effect=[self.parent, self.parent, None, None]) as request:
            report = subject.verify_sessions(self.project, [token("A"), token("B")])
        self.assertEqual("passed_read_only_preflight", report["status"])
        self.assertEqual(["/auth/v1/user", "/auth/v1/user", "/rest/v1/rpc/qg_remote_family",
                          "/rest/v1/rpc/qg_remote_family"], [call.args[2] for call in request.call_args_list])
        serialized = json.dumps(report)
        self.assertNotIn("DO_NOT_REPORT_EMAIL", serialized)
        self.assertNotIn("synthetic-owner", serialized)
        self.assertNotIn(token("A"), serialized)
        self.assertTrue(all(value == "NOT_RUN" for value in report["remaining"].values()))

    def test_different_parent_rejected_before_metadata(self):
        other = dict(self.parent, id="different-owner")
        with patch.object(subject, "session_get", side_effect=[self.parent, other]) as request:
            report = subject.verify_sessions(self.project, [token("A"), token("B")])
        self.assertEqual(2, request.call_count)
        self.assertEqual("same_parent_required", report["error"])

    def test_anonymous_or_unconfirmed_identity_rejected(self):
        for replacement in ({"is_anonymous": True}, {"email_confirmed_at": None}):
            with self.subTest(replacement=replacement):
                user = dict(self.parent, **replacement)
                with patch.object(subject, "session_get", side_effect=[user, self.parent]):
                    report = subject.verify_sessions(self.project, [token("A"), token("B")])
                self.assertEqual("confirmed_parent_identity_required", report["error"])

    def test_changed_remote_metadata_is_not_a_success(self):
        with patch.object(subject, "session_get", side_effect=[self.parent, self.parent,
                          {"family_id": "00000000-0000-4000-8000-000000000001"}, None]):
            report = subject.verify_sessions(self.project, [token("A"), token("B")])
        self.assertEqual("remote_metadata_changed_or_mismatch", report["error"])
        self.assertNotIn("00000000-0000-4000-8000-000000000001", json.dumps(report))

    def test_equal_but_invalid_metadata_does_not_pass(self):
        for family in ({}, {"family_id": "invalid"}, {"family_id": None}):
            with self.subTest(family=family):
                with patch.object(subject, "session_get", side_effect=[self.parent, self.parent,
                                  family, family]):
                    report = subject.verify_sessions(self.project, [token("A"), token("B")])
                self.assertEqual("invalid_remote_metadata_contract", report["error"])


if __name__ == "__main__":
    unittest.main()
