"""Secular fixture checks for the exact, fail-closed public config exception."""

import hashlib
import json
from pathlib import Path
import shutil
import sys
import tempfile
import unittest
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import verify_content

PROJECT = Path(__file__).resolve().parents[2]


class PublicContentConfigTests(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        self.root = Path(self.directory.name)
        self.path = self.root / verify_content.PUBLIC_SYNC_CONFIG
        self.path.parent.mkdir(parents=True)
        shutil.copyfile(PROJECT / verify_content.PUBLIC_SYNC_CONFIG, self.path)

    def inventory(self):
        errors = []
        paths = verify_content.production_inventory(self.root, errors)
        return paths, errors

    def test_only_unchanged_exact_public_config_is_secular(self):
        self.assertEqual((set(), []), self.inventory())

    def test_any_changed_byte_fails_closed_and_remains_in_inventory(self):
        self.path.write_bytes(self.path.read_bytes() + b"\n")
        paths, errors = self.inventory()
        self.assertEqual({verify_content.PUBLIC_SYNC_CONFIG}, paths)
        self.assertTrue(errors)

    def test_neighbor_and_flavor_config_are_never_excluded(self):
        for relative in ("app/src/main/assets/sync/neighbor.json",
                         "app/src/release/assets/sync/supabase.json",
                         "another/src/main/assets/sync/supabase.json"):
            path = self.root / relative
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(self.path.read_bytes())
        self.assertEqual(({"app/src/main/assets/sync/neighbor.json",
                           "app/src/release/assets/sync/supabase.json",
                           "another/src/main/assets/sync/supabase.json"}, []), self.inventory())

    def test_public_schema_validation_remains_required_even_with_matching_pin(self):
        original = json.loads(self.path.read_text())
        variants = [dict(original, serviceRoleKey="SYNTHETIC_TEST_ONLY"),
                    dict(original, publishableKey="sb_secret_SYNTHETIC_TEST_ONLY"),
                    dict(original, url="https://example.invalid"),
                    dict(original, url=verify_content.PUBLIC_SYNC_URL + "?key=SYNTHETIC_TEST_ONLY"),
                    dict(original, publishableKey=None)]
        for config in variants:
            with self.subTest(fields=sorted(config)):
                body = json.dumps(config).encode()
                self.path.write_bytes(body)
                with patch.object(verify_content, "PUBLIC_SYNC_CONFIG_SHA256", hashlib.sha256(body).hexdigest()):
                    paths, errors = self.inventory()
                self.assertEqual({verify_content.PUBLIC_SYNC_CONFIG}, paths)
                self.assertTrue(errors)
                self.assertNotIn("SYNTHETIC_TEST_ONLY", "\n".join(errors))

    def test_duplicate_fields_and_symlinks_are_rejected(self):
        body = b'{"url":"fixture","url":"fixture","publishableKey":"fixture"}'
        self.path.write_bytes(body)
        with patch.object(verify_content, "PUBLIC_SYNC_CONFIG_SHA256", hashlib.sha256(body).hexdigest()):
            self.assertTrue(self.inventory()[1])
        self.path.unlink()
        target = self.root / "secular-copy.json"
        shutil.copyfile(PROJECT / verify_content.PUBLIC_SYNC_CONFIG, target)
        self.path.symlink_to(target)
        self.assertTrue(self.inventory()[1])


if __name__ == "__main__":
    unittest.main()
