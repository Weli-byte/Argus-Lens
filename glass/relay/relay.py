"""Argus Glass aktarım sunucusu (relay).

Telefon ile gözlük simülasyonunu bir oda koduyla eşleştirir ve JSON mesajlarını iki yöne iletir.

Akış:
  1. Gözlük (web simülasyonu) `/ws?room=KOD&role=glasses` ile bağlanır; oda yoksa oluşur.
     Kod ekranda gösterilir.
  2. Telefon aynı kodla `/ws?room=KOD&role=phone` bağlanır. Oda yoksa (yanlış kod) bağlantı
     4404 koduyla reddedilir. Biçimsiz kod 4400 ile reddedilir.
  3. Telefondan gelen durum mesajları (driving, compensation, scene) odada saklanır; gözlük yeniden
     bağlandığında son durum hemen tekrar gönderilir.

Relay mesaj içeriğini yorumlamaz, kare/ses saklamaz, mesajları günlüğe yazmaz.

S7: gözlük (simülatörün web kamerası) `frame` mesajıyla kamera karesini telefona gönderir — gerçek gözlükte
DAT kamera akışının taklidi. Kare yalnızca gözlükten telefona gider, `MAX_FRAME_BYTES` ve oda başına
saniyede `MAX_FRAMES_PER_S` sınırını aşan kare düşürülür (yalnızca sayaç artar, içerik hiçbir yere yazılmaz).

Çalıştırma:  python -m uvicorn relay:app --host 0.0.0.0 --port 8765
"""
from __future__ import annotations

import json
import os
import re
import time
from collections import deque
from dataclasses import dataclass, field

from pathlib import Path

from fastapi import FastAPI, WebSocket, WebSocketDisconnect
from fastapi.staticfiles import StaticFiles

ROOM_RE = re.compile(r"^[A-Z0-9]{4,8}$")
STATE_TYPES = ("driving", "compensation", "scene")
MAX_MESSAGE_BYTES = 64 * 1024
MAX_FRAME_BYTES = 256 * 1024
MAX_FRAMES_PER_S = 2
clock = time.monotonic  # testlerde değiştirilir
stats = {"frames_dropped": 0}  # tüm odalar, sunucu açık kaldıkça; /health'te görünür

CLOSE_BAD_REQUEST = 4400
CLOSE_UNKNOWN_ROOM = 4404
CLOSE_REPLACED = 4409


@dataclass
class Room:
    phone: WebSocket | None = None
    glasses: WebSocket | None = None
    state: dict[str, str] = field(default_factory=dict)
    frame_times: deque = field(default_factory=deque)
    frames_dropped: int = 0

    def drop_frame(self) -> None:
        self.frames_dropped += 1
        stats["frames_dropped"] += 1

    def frame_allowed(self) -> bool:
        now = clock()
        while self.frame_times and now - self.frame_times[0] >= 1.0:
            self.frame_times.popleft()
        if len(self.frame_times) >= MAX_FRAMES_PER_S:
            return False
        self.frame_times.append(now)
        return True

    def peer_of(self, role: str) -> WebSocket | None:
        return self.glasses if role == "phone" else self.phone

    def empty(self) -> bool:
        return self.phone is None and self.glasses is None


app = FastAPI(title="Argus Glass relay")
rooms: dict[str, Room] = {}


@app.get("/health")
def health() -> dict:
    return {"ok": True, "rooms": len(rooms), "frames_dropped": stats["frames_dropped"]}


async def _safe_send(ws: WebSocket | None, text: str) -> None:
    if ws is None:
        return
    try:
        await ws.send_text(text)
    except Exception:
        pass


@app.websocket("/ws")
async def ws_endpoint(ws: WebSocket, room: str = "", role: str = "") -> None:
    code = room.strip().upper()
    if role not in ("phone", "glasses") or not ROOM_RE.match(code):
        await ws.close(code=CLOSE_BAD_REQUEST)
        return
    if role == "phone" and code not in rooms:
        await ws.close(code=CLOSE_UNKNOWN_ROOM)
        return

    await ws.accept()
    r = rooms.setdefault(code, Room())
    old = getattr(r, role)
    if old is not None:
        try:
            await old.close(code=CLOSE_REPLACED)
        except Exception:
            pass
    setattr(r, role, ws)

    peer = r.peer_of(role)
    await _safe_send(peer, json.dumps({"type": "event", "name": "peer_joined", "decision": role}))
    await ws.send_text(json.dumps({"type": "event", "name": "paired" if peer else "waiting", "decision": code}))
    if role == "glasses":
        for t in STATE_TYPES:
            if t in r.state:
                await ws.send_text(r.state[t])

    try:
        while True:
            text = await ws.receive_text()
            size = len(text.encode("utf-8"))
            if size > MAX_FRAME_BYTES:
                if role == "glasses":
                    r.drop_frame()  # büyük mesaj yalnızca kare olabilir; içerik okunmadan düşer
                continue
            # 64 KB'tan büyükse yalnızca kare olabilir: ayrıştırmadan önce ucuz ön eleme
            if size > MAX_MESSAGE_BYTES and not (role == "glasses" and text.lstrip().startswith(('{"type":"frame"', '{"type": "frame"'))):
                continue
            try:
                msg = json.loads(text)
                msg_type = msg.get("type")
            except (ValueError, AttributeError):
                continue
            if msg_type == "frame":
                if role != "glasses":
                    continue
                if not r.frame_allowed():
                    r.drop_frame()
                    continue
            elif size > MAX_MESSAGE_BYTES:
                continue
            if role == "phone" and msg_type in STATE_TYPES:
                # Sahne zemini (simülasyonda fotoğraf) saklanmaz; yalnızca adı tutulur.
                r.state[msg_type] = json.dumps({"type": "scene", "name": msg.get("name", "")}) if msg_type == "scene" else text
            await _safe_send(r.peer_of(role), text)
    except WebSocketDisconnect:
        pass
    finally:
        if getattr(r, role) is ws:
            setattr(r, role, None)
            await _safe_send(r.peer_of(role), json.dumps({"type": "event", "name": "peer_left", "decision": role}))
        if r.empty():
            rooms.pop(code, None)


# Gözlük simülasyonunu aynı adresten sun: http://HOST:8765/
WEB_DIR = Path(__file__).resolve().parent.parent / "web"
if WEB_DIR.is_dir():
    app.mount("/", StaticFiles(directory=WEB_DIR, html=True), name="web")


if __name__ == "__main__":
    import uvicorn

    uvicorn.run(app, host=os.environ.get("GLASS_RELAY_HOST", "0.0.0.0"), port=int(os.environ.get("GLASS_RELAY_PORT", "8765")))
