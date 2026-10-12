"""Anonymous hosted verification fixtures; no external network or real accounts."""

from collections import deque
from contextlib import redirect_stderr, redirect_stdout
import io
import json
from pathlib import Path
import ssl
import sys
import tempfile
import unittest
from unittest.mock import patch
import urllib.error
import urllib.request

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import verify_supabase_http as hosted


PUBLIC_CONFIG = {
    "url": "https://testproject.supabase.co",
    "publishableKey": "sb_publishable_synthetic_public_1234567890",
}
AUTH_SETTINGS = {
    "external": {"email": True, "anonymous_users": False, "google": False},
    "disable_signup": False,
    "mailer_autoconfirm": False,
    "phone_autoconfirm": False,
}


class Response:
    def __init__(self, status, value=None, *, raw=None):
        self.status = status
        self.raw = json.dumps(value).encode("utf-8") if raw is None else raw
        self.read_sizes = []
        self.closed = False

    def getcode(self):
        return self.status

    def read(self, size):
        self.read_sizes.append(size)
        return self.raw[:size]

    def close(self):
        self.closed = True


class Opener:
    def __init__(self, responses):
        self.responses = deque(responses)
        self.calls = []

    def open(self, request, *, timeout):
        self.calls.append((request, timeout))
        response = self.responses.popleft()
        if isinstance(response, Exception):
            raise response
        return response


def passing_responses():
    return [Response(200, AUTH_SETTINGS),
            *[Response(401, {"code": "42501", "message": "Synthetic denial"}) for _ in range(4)],
            Response(406, {"code": "PGRST106", "message": "Synthetic schema rejection"})]


