#!/usr/bin/env python3
"""Offers the books in one folder to Ribbon and tells it the moment something new arrives.

    RIBBON_PASSWORD=... python3 ribbon_push.py /path/to/books

Needs Python 3.9 or later and nothing else. The folder is only read, never changed.
docs/PUSH.md describes the protocol.
"""
import argparse
import hashlib
import hmac
import json
import os
import re
import socket
import sys
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import unquote

PORT = 8098
KEEPALIVE = 50
TYPES = (".epub", ".pdf", ".mobi", ".azw", ".azw3", ".fb2", ".fb2.zip", ".cbz", ".cbr", ".djvu")
MOST_WAITING = 32


class Folder:
    """The finished books in a folder. Looks every second, which also works on network drives."""

    def __init__(self, path):
        self.path = path
        self.books = {}
        self.version = 0
        self.changed = threading.Condition()
        self._trouble = None
        self._before = self._look() or {}
        self.books = self._before

    def _look(self):
        out = {}
        try:
            with os.scandir(self.path) as entries:
                for e in entries:
                    if e.name.startswith(".") or not e.name.lower().endswith(TYPES) or not e.is_file(follow_symlinks=False):
                        continue
                    s = e.stat(follow_symlinks=False)
                    if s.st_size:
                        out[e.name] = (s.st_size, int(s.st_mtime))
        except OSError as e:
            if str(e) != self._trouble:
                self._trouble = str(e)
                print("cannot read the folder:", e, file=sys.stderr, flush=True)
            return None
        self._trouble = None
        return out

    def watch(self):
        while True:
            time.sleep(1)
            now = self._look()
            if now is None:
                continue
            # A file counts once it looks the same twice, so an upload in progress is left alone.
            ready = {n: v for n, v in now.items() if self._before.get(n) == v}
            self._before = now
            if ready == self.books:
                continue
            news = any(self.books.get(n) != v for n, v in ready.items())
            with self.changed:
                self.books = ready
                if news:
                    self.version += 1
                    self.changed.notify_all()


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    timeout = 60
    folder = None
    key = b""
    waiting = threading.BoundedSemaphore(MOST_WAITING)

    def do_GET(self):
        nonce = self.headers.get("X-Ribbon-Nonce", "")
        expected = self.sign("GET\n%s\n%s" % (self.path, nonce))
        given = self.headers.get("X-Ribbon-Auth", "")
        if not re.fullmatch("[0-9a-f]{32}", nonce) or not hmac.compare_digest(given.encode("latin-1", "replace"), expected.encode()):
            return self.empty(403)
        if self.path == "/ribbon/1/list":
            books = [{"name": n, "size": s, "modified": m} for n, (s, m) in sorted(self.folder.books.items())]
            body = json.dumps({"files": books}).encode()
            self.start(nonce, hashlib.sha256(body), len(body), "application/json")
            self.wfile.write(body)
        elif self.path.startswith("/ribbon/1/file/"):
            self.send_book(unquote(self.path[len("/ribbon/1/file/"):]), nonce)
        elif self.path.startswith("/ribbon/1/done/"):
            self.empty(204)
        elif self.path == "/ribbon/1/wait":
            self.wait(nonce)
        else:
            self.empty(404)

    def send_book(self, name, nonce):
        if name not in self.folder.books:  # only names from our own list, so no path can escape the folder
            return self.empty(404)
        try:
            with open(os.path.join(self.folder.path, name), "rb") as f:
                digest, size = hashlib.sha256(), 0
                while part := f.read(1 << 16):
                    digest.update(part)
                    size += len(part)
                f.seek(0)
                self.start(nonce, digest, size, "application/octet-stream")
                while size > 0 and (part := f.read(min(size, 1 << 16))):
                    self.wfile.write(part)
                    size -= len(part)
                if size:
                    self.close_connection = True
        except FileNotFoundError:
            self.empty(404)

    def wait(self, nonce):
        if not self.waiting.acquire(blocking=False):
            return self.empty(503)
        try:
            self.close_connection = True
            seen = self.folder.version
            self.start(nonce, hashlib.sha256(), None, "text/plain")
            self.wfile.write(b"\n")
            while True:
                with self.folder.changed:
                    news = self.folder.changed.wait_for(lambda: self.folder.version != seen, KEEPALIVE)
                    seen = self.folder.version
                self.wfile.write(b"changed\n" if news else b"\n")
        finally:
            self.waiting.release()

    def sign(self, text):
        return hmac.new(self.key, text.encode("utf-8", "surrogateescape"), hashlib.sha256).hexdigest()

    def start(self, nonce, digest, size, kind):
        self.send_response(200)
        self.send_header("Content-Type", kind)
        if size is None:
            self.send_header("Connection", "close")
        else:
            self.send_header("Content-Length", str(size))
        self.send_header("X-Ribbon-Proof", self.sign("OK\n%s\n%s" % (nonce, digest.hexdigest())))
        self.end_headers()

    def empty(self, status):
        self.send_response(status)
        if status != 204:
            self.send_header("Content-Length", "0")
        self.end_headers()

    def handle(self):
        try:
            super().handle()
        except (ConnectionError, TimeoutError):
            pass  # the reader went to sleep

    def log_message(self, form, *args):
        if "/wait" not in self.path_or_none() and "/list" not in self.path_or_none():
            print(self.client_address[0], form % args, flush=True)

    def path_or_none(self):
        return getattr(self, "path", None) or ""


class Server(ThreadingHTTPServer):
    daemon_threads = True

    def get_request(self):
        connection, address = super().get_request()
        connection.setsockopt(socket.SOL_SOCKET, socket.SO_KEEPALIVE, 1)
        return connection, address


def main():
    p = argparse.ArgumentParser(description="Offers a folder of books to Ribbon.")
    p.add_argument("folder")
    p.add_argument("--bind", action="append", metavar="ADDRESS", help="address to listen on, may be repeated (default: all)")
    p.add_argument("--port", type=int, default=PORT)
    a = p.parse_args()
    password = os.environ.get("RIBBON_PASSWORD", "")
    if not password:
        p.error("set RIBBON_PASSWORD to the password of your WebDAV folder")
    if not os.path.isdir(a.folder):
        p.error("no such folder: " + a.folder)
    Handler.key = password.encode()
    Handler.folder = Folder(a.folder)
    for address in a.bind or [""]:
        threading.Thread(target=Server((address, a.port), Handler).serve_forever, daemon=True).start()
    print("offering %d books on port %d" % (len(Handler.folder.books), a.port), flush=True)
    Handler.folder.watch()


if __name__ == "__main__":
    try:
        main()
    except KeyboardInterrupt:
        pass
