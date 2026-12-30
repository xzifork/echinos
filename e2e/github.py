#!/usr/bin/env python3
"""github.py ADDRESS DIR: GitHub as the app sees it, for an emulator, and nothing of it leaves this machine.

Answers on ADDRESS: port 443 is api.github.com (the newest release), github.com (which sends a download on, as GitHub does)
and release-assets.githubusercontent.com (the file, whole or from a byte on). Port 53 is the emulator's DNS: GitHub's names
lead here, what Android asks to find out whether it is online leads to the real internet, and no other name exists, so
Google's apps do not update themselves during a test. DIR has the certificate (server.pem) and the APKs.

Port 8000 on 127.0.0.1 sets what the server does, for example /set?version=0.5.0&rate=300000:
  version   the published version; none: there is no release
  file      the APK behind it in DIR
  damaged   1: one byte of the download is wrong
  rate      bytes a second
  real      names that lead to the real internet all the same, with commas between them
  url       where the file is, if not here
"""
import hashlib
import json
import socket
import ssl
import sys
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import parse_qsl, urlparse

ADDRESS, DIR = sys.argv[1], Path(sys.argv[2])
API, SITE, FILES = "api.github.com", "github.com", "release-assets.githubusercontent.com"
ONLINE = {"connectivitycheck.gstatic.com", "www.google.com", "play.googleapis.com"}
settings = {"version": "", "file": "", "damaged": "", "rate": "0", "real": "", "url": ""}


def log(*words):
    print(time.strftime("%H:%M:%S"), *words, flush=True)


class GitHub(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def setup(self):
        self.request.settimeout(60)
        super().setup()

    def log_message(self, *_):
        pass

    def answer(self, code, body=b"", **headers):
        log(code, self.headers["Host"], self.path, self.headers["Range"] or "", "|", self.headers["User-Agent"])
        self.send_response(code)
        for name, value in {"Content-Length": len(body), **headers}.items():
            self.send_header(name.replace("_", "-"), str(value))
        self.end_headers()

    def do_GET(self):
        host, path = self.headers["Host"].removesuffix(":443"), urlparse(self.path).path
        version, file = settings["version"], DIR / settings["file"]
        name = f"Echinos-{version}.apk"
        if host == API and path == "/repos/xzifork/echinos/releases/latest" and version:
            apk = file.read_bytes()
            body = json.dumps({"tag_name": f"v{version}", "draft": False, "prerelease": False, "assets": [{
                "name": name, "size": len(apk), "digest": "sha256:" + hashlib.sha256(apk).hexdigest(),
                "browser_download_url": settings["url"] or f"https://{SITE}/xzifork/echinos/releases/download/v{version}/{name}",
            }]}).encode()
            self.answer(200, body, Content_Type="application/json; charset=utf-8")
            self.wfile.write(body)
        elif host == SITE and version and path == f"/xzifork/echinos/releases/download/v{version}/{name}":
            self.answer(302, Location=f"https://{FILES}/{name}?sig=made-up")
        elif host == FILES and path == f"/{name}":
            self.send_file(file.read_bytes(), name)
        else:
            self.answer(404)

    def send_file(self, apk, name):
        if settings["damaged"]:
            apk = apk[:-1000] + bytes([apk[-1000] ^ 1]) + apk[-999:]
        start = int((self.headers["Range"] or "bytes=0-").removeprefix("bytes=").split("-")[0])
        rest = apk[start:]
        headers = {"Content_Range": f"bytes {start}-{len(apk) - 1}/{len(apk)}"} if start else {}
        self.answer(206 if start else 200, rest, Accept_Ranges="bytes", ETag=f'"{hashlib.md5(apk).hexdigest()}"',
                    Content_Type="application/octet-stream", Content_Disposition=f"attachment; filename={name}", **headers)
        step, sent = 16384, 0
        try:
            while sent < len(rest):
                self.wfile.write(rest[sent:sent + step])
                sent += step
                rate = int(settings["rate"])
                if rate:
                    time.sleep(step / rate)
            log("sent the file from byte", start)
        except OSError as e:
            log("the download stopped near byte", start + sent, repr(e))
            self.close_connection = True


class Settings(BaseHTTPRequestHandler):
    def log_message(self, *_):
        pass

    def do_GET(self):
        settings.update(parse_qsl(urlparse(self.path).query, keep_blank_values=True))
        log("settings", settings)
        self.send_response(200)
        self.end_headers()


def resolve(name):
    if name in ONLINE or name in settings["real"].split(","):
        try:
            return socket.gethostbyname(name)
        except OSError:
            return None
    return ADDRESS if name in (API, SITE, FILES) else None


def answer_dns(server, question, sender):
    end, labels = 12, []
    while question[end]:
        labels.append(question[end + 1:end + 1 + question[end]].decode())
        end += question[end] + 1
    end += 5
    address = resolve(".".join(labels).lower())
    is_ipv4 = question[end - 4:end - 2] == b"\0\1"
    found = address is not None and is_ipv4
    reply = question[:2] + (b"\x81\x80" if address else b"\x81\x83") + b"\0\1" + (b"\0\1" if found else b"\0\0") + b"\0\0\0\0"
    reply += question[12:end]
    if found:
        reply += b"\xc0\x0c\0\1\0\1\0\0\0\1\0\4" + socket.inet_aton(address)
    server.sendto(reply, sender)


def dns():
    server = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    server.bind((ADDRESS, 53))
    while True:
        question, sender = server.recvfrom(1024)
        threading.Thread(target=answer_dns, args=(server, question, sender), daemon=True).start()


github = ThreadingHTTPServer((ADDRESS, 443), GitHub)
context = ssl.create_default_context(ssl.Purpose.CLIENT_AUTH)
context.load_cert_chain(DIR / "server.pem")
github.socket = context.wrap_socket(github.socket, server_side=True, do_handshake_on_connect=False)
for run in (dns, github.serve_forever):
    threading.Thread(target=run, daemon=True).start()
log("ready")
ThreadingHTTPServer(("127.0.0.1", 8000), Settings).serve_forever()
