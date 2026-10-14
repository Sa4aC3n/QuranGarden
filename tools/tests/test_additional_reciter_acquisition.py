"""Synthetic timing/permission transport fixtures; no network, generated religious text or APK."""
from contextlib import redirect_stderr, redirect_stdout
import base64
import hashlib
import io
import json
from pathlib import Path
import sys
import tempfile
import threading
import unittest
from unittest import mock
import zipfile

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import acquire_additional_reciter as additional


class FakeFetcher:
    """Deterministic secular source schema, never a permission for production content."""
    def __init__(self, identifiers=(112, 54), failed_fatihah=(), bad_chapter=None, permission=True,
                 duplicate_identity=False):
        self.requests = []
        self.lock = threading.Lock()
        self.payloads = {}
        _, _, counts = additional.canonical_metadata(additional.REPOSITORY_ROOT)
        statement = "Secular test fixture only. Visitor or developer can copy any material or use any link."
        if not permission:
            statement = "Secular fixture with no reuse permission."
        self.payloads[additional.source.MP3_TERMS] = ("<html><p>" + statement + "</p></html>").encode()
        reciters, reads = [], []
        for identifier in identifiers:
            folder = f"https://cdn.mp3quran.net/audio/fixture-reader-{identifier}/r1/"
            reciter = {"id": identifier, "name": f"Secular reader fixture {identifier}", "moshaf": [{
                "id": identifier, "name": "Hafs secular edition fixture", "server": folder,
                "surah_total": 114, "surah_list": ",".join(map(str, range(1, 115)))}]}
            reciters.append(reciter)
            if duplicate_identity:
                reciters.append(reciter)
            reads.append({"id": identifier, "name": f"Secular read fixture {identifier}", "rewaya": "Hafs fixture",
                          "folder_url": folder, "soar_count": 114})
            self.payloads[folder] = ("<html>" + "".join(f'<a href="{chapter:03}.mp3">file</a>'
                                                       for chapter in range(1, 115)) + "</html>").encode()
            self.payloads[f"https://www.mp3quran.net/api/v3/ayat_timing/soar?read={identifier}"] = self.json(
                [{"id": chapter} for chapter in range(1, 115)])
            for chapter, count in enumerate(counts, 1):
                rows = [{"ayah": 0, "start_time": 0, "end_time": 3}] + [
                    {"ayah": ayah, "start_time": 10 * ayah, "end_time": 10 * ayah + 7}
                    for ayah in range(1, count + 1)]
                if chapter == 1 and identifier in failed_fatihah:
                    rows[-1]["end_time"] = rows[-1]["start_time"]  # Retained unchanged; never repaired.
                if bad_chapter == (identifier, chapter):
                    rows.pop()
                self.payloads[self.timing_url(identifier, chapter)] = self.json(rows)
        self.payloads[additional.source.MP3_RECITERS] = self.json({"reciters": reciters})
        self.payloads[additional.source.MP3_TIMED_READS] = self.json(reads)

    @staticmethod
    def json(value):
        return (json.dumps(value, indent=2) + "\n").encode()

    @staticmethod
    def timing_url(identifier, chapter):
        return f"https://www.mp3quran.net/api/v3/ayat_timing?surah={chapter}&read={identifier}"

    def fetch(self, url, *args, **kwargs):
        with self.lock:
            self.requests.append(url)
        if url not in self.payloads:
            raise additional.AcquisitionError("fixture source missing")
        return self.payloads[url], {"requestedUrl": url, "finalUrl": url, "contentType": "fixture-only"}