class SupabasePublicChecksTests(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name)
        self.config_path = self.root / hosted.CONFIG_PATH
        self.config_path.parent.mkdir(parents=True)
        self.write_config(PUBLIC_CONFIG)

    def write_config(self, value):
        self.config_path.write_text(json.dumps(value), encoding="utf-8")

    def report_for(self, responses):
        opener = Opener(responses)
        return hosted.verify(self.root, opener=opener), opener

    def test_happy_hosted_boundaries_report_only_safe_fields(self):
        report, opener = self.report_for(passing_responses())
        self.assertEqual("passed", report["status"])
        self.assertEqual(6, report["checksPassed"])
        self.assertEqual(6, report["checksTotal"])
        self.assertFalse(report["authenticatedChecksPerformed"])
        self.assertEqual({"emailEnabled": True, "anonymousUsersEnabled": False,
                          "signUpDisabled": False, "emailAutoConfirm": False,
                          "phoneAutoConfirm": False}, report["checks"][0]["authFlags"])
        serialized = json.dumps(report)
        self.assertNotIn(PUBLIC_CONFIG["publishableKey"], serialized)
        self.assertNotIn("Synthetic denial", serialized)
        self.assertEqual(6, len(opener.calls))

    def test_requests_never_sign_up_authenticate_or_send_parent_credentials(self):
        report, opener = self.report_for(passing_responses())
        self.assertEqual("passed", report["status"])
        self.assertEqual(["GET", "POST", "POST", "POST", "POST", "GET"],
                         [request.method for request, _ in opener.calls])
        for request, timeout in opener.calls:
            self.assertLessEqual(timeout, 15)
            headers = dict((name.lower(), value) for name, value in request.header_items())
            self.assertEqual(PUBLIC_CONFIG["publishableKey"], headers["apikey"])
            self.assertNotIn("authorization", headers)
            self.assertNotIn("cookie", headers)
            self.assertTrue(request.full_url.startswith(PUBLIC_CONFIG["url"] + "/"))
            self.assertNotIn("/signup", request.full_url)
            self.assertNotIn("/token", request.full_url)
            if request.data:
                self.assertNotIn("email", json.loads(request.data))
                self.assertNotIn("password", json.loads(request.data))
        write = json.loads(opener.calls[3][0].data)
        self.assertEqual(hosted.SYNTHETIC_FAMILY_ID, write["p_family_id"])
        self.assertEqual(9223372036854775807, write["p_expected_revision"])
        self.assertEqual(64, len(bytes.fromhex(write["p_payload"][2:])))
        self.assertEqual({"p_family_id": hosted.SYNTHETIC_FAMILY_ID},
                         json.loads(opener.calls[4][0].data))
        private_request = opener.calls[-1][0]
        self.assertEqual("qg_private", private_request.get_header("Accept-profile"))
        self.assertTrue(private_request.full_url.endswith("?select=owner_id&limit=0"))

    def test_malicious_origins_cannot_receive_a_key(self):
        invalid = ["http://testproject.supabase.co", "https://supabase.co",
                   "https://testproject.supabase.co.evil.invalid", "https://sub.testproject.supabase.co",
                   "https://parent@testproject.supabase.co", "https://testproject.supabase.co:443",
                   "https://testproject.supabase.co/path", "https://testproject.supabase.co?token=secret",
                   "https://testproject.supabase.co#secret", " https://testproject.supabase.co",
                   "https://TESTPROJECT.supabase.co", "https://testproject.supabase.co\n",
                   "https://testproject.supabase.co\\@evil.invalid", "https://127.0.0.1"]
        for url in invalid:
            with self.subTest(url=url):
                self.write_config({**PUBLIC_CONFIG, "url": url})
                report, opener = self.report_for([])
                self.assertEqual("invalid_public_configuration", report["configurationError"])
                self.assertEqual([], opener.calls)

    def test_secret_legacy_short_and_injected_keys_are_refused(self):
        invalid = ["sb_secret_synthetic_secret_1234567890", "eyJ.legacy.anon",
                   "service_role", "sb_publishable_short", PUBLIC_CONFIG["publishableKey"] + "\n",
                   "sb_publishable_" + "a" * 513, 123, True, None]
        for key in invalid:
            with self.subTest(key=key):
                self.write_config({**PUBLIC_CONFIG, "publishableKey": key})
                report, opener = self.report_for([])
                self.assertEqual("invalid_public_configuration", report["configurationError"])
                self.assertEqual([], opener.calls)
                self.assertNotIn(str(key), json.dumps(report))

    def test_config_does_not_accept_extra_credentials_or_wrong_types(self):
        invalid = [[], None, {**PUBLIC_CONFIG, "service_role": "synthetic_secret"},
                   {**PUBLIC_CONFIG, "url": True}, {"url": PUBLIC_CONFIG["url"]}]
        for value in invalid:
            with self.subTest(value=value):
                self.write_config(value)
                report, opener = self.report_for([])
                self.assertEqual("invalid_public_configuration", report["configurationError"])
                self.assertEqual([], opener.calls)

    def test_duplicate_configuration_fields_and_oversized_files_are_refused(self):
        for raw in [b'{"url":"https://testproject.supabase.co","url":"https://evil.invalid","publishableKey":"sb_publishable_synthetic_1234567890"}',
                    b" " * (hosted.MAX_CONFIG_BYTES + 1), b"\xff", b'{"url":NaN}']:
            with self.subTest(raw_length=len(raw)):
                self.config_path.write_bytes(raw)
                report, opener = self.report_for([])
                self.assertEqual("invalid_public_configuration", report["configurationError"])
                self.assertEqual([], opener.calls)

    def test_missing_configuration_produces_no_network_calls(self):
        self.config_path.unlink()
        report, opener = self.report_for([])
        self.assertEqual("public_configuration_unavailable", report["configurationError"])
        self.assertEqual([], opener.calls)
        self.assertEqual("failed", report["status"])

    def test_symlink_configuration_is_not_read(self):
        self.config_path.unlink()
        target = self.root / "unrelated-secret.json"
        target.write_text('"synthetic_secret_value"', encoding="utf-8")
        self.config_path.symlink_to(target)
        report, opener = self.report_for([])
        self.assertEqual("invalid_public_configuration", report["configurationError"])
        self.assertEqual([], opener.calls)
        self.assertNotIn("synthetic_secret_value", json.dumps(report))

    def test_android_compatible_trailing_slash_and_key_bounds_are_accepted(self):
        for suffix in ["a" * 12, "a" * 512]:
            with self.subTest(suffix_length=len(suffix)):
                self.write_config({"url": PUBLIC_CONFIG["url"] + "/",
                                   "publishableKey": "sb_publishable_" + suffix})
                project = hosted.read_project(self.root)
                self.assertEqual(PUBLIC_CONFIG["url"], project.origin)
                self.assertNotIn(suffix, repr(project))

    def test_production_transport_uses_verified_tls_and_no_redirects(self):
        opener = hosted.public_opener()
        redirects = [handler for handler in opener.handlers
                     if isinstance(handler, urllib.request.HTTPRedirectHandler)]
        self.assertEqual(1, len(redirects))
        self.assertIsInstance(redirects[0], hosted.NoRedirects)
        request = urllib.request.Request(PUBLIC_CONFIG["url"])
        self.assertIsNone(redirects[0].redirect_request(request, None, 302, "synthetic", {}, "https://evil.invalid"))
        https = next(handler for handler in opener.handlers if isinstance(handler, urllib.request.HTTPSHandler))
        self.assertTrue(https._context.check_hostname)
        self.assertEqual(ssl.CERT_REQUIRED, https._context.verify_mode)

    def test_redirect_response_is_rejected_without_reading_or_following(self):
        responses = passing_responses()
        redirected = Response(302, {"message": PUBLIC_CONFIG["publishableKey"]})
        responses[1] = redirected
        report, opener = self.report_for(responses)
        check = report["checks"][1]
        self.assertEqual("redirect_refused", check["error"])
        self.assertEqual(302, check["httpStatus"])
        self.assertEqual([], redirected.read_sizes)
        self.assertTrue(redirected.closed)
        self.assertEqual(6, len(opener.calls))
        self.assertNotIn(PUBLIC_CONFIG["publishableKey"], json.dumps(report))

    def test_http_error_json_is_checked_and_response_closed(self):
        responses = passing_responses()
        body = io.BytesIO(b'{"code":"42501","message":"synthetic denied"}')
        error = urllib.error.HTTPError("https://testproject.supabase.co/rest/v1/rpc/qg_read_snapshot",
                                      403, "synthetic", {}, body)
        responses[1] = error
        report, _ = self.report_for(responses)
        self.assertEqual("passed", report["status"])
        self.assertEqual(403, report["checks"][1]["httpStatus"])
        self.assertTrue(body.closed)

    def test_unexpected_anonymous_success_never_counts_as_rejection(self):
        for index in range(1, 5):
            with self.subTest(rpc_index=index):
                responses = passing_responses()
                responses[index] = Response(200, {"deleted": True, "revision": "1"})
                report, _ = self.report_for(responses)
                self.assertEqual("failed", report["status"])
                self.assertFalse(report["checks"][index]["passed"])
                self.assertEqual("anonymous_rpc_rejection_not_confirmed", report["checks"][index]["error"])

    def test_not_found_rejection_explicitly_leaves_authenticated_availability_unproven(self):
        responses = passing_responses()
        responses[1] = Response(404, {"code": "PGRST202", "message": "synthetic missing RPC"})
        report, _ = self.report_for(responses)
        self.assertEqual("passed", report["status"])
        self.assertFalse(report["checks"][1]["authenticatedAvailabilityConfirmed"])
        self.assertTrue(any("404" in limitation for limitation in report["limitations"]))

    def test_private_schema_requires_both_406_and_pgrst106(self):
        for status, code in [(200, "PGRST106"), (403, "42501"), (404, "PGRST106"), (406, "PGRST205")]:
            with self.subTest(status=status, code=code):
                responses = passing_responses()
                responses[-1] = Response(status, {"code": code})
                report, _ = self.report_for(responses)
                self.assertEqual("failed", report["status"])
                self.assertEqual("private_schema_boundary_not_confirmed", report["checks"][-1]["error"])

    def test_response_bound_stops_oversized_auth_or_error_payload(self):
        for index in [0, 1, 5]:
            with self.subTest(index=index):
                responses = passing_responses()
                oversized = Response(responses[index].status, raw=b" " * (hosted.MAX_RESPONSE_BYTES + 2))
                responses[index] = oversized
                report, _ = self.report_for(responses)
                self.assertEqual("response_limit_exceeded", report["checks"][index]["error"])
                self.assertEqual([hosted.MAX_RESPONSE_BYTES + 1], oversized.read_sizes)
                self.assertTrue(oversized.closed)

    def test_response_at_exact_bound_can_be_valid_json(self):
        raw = b'{"code":"42501"}'
        responses = passing_responses()
        responses[1] = Response(401, raw=raw + b" " * (hosted.MAX_RESPONSE_BYTES - len(raw)))
        report, _ = self.report_for(responses)
        self.assertEqual("passed", report["status"])

    def test_non_object_invalid_utf8_duplicate_and_nan_responses_are_rejected(self):
        for raw in [b"null", b"[]", b'"synthetic"', b"\xff", b'{"code":"42501","code":"PGRST106"}',
                    b'{"code":NaN}', b"<html>synthetic gateway</html>"]:
            with self.subTest(raw=raw):
                responses = passing_responses()
                responses[1] = Response(401, raw=raw)
                report, _ = self.report_for(responses)
                self.assertEqual("invalid_json_response", report["checks"][1]["error"])

    def test_error_code_cannot_export_arbitrary_server_text_or_a_key(self):
        for code in [PUBLIC_CONFIG["publishableKey"], "parent@example.invalid", "42501\nsecret", [], 42501, "A" * 33]:
            with self.subTest(code=code):
                responses = passing_responses()
                responses[1] = Response(401, {"code": code, "message": "synthetic_private_message"})
                report, _ = self.report_for(responses)
                self.assertEqual("invalid_error_contract", report["checks"][1]["error"])
                self.assertIsNone(report["checks"][1]["code"])
                self.assertNotIn("synthetic_private_message", json.dumps(report))
                self.assertNotIn(PUBLIC_CONFIG["publishableKey"], json.dumps(report))

    def test_known_auth_flags_are_typed_and_do_not_export_unknown_values(self):
        for value in [{"external": {"email": "true"}}, {"external": True},
                      {"external": {"email": True}, "mailer_autoconfirm": "false"},
                      {"external": {"email": True, "anonymous_users": 0}}]:
            with self.subTest(value=value):
                responses = passing_responses()
                responses[0] = Response(200, value)
                report, _ = self.report_for(responses)
                self.assertEqual("invalid_auth_settings_contract", report["checks"][0]["error"])
        responses = passing_responses()
        responses[0] = Response(200, {**AUTH_SETTINGS, "untrusted_private_data": "synthetic_private_message"})
        report, _ = self.report_for(responses)
        self.assertEqual("passed", report["status"])
        self.assertNotIn("synthetic_private_message", json.dumps(report))

    def test_network_failures_are_sanitized_and_never_retried(self):
        failures = [urllib.error.URLError(PUBLIC_CONFIG["publishableKey"])] * 6
        report, opener = self.report_for(failures)
        self.assertEqual("failed", report["status"])
        self.assertEqual(6, len(opener.calls))
        self.assertEqual(0, report["checksPassed"])
        self.assertTrue(all(check["error"] == "network_request_failed" for check in report["checks"]))
        self.assertNotIn(PUBLIC_CONFIG["publishableKey"], json.dumps(report))

    def test_response_close_failure_is_sanitized_in_report_and_cli(self):
        distinctive_error = "synthetic_close_detail_" + PUBLIC_CONFIG["publishableKey"]

        class FailingCloseResponse(Response):
            def close(self):
                super().close()
                raise OSError(distinctive_error)

        responses = passing_responses()
        response = FailingCloseResponse(401, {"code": "42501"})
        responses[1] = response
        opener = Opener(responses)
        output = self.root / "reports" / "hosted.json"
        stdout, stderr = io.StringIO(), io.StringIO()
        with patch.object(hosted, "public_opener", return_value=opener), redirect_stdout(stdout), redirect_stderr(stderr):
            result = hosted.main(["--root", str(self.root), "--output", str(output)])
        self.assertEqual(1, result)
        report = json.loads(output.read_text())
        self.assertEqual("network_request_failed", report["checks"][1]["error"])
        self.assertEqual(401, report["checks"][1]["httpStatus"])
        self.assertTrue(response.closed)
        self.assertEqual(6, len(opener.calls))
        combined_output = output.read_text() + stdout.getvalue() + stderr.getvalue()
        self.assertNotIn(distinctive_error, combined_output)
        self.assertNotIn(PUBLIC_CONFIG["publishableKey"], combined_output)
        self.assertNotIn("Traceback", combined_output)

    def test_unexpected_auth_status_and_rate_limit_are_not_success(self):
        responses = passing_responses()
        responses[0] = Response(401, {"code": "42501"})
        responses[1] = Response(429, {"code": "429"})
        report, _ = self.report_for(responses)
        self.assertEqual("unexpected_auth_status", report["checks"][0]["error"])
        self.assertEqual("anonymous_rpc_rejection_not_confirmed", report["checks"][1]["error"])

    def test_failed_cli_writes_sanitized_report_without_exception_text(self):
        self.write_config({**PUBLIC_CONFIG, "publishableKey": "sb_secret_synthetic_do_not_print"})
        output = self.root / "reports" / "hosted.json"
        stdout, stderr = io.StringIO(), io.StringIO()
        with redirect_stdout(stdout), redirect_stderr(stderr):
            result = hosted.main(["--root", str(self.root), "--output", str(output)])
        self.assertEqual(1, result)
        self.assertEqual("failed", json.loads(output.read_text())["status"])
        self.assertNotIn("sb_secret_synthetic_do_not_print", output.read_text() + stdout.getvalue() + stderr.getvalue())

    def test_success_cli_also_keeps_public_key_out_of_report_and_console(self):
        opener = Opener(passing_responses())
        output = self.root / "reports" / "hosted.json"
        stdout, stderr = io.StringIO(), io.StringIO()
        with patch.object(hosted, "public_opener", return_value=opener), redirect_stdout(stdout), redirect_stderr(stderr):
            result = hosted.main(["--root", str(self.root), "--output", str(output)])
        self.assertEqual(0, result)
        self.assertEqual("passed", json.loads(output.read_text())["status"])
        self.assertNotIn(PUBLIC_CONFIG["publishableKey"], output.read_text() + stdout.getvalue() + stderr.getvalue())


if __name__ == "__main__":
    unittest.main()
