"""Adversarial temporary fixtures, with no Quran/religious payload or real secrets."""

from copy import deepcopy
import hashlib
import json
from pathlib import Path
import sys
import tempfile
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import verify_baseline
import verify_content


MAIN_MANIFEST = '''<manifest xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:tools="http://schemas.android.com/tools">
    <application android:supportsRtl="true" />
</manifest>'''
MERGED_MANIFEST = '''<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    <application android:supportsRtl="true">
        <provider android:name="androidx.startup.InitializationProvider" android:exported="false">
            <meta-data android:name="androidx.work.WorkManagerInitializer" android:value="androidx.startup" />
        </provider>
    </application>
</manifest>'''


class ProjectFixture(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        self.root = Path(self.directory.name)

    def write(self, relative: str, value: str) -> Path:
        path = self.root / relative
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(value, encoding="utf-8")
        return path

    def baseline(self):
        self.write("app/src/main/AndroidManifest.xml", MAIN_MANIFEST)
        self.write("app/build.gradle.kts", 'implementation("androidx.work:work-runtime:fixture")')
        strings = '<resources><string name="title">Garden</string><string name="count">Count %1$d</string></resources>'
        for qualifier in ("values", "values-ar", "values-en"):
            self.write(f"app/src/main/res/{qualifier}/strings.xml", strings)
        self.write("app/src/main/java/example/MainActivity.kt", "class MainActivity")

    def verified_ledger(self):
        """Exercise provenance mechanics with secular test bytes only."""
        records = []
        self.write("docs/test-rights.txt", "TEST FIXTURE: not approval for app content.")
        self.write("docs/test-integrity.txt", "TEST FIXTURE: not a Quran integrity report.")
        for category in sorted(verify_content.REQUIRED_CATEGORIES):
            data = "secular integrity test bytes: " + category
            payload = f"app/src/main/assets/religious/test_{category}.txt"
            self.write(payload, data)
            records.append({
                "id": "test-" + category,
                "category": category,
                "status": "VERIFIED",
                "source": {"name": "Unit test fixture", "reference": "fixture:test-only"},
                "version": "test-1",
                "importedAt": "2026-10-06",
                "rights": {"status": "VERIFIED", "documentPath": "docs/test-rights.txt", "allowedUses": ["app_distribution"]},
                "reviewer": {"name": "Unit test fixture reviewer", "approvedAt": "2026-10-06T10:00:00Z"},
                "integrity": {"status": "VERIFIED", "method": "fixture SHA-256", "evidencePath": "docs/test-integrity.txt"},
                "payloads": [{"path": payload, "sha256": hashlib.sha256(data.encode()).hexdigest()}],
            })
        ledger = {"schemaVersion": 1, "datasets": records}
        self.save_ledger(ledger)
        return ledger

    def save_ledger(self, ledger):
        self.write("content/provenance.json", json.dumps(ledger))


class BaselineTests(ProjectFixture):
    def test_valid_source_and_single_merged_workmanager_pass(self):
        self.baseline()
        merged = self.write("build/debug/AndroidManifest.xml", MERGED_MANIFEST)
        self.assertEqual([], verify_baseline.verify(self.root, merged))

    def test_custom_configuration_and_explicit_initialize_fail(self):
        self.baseline()
        self.write("app/src/main/java/example/App.kt", "class App : Application(), Configuration.Provider {\n fun onCreate() { WorkManager.initialize(this, config) }\n}")
        errors = verify_baseline.verify(self.root)
        self.assertTrue(any("custom WorkManager" in error for error in errors))

    def test_manifest_removal_and_custom_application_fail(self):
        self.baseline()
        self.write("app/src/main/AndroidManifest.xml", MAIN_MANIFEST.replace('<application android:supportsRtl="true" />', '''<application android:name=".App" android:supportsRtl="true">
        <provider android:name="androidx.startup.InitializationProvider" tools:node="remove" />
        </application>'''))
        errors = verify_baseline.verify(self.root)
        self.assertTrue(any("plain Application" in error for error in errors))
        self.assertTrue(any("must not be removed" in error for error in errors))

    def test_duplicate_or_missing_merged_initializers_fail(self):
        self.baseline()
        metadata = '<meta-data android:name="androidx.work.WorkManagerInitializer" android:value="androidx.startup" />'
        for changed in (MERGED_MANIFEST.replace(metadata, metadata + metadata), MERGED_MANIFEST.replace(metadata, "")):
            with self.subTest(changed=changed):
                merged = self.write("build/debug/AndroidManifest.xml", changed)
                self.assertTrue(any("exactly one" in error for error in verify_baseline.verify(self.root, merged)))

    def test_initializer_outside_provider_fails(self):
        self.baseline()
        metadata = '<meta-data android:name="androidx.work.WorkManagerInitializer" android:value="androidx.startup" />'
        misplaced = MERGED_MANIFEST.replace(metadata, "").replace("</application>", metadata + "</application>")
        merged = self.write("build/debug/AndroidManifest.xml", misplaced)
        self.assertTrue(any("must belong" in error for error in verify_baseline.verify(self.root, merged)))

    def test_destructive_production_operations_fail_but_tests_are_excluded(self):
        self.baseline()
        self.write("app/src/test/java/example/Fixture.kt", "db.clearAllTables()")
        self.assertEqual([], verify_baseline.verify(self.root))
        for code in ("builder.fallbackToDestructiveMigration()", "db.clearAllTables()", "context.deleteDatabase(name)", 'db.execSQL("DROP TABLE progress")', 'db.execSQL("DELETE FROM progress")', "fun onCreate() { deleteAllProgress() }"):
            with self.subTest(code=code):
                self.write("app/src/main/java/example/Startup.kt", code)
                self.assertTrue(verify_baseline.verify_source_safety(self.root))

    def test_comment_markers_inside_strings_cannot_hide_destructive_calls(self):
        self.baseline()
        self.write("app/src/main/java/example/Startup.kt", 'val before = "/*"\nfun onCreate() { db.clearAllTables() }\nval after = "*/"')
        self.assertTrue(verify_baseline.verify_source_safety(self.root))
        self.write("app/src/main/java/example/Startup.kt", '// db.clearAllTables()\n/* nested /* db.clearAllTables() */ comment */\nclass Safe')
        self.assertEqual([], verify_baseline.verify_source_safety(self.root))

    def test_localization_missing_keys_format_and_invalid_xml_fail(self):
        self.baseline()
        for content, expected in (
            ('<resources><string name="title">Garden</string></resources>', "missing string count"),
            ('<resources><string name="title">Garden</string><string name="count">%1$s</string></resources>', "format/array mismatch"),
            ('<resources>', "invalid/missing XML"),
        ):
            with self.subTest(expected=expected):
                self.write("app/src/main/res/values-en/strings.xml", content)
                self.assertTrue(any(expected in error for error in verify_baseline.verify_localization(self.root)))

    def test_indexed_placeholder_reordering_and_arabic_plural_categories_pass(self):
        self.baseline()
        source = '<resources><string name="title">%1$s %2$d</string><plurals name="count"><item quantity="one">%1$d</item><item quantity="other">%1$d</item></plurals></resources>'
        translated = source.replace("%1$s %2$d", "%2$d %1$s").replace('<item quantity="one">', '<item quantity="zero">%1$d</item><item quantity="one">')
        for qualifier in ("values", "values-en"):
            self.write(f"app/src/main/res/{qualifier}/strings.xml", source)
        self.write("app/src/main/res/values-ar/strings.xml", translated)
        self.assertEqual([], verify_baseline.verify_localization(self.root))

    def test_signing_env_service_credentials_and_private_keys_fail(self):
        for relative, data in (
            ("signing/release.jks", "test bytes"),
            (".env", "TEST_ONLY=value"),
            ("tools/service-account.json", "{}"),
            ("docs/key.txt", "-----BEGIN " + "PRIVATE KEY-----"),
        ):
            with self.subTest(relative=relative):
                path = self.write(relative, data)
                self.assertTrue(verify_baseline.verify_secrets(self.root))
                path.unlink()

    def test_secret_values_are_not_printed_and_build_cache_is_excluded(self):
        value = "AKIA" + "Z" * 16
        self.write("app/src/main/secrets.properties", "token=" + value)
        errors = verify_baseline.verify_secrets(self.root)
        self.assertTrue(errors)
        self.assertNotIn(value, "\n".join(errors))
        (self.root / "app/src/main/secrets.properties").unlink()
        self.write("build/private.pem", "-----BEGIN " + "PRIVATE KEY-----")
        self.assertEqual([], verify_baseline.verify_secrets(self.root))

    def test_encrypted_extensionless_and_boundary_spanning_keys_fail(self):
        for marker in (
            "-----BEGIN " + "ENCRYPTED PRIVATE KEY-----",
            "-----BEGIN " + "PGP PRIVATE KEY BLOCK-----",
            "PuTTY" + "-User-Key-File-3: ssh-ed25519",
        ):
            with self.subTest(marker=marker):
                self.write("config/extensionless", "x" * 65530 + marker)
                self.assertTrue(verify_baseline.verify_secrets(self.root))

    def test_ignored_directory_names_inside_sources_do_not_hide_secrets_or_resets(self):
        self.baseline()
        self.write("app/src/main/java/build/Startup.kt", "fun onCreate() { deleteAllProgress() }")
        self.write("app/src/main/assets/.gradle/signing.key", "binary fixture")
        self.assertTrue(verify_baseline.verify_source_safety(self.root))
        self.assertTrue(verify_baseline.verify_secrets(self.root))

    def test_test_named_production_package_is_scanned_but_variant_test_sources_are_excluded(self):
        self.baseline()
        self.write("app/src/testDebug/java/example/Fixture.kt", "db.clearAllTables()")
        self.assertEqual([], verify_baseline.verify_source_safety(self.root))
        self.write("app/src/main/java/test/Startup.kt", "fun onCreate() { deleteAllProgress() }")
        self.assertTrue(verify_baseline.verify_source_safety(self.root))

    def test_source_symlink_directory_cannot_hide_sensitive_files(self):
        outside = self.root / "linked-secrets"
        outside.mkdir()
        link = self.root / "app/src/main/linked"
        link.parent.mkdir(parents=True)
        link.symlink_to(outside, target_is_directory=True)
        self.assertTrue(any("symbolic links" in error for error in verify_baseline.verify_secrets(self.root)))


class ContentTests(ProjectFixture):
    def test_missing_empty_unknown_schema_and_malformed_ledgers_fail(self):
        self.assertTrue(verify_content.verify(self.root))
        for value in ("{", "[]", '{"schemaVersion": 2}', '{"schemaVersion": true}', '{"schemaVersion": 1, "datasets": []}', '{"schemaVersion": 1, "schemaVersion": 1, "datasets": []}'):
            with self.subTest(value=value):
                self.write("content/provenance.json", value)
                self.assertTrue(verify_content.verify(self.root))

    def test_missing_draft_pending_and_rejected_statuses_fail(self):
        ledger = self.verified_ledger()
        for status in ("MISSING", "DRAFT", "PENDING_REVIEW", "REJECTED", None):
            with self.subTest(status=status):
                changed = deepcopy(ledger)
                changed["datasets"][0]["status"] = status
                self.save_ledger(changed)
                self.assertTrue(any("status must be VERIFIED" in error for error in verify_content.verify(self.root)))

    def test_required_category_cannot_be_removed_or_disabled(self):
        ledger = self.verified_ledger()
        ledger["datasets"].pop()
        ledger["requiredCategories"] = []
        self.save_ledger(ledger)
        self.assertTrue(any("required production category" in error for error in verify_content.verify(self.root)))

    def test_only_complete_verified_fixture_passes(self):
        self.verified_ledger()
        self.assertEqual([], verify_content.verify(self.root))

    def test_approval_alone_cannot_replace_payload_rights_or_integrity(self):
        original = self.verified_ledger()
        for field, value, expected in (
            ("payloads", [], "no production payloads"),
            ("rights", {"status": "MISSING"}, "redistribution rights"),
            ("integrity", {"status": "PENDING_REVIEW"}, "verified integrity"),
            ("reviewer", {"name": "TBD", "approvedAt": "2026-99-99"}, "named reviewer"),
            ("source", {"name": "Not supplied", "reference": None}, "source.name"),
        ):
            with self.subTest(field=field):
                ledger = deepcopy(original)
                ledger["datasets"][0][field] = value
                self.save_ledger(ledger)
                self.assertTrue(any(expected in error for error in verify_content.verify(self.root)))

    def test_payload_tampering_missing_evidence_and_unregistered_data_fail(self):
        ledger = self.verified_ledger()
        first = ledger["datasets"][0]["payloads"][0]["path"]
        self.write(first, "changed secular test bytes")
        self.assertTrue(any("SHA-256 mismatch" in error for error in verify_content.verify(self.root)))
        (self.root / "docs/test-integrity.txt").unlink()
        self.assertTrue(any("integrity evidence: file is absent" in error for error in verify_content.verify(self.root)))
        self.write("app/src/main/res/raw/unregistered.txt", "secular test bytes")
        self.assertTrue(any("unregistered production content" in error for error in verify_content.verify(self.root)))

    def test_paths_cannot_escape_project_or_use_nonproduction_fixtures(self):
        original = self.verified_ledger()
        for relative in ("../outside.txt", "/tmp/outside.txt", "docs/test-rights.txt"):
            with self.subTest(relative=relative):
                ledger = deepcopy(original)
                ledger["datasets"][0]["payloads"][0]["path"] = relative
                self.save_ledger(ledger)
                self.assertTrue(verify_content.verify(self.root))

    def test_symlink_escape_and_duplicate_registration_fail(self):
        ledger = self.verified_ledger()
        outside = Path(self.directory.name).parent / (Path(self.directory.name).name + "-outside.txt")
        outside.write_text("secular external test bytes", encoding="utf-8")
        self.addCleanup(outside.unlink)
        symlink = self.root / "app/src/main/assets/religious/outside.txt"
        symlink.symlink_to(outside)
        ledger["datasets"][0]["payloads"][0]["path"] = symlink.relative_to(self.root).as_posix()
        self.save_ledger(ledger)
        self.assertTrue(any("outside the project" in error for error in verify_content.verify(self.root)))
        symlink.unlink()
        ledger = self.verified_ledger()
        ledger["datasets"][1]["payloads"] = ledger["datasets"][0]["payloads"]
        self.save_ledger(ledger)
        self.assertTrue(any("registered more than once" in error for error in verify_content.verify(self.root)))

    def test_release_flavor_qualified_raw_and_nonreligious_named_asset_inventory_fail(self):
        self.verified_ledger()
        for relative in (
            "app/src/release/assets/religious/overlay.txt",
            "app/src/production/assets/innocent_name.json",
            "core/quran/src/main/res/raw-ar/overlay.txt",
            "app/src/main/assets/build/hidden.txt",
        ):
            with self.subTest(relative=relative):
                path = self.write(relative, "secular overlay fixture")
                self.assertTrue(any(relative in error for error in verify_content.verify(self.root)))
                path.unlink()

    def test_ordinary_visuals_and_test_source_assets_need_no_religious_provenance(self):
        self.verified_ledger()
        for relative in (
            "app/src/main/assets/garden.svg",
            "app/src/main/res/drawable/garden.xml",
            "app/src/test/assets/data.json",
            "app/src/androidTestRelease/assets/data.json",
        ):
            self.write(relative, "secular visual/test fixture")
        self.assertEqual([], verify_content.verify(self.root))

    def test_quran_assets_are_audited_and_registered_paths_pass_only_after_review(self):
        ledger = self.verified_ledger()
        record = next(record for record in ledger["datasets"] if record["category"] == "quran_text")
        previous = record["payloads"][0]["path"]
        data = "secular test bytes for the quran asset directory inventory"
        relative = "app/src/main/assets/quran/test-source.txt"
        self.write(relative, data)
        self.assertTrue(any(relative in error for error in verify_content.verify(self.root)))
        (self.root / previous).unlink()
        record["payloads"] = [{"path": relative, "sha256": hashlib.sha256(data.encode()).hexdigest()}]
        self.save_ledger(ledger)
        self.assertEqual([], verify_content.verify(self.root))
        record["status"] = "PENDING_REVIEW"
        self.save_ledger(ledger)
        self.assertTrue(any("status must be VERIFIED" in error for error in verify_content.verify(self.root)))

    def test_nested_asset_directory_symlink_and_ledger_escape_fail(self):
        self.verified_ledger()
        elsewhere = self.root / "elsewhere"
        elsewhere.mkdir()
        self.write("elsewhere/extra.txt", "secular fixture")
        link = self.root / "app/src/main/assets/religious/linked"
        link.symlink_to(elsewhere, target_is_directory=True)
        self.assertTrue(any("source symlink" in error for error in verify_content.verify(self.root)))
        link.unlink()
        outside = Path(self.directory.name).parent / (Path(self.directory.name).name + "-ledger.json")
        outside.write_text('{"schemaVersion": 1, "datasets": []}', encoding="utf-8")
        self.addCleanup(outside.unlink)
        ledger = self.root / "content/provenance.json"
        ledger.unlink()
        ledger.symlink_to(outside)
        self.assertTrue(any("outside the project" in error for error in verify_content.verify(self.root)))

    def test_windows_style_paths_are_rejected_for_portable_archives(self):
        ledger = self.verified_ledger()
        unusual = r"docs/..\outside.txt"
        self.write(unusual, "secular fixture")
        ledger["datasets"][0]["rights"]["documentPath"] = unusual
        self.save_ledger(ledger)
        self.assertTrue(any("path must stay inside" in error for error in verify_content.verify(self.root)))


if __name__ == "__main__":
    unittest.main()