class AdditionalReciterAcquisitionTests(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        self.output = Path(self.directory.name) / "evidence"

    def acquire(self, fetcher, identifiers=(112, 54)):
        with mock.patch.object(additional.source, "Fetcher", return_value=fetcher):
            return additional.acquire(self.output, identifiers=identifiers)

    def test_default_candidate_order_excludes_existing_reader(self):
        self.assertEqual((112, 54, 53, 74, 31, 5), additional.candidate_ids(additional.DEFAULT_CANDIDATES))
        for identifiers in ((), (123,), (112, 123), (112, 112), (True,), (0,), (-1,), (2**31,),
                            (112, 54, 53, 74, 31, 5, 62)):
            with self.subTest(identifiers=identifiers), self.assertRaises(additional.AcquisitionError):
                additional.candidate_ids(identifiers)

    def test_full_valid_first_candidate_is_exact_and_second_candidate_is_never_requested(self):
        fetcher = FakeFetcher()
        manifest = self.acquire(fetcher)
        self.assertEqual("ALL_114_ADDITIONAL_CHAPTER_TIMINGS_VALIDATED", manifest["status"])
        self.assertEqual(112, manifest["selectedReadId"])
        self.assertEqual(6236, manifest["audioEvidence"]["canonicalVerses"])
        self.assertFalse(manifest["recordingsDownloaded"])
        self.assertEqual({"status": "PENDING", "reviewer": None, "approvedAt": None}, manifest["editorialReview"])
        self.assertFalse(any("read=54" in url or "read=123" in url or url.endswith(".mp3") for url in fetcher.requests))
        runtime = json.loads((self.output / manifest["audioRuntimeManifest"]).read_bytes())
        self.assertEqual(112, runtime["reciter"]["readId"])
        self.assertEqual(set(map(str, range(1, 115))), set(runtime["chapters"]))
        for chapter in range(1, 115):
            file = self.output / f"candidates/read-112/audio/timings/{chapter:03}.json"
            self.assertEqual(fetcher.payloads[fetcher.timing_url(112, chapter)], file.read_bytes())
            self.assertEqual(hashlib.sha256(file.read_bytes()).hexdigest(), runtime["chapters"][str(chapter)]["sha256"])

    def test_failed_fatihah_is_preserved_without_renumbering_and_next_exact_candidate_can_pass(self):
        fetcher = FakeFetcher(failed_fatihah=(112,))
        manifest = self.acquire(fetcher)
        self.assertEqual(54, manifest["selectedReadId"])
        self.assertEqual("CANONICAL_FATIHAH", manifest["candidateAttempts"][0]["stage"])
        raw = (self.output / "candidates/read-112/audio-preflight/chapter-001.json").read_bytes()
        self.assertEqual(fetcher.payloads[fetcher.timing_url(112, 1)], raw)
        last = json.loads(raw)[-1]
        self.assertEqual(last["start_time"], last["end_time"])
        self.assertFalse((self.output / "candidates/read-112/audio/mp3quran-manifest.json").exists())
        self.assertFalse(any("read=123" in url for url in fetcher.requests))

    def test_fatihah_pass_does_not_hide_later_chapter_failure(self):
        fetcher = FakeFetcher(bad_chapter=(112, 2))
        manifest = self.acquire(fetcher)
        self.assertEqual(54, manifest["selectedReadId"])
        self.assertEqual("ALL_CANONICAL_CHAPTERS", manifest["candidateAttempts"][0]["stage"])
        raw = (self.output / "candidates/read-112/audio/timings/002.json").read_bytes()
        self.assertEqual(fetcher.payloads[fetcher.timing_url(112, 2)], raw)
        self.assertFalse((self.output / "candidates/read-112/audio/mp3quran-manifest.json").exists())
        errors = json.loads((self.output / "candidates/read-112/mp3quran-timing-errors.json").read_bytes())
        self.assertEqual([2], [row["chapter"] for row in errors])

    def test_zero_through_six_fatihah_source_keys_are_never_reassigned_to_one_through_seven(self):
        fetcher = FakeFetcher()
        url = fetcher.timing_url(112, 1)
        rows = json.loads(fetcher.payloads[url])[:-1]
        fetcher.payloads[url] = fetcher.json(rows)
        manifest = self.acquire(fetcher)
        self.assertEqual(54, manifest["selectedReadId"])
        original = (self.output / "candidates/read-112/audio-preflight/chapter-001.json").read_bytes()
        self.assertEqual(fetcher.payloads[url], original)
        self.assertEqual(list(range(7)), [row["ayah"] for row in json.loads(original)])
        self.assertFalse((self.output / "candidates/read-112/audio/mp3quran-manifest.json").exists())

    def test_all_explicit_candidates_rejected_does_not_consider_other_fresh_source_reads(self):
        fetcher = FakeFetcher(identifiers=(112, 54, 123), failed_fatihah=(112, 54))
        manifest = self.acquire(fetcher)
        self.assertEqual("INCOMPLETE", manifest["status"])
        self.assertIsNone(manifest["selectedReadId"])
        self.assertEqual([112, 54], [row["readId"] for row in manifest["candidateAttempts"]])
        self.assertFalse(any("read=123" in url for url in fetcher.requests))
        self.assertEqual([], list(self.output.rglob("mp3quran-manifest.json")))
        archive, header = additional.transport_archive(self.output)
        self.assertEqual("INCOMPLETE", header["status"])
        self.assertGreater(len(archive), 0)

    def test_permission_is_required_before_fetching_reciter_or_timing_data(self):
        fetcher = FakeFetcher(permission=False)
        manifest = self.acquire(fetcher)
        self.assertEqual("INCOMPLETE", manifest["status"])
        self.assertNotIn("publisherPermission", manifest)
        self.assertEqual([additional.source.MP3_TERMS], fetcher.requests)
        self.assertEqual(fetcher.payloads[additional.source.MP3_TERMS], (self.output / "mp3quran-policy.html").read_bytes())

    def test_unique_complete_source_identity_is_required(self):
        fetcher = FakeFetcher(identifiers=(112,), duplicate_identity=True)
        manifest = self.acquire(fetcher, (112,))
        self.assertEqual("SOURCE_IDENTITY", manifest["candidateAttempts"][0]["stage"])
        self.assertIsNone(manifest["selectedReadId"])
        self.assertFalse(any("ayat_timing?" in url for url in fetcher.requests))

    def test_candidate_server_cannot_move_outside_publisher_https_identity(self):
        fetcher = FakeFetcher(identifiers=(112,))
        reciters = json.loads(fetcher.payloads[additional.source.MP3_RECITERS])
        reciters["reciters"][0]["moshaf"][0]["server"] = "https://evil.test/fixture/"
        fetcher.payloads[additional.source.MP3_RECITERS] = fetcher.json(reciters)
        manifest = self.acquire(fetcher, (112,))
        self.assertIsNone(manifest["selectedReadId"])
        self.assertEqual("SOURCE_IDENTITY", manifest["candidateAttempts"][0]["stage"])

    def test_timed_identity_cannot_be_duplicated_partial_other_rewaya_or_foreign_server(self):
        fetcher = FakeFetcher(identifiers=(112,))
        reciters = fetcher.payloads[additional.source.MP3_RECITERS]
        reads = json.loads(fetcher.payloads[additional.source.MP3_TIMED_READS])
        bad_lists = [reads + reads, [{**reads[0], "soar_count": 113}],
                     [{**reads[0], "rewaya": "Other secular edition fixture"}],
                     [{**reads[0], "folder_url": reads[0]["folder_url"].rstrip("/")}]]
        for rows in bad_lists:
            with self.subTest(rows=rows), self.assertRaises(additional.AcquisitionError):
                additional.exact_selection(reciters, fetcher.json(rows), 112)

    def test_pinned_original_metadata_is_required_before_network(self):
        root = Path(self.directory.name) / "repo"
        metadata = root / "app/src/main/assets/quran/quran-data.xml"
        metadata.parent.mkdir(parents=True)
        metadata.write_bytes(b"Secular fixture, not canonical metadata.")
        fetcher = FakeFetcher()
        with mock.patch.object(additional.source, "Fetcher", return_value=fetcher):
            manifest = additional.acquire(self.output, (112,), root=root)
        self.assertEqual("INCOMPLETE", manifest["status"])
        self.assertEqual([], fetcher.requests)
        self.assertIn("original Tanzil bytes", manifest["reason"])

    def test_evidence_transport_preserves_every_recorded_byte_and_hash(self):
        manifest = self.acquire(FakeFetcher(identifiers=(112,)), (112,))
        payload, header = additional.transport_archive(self.output)
        self.assertEqual(hashlib.sha256(payload).hexdigest(), header["archiveSha256"])
        with zipfile.ZipFile(io.BytesIO(payload)) as archive:
            index = json.loads(archive.read("transport-index.json"))
            self.assertEqual(len(index["files"]) + 1, header["files"])
            for record in index["files"]:
                original = (self.output / record["path"]).read_bytes()
                self.assertEqual(original, archive.read(record["path"]))
                self.assertEqual(len(original), record["bytes"])
                self.assertEqual(hashlib.sha256(original).hexdigest(), record["sha256"])
            self.assertEqual(manifest, json.loads(archive.read("acquisition-manifest.json")))
        self.assertEqual(payload, additional.transport_archive(self.output)[0])

    def test_chunked_log_payload_can_be_reassembled_and_matches_complete_archive(self):
        self.acquire(FakeFetcher(failed_fatihah=(112, 54)))
        output = io.StringIO()
        with mock.patch.object(additional, "LOG_CHUNK_CHARACTERS", 120):
            metadata = additional.emit_transport(self.output, stream=output)
        lines = output.getvalue().splitlines()
        self.assertTrue(lines[0].startswith("QG_ADDITIONAL_RECITER_TRANSPORT "))
        encoded = ""
        parts = [line for line in lines if line.startswith("QG_ADDITIONAL_RECITER_PART ")]
        self.assertEqual(metadata["parts"], len(parts))
        for index, line in enumerate(parts, 1):
            prefix, sequence, chunk = line.split(" ")
            self.assertEqual(f"{index}/{len(parts)}", sequence)
            encoded += chunk
        payload = base64.b64decode(encoded, validate=True)
        self.assertEqual(metadata["base64Characters"], len(encoded))
        self.assertEqual(metadata["archiveSha256"], hashlib.sha256(payload).hexdigest())
        self.assertEqual(payload, additional.transport_archive(self.output)[0])
        self.assertEqual("QG_ADDITIONAL_RECITER_END " + metadata["archiveSha256"], lines[-1])

    def test_tampered_evidence_cannot_be_transported(self):
        self.acquire(FakeFetcher(permission=False))
        (self.output / "mp3quran-policy.html").write_bytes(b"tampered fixture")
        with self.assertRaises(additional.AcquisitionError):
            additional.transport_archive(self.output)

    def test_base64_size_limit_is_checked_before_any_partial_log_payload(self):
        self.acquire(FakeFetcher(permission=False))
        output = io.StringIO()
        with mock.patch.object(additional, "MAX_LOG_PAYLOAD_BYTES", 1), self.assertRaises(additional.AcquisitionError):
            additional.emit_transport(self.output, stream=output)
        self.assertEqual("", output.getvalue())

    def test_uncompressed_complete_transport_is_bounded_before_log_output(self):
        self.acquire(FakeFetcher(permission=False))
        output = io.StringIO()
        with mock.patch.object(additional, "MAX_ARTIFACT_BYTES", 1), self.assertRaises(additional.AcquisitionError):
            additional.emit_transport(self.output, stream=output)
        self.assertEqual("", output.getvalue())

    def test_manifest_cannot_redirect_transport_to_external_file(self):
        self.acquire(FakeFetcher(permission=False))
        manifest_path = self.output / "acquisition-manifest.json"
        manifest = json.loads(manifest_path.read_bytes())
        for path in ("../outside", "/tmp/outside", "nested/../../outside", "nested\\outside"):
            manifest["artifacts"][0]["path"] = path
            manifest_path.write_text(json.dumps(manifest))
            with self.subTest(path=path), self.assertRaises(additional.AcquisitionError):
                additional.transport_archive(self.output)

    def test_output_and_saved_evidence_symlinks_are_refused(self):
        destination = Path(self.directory.name) / "destination"
        destination.mkdir()
        self.output.symlink_to(destination, target_is_directory=True)
        with self.assertRaises(additional.AcquisitionError):
            additional.acquire(self.output, (112,))
        self.output.unlink()
        self.acquire(FakeFetcher(permission=False))
        policy = self.output / "mp3quran-policy.html"
        actual = destination / "policy"
        actual.write_bytes(policy.read_bytes())
        policy.unlink()
        policy.symlink_to(actual)
        with self.assertRaises(additional.AcquisitionError):
            additional.transport_archive(self.output)

    def test_existing_output_is_never_overwritten(self):
        self.output.mkdir()
        original = self.output / "existing"
        original.write_bytes(b"preserved secular fixture")
        with self.assertRaises(additional.AcquisitionError):
            additional.acquire(self.output, (112,))
        self.assertEqual(b"preserved secular fixture", original.read_bytes())

    def test_local_cli_cannot_start_acquisition(self):
        with mock.patch.dict(additional.os.environ, {"GITHUB_ACTIONS": "false"}), \
                mock.patch.object(additional.source, "Fetcher") as fetcher, redirect_stderr(io.StringIO()):
            self.assertEqual(2, additional.main(["--output", str(self.output)]))
        fetcher.assert_not_called()
        self.assertFalse(self.output.exists())

    def test_cli_returns_failure_and_retains_transport_when_all_candidates_are_rejected(self):
        fetcher = FakeFetcher(identifiers=(112,), failed_fatihah=(112,))
        output = io.StringIO()
        with mock.patch.dict(additional.os.environ, {"GITHUB_ACTIONS": "true"}), \
                mock.patch.object(additional.source, "Fetcher", return_value=fetcher), redirect_stdout(output):
            result = additional.main(["--output", str(self.output), "--candidate-read", "112", "--emit-log-payload"])
        self.assertEqual(1, result)
        self.assertIn('"selectedReadId": null', output.getvalue())
        self.assertIn("QG_ADDITIONAL_RECITER_END ", output.getvalue())


if __name__ == "__main__":
    unittest.main()
