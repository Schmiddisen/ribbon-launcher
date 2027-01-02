"""python3 -m unittest discover server"""
import hashlib
import hmac
import http.client
import json
import os
import tempfile
import threading
import time
import unittest

import ribbon_push as rp

NONCE = "00112233445566778899aabbccddeeff"
KEY = "pässword".encode()


class PushTest(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.TemporaryDirectory()
        self.put("a ü+.epub", b"book")
        self.put("notes.txt", b"no")
        self.put(".hidden.epub", b"no")
        handler = type("H", (rp.Handler,), {"key": KEY, "folder": rp.Folder(self.dir.name), "progress": rp.Progress(os.path.join(self.dir.name, "progress.json"))})
        threading.Thread(target=handler.folder.watch, daemon=True).start()
        self.server = rp.Server(("127.0.0.1", 0), handler)
        threading.Thread(target=self.server.serve_forever, daemon=True).start()

    def tearDown(self):
        self.server.shutdown()
        self.server.server_close()
        self.dir.cleanup()

    def put(self, name, data):
        with open(os.path.join(self.dir.name, name), "wb") as f:
            f.write(data)

    def sign(self, text):
        return hmac.new(KEY, text.encode(), hashlib.sha256).hexdigest()

    def get(self, path, auth=None):
        c = http.client.HTTPConnection("127.0.0.1", self.server.server_port, timeout=8)
        c.request("GET", path, headers={"X-Ribbon-Nonce": NONCE, "X-Ribbon-Auth": auth or self.sign("GET\n%s\n%s" % (path, NONCE))})
        return c.getresponse()

    def proof(self, body):
        return self.sign("OK\n%s\n%s" % (NONCE, hashlib.sha256(body).hexdigest()))

    def test_signature_matches_the_app(self):
        self.assertEqual("188c9862b99129b0ceb875daa110e7152191b512f72324b67d4d9f08d817b1dd", self.sign("GET\n/ribbon/1/list\n" + NONCE))

    def test_list_and_file(self):
        r = self.get("/ribbon/1/list")
        body = r.read()
        self.assertEqual(self.proof(body), r.headers["X-Ribbon-Proof"])
        self.assertEqual([("a ü+.epub", 4)], [(f["name"], f["size"]) for f in json.loads(body)["files"]])
        r = self.get("/ribbon/1/file/a%20%C3%BC%2B.epub")
        self.assertEqual(self.proof(b"book"), r.headers["X-Ribbon-Proof"])
        self.assertEqual(b"book", r.read())

    def report(self, sent, books, auth=None):
        body = json.dumps({"sent": sent, "books": books}).encode()
        c = http.client.HTTPConnection("127.0.0.1", self.server.server_port, timeout=8)
        sign = self.sign("POST\n/ribbon/1/progress\n%s\n%s" % (NONCE, hashlib.sha256(body).hexdigest()))
        c.request("POST", "/ribbon/1/progress", body, {"X-Ribbon-Nonce": NONCE, "X-Ribbon-Auth": auth or sign})
        return c.getresponse().status

    def test_keeps_the_newest_progress_of_each_book(self):
        now = int(time.time())
        self.assertTrue(json.loads(self.get("/ribbon/1/list").read())["progress"])
        self.assertEqual(204, self.report(now - 2, [{"name": "ä.epub", "progress": 0.1}, {"name": "b.epub", "progress": 1}]))
        self.assertEqual(204, self.report(now - 1, [{"name": "ä.epub", "progress": 0.5}]))
        self.assertEqual(400, self.report(now - 1, [{"name": "ä.epub", "progress": 0.1}]), "a repetition")
        self.assertEqual(400, self.report(now - 9999, []), "an old one")
        self.assertEqual(400, self.report(now, [{}]))
        self.assertEqual(403, self.report(now, [], "0" * 64))
        with open(os.path.join(self.dir.name, "progress.json"), encoding="utf-8") as f:
            self.assertEqual({"ä.epub": 0.5, "b.epub": 1}, {n: b["progress"] for n, b in json.load(f)["books"].items()})

    def test_refuses_strangers_and_other_files(self):
        self.assertEqual(403, self.get("/ribbon/1/list", "0" * 64).status)
        for name in ("notes.txt", ".hidden.epub", "..%2Fa.epub", "%2Fetc%2Fpasswd"):
            self.assertEqual(404, self.get("/ribbon/1/file/" + name).status)

    def test_tells_at_once_when_a_book_arrives(self):
        r = self.get("/ribbon/1/wait")
        self.assertEqual(self.proof(b""), r.headers["X-Ribbon-Proof"])
        self.assertEqual(b"\n", r.readline())
        self.put("b.epub", b"new")
        self.assertEqual(b"changed\n", r.readline())
        self.assertIn(b"b.epub", self.get("/ribbon/1/list").read())


if __name__ == "__main__":
    unittest.main()
