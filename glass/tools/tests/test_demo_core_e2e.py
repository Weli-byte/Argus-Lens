"""V1 uçtan uca: gerçek çekirdek (masaüstü telefon) + relay + Python gözlük istemcisi.

Desk derlenmemişse (cd glass/android && ./gradlew :desk:installDist) testler atlanır.
"""
from __future__ import annotations

import base64
import json
import queue
import socket
import subprocess
import sys
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

import pytest

TOOLS = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(TOOLS))
from fake_sensors import DESK, java_env  # noqa: E402

RELAY_DIR = TOOLS.parent / "relay"
# JPEG imzalı küçük bayt dizisi (yalnızca bellekte; sahte Lens çözmez)
TINY_JPEG = bytes([0xFF, 0xD8, 0xFF, 0xE0]) + bytes(32) + bytes([0xFF, 0xD9])

pytestmark = pytest.mark.skipif(not DESK.exists(), reason="masaüstü telefon derlenmemiş (:desk:installDist)")


def free_port() -> int:
    with socket.socket() as s:
        s.bind(("127.0.0.1", 0))
        return s.getsockname()[1]


def wait_port(port: int, timeout: float = 15.0) -> None:
    end = time.time() + timeout
    while time.time() < end:
        with socket.socket() as s:
            if s.connect_ex(("127.0.0.1", port)) == 0:
                return
        time.sleep(0.2)
    raise TimeoutError(f"port {port} açılmadı")


@pytest.fixture
def relay():
    port = free_port()
    p = subprocess.Popen([sys.executable, "-m", "uvicorn", "relay:app", "--host", "127.0.0.1", "--port", str(port)],
                         cwd=RELAY_DIR, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    try:
        wait_port(port)
        yield f"ws://127.0.0.1:{port}"
    finally:
        p.terminate()
        p.wait(timeout=10)


@pytest.fixture
def fake_lens():
    """Sahte Argus Lens: gelen gövdeyi kaydeder, sabit bir tespit döner."""
    bodies: list[bytes] = []

    class H(BaseHTTPRequestHandler):
        def do_POST(self):  # noqa: N802
            n = int(self.headers.get("Content-Length", 0))
            bodies.append(self.rfile.read(n))
            out = json.dumps({"objects": [{"name": "vazo", "name_en": "vase", "translated": True,
                                           "box": [0.1, 0.1, 0.2, 0.2], "conf": 0.9}], "ms": 5}).encode()
            self.send_response(200)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(out)))
            self.end_headers()
            self.wfile.write(out)

        def log_message(self, *a):
            pass

    srv = ThreadingHTTPServer(("127.0.0.1", 0), H)
    threading.Thread(target=srv.serve_forever, daemon=True).start()
    yield f"http://127.0.0.1:{srv.server_address[1]}", bodies
    srv.shutdown()


class Glasses:
    """Senkron gözlük istemcisi: gelenleri kuyruğa alır."""

    def __init__(self, relay: str, room: str):
        from websockets.sync.client import connect

        self.ws = connect(f"{relay}/ws?room={room}&role=glasses")
        self.inbox: queue.Queue = queue.Queue()
        threading.Thread(target=self._read, daemon=True).start()

    def _read(self):
        try:
            for raw in self.ws:
                self.inbox.put(json.loads(raw))
        except Exception:
            pass

    def send(self, msg: dict) -> None:
        self.ws.send(json.dumps(msg))

    def wait_for(self, pred, timeout: float = 10.0) -> dict:
        end = time.time() + timeout
        while time.time() < end:
            try:
                m = self.inbox.get(timeout=max(0.05, end - time.time()))
            except queue.Empty:
                break
            if pred(m):
                return m
        raise AssertionError("beklenen mesaj gözlüğe gelmedi")

    def close(self):
        self.ws.close()


