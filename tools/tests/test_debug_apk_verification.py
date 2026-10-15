"""Secular ZIP fixtures and mocked SDK responses; these are not real APK proof."""

from pathlib import Path
import stat
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch
import warnings
import zipfile

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import verify_debug_apk as verifier


BADGING = """package: name='com.ajilika.qurangarden.debug' versionCode='3' versionName='fixture-debug'
sdkVersion:'26'
targetSdkVersion:'36'
application-debuggable
"""
MODERN_BADGING = """package: name='com.ajilika.qurangarden.debug' versionCode='3' versionName='fixture-debug' platformBuildVersionName='16' platformBuildVersionCode='36' compileSdkVersion='36' compileSdkVersionCodename='16'
minSdkVersion:'26'
targetSdkVersion:'36'
application-debuggable
"""
SIGNATURE = """Verifies
Verified using v1 scheme (JAR signing): true
Verified using v2 scheme (APK Signature Scheme v2): true
Verified using v3 scheme (APK Signature Scheme v3): false
Number of signers: 1
Signer #1 certificate DN: SECULAR MOCK FIXTURE, NOT A REAL SIGNER
Signer #1 certificate SHA-256 digest: aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa
"""


class DebugApkVerificationTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.apk = self.root / "synthetic-fixture.zip"
        self.aapt2 = self.root / "mock-aapt2"
        self.apksigner = self.root / "mock-apksigner"
        for tool in (self.aapt2, self.apksigner):
            tool.write_text("FIXTURE NEVER EXECUTED\n")
            tool.chmod(0o700)
        source = self.root / "app/src/main/assets/fixture"
        source.mkdir(parents=True)
        self.entries = {"AndroidManifest.xml": b"SECULAR MOCK BINARY MANIFEST",
                        "classes.dex": b"dex\n035\x00SECULAR FIXTURE"}
        for index in range(463):
            name = f"fixture/{index:03}.txt"
            body = f"SECULAR MOCK ASSET {index}\n".encode()
            (source.parent / name).write_bytes(body)
            self.entries["assets/" + name] = body
        (self.root / "app/build.gradle.kts").write_text('versionCode = 3\nversionName = "fixture"\n')
        self.badging = BADGING
        self.signature = SIGNATURE
        self.calls = []
        self.write_zip()

    def write_zip(self, extra=None):
        with zipfile.ZipFile(self.apk, "w", compression=zipfile.ZIP_DEFLATED) as archive:
            for name, body in self.entries.items():
                archive.writestr(name, body)
            if extra is not None:
                archive.writestr(*extra)

    def runner(self, arguments):
        self.calls.append(arguments)
        return self.badging if arguments[0] == str(self.aapt2) else self.signature

    def verify(self):
        return verifier.verify(self.root, self.apk, self.aapt2, self.apksigner, "a" * 40, self.runner)

    def test_positive_fixture_records_exact_assets_and_explicit_build_context_association(self):
        receipt = self.verify()
        self.assertEqual("DEBUG_APK_VERIFIED", receipt["status"])
        self.assertEqual(463, receipt["assets"]["count"])
        self.assertTrue(receipt["assets"]["exactNamesAndBytes"])
        self.assertEqual("SUPPLIED_BUILD_CONTEXT", receipt["sourceAssociation"]["basis"])
        self.assertFalse(receipt["sourceAssociation"]["independentlyRecoveredFromApk"])
        self.assertEqual("a" * 64, receipt["signature"]["signerCertificateSha256"])
        self.assertEqual("NOT_RUN", receipt["deviceAcceptance"])
        self.assertEqual([str(self.aapt2), "dump", "badging", str(self.apk)], self.calls[0])
        self.assertEqual([str(self.apksigner), "verify", "--verbose", "--print-certs", str(self.apk)], self.calls[1])

    def test_corrupt_zip_is_rejected(self):
        self.apk.write_bytes(b"NOT A ZIP")
        with self.assertRaises(verifier.ApkVerificationError):
            self.verify()
        self.assertFalse(self.calls)

    def test_sdk36_badging_min_sdk_version_spelling_is_supported(self):
        self.badging = MODERN_BADGING
        receipt = self.verify()
        self.assertEqual(26, receipt["identity"]["minSdk"])
        self.assertEqual(36, receipt["identity"]["targetSdk"])
        self.assertEqual("fixture-debug", receipt["identity"]["versionName"])

    def test_duplicate_or_mixed_min_sdk_spellings_are_ambiguous(self):
        variants = (MODERN_BADGING + "sdkVersion:'26'\n", MODERN_BADGING + "minSdkVersion:'26'\n",
                    BADGING + "sdkVersion:'26'\n", BADGING + "minSdkVersion:'25'\n")
        for changed in variants:
            with self.subTest(badging=changed):
                self.badging = changed
                with self.assertRaises(verifier.ApkVerificationError):
                    self.verify()

    def test_changed_missing_and_extra_assets_are_rejected(self):
        original = dict(self.entries)
        for change in ("changed", "missing", "extra"):
            with self.subTest(change=change):
                self.entries = dict(original)
                if change == "changed":
                    self.entries["assets/fixture/000.txt"] += b"ALTERED"
                elif change == "missing":
                    self.entries.pop("assets/fixture/000.txt")
                else:
                    self.entries["assets/unapproved.txt"] = b"SECULAR EXTRA"
                self.write_zip()
                with self.assertRaises(verifier.ApkVerificationError):
                    self.verify()

    def test_duplicate_and_traversing_paths_are_rejected(self):
        for name in ("assets/fixture/000.txt", "../outside", "a\\b", "/absolute", "a/./b"):
            with self.subTest(name=name), warnings.catch_warnings():
                warnings.simplefilter("ignore", UserWarning)
                self.write_zip((name, b"SECULAR EXTRA"))
                with self.assertRaises(verifier.ApkVerificationError):
                    self.verify()

    def test_zip_symlink_and_missing_manifest_or_dex_are_rejected(self):
        link = zipfile.ZipInfo("unsafe-link")
        link.create_system = 3
        link.external_attr = (stat.S_IFLNK | 0o777) << 16
        self.write_zip((link, b"target"))
        with self.assertRaises(verifier.ApkVerificationError):
            self.verify()
        for name in ("AndroidManifest.xml", "classes.dex"):
            body = self.entries.pop(name)
            self.write_zip()
            with self.assertRaises(verifier.ApkVerificationError):
                self.verify()
            self.entries[name] = body

    def test_release_package_missing_debug_flag_and_wrong_version_or_sdk_are_rejected(self):
        variants = (BADGING.replace(".debug'", "'"), BADGING.replace("application-debuggable\n", ""),
                    BADGING.replace("versionCode='3'", "versionCode='2'"),
                    BADGING.replace("fixture-debug", "fixture"), BADGING.replace("sdkVersion:'26'", "sdkVersion:'25'"),
                    BADGING.replace("targetSdkVersion:'36'", "targetSdkVersion:'35'"))
        for changed in variants:
            with self.subTest(badging=changed):
                self.badging = changed
                with self.assertRaises(verifier.ApkVerificationError):
                    self.verify()

    def test_failed_or_ambiguous_signature_cannot_produce_receipt(self):
        variants = (SIGNATURE.replace("Verifies\n", "DOES NOT VERIFY\n"),
                    SIGNATURE.replace("Number of signers: 1", "Number of signers: 2"),
                    SIGNATURE.replace("v2): true", "v2): false"),
                    SIGNATURE.replace("a" * 64, "a" * 63))
        for changed in variants:
            with self.subTest(signature=changed):
                self.signature = changed
                with self.assertRaises(verifier.ApkVerificationError):
                    self.verify()

    def test_sdk_failure_and_timeout_are_bounded_without_diagnostic_leakage(self):
        for result in (subprocess.CompletedProcess([], 1, b"PRIVATE SDK DIAGNOSTIC"),
                       subprocess.TimeoutExpired([], 60)):
            with self.subTest(result=type(result).__name__):
                with patch.object(verifier.subprocess, "run", side_effect=result if isinstance(result, Exception)
                                  else None, return_value=result) as mocked:
                    with self.assertRaises(verifier.ApkVerificationError) as error:
                        verifier.run_sdk([str(self.aapt2), "dump", "badging", str(self.apk)])
                    self.assertNotIn("PRIVATE", str(error.exception))
                    self.assertEqual(60, mocked.call_args.kwargs["timeout"])
                    self.assertFalse(mocked.call_args.kwargs["shell"])
                    self.assertIs(verifier.subprocess.DEVNULL, mocked.call_args.kwargs["stderr"])

    def test_source_asset_symlink_and_missing_inventory_are_rejected(self):
        path = self.root / "app/src/main/assets/fixture/000.txt"
        path.unlink()
        with self.assertRaises(verifier.ApkVerificationError):
            self.verify()
        path.symlink_to(self.root / "mock-aapt2")
        with self.assertRaises(verifier.ApkVerificationError):
            self.verify()

    def test_receipt_cannot_overwrite_source_or_follow_symlinks(self):
        receipt = self.verify()
        for protected in (self.root / "app/src/main/assets/rejected.json", self.root / "build.gradle.kts",
                          self.root / "settings.gradle.kts", self.root / "tools/source.json"):
            with self.subTest(protected=protected.name), self.assertRaises(verifier.ApkVerificationError):
                verifier.output_receipt(self.root, protected, receipt)
        alias = self.root / "linked-output"
        alias.symlink_to(self.root / "app", target_is_directory=True)
        with self.assertRaises(verifier.ApkVerificationError):
            verifier.output_receipt(self.root, alias / "rejected.json", receipt)
        output = self.root / "artifacts/debug-apk-verification.json"
        verifier.output_receipt(self.root, output, receipt)
        self.assertTrue(output.is_file())

    def test_apk_changing_during_sdk_verification_cannot_receive_a_receipt(self):
        def changing_runner(arguments):
            result = self.runner(arguments)
            if arguments[0] == str(self.apksigner):
                with self.apk.open("ab") as stream:
                    stream.write(b"CHANGED SECULAR FIXTURE")
            return result
        with self.assertRaises(verifier.ApkVerificationError):
            verifier.verify(self.root, self.apk, self.aapt2, self.apksigner, "a" * 40, changing_runner)


if __name__ == "__main__":
    unittest.main()
