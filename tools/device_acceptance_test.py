"""Focused false-acceptance and privacy checks; run directly with unittest."""
import copy
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import device_acceptance as acceptance


class DeviceAcceptanceTest(unittest.TestCase):
    def setUp(self):
        self.report = acceptance.new_report("a" * 40, acceptance.PACKAGE)

    def test_plan_has_no_accepted_scenarios(self):
        self.assertEqual(12, len(self.report["cases"]))
        self.assertTrue(all(item["status"] == "NOT_RUN" for item in self.report["cases"].values()))
        self.assertEqual([], self.report["device_probes"])

    def test_pass_without_evidence_cannot_change_report(self):
        before = copy.deepcopy(self.report)
        with self.assertRaises(acceptance.AcceptanceError):
            acceptance.attach_observation(self.report, "S02", "PASS", "actual observation", [])
        self.assertEqual(before, self.report)

    def test_symlink_cannot_be_attached(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory)
            (path / "actual").write_text("sanitized observation")
            (path / "linked").symlink_to(path / "actual")
            with self.assertRaises(acceptance.AcceptanceError):
                acceptance.attach_observation(self.report, "D07", "PASS", "observed", [path / "linked"])

    def test_evidence_path_not_disclosed_and_bytes_bound(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "sanitized-result.txt"
            path.write_text("actual sanitized observation")
            acceptance.attach_observation(self.report, "D07", "PASS", "observed", [path])
            item = self.report["cases"]["D07"]
            self.assertEqual("MANUAL_OPERATOR", item["observation_kind"])
            self.assertEqual(acceptance.digest(path), item["evidence"][0]["sha256"])
            self.assertNotIn(directory, str(item))

    def test_multiple_or_unauthorized_devices_are_not_accepted(self):
        for response in ["List of devices attached\na\tdevice\nb\tdevice", "List of devices attached\na\tunauthorized"]:
            with self.subTest(response=response), patch.object(acceptance, "adb_read", return_value=response):
                with self.assertRaises(acceptance.AcceptanceError):
                    acceptance.probe_device(self.report, "adb", None)

    def test_fingerprint_never_proves_source_or_functional_acceptance(self):
        outputs = ["List of devices attached\nsensitive-serial\tdevice", "35",
                   "versionCode=3 minSdk=26\n versionName=0.2.0\n pkgFlags=[ DEBUGGABLE ]",
                   "package:/data/app/abc/base.apk", "b" * 64 + "  /data/app/abc/base.apk"]
        with patch.object(acceptance, "adb_read", side_effect=outputs):
            result = acceptance.probe_device(self.report, "adb", None)
        self.assertEqual("UNVERIFIED", result["source_commit_binding"])
        self.assertEqual("NOT_RUN", result["functional_acceptance"])
        self.assertEqual("NOT_VERIFIED", result["play_installation"])
        self.assertNotIn("sensitive-serial", str(result))
        self.assertNotIn("/data/app", str(result))
        self.assertTrue(all(row["status"] == "NOT_RUN" for row in self.report["cases"].values()))

    def test_unexpected_remote_path_never_reaches_shell(self):
        outputs = ["List of devices attached\na\tdevice", "35", "versionCode=3",
                   "package:/data/app/abc/base.apk;id"]
        with patch.object(acceptance, "adb_read", side_effect=outputs) as read:
            with self.assertRaises(acceptance.AcceptanceError):
                acceptance.probe_device(self.report, "adb", None)
            self.assertEqual(4, read.call_count)


if __name__ == "__main__":
    unittest.main()
