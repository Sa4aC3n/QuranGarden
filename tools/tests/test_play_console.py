import contextlib
import importlib.util
import io
import json
import sys
import tempfile
import unittest
import urllib.error
from pathlib import Path
from unittest import mock


MODULE_PATH = Path(__file__).resolve().parents[1] / "play_console.py"
SPEC = importlib.util.spec_from_file_location("qg_play_console", MODULE_PATH)
play = importlib.util.module_from_spec(SPEC)
sys.modules[SPEC.name] = play
SPEC.loader.exec_module(play)


class FakeResponse:
    def __init__(self, payload=b"{}", status=200):
        self.payload = payload
        self.status = status

    def __enter__(self):
        return self

    def __exit__(self, *_):
        return False

    def read(self, count):
        return self.payload[:count]


class RecordingOpener:
    def __init__(self, response=None, error=None):
        self.response = response or FakeResponse()
        self.error = error
        self.requests = []

    def open(self, request, timeout):
        self.requests.append((request, timeout))
        if self.error is not None:
            raise self.error
        return self.response


class PlayConsoleTest(unittest.TestCase):
    def setUp(self):
        self.config = play.PlayConfig(play.PACKAGE_NAME, True)

    def test_current_configuration_is_truthfully_created_disabled_and_offline(self):
        config = play.load_config(play.DEFAULT_CONFIG)
        self.assertTrue(config.app_created)
        output = io.StringIO()
        with mock.patch.object(play, "probe_connection", side_effect=AssertionError("network forbidden")), contextlib.redirect_stdout(output):
            self.assertEqual(0, play.main([]))
        result = json.loads(output.getvalue())
        self.assertEqual("AUTH_NOT_CHECKED", result["status"])
        self.assertFalse(result["network_requested"])
        self.assertFalse(result["publishing_enabled"])
        self.assertFalse(result["connection_verified"])

    def test_uncreated_app_blocks_authentication_and_request(self):
        token_loader = mock.Mock(side_effect=AssertionError("credentials forbidden"))
        opener = RecordingOpener()
        with self.assertRaisesRegex(play.SetupError, "PENDING_APP_CREATION_AND_AUTH"):
            play.probe_connection(play.PlayConfig(play.PACKAGE_NAME, False), token_loader, opener)
        token_loader.assert_not_called()
        self.assertEqual([], opener.requests)

    def test_package_injection_is_rejected_before_credentials_or_network(self):
        token_loader = mock.Mock()
        for package in ["com.evil.app", "com.ajilika.qurangarden/../../edits", "com.ajilika.qurangarden?url=https://evil.invalid", "com.ajilika.qurangarden\nX-Test: secret"]:
            with self.subTest(package=package), self.assertRaises(play.SetupError):
                play.probe_connection(play.PlayConfig(package, True), token_loader, RecordingOpener())
        token_loader.assert_not_called()

    def test_config_rejects_enabled_publishing_wrong_provider_package_and_nonboolean_flags(self):
        original = json.loads(play.DEFAULT_CONFIG.read_text())
        mutations = [
            ("publishing_enabled", True), ("publishing_enabled", 0),
            ("provider", "third-party"), ("package_name", "com.other.app"),
            ("package_name", "../edits"), ("app_created", "true"),
            ("app_created", 1), ("future_track", "production"),
            ("future_release_status", "completed"), ("schema_version", True),
        ]
        with tempfile.TemporaryDirectory() as temp:
            path = Path(temp) / "config.json"
            for key, value in mutations:
                with self.subTest(key=key, value=value):
                    path.write_text(json.dumps({**original, key: value}))
                    with self.assertRaisesRegex(play.SetupError, "CONFIG_INVALID"):
                        play.load_config(path)

    def test_empty_success_is_one_google_get_with_no_body_or_publication_claim(self):
        opener = RecordingOpener()
        result = play.probe_connection(self.config, lambda: "test-secret-token", opener)
        self.assertEqual(1, len(opener.requests))
        request, timeout = opener.requests[0]
        self.assertEqual("GET", request.get_method())
        self.assertIsNone(request.data)
        self.assertEqual("https://androidpublisher.googleapis.com/androidpublisher/v3/applications/com.ajilika.qurangarden/deviceTierConfigs?pageSize=1", request.full_url)
        self.assertEqual("Bearer test-secret-token", request.get_header("Authorization"))
        self.assertEqual(20, timeout)
        self.assertEqual("READ_ACCESS_VERIFIED", result["status"])
        self.assertFalse(result["publishing_enabled"])
        self.assertFalse(result["upload_permissions_verified"])
        self.assertFalse(result["signing_verified"])
        self.assertNotIn("test-secret-token", json.dumps(result))

    def test_nonempty_official_response_is_accepted_without_logging_server_data(self):
        response = FakeResponse(b'{"deviceTierConfigs":[{"name":"server-private-name"}],"nextPageToken":"server-private-token"}')
        result = play.probe_connection(self.config, lambda: "test-token", RecordingOpener(response))
        self.assertEqual("READ_ACCESS_VERIFIED", result["status"])
        self.assertNotIn("server-private", json.dumps(result))

    def test_http_denials_are_classified_and_provider_error_secrets_are_redacted(self):
        expected = {401: "AUTH_REJECTED", 403: "ACCESS_DENIED", 404: "APP_UNAVAILABLE", 302: "CONNECTION_UNVERIFIED", 429: "CONNECTION_UNVERIFIED", 500: "CONNECTION_UNVERIFIED"}
        for code, status in expected.items():
            with self.subTest(code=code):
                error = urllib.error.HTTPError("https://evil.invalid/?secret=private-key", code, "refresh-secret-token", {}, io.BytesIO(b'{"private_key":"server-secret"}'))
                with self.assertRaises(play.SetupError) as caught:
                    play.probe_connection(self.config, lambda: "bearer-secret", RecordingOpener(error=error))
                self.assertIn(status, str(caught.exception))
                for secret in ["private-key", "refresh-secret-token", "server-secret", "bearer-secret", "evil.invalid"]:
                    self.assertNotIn(secret, str(caught.exception))

    def test_transport_and_token_provider_errors_do_not_escape_with_secrets(self):
        def broken_token():
            raise RuntimeError("private_key=secret-key refresh_token=secret-token")
        for token_loader, opener in [
            (broken_token, RecordingOpener()),
            (lambda: "test-token", RecordingOpener(error=RuntimeError("request contained bearer=secret-token"))),
        ]:
            with self.subTest(token_loader=token_loader), self.assertRaises(play.SetupError) as caught:
                play.probe_connection(self.config, token_loader, opener)
            self.assertNotIn("secret-", str(caught.exception))

    def test_token_header_injection_is_rejected_before_network(self):
        for token in ["", None, "secret\r\nX-Other: injected", "secret\x00", "secret token"]:
            opener = RecordingOpener()
            with self.subTest(token=token), self.assertRaisesRegex(play.SetupError, "AUTH_UNAVAILABLE"):
                play.probe_connection(self.config, lambda: token, opener)
            self.assertEqual([], opener.requests)

    def test_redirects_are_disabled_in_production_transport(self):
        handler = play._NoRedirect()
        self.assertIsNone(handler.redirect_request(None, None, 302, "redirect", {}, "https://evil.invalid"))
        opener = RecordingOpener()
        with mock.patch.object(play.urllib.request, "build_opener", return_value=opener) as factory:
            play.probe_connection(self.config, lambda: "test-token")
        self.assertIsInstance(factory.call_args.args[0], play._NoRedirect)

    def test_malformed_unexpected_oversized_and_non200_success_responses_fail_closed(self):
        invalid = [
            FakeResponse(b"not-json"), FakeResponse(b"[]"), FakeResponse(b'{"error":{"message":"secret"}}'),
            FakeResponse(b'{"deviceTierConfigs":{}}'), FakeResponse(b'{"deviceTierConfigs":[1]}'),
            FakeResponse(b'{"nextPageToken":1}'), FakeResponse(b"{}", 204),
            FakeResponse(b"x" * (play.MAX_RESPONSE_BYTES + 1)),
        ]
        for response in invalid:
            with self.subTest(status=response.status, size=len(response.payload)), self.assertRaisesRegex(play.SetupError, "CONNECTION_UNVERIFIED"):
                play.probe_connection(self.config, lambda: "test-token", RecordingOpener(response))

    def test_cli_explicit_probe_without_created_app_is_safe_and_does_not_claim_connection(self):
        output, error = io.StringIO(), io.StringIO()
        with tempfile.TemporaryDirectory() as temp:
            path = Path(temp) / "uncreated.json"
            original = json.loads(play.DEFAULT_CONFIG.read_text())
            path.write_text(json.dumps({**original, "app_created": False}))
            with mock.patch.object(play, "_google_access_token", side_effect=AssertionError("authentication forbidden")), contextlib.redirect_stdout(output), contextlib.redirect_stderr(error):
                self.assertEqual(2, play.main(["--config", str(path), "--check-connection"]))
        self.assertEqual("", output.getvalue())
        self.assertIn("PENDING_APP_CREATION_AND_AUTH", error.getvalue())


if __name__ == "__main__":
    unittest.main()
