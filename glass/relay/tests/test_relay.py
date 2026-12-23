import json
import sys
from pathlib import Path

import pytest
from fastapi.testclient import TestClient
from starlette.websockets import WebSocketDisconnect

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import relay  # noqa: E402


@pytest.fixture()
def client():
    relay.rooms.clear()
    with TestClient(relay.app) as c:
        yield c
    relay.rooms.clear()


def recv(ws) -> dict:
    return json.loads(ws.receive_text())


def test_pairing_forwards_both_ways(client):
    with client.websocket_connect("/ws?room=ABC123&role=glasses") as g:
        assert recv(g) == {"type": "event", "name": "waiting", "decision": "ABC123"}
        with client.websocket_connect("/ws?room=ABC123&role=phone") as p:
            assert recv(p)["name"] == "paired"
            assert recv(g)["name"] == "peer_joined"
            p.send_text(json.dumps({"type": "card", "title": "Merhaba", "lines": []}))
            assert recv(g)["title"] == "Merhaba"
            g.send_text(json.dumps({"type": "input", "gesture": "pinch"}))
            assert recv(p) == {"type": "input", "gesture": "pinch"}


def test_last_state_resent_when_glasses_reconnect(client):
    with client.websocket_connect("/ws?room=ROOM42&role=glasses") as g:
        recv(g)
        with client.websocket_connect("/ws?room=ROOM42&role=phone") as p:
            recv(p)
            recv(g)  # peer_joined
            p.send_text(json.dumps({"type": "driving", "level": "L1"}))
            p.send_text(json.dumps({"type": "driving", "level": "L3"}))
            p.send_text(json.dumps({"type": "compensation", "profile": "tunnel"}))
            p.send_text(json.dumps({"type": "card", "title": "eski", "lines": []}))
            for _ in range(4):
                recv(g)
            g.close()
            assert recv(p)["name"] == "peer_left"
            with client.websocket_connect("/ws?room=ROOM42&role=glasses") as g2:
                assert recv(g2)["name"] == "paired"
                assert recv(g2) == {"type": "driving", "level": "L3"}
                assert recv(g2) == {"type": "compensation", "profile": "tunnel"}
                # kart gibi geçici mesajlar yeniden gönderilmez
                g2.send_text(json.dumps({"type": "hello", "device": "sim"}))
                recv(p)  # peer_joined
                assert recv(p)["type"] == "hello"


def test_wrong_room_code_rejected(client):
    with client.websocket_connect("/ws?room=GOOD1&role=glasses") as g:
        recv(g)
        with pytest.raises(WebSocketDisconnect) as e:
            with client.websocket_connect("/ws?room=WRONG1&role=phone") as p:
                p.receive_text()
        assert e.value.code == relay.CLOSE_UNKNOWN_ROOM


@pytest.mark.parametrize("query", ["room=ab&role=phone", "room=ABC123&role=hacker", "role=glasses", "room=A%20B%20C&role=glasses"])
def test_malformed_request_rejected(client, query):
    with pytest.raises(WebSocketDisconnect) as e:
        with client.websocket_connect(f"/ws?{query}") as ws:
            ws.receive_text()
    assert e.value.code == relay.CLOSE_BAD_REQUEST


def test_room_removed_when_empty(client):
    with client.websocket_connect("/ws?room=TEMP99&role=glasses") as g:
        recv(g)
        assert "TEMP99" in relay.rooms
    assert "TEMP99" not in relay.rooms
    assert client.get("/health").json()["rooms"] == 0


def test_scene_image_not_cached(client):
    with client.websocket_connect("/ws?room=SCENE1&role=glasses") as g:
        recv(g)
        with client.websocket_connect("/ws?room=SCENE1&role=phone") as p:
            recv(p); recv(g)
            p.send_text(json.dumps({"type": "scene", "name": "mutfak", "image": "data:image/jpeg;base64,AAAA"}))
            assert recv(g)["image"].startswith("data:")  # canlı iletilir
            assert "image" not in relay.rooms["SCENE1"].state["scene"]


# ---------------- S7: gözlük kamerası karesi (frame) ----------------

def _frame(nbytes: int = 1000, ts: int = 1) -> str:
    return json.dumps({"type": "frame", "jpeg_b64": "A" * nbytes, "w": 640, "h": 480, "ts": ts})


from contextlib import contextmanager


