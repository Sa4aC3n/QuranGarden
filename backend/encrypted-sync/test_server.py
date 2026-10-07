import concurrent.futures
import hashlib
import importlib.util
import io
from pathlib import Path
import struct
import tempfile
import unittest
from types import SimpleNamespace

SPEC = importlib.util.spec_from_file_location("encrypted_sync_server", Path(__file__).with_name("server.py"))
server = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(server)


class EncryptedEndpointTest(unittest.TestCase):
    family = "00000000-0000-4000-8000-000000000001"
    second = "00000000-0000-4000-8000-000000000002"
    token = "test-only-random-family-token-123456789"
    payload = struct.pack(">III", 0x51474531, 1, 210_000) + bytes(100)

    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.store = server.SnapshotStore(str(Path(self.directory.name) / "snapshots.sqlite3"))
        tokens = {self.family: hashlib.sha256(self.token.encode()).hexdigest(),
                  self.second: hashlib.sha256(b"different-family-token-123456789").hexdigest()}
        self.handler = server.handler(self.store, tokens)

    def tearDown(self):
        self.directory.cleanup()

    def request(self, method, body=None, family=None, token=None, **headers):
        headers.update({"Authorization": f"Bearer {token or self.token}", "Content-Type": "application/octet-stream"})
        body = body or b""
        headers.update({"Content-Length": str(len(body)), "Connection": "close", "Host": "localhost"})
        request = f"{method} /families/{family or self.family}/snapshot HTTP/1.1\r\n".encode()
        request += "".join(f"{key}: {value}\r\n" for key, value in headers.items()).encode() + b"\r\n" + body
        # Execute the real HTTP parser/handler with bounded in-memory socket IO. This sandbox
        # disallows even loopback sockets; protocol/CAS behavior does not require network access.
        socket = MemorySocket(request)
        self.handler(socket, ("127.0.0.1", 0), SimpleNamespace(server_name="localhost", server_port=0))
        head, payload = socket.output.getvalue().split(b"\r\n\r\n", 1)
        lines = head.decode().split("\r\n")
        response_headers = dict(line.split(": ", 1) for line in lines[1:])
        return int(lines[0].split()[1]), response_headers.get("ETag"), payload

    def test_conditional_create_fetch_update_and_stale_write(self):
        self.assertEqual(404, self.request("GET")[0])
        self.assertEqual((200, '"1"', b""), self.request("PUT", self.payload, **{"If-None-Match": "*"}))
        self.assertEqual((200, '"1"', self.payload), self.request("GET"))
        self.assertEqual(412, self.request("PUT", self.payload, **{"If-None-Match": "*"})[0])
        self.assertEqual(200, self.request("PUT", self.payload, **{"If-Match": '"1"'})[0])
        self.assertEqual(412, self.request("PUT", self.payload, **{"If-Match": '"1"'})[0])

    def test_only_one_of_two_concurrent_writes_wins(self):
        self.request("PUT", self.payload, **{"If-None-Match": "*"})
        with concurrent.futures.ThreadPoolExecutor(2) as pool:
            statuses = list(pool.map(lambda _: self.request("PUT", self.payload, **{"If-Match": '"1"'})[0], range(2)))
        self.assertEqual([200, 412], sorted(statuses))
        self.assertEqual(2, self.store.get(self.family)[0])

    def test_token_is_scoped_to_one_family(self):
        self.assertEqual(401, self.request("GET", family=self.second)[0])
        self.assertEqual(401, self.request("PUT", self.payload, family=self.second, **{"If-None-Match": "*"})[0])
        self.assertIsNone(self.store.get(self.second))

    def test_plaintext_and_missing_conditional_headers_are_rejected(self):
        self.assertEqual(428, self.request("PUT", self.payload)[0])
        self.assertEqual(400, self.request("PUT", b"plaintext" * 16, **{"If-None-Match": "*"})[0])
        self.assertIsNone(self.store.get(self.family))

    def test_ciphertext_size_and_kdf_parameters_are_bounded(self):
        with self.assertRaises(ValueError):
            server.validate_ciphertext(b"short")
        with self.assertRaises(ValueError):
            server.validate_ciphertext(struct.pack(">III", 0x51474531, 1, 2**31) + bytes(100))


class MemorySocket:
    def __init__(self, request):
        self.input = io.BytesIO(request)
        self.output = io.BytesIO()

    def settimeout(self, _timeout):
        pass

    def makefile(self, _mode, _size=-1):
        return self.input

    def sendall(self, value):
        self.output.write(value)


if __name__ == "__main__":
    unittest.main()
