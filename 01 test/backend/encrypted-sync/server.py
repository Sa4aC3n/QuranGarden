#!/usr/bin/env python3
"""Optional self-hosted encrypted snapshot endpoint. No external service is provisioned.

Bind to loopback behind an HTTPS reverse proxy. Family tokens are configured as SHA-256
hashes, backups are AES-GCM ciphertext, and every write requires HTTP compare-and-swap.
"""
from __future__ import annotations

import argparse
import hashlib
import hmac
import json
import re
import sqlite3
import struct
from contextlib import contextmanager
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import urlsplit

MAX_BYTES = 16 * 1024 * 1024 + 128
PATH = re.compile(r"^/families/([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})/snapshot$")
ETAG = re.compile(r'^"([0-9]{1,19})"$')


class SnapshotStore:
    def __init__(self, path: str):
        self.path = path
        with self.connect() as database:
            database.execute("CREATE TABLE IF NOT EXISTS snapshots (family_id TEXT PRIMARY KEY, revision INTEGER NOT NULL, ciphertext BLOB NOT NULL)")

    @contextmanager
    def connect(self):
        database = sqlite3.connect(self.path, timeout=15)
        try:
            database.execute("PRAGMA journal_mode=WAL")
            with database:
                yield database
        finally:
            database.close()

    def get(self, family_id: str):
        with self.connect() as database:
            return database.execute("SELECT revision, ciphertext FROM snapshots WHERE family_id = ?", (family_id,)).fetchone()

    def put(self, family_id: str, ciphertext: bytes, expected: int | None):
        # Serialized CAS, including races creating the first snapshot.
        with self.connect() as database:
            database.execute("BEGIN IMMEDIATE")
            row = database.execute("SELECT revision FROM snapshots WHERE family_id = ?", (family_id,)).fetchone()
            if (row is None and expected is not None) or (row is not None and row[0] != expected):
                return None
            revision = 1 if row is None else row[0] + 1
            if revision >= 2**63:
                raise ValueError("Revision exhausted")
            database.execute("INSERT INTO snapshots(family_id, revision, ciphertext) VALUES(?,?,?) ON CONFLICT(family_id) DO UPDATE SET revision=excluded.revision, ciphertext=excluded.ciphertext",
                             (family_id, revision, ciphertext))
            return revision


def validate_ciphertext(value: bytes):
    if not 64 <= len(value) <= MAX_BYTES or struct.unpack(">III", value[:12]) != (0x51474531, 1, 210_000):
        raise ValueError("Invalid encrypted backup envelope")


def load_tokens(path: Path):
    # Only hashes enter the backend config. Tokens/headers/ciphertext are never logged.
    values = json.loads(path.read_text(encoding="utf-8"))
    if not isinstance(values, dict) or len(values) > 10_000:
        raise ValueError("Invalid family token configuration")
    for family, digest in values.items():
        if not PATH.fullmatch(f"/families/{family}/snapshot") or not isinstance(digest, str) or not re.fullmatch("[0-9a-f]{64}", digest):
            raise ValueError("Invalid family token configuration")
    return values


def handler(store: SnapshotStore, tokens: dict[str, str]):
    class Handler(BaseHTTPRequestHandler):
        protocol_version = "HTTP/1.1"

        def setup(self):
            super().setup()
            self.connection.settimeout(30)

        def log_message(self, *_args):
            # Reverse-proxy access logs should likewise omit Authorization and request bodies.
            pass

        def reply(self, code: int, body: bytes = b"", revision: int | None = None):
            self.send_response(code)
            self.send_header("Content-Type", "application/octet-stream")
            self.send_header("Content-Length", str(len(body)))
            self.send_header("Cache-Control", "no-store")
            self.send_header("Connection", "close")
            if revision is not None:
                self.send_header("ETag", f'"{revision}"')
            self.end_headers()
            if body:
                self.wfile.write(body)
            self.close_connection = True

        def family(self):
            parsed = urlsplit(self.path)
            match = PATH.fullmatch(parsed.path)
            if not match or parsed.query or parsed.fragment:
                self.reply(404)
                return None
            family = match.group(1)
            supplied = self.headers.get("Authorization", "")
            expected = tokens.get(family)
            if not supplied.startswith("Bearer ") or not expected or len(supplied) > 4103:
                self.reply(401)
                return None
            try:
                digest = hashlib.sha256(supplied[7:].encode("ascii", errors="strict")).hexdigest()
            except UnicodeEncodeError:
                self.reply(401)
                return None
            if not hmac.compare_digest(digest, expected):
                self.reply(401)
                return None
            return family

        def do_GET(self):
            family = self.family()
            if family is None:
                return
            record = store.get(family)
            if record is None:
                self.reply(404)
            else:
                self.reply(200, record[1], record[0])

        def do_PUT(self):
            family = self.family()
            if family is None:
                return
            if self.headers.get("Transfer-Encoding") or len(self.headers.get_all("Content-Length", [])) != 1 or self.headers.get("Content-Type", "").split(";")[0].strip().lower() != "application/octet-stream":
                self.reply(400)
                return
            try:
                length = int(self.headers.get("Content-Length", "-1"))
            except ValueError:
                self.reply(400)
                return
            if not 64 <= length <= MAX_BYTES:
                self.reply(413)
                return
            match = ETAG.fullmatch(self.headers.get("If-Match", ""))
            initial = self.headers.get("If-None-Match") == "*"
            if (match is None) == (not initial):
                self.reply(428)
                return
            expected = int(match.group(1)) if match else None
            ciphertext = self.rfile.read(length)
            try:
                if len(ciphertext) != length:
                    raise ValueError("Truncated ciphertext")
                validate_ciphertext(ciphertext)
            except ValueError:
                self.reply(400)
                return
            revision = store.put(family, ciphertext, expected)
            self.reply(412 if revision is None else 200, revision=revision)

    return Handler


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--database", required=True)
    parser.add_argument("--token-hashes", type=Path, required=True)
    parser.add_argument("--port", type=int, default=8081)
    options = parser.parse_args()
    tokens = load_tokens(options.token_hashes)
    server = ThreadingHTTPServer(("127.0.0.1", options.port), handler(SnapshotStore(options.database), tokens))
    server.serve_forever()


if __name__ == "__main__":
    main()
