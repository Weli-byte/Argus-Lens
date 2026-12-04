"""Sahte telefon: Android uygulaması olmadan gözlük simülasyonunu sürmek için.

Kullanım:
    python tools/fake_phone.py --room ABC123 [--relay ws://localhost:8765] [--senaryo A|B|C|D|E|hepsi]

Not: Gerçek kararlar Android uygulamasındaki `glass.core` çekirdeğinde verilir. Bu betik yalnızca
simülasyonu elle denemek için hazır mesajlar gönderir; Glass Box etiketlerini aynı kuralla (eşik 0.60,
fark 0.10) üretir ama Dikkat Bütçesi gibi kuralları uygulamaz.
"""
from __future__ import annotations

import argparse
import asyncio
import json
import math
import sys
from pathlib import Path

import websockets

ROOT = Path(__file__).resolve().parents[1]
CFG = json.loads((ROOT / "shared" / "config.json").read_text(encoding="utf-8"))
SCENES = {s["id"]: s for s in json.loads((ROOT / "shared" / "scenes.json").read_text(encoding="utf-8"))["scenes"]}


def judge(det: dict) -> dict:
    cands = sorted(det["candidates"], key=lambda c: c["conf"], reverse=True)
    best = cands[0]
    gap_ok = len(cands) < 2 or best["conf"] - cands[1]["conf"] >= CFG["glassBoxMinGap"] - 1e-9
    certain = best["conf"] >= CFG["glassBoxThreshold"] - 1e-9 and gap_ok
    label = f'{best["name"]} {min(99, math.floor(best["conf"] * 100 + 1e-9))}%' if certain else "Emin değilim"
    return {"label": label, "box": det["box"], "conf": best["conf"], "dashed": not certain}


def detect_msg(scene_id: str) -> dict:
    dets = [judge(d) for d in SCENES[scene_id]["detections"]]
    dets.sort(key=lambda d: d["conf"], reverse=True)
    return {"type": "detect", "objects": dets[: CFG["maxBoxesPerFrame"]]}


async def run(relay: str, room: str, senaryo: str) -> None:
    url = f"{relay.rstrip('/')}/ws?room={room}&role=phone"
    async with websockets.connect(url) as ws:
        print("Bağlandı:", json.loads(await ws.recv()))

        async def send(msg: dict, wait: float = 0.0) -> None:
            await ws.send(json.dumps(msg, ensure_ascii=False))
            print("→", msg["type"], msg.get("title", msg.get("level", "")))
            if wait:
                await asyncio.sleep(wait)

        async def listen() -> None:
            async for raw in ws:
                print("←", raw)

        listener = asyncio.create_task(listen())
        steps = ["A", "B", "C", "D", "E"] if senaryo == "hepsi" else [senaryo]
        for s in steps:
            print(f"\n=== Senaryo {s} ===")
            if s == "A":
                await send({"type": "scene", "name": "Mutfak"})
                await send(detect_msg("mutfak"), 5)
            elif s == "B":
                await send({"type": "card", "title": "Özet", "lines": ["Kargo yolda", "Yeni e-posta"],
                            "importance": "NORMAL", "durationMs": 4000}, 2)
                await send({"type": "speak", "text": "Acil arama"}, 2)
            elif s == "C":
                await send({"type": "consent", "id": "demo-1", "title": "Mail taslağı",
                            "lines": ["Kime: hoca@ornek.edu", "Konu: Proje planı", "Ek: plan.pdf"],
                            "timeoutS": CFG["consentTimeoutS"]})
                print("Gözlükte P (pinch) ya da D (çift pinch) tuşuna basın…")
                await asyncio.sleep(8)
                await send({"type": "clear"}, 1)
            elif s == "D":
                await send({"type": "driving", "level": "L3"}, 1)
                await send({"type": "card", "title": "Bu görünmemeli", "lines": [], "importance": "NORMAL"}, 1)
                await send({"type": "speak", "text": "Kritik uyarı"}, 2)
                await send({"type": "driving", "level": "L0"}, 1)
            elif s == "E":
                await send({"type": "compensation", "profile": "tunnel"})
                await send({"type": "detect", "objects": [judge(SCENES["sokak"]["detections"][1])]})
                await send({"type": "earcon", "tone": "yaklasan", "pan": 0.78, "intensity": 0.6}, 3)
                await send({"type": "compensation", "profile": "off"}, 1)
        listener.cancel()


def main() -> None:
    # Windows konsolu (cp1254) Türkçe karakter ve ok işaretinde çökmesin.
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    ap = argparse.ArgumentParser(description="Argus Glass sahte telefon")
    ap.add_argument("--relay", default="ws://localhost:8765")
    ap.add_argument("--room", required=True, help="Gözlük simülasyonunda görünen oda kodu")
    ap.add_argument("--senaryo", default="hepsi", choices=["A", "B", "C", "D", "E", "hepsi"])
    a = ap.parse_args()
    asyncio.run(run(a.relay, a.room.upper(), a.senaryo))


if __name__ == "__main__":
    main()
