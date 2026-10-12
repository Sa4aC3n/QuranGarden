"""Source-publication safety fixtures; original religious source bytes are never generated."""
import hashlib
import importlib.util
import json
from pathlib import Path
import shutil
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
SPEC = importlib.util.spec_from_file_location("meaning_import", ROOT / "tools/import_meanings.py")
IMPORTER = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(IMPORTER)
MANIFEST_PIN = "a3de6839fbcc54056c3c2cc528fa865fb7569846d2a59c2f4f2f4e9f9b7dd7e1"
RECEIPT_PIN = "3af784aa3db8d22a305484da2d97d6add35443994dfa21ef2fc84fa1cc33ee0a"


class MeaningImportBoundaryTests(unittest.TestCase):
    def test_wrong_or_unpinned_metadata_is_blocked(self):
        body = b'{"fixture": "Secular metadata only"}'
        files = {IMPORTER.MANIFEST_PATH: body}
        for pin in (None, "", "0" * 64, hashlib.sha256(body).hexdigest().upper()):
            with self.subTest(pin=pin), self.assertRaises(IMPORTER.ImportBlocked):
                IMPORTER.checked_pin(files, IMPORTER.MANIFEST_PATH, pin)
        self.assertEqual({"fixture": "Secular metadata only"}, IMPORTER.checked_pin(
            files, IMPORTER.MANIFEST_PATH, hashlib.sha256(body).hexdigest()))

    def test_unexpected_empty_and_symlinked_artifact_files_are_blocked(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "unrelated.txt").write_text("Secular archive fixture")
            with self.assertRaises(IMPORTER.ImportBlocked):
                IMPORTER.read_inventory(root)
            (root / "unrelated.txt").unlink()
            file = root / IMPORTER.MANIFEST_PATH
            file.parent.mkdir(parents=True)
            file.write_bytes(b"")
            with self.assertRaises(IMPORTER.ImportBlocked):
                IMPORTER.read_inventory(root)
            file.unlink()
            target = root / "target"
            target.write_text("Secular fixture")
            file.symlink_to(target)
            with self.assertRaises(IMPORTER.ImportBlocked):
                IMPORTER.read_inventory(root)

    def test_nested_artifact_symlink_and_repository_destination_escape_are_blocked(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            artifact = root / "artifact"
            artifact.mkdir()
            outside = root / "outside"
            outside.mkdir()
            (artifact / "nested").symlink_to(outside, target_is_directory=True)
            with self.assertRaises(IMPORTER.ImportBlocked):
                IMPORTER.read_inventory(artifact)
            repository = root / "repository"
            repository.mkdir()
            (repository / "app").symlink_to(outside, target_is_directory=True)
            with self.assertRaises(IMPORTER.ImportBlocked):
                IMPORTER.destination(repository, IMPORTER.MANIFEST_PATH)
            with self.assertRaises(IMPORTER.ImportBlocked):
                IMPORTER.destination(repository, "../outside/file")

    def test_publisher_evidence_never_creates_local_or_child_approval(self):
        fragment = IMPORTER.provenance({"acquiredAt": "2026-10-07T20:09:33.960234+00:00"}, {})
        self.assertEqual("PENDING_REVIEW", fragment["status"])
        self.assertEqual({"name": None, "approvedAt": None}, fragment["reviewer"])
        self.assertEqual("NOT_CHILD_ADAPTED", fragment["displayScope"]["childReviewStatus"])
        self.assertEqual("PARENT_GUIDED_GENERAL_SOURCE", fragment["displayScope"]["ageGuidance"])


@unittest.skipUnless((ROOT / IMPORTER.MANIFEST_PATH).is_file(),
                     "Original source publication has not installed the pinned catalog yet")
class OriginalSourceImportTests(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory()
        self.addCleanup(self.temporary.cleanup)
        self.directory = Path(self.temporary.name)
        self.artifact = self.directory / "artifact"
        self.repository = self.directory / "repository"
        for prefix in (IMPORTER.ASSET_PREFIX, IMPORTER.EVIDENCE_PREFIX):
            shutil.copytree(ROOT / prefix, self.artifact / prefix)
        for path in ("app/src/main/assets/quran/quran-data.xml", "content/provenance.json"):
            target = self.repository / path
            target.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(ROOT / path, target)
        self.ledger_before = (self.repository / "content/provenance.json").read_bytes()

    def run_import(self):
        return IMPORTER.install(self.artifact, self.repository, MANIFEST_PIN, RECEIPT_PIN)

    def test_complete_original_bytes_are_imported_and_unrelated_ledger_records_preserved(self):
        result = self.run_import()
        self.assertEqual(238, result["files"])
        self.assertEqual({"ar": "1.0.0", "en": "1.0.19"}, result["versions"])
        for path, body in IMPORTER.read_inventory(self.artifact).items():
            self.assertEqual(body, (self.repository / path).read_bytes())
        before = json.loads(self.ledger_before)
        after = json.loads((self.repository / "content/provenance.json").read_bytes())
        self.assertEqual([row for row in before["datasets"] if row["category"] != "religious_meanings"],
                         [row for row in after["datasets"] if row["category"] != "religious_meanings"])
        fragment = next(row for row in after["datasets"] if row["category"] == "religious_meanings")
        self.assertEqual(229, len(fragment["payloads"]))
        self.assertEqual({"name": None, "approvedAt": None}, fragment["reviewer"])
        self.assertEqual("PENDING_REVIEW", fragment["status"])
        self.assertEqual(result, self.run_import())

    def test_tampered_original_fails_before_any_source_or_ledger_write(self):
        chapter = self.artifact / f"{IMPORTER.ASSET_PREFIX}arabic_mokhtasar/001.json"
        chapter.write_bytes(chapter.read_bytes() + b" ")
        with self.assertRaises(IMPORTER.ImportBlocked):
            self.run_import()
        self.assertFalse((self.repository / IMPORTER.MANIFEST_PATH).exists())
        self.assertEqual(self.ledger_before, (self.repository / "content/provenance.json").read_bytes())

    def test_conflicting_existing_source_cannot_be_silently_replaced(self):
        conflicting = self.repository / f"{IMPORTER.ASSET_PREFIX}arabic_mokhtasar/114.json"
        conflicting.parent.mkdir(parents=True)
        conflicting.write_bytes(b"Conflicting secular fixture.")
        with self.assertRaises(IMPORTER.ImportBlocked):
            self.run_import()
        self.assertEqual(b"Conflicting secular fixture.", conflicting.read_bytes())
        self.assertFalse((self.repository / IMPORTER.MANIFEST_PATH).exists())
        self.assertEqual(self.ledger_before, (self.repository / "content/provenance.json").read_bytes())


if __name__ == "__main__":
    unittest.main()