@contextmanager
def _pair(client, code):
    with client.websocket_connect(f"/ws?room={code}&role=glasses") as g:
        recv(g)
        with client.websocket_connect(f"/ws?room={code}&role=phone") as p:
            recv(p)
            recv(g)  # peer_joined
            yield g, p


def test_frame_telefona_iletilir(client, monkeypatch):
    monkeypatch.setattr(relay, "clock", lambda: 100.0)
    with _pair(client, "FRM001") as (g, p):
        g.send_text(_frame(200_000))  # 64 KB sınırından büyük ama kare sınırı (256 KB) içinde
        m = recv(p)
        assert m["type"] == "frame" and len(m["jpeg_b64"]) == 200_000


def test_buyuk_frame_dusurulur(client, monkeypatch):
    monkeypatch.setattr(relay, "clock", lambda: 100.0)
    with _pair(client, "FRM002") as (g, p):
        g.send_text(_frame(relay.MAX_FRAME_BYTES + 10))
        g.send_text(json.dumps({"type": "input", "gesture": "pinch"}))
        assert recv(p)["type"] == "input"  # büyük kare iletilmedi, sıradaki mesaj geldi
        assert relay.rooms["FRM002"].frames_dropped == 1


def test_hizli_frame_dusurulur(client, monkeypatch):
    t = {"now": 100.0}
    monkeypatch.setattr(relay, "clock", lambda: t["now"])
    with _pair(client, "FRM003") as (g, p):
        for i in range(3):  # aynı saniyede 3 kare: ilk 2 geçer
            g.send_text(_frame(ts=i))
        g.send_text(json.dumps({"type": "input", "gesture": "pinch"}))  # işaret: 3. kare işlendi
        got = [recv(p).get("ts", "input") for _ in range(3)]
        assert got == [0, 1, "input"]
        t["now"] = 101.5
        g.send_text(_frame(ts=9))
        assert recv(p)["ts"] == 9
        assert relay.rooms["FRM003"].frames_dropped == 1


def test_telefondan_frame_gozluge_gitmez(client, monkeypatch):
    monkeypatch.setattr(relay, "clock", lambda: 100.0)
    with _pair(client, "FRM004") as (g, p):
        p.send_text(_frame())
        p.send_text(json.dumps({"type": "card", "title": "x", "lines": []}))
        assert recv(g)["type"] == "card"


def test_frame_diske_ve_gunluge_yazilmaz(client, monkeypatch, caplog):
    import logging
    monkeypatch.setattr(relay, "clock", lambda: 100.0)
    caplog.set_level(logging.DEBUG)
    before = set(Path(relay.__file__).resolve().parent.rglob("*"))
    with _pair(client, "FRM005") as (g, p):
        g.send_text(json.dumps({"type": "frame", "jpeg_b64": "GIZLIKARE" * 100, "w": 1, "h": 1, "ts": 1}))
        recv(p)
    after = set(Path(relay.__file__).resolve().parent.rglob("*"))
    assert {x for x in after - before if "__pycache__" not in str(x) and ".pytest_cache" not in str(x)} == set()
    assert "GIZLIKARE" not in caplog.text


def test_buyuk_kare_olmayan_mesaj_dusurulur(client, monkeypatch):
    """64 KB'tan büyük ve kare olmayan mesaj (her iki yönde) iletilmez."""
    monkeypatch.setattr(relay, "clock", lambda: 100.0)
    with _pair(client, "BIG001") as (g, p):
        p.send_text(json.dumps({"type": "card", "title": "x" * 100_000, "lines": []}))
        g.send_text(json.dumps({"type": "input", "gesture": "x" * 100_000}))
        p.send_text(json.dumps({"type": "card", "title": "küçük", "lines": []}))
        g.send_text(json.dumps({"type": "input", "gesture": "pinch"}))
        assert recv(g)["title"] == "küçük"
        assert recv(p)["gesture"] == "pinch"


def test_dusurulen_kare_sayisi_health_de_gorunur(client, monkeypatch):
    monkeypatch.setattr(relay, "clock", lambda: 100.0)
    relay.stats["frames_dropped"] = 0
    with _pair(client, "FRM009") as (g, p):
        for i in range(3):
            g.send_text(_frame(ts=i))
        g.send_text(json.dumps({"type": "input", "gesture": "pinch"}))
        for _ in range(3):
            recv(p)
    # oda kapandıktan sonra da toplam korunur (yalnızca sayı; içerik yok)
    assert client.get("/health").json()["frames_dropped"] == 1
