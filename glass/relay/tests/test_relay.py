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
    assert client.get("/health").json() == {"ok": True, "rooms": 0}


def test_scene_image_not_cached(client):
    with client.websocket_connect("/ws?room=SCENE1&role=glasses") as g:
        recv(g)
        with client.websocket_connect("/ws?room=SCENE1&role=phone") as p:
            recv(p); recv(g)
            p.send_text(json.dumps({"type": "scene", "name": "mutfak", "image": "data:image/jpeg;base64,AAAA"}))
            assert recv(g)["image"].startswith("data:")  # canlı iletilir
            assert "image" not in relay.rooms["SCENE1"].state["scene"]