class Desk:
    def __init__(self, relay: str, room: str, *extra: str):
        self.p = subprocess.Popen([str(DESK), "--relay", relay, "--room", room, *extra], stdin=subprocess.PIPE,
                                  stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, encoding="utf-8",
                                  env=java_env(pin_daytime=True))
        self.lines: list[dict] = []
        threading.Thread(target=self._read, daemon=True).start()

    def _read(self):
        for line in self.p.stdout:
            line = line.strip()
            if line.startswith("{"):
                try:
                    self.lines.append(json.loads(line))
                except json.JSONDecodeError:
                    pass

    def cmd(self, c: dict) -> None:
        self.p.stdin.write(json.dumps(c, ensure_ascii=False) + "\n")
        self.p.stdin.flush()

    def wait_line(self, pred, timeout: float = 10.0) -> dict:
        end = time.time() + timeout
        while time.time() < end:
            for ev in list(self.lines):
                if pred(ev):
                    return ev
            time.sleep(0.1)
        raise AssertionError(f"desk çıktısında beklenen satır yok: {self.lines[-8:]}")

    def close(self):
        try:
            self.p.stdin.close()
        except OSError:
            pass
        self.p.terminate()
        self.p.wait(timeout=10)


def start(relay: str, room: str, *extra: str) -> tuple[Glasses, Desk]:
    g = Glasses(relay, room)
    d = Desk(relay, room, *extra)
    g.wait_for(lambda m: m.get("type") == "event" and m.get("name") in ("peer_joined", "paired"), 20)
    g.send({"type": "hello", "device": "test"})
    return g, d


def test_kare_lense_gider_kutular_gozluge_doner(relay, fake_lens):
    lens_url, bodies = fake_lens
    g, d = start(relay, "E2ELNS", "--lens", lens_url)
    try:
        time.sleep(1.0)
        g.send({"type": "frame", "jpeg_b64": base64.b64encode(TINY_JPEG).decode(), "w": 1, "h": 1, "ts": 1})
        det = g.wait_for(lambda m: m.get("type") == "detect", 15)
        assert any(o["label"].lower().startswith("vazo") for o in det["objects"])
        assert bodies and bodies[0][:2] == b"\xff\xd8"
        d.wait_line(lambda ev: "lens" in ev and "ms" in ev["lens"])
    finally:
        g.close()
        d.close()


def _consent_flow(relay: str, room: str, gesture: str) -> Desk:
    g, d = start(relay, room, "--mailto", "off")
    try:
        time.sleep(1.0)
        d.cmd({"consent": "mail"})
        c = g.wait_for(lambda m: m.get("type") == "consent", 10)
        g.send({"type": "event", "name": "consent_shown", "id": c["id"]})
        time.sleep(0.7)  # ilk 600 ms içindeki pinch sayılmaz
        g.send({"type": "input", "gesture": gesture})
        d.wait_line(lambda ev: "audit" in ev and ev["audit"]["kind"] == "CONSENT", 10)
        time.sleep(0.5)
    finally:
        g.close()
    return d


def test_pinch_onayi_mail_taslagi_calistirir(relay):
    d = _consent_flow(relay, "E2EOK1", "pinch")
    try:
        au = d.wait_line(lambda ev: "audit" in ev and ev["audit"]["kind"] == "CONSENT")["audit"]
        assert au["decision"] == "APPROVED"
        ex = d.wait_line(lambda ev: ev.get("executed") == "mail_taslagi")
        assert "detail" in ex
    finally:
        d.close()


def test_cift_pinch_reddeder_eylem_yok(relay):
    d = _consent_flow(relay, "E2ENO1", "double_pinch")
    try:
        au = d.wait_line(lambda ev: "audit" in ev and ev["audit"]["kind"] == "CONSENT")["audit"]
        assert au["decision"] == "REJECTED"
        assert not any("executed" in ev for ev in d.lines)
    finally:
        d.close()


def test_desk_gozlukten_once_baslarsa_bekler_sonra_baglanir(relay):
    d = Desk(relay, "E2EWT1")
    try:
        time.sleep(3.0)  # oda henüz yok: relay telefonu reddeder
        assert d.p.poll() is None, "desk oda yokken kapanmamalı"
        g = Glasses(relay, "E2EWT1")
        try:
            g.wait_for(lambda m: m.get("type") == "event" and m.get("name") in ("peer_joined", "paired"), 20)
        finally:
            g.close()
    finally:
        d.close()
