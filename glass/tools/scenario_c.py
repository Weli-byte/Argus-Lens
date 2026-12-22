"""Senaryo C (SPEC 4): "Hocaya planı gönder" -> plan -> gözlükte onay kartı -> pinch / çift pinch / süre -> eylem.

Gerçek çekirdek (`android/desk`) ve gerçek yapay zekâ ile çalışır; gözlük yerleşik istemcidir.
    py -3.14 glass/tools/scenario_c.py                         # Gemini (GEMINI_API_KEY), kişisel bellek yok
    py -3.14 glass/tools/scenario_c.py --server http://127.0.0.1:8095   # kişisel sunucu: hocanın e-postası bellekten
Kontroller: onaysız eylem yok; pinch -> tam 1 eylem; çift pinch ve süre bitimi -> 0 eylem; e-posta bilinmiyorsa soru.
"""
from __future__ import annotations

import argparse
import asyncio
import base64
import json
import os
import secrets
import subprocess
import sys
import threading
import time
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
DESK = ROOT / "android" / "desk" / "build" / "install" / "desk" / "bin" / ("desk.bat" if os.name == "nt" else "desk")


async def glasses(relay: str, room: str, gestures: list, log: list) -> None:
    import websockets

    async with websockets.connect(f"{relay}/ws?room={room}&role=glasses") as ws:
        await ws.recv()
        async for raw in ws:
            m = json.loads(raw)
            if m.get("type") == "consent":
                log.append(("kart", m["title"], m["lines"]))
                # S7: gerçek gözlük gibi "kart göründü" bildirir (telefondaki 600 ms koruması buradan başlar)
                await ws.send(json.dumps({"type": "event", "name": "consent_shown", "id": m.get("id")}))
                g = gestures.pop(0) if gestures else None
                if g:
                    await asyncio.sleep(1.0)
                    await ws.send(json.dumps({"type": "input", "gesture": g}))
            elif m.get("type") == "card":
                log.append(("bilgi", m["title"], m["lines"]))


def run_case(a, command: str, gesture: str | None, env: dict) -> dict:
    room = "SC" + secrets.token_hex(2).upper()
    log: list = []
    loop = asyncio.new_event_loop()
    threading.Thread(target=lambda: loop.run_until_complete(glasses(a.relay, room, [gesture] if gesture else [], log)), daemon=True).start()
    time.sleep(1.0)
    p = subprocess.Popen([str(DESK), "--relay", a.relay, "--room", room], stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                         stderr=subprocess.STDOUT, text=True, encoding="utf-8", env=env)
    events: list = []
    threading.Thread(target=lambda: [events.append(json.loads(l)) for l in p.stdout if l.startswith("{")], daemon=True).start()
    time.sleep(2.0)
    p.stdin.write(json.dumps({"komut": command}, ensure_ascii=False) + "\n"); p.stdin.flush()
    deadline = time.time() + a.wait
    while time.time() < deadline:
        if any("audit" in e and e["audit"]["kind"] == "CONSENT" for e in events):
            break
        if any(k == "bilgi" for k, *_ in log) and gesture is None:
            break
        time.sleep(0.5)
    time.sleep(2.0)
    p.stdin.close(); p.wait(timeout=10)
    return {"plan": next((e["plan"] for e in events if "plan" in e), None),
            "executed": [e["executed"] for e in events if "executed" in e],
            "consent": [e["audit"] for e in events if "audit" in e and e["audit"]["kind"] == "CONSENT"],
            "glasses": log}


def main() -> None:
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    ap = argparse.ArgumentParser()
    ap.add_argument("--relay", default="ws://127.0.0.1:8765")
    ap.add_argument("--server", default="")
    ap.add_argument("--wait", type=float, default=45)
    a = ap.parse_args()
    env = dict(os.environ)
    jh = os.environ.get("GLASS_JAVA_HOME")
    if jh:
        env["JAVA_HOME"] = jh
    if a.server:
        token = base64.urlsafe_b64encode(os.urandom(32)).decode().rstrip("=")
        env.update(GLASS_SERVER=a.server, GLASS_TOKEN=token)

        def call(method, path, body=None):
            req = urllib.request.Request(a.server + path, method=method, data=json.dumps(body).encode() if body else None,
                                         headers={"Content-Type": "application/json", "X-Glass-Token": token})
            return json.loads(urllib.request.urlopen(req, timeout=30).read())

        call("POST", "/glasses/me/facts", {"text": "Hocamın adı Ayşe Yılmaz"})
        call("POST", "/glasses/me/facts", {"text": "Hocamın e-postası ayse.yilmaz@uni.edu"})

    cases = [
        ("Hocaya proje planını gönder, ek olarak plan.pdf", "pinch", "onay"),
        ("Hocaya proje planını gönder, ek olarak plan.pdf", "double_pinch", "ret"),
        ("Hocaya proje planını gönder, ek olarak plan.pdf", None, "süre bitimi"),
        ("Yarın saat 15'te kütüphanede çalışma ekle", "pinch", "takvim"),
        ("Süt almayı not al", "pinch", "not"),
        ("Anneme mesaj at", "pinch", "desteklenmeyen"),
    ]
    if not a.server:
        cases = [("Ayşe hocama proje planını gönder", None, "e-posta bilinmiyor")] + cases[3:]
    results = []
    for command, g, label in cases:
        if label == "süre bitimi":
            a.wait, old = 26, a.wait
        r = run_case(a, command, g, env)
        if label == "süre bitimi":
            a.wait = old
        results.append((label, command, g, r))
        print(f"\n== {label}: \"{command}\"  (gözlük: {g or 'hiçbir şey'})")
        print(f"   plan     : {r['plan']}")
        for kind, title, lines in r["glasses"]:
            print(f"   gözlük {kind}: {title} | {' | '.join(lines)}")
        for c in r["consent"]:
            print(f"   denetim  : {c['decision']} ({c['how']}) {c['actionType']}")
        print(f"   eylem    : {r['executed'] or 'yok'}")

    print("\n== Kontroller")
    ok = True
    for label, _, g, r in results:
        approved = any(c["decision"] == "APPROVED" for c in r["consent"])
        if label in ("onay", "takvim", "not"):
            good = approved and len(r["executed"]) == 1
        elif label in ("ret", "süre bitimi"):
            good = not r["executed"] and any(c["decision"] in ("REJECTED", "TIMEOUT") for c in r["consent"])
        else:  # e-posta bilinmiyor / desteklenmeyen: kart yok, eylem yok
            good = not r["executed"] and not r["consent"]
        ok &= good
        print(f"   {'GEÇTİ' if good else 'KALDI'}  {label}")
    sys.exit(0 if ok else 1)


if __name__ == "__main__":
    main()
