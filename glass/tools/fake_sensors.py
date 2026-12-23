"""Sahte sensör zaman çizelgesi (SPEC S3): gerçek telefon olmadan L0 -> L1 -> L2 -> L3 -> L0 geçişlerini ve
Dikkat Bütçesi kararlarını gözlük simülasyonunda izlemek için.

Kararları Python değil, gerçek Kotlin çekirdeği (`glass.core`) verir: betik, masaüstü telefonu (`android/desk`)
başlatır ve ona sensör değerlerini zaman çizelgesiyle gönderir.

Kullanım:
    # 1) relay + simülasyon:  ./run_demo.sh  (tarayıcıda http://127.0.0.1:8765, ekrandaki oda kodu)
    # 2) masaüstü telefonu bir kez derle:  cd glass/android && ./gradlew :desk:installDist
    py -3.14 glass/tools/fake_sensors.py --room KOD                 # tarayıcıdaki simülasyonla
    py -3.14 glass/tools/fake_sensors.py --headless                  # tarayıcısız (yerleşik gözlük istemcisi)
Seçenekler: --relay ws://127.0.0.1:8765  --hizli (bekleme sürelerini kısaltır; histerezis 10 sn yine beklenir)
Java 17+ gerekir: JAVA_HOME ya da GLASS_JAVA_HOME.
"""
from __future__ import annotations

import argparse
import asyncio
import json
import os
import secrets
import subprocess
import sys
import threading
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
DESK = ROOT / "android" / "desk" / "build" / "install" / "desk" / "bin" / ("desk.bat" if os.name == "nt" else "desk")

# (açıklama, komutlar, bekleme sn) — komut: sensors / notify / consent / detect
TIMELINE = [
    ("Yürüyüş başlıyor (3 km/s, araçta değil) -> L0", [{"sensors": {"speed": 3, "inVehicle": False}}, {"notify": {"title": "Yeni e-posta", "importance": "NORMAL"}}], 3),
    ("Hızlı yürüyüş (8 km/s) -> L1, kartlar tek satır", [{"sensors": {"speed": 8}}, {"notify": {"title": "Ders 10 dk sonra", "importance": "NORMAL", "line": "Uzun metin gösterilmez"}}], 3),
    ("Araca bindi, yavaş (15 km/s) -> L2: ekran kapalı", [{"sensors": {"speed": 15, "inVehicle": True}}, {"notify": {"title": "Kargo yolda", "importance": "NORMAL"}},
                                                         {"notify": {"title": "Toplantı yaklaşıyor", "importance": "HIGH"}}, {"detect": True}], 3),
    ("Hızlandı (45 km/s) -> L3: yalnızca kritik ses", [{"sensors": {"speed": 45}}, {"notify": {"title": "Acil arama", "importance": "CRITICAL"}},
                                                      {"notify": {"title": "Toplantı yaklaşıyor", "importance": "HIGH"}}, {"consent": "mail"}], 3),
    ("Durdu ve indi -> 10 sn histerezis, sonra L0 ve ertelenenlerin özeti", [{"sensors": {"speed": 0, "inVehicle": False}}], 12),
    ("Toplantı başladı -> LOW/NORMAL ertelenir, HIGH sesli", [{"sensors": {"meeting": True}}, {"notify": {"title": "İndirim haberi", "importance": "LOW"}},
                                                            {"notify": {"title": "Yeni mesaj", "importance": "NORMAL"}}, {"notify": {"title": "Hocadan acil", "importance": "HIGH"}}], 3),
    ("Toplantı bitti -> tek özet kartı", [{"sensors": {"meeting": False}}], 3),
]


def daytime_tz(utc_hour: int) -> str:
    """Yerel saatin öğlen (12) olduğu sabit saat dilimi. Senaryo gece kuralına (23–07) takılmasın diye
    masaüstü telefon bu dilimde çalıştırılır; aksi halde sonuç testin çalıştığı saate bağlı olur."""
    offset = (12 - utc_hour) % 24
    if offset > 12:
        offset -= 24  # Etc/GMT dilimleri -12..+12 (işaret ters: Etc/GMT-3 = UTC+3)
    return "Etc/GMT" + ("+" if offset <= 0 else "-") + str(abs(offset))


def java_env(pin_daytime: bool = False) -> dict:
    env = dict(os.environ)
    jh = os.environ.get("GLASS_JAVA_HOME") or os.environ.get("JAVA_HOME")
    if jh:
        env["JAVA_HOME"] = jh
    if pin_daytime:
        from datetime import datetime, timezone
        tz = daytime_tz(datetime.now(timezone.utc).hour)
        env["JAVA_OPTS"] = (env.get("JAVA_OPTS", "") + f" -Duser.timezone={tz}").strip()
    return env


async def glasses_client(relay: str, room: str, log: list) -> None:
    """Yerleşik gözlük: simülasyonla aynı kural (L2/L3'te çizmez, blocked döner)."""
    import websockets

    level = "L0"
    async with websockets.connect(f"{relay}/ws?room={room}&role=glasses") as ws:
        await ws.recv()
        async for raw in ws:
            m = json.loads(raw)
            t = m.get("type")
            if t == "event" and m.get("name") in ("paired", "peer_joined"):
                await ws.send(json.dumps({"type": "hello", "device": "sahte"}))
            if t == "driving":
                level = m["level"]
            if t in ("card", "detect", "consent"):
                if level in ("L2", "L3"):
                    await ws.send(json.dumps({"type": "blocked", "what": t, "level": level}))
                    log.append(("gözlük-engelledi", t, level))
                else:
                    log.append(("gözlük-çizdi", t, m.get("title") or len(m.get("objects", []))))
                    await ws.send(json.dumps({"type": "shown", "ms": 1500}))
            elif t in ("speak", "earcon"):
                log.append(("gözlük-ses", t, m.get("text", "")))


def main() -> None:
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    ap = argparse.ArgumentParser()
    ap.add_argument("--relay", default="ws://127.0.0.1:8765")
    ap.add_argument("--room", default="")
    ap.add_argument("--headless", action="store_true")
    ap.add_argument("--hizli", action="store_true")
    a = ap.parse_args()
    if not DESK.exists():
        sys.exit(f"Masaüstü telefon bulunamadı: {DESK}\nÖnce: cd glass/android && ./gradlew :desk:installDist")

    glasses_log: list = []
    room = a.room.upper()
    if a.headless:
        room = room or "SNS" + secrets.token_hex(2).upper()
        loop = asyncio.new_event_loop()
        threading.Thread(target=lambda: loop.run_until_complete(glasses_client(a.relay, room, glasses_log)), daemon=True).start()
        time.sleep(1.0)
    elif not room:
        sys.exit("--room (simülasyondaki kod) ya da --headless gerekli.")

    proc = subprocess.Popen([str(DESK), "--relay", a.relay, "--room", room], stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                            stderr=subprocess.STDOUT, text=True, encoding="utf-8", env=java_env(pin_daytime=a.headless), shell=False)
    events: list[dict] = []

    def reader():
        for line in proc.stdout:
            line = line.strip()
            if not line.startswith("{"):
                if line:
                    print("   [desk]", line)
                continue
            ev = json.loads(line)
            events.append(ev)
            if "audit" in ev:
                au = ev["audit"]
                if au["kind"] in ("DRIVING", "ATTENTION", "BLOCKED", "CONSENT"):
                    extra = f" ({au['how']})" if au.get("how") else ""
                    print(f"   karar: {au['kind']:<9} {au['decision']:<10} {au['summary']}{extra}")
            elif "state" in ev:
                print(f"   durum: {ev['state']}")

    threading.Thread(target=reader, daemon=True).start()
    time.sleep(2.0)
    for title, cmds, wait in TIMELINE:
        print(f"\n== {title}")
        for c in cmds:
            proc.stdin.write(json.dumps(c, ensure_ascii=False) + "\n"); proc.stdin.flush()
            time.sleep(0.3)
        time.sleep(min(wait, 2) if a.hizli and wait < 10 else wait)
    time.sleep(1.0)
    proc.stdin.close(); proc.wait(timeout=10)

    # ---- özet ve kontroller
    audits = [e["audit"] for e in events if "audit" in e]
    levels = [a_["decision"] for a_ in audits if a_["kind"] == "DRIVING"]
    checks = {
        "L0->L1->L2->L3->L0 geçişleri": levels[:4] == ["L1", "L2", "L3", "L0"] or levels == ["L1", "L2", "L3", "L0"],
        "L2/L3'te telefon çizim göndermedi (BLOCKED telefon)": any(x["kind"] == "BLOCKED" and x.get("how") == "telefon" for x in audits),
        "Sürüşte onay kartı otomatik ret": any(x["kind"] == "CONSENT" and x.get("how") == "DRIVING" for x in audits),
        "L3'te CRITICAL sesli": any(x["kind"] == "ATTENTION" and x["summary"] == "Acil arama" and x["decision"] == "AUDIO_ONLY" for x in audits),
        "Toplantıda NORMAL ertelendi": any(x["kind"] == "ATTENTION" and x["summary"] == "Yeni mesaj" and x["decision"] == "DEFER" for x in audits),
    }
    if a.headless:
        summaries = [g for g in glasses_log if g[0] == "gözlük-çizdi" and g[1] == "card" and g[2] == "Özet"]
        checks["Ertelenenler tek özet kartı oldu"] = len(summaries) >= 1
        checks["Gözlük L2/L3'te çizim almadı"] = not any(g[0] == "gözlük-engelledi" for g in glasses_log)
    print("\n== Kontroller")
    for k, ok in checks.items():
        print(f"   {'GEÇTİ' if ok else 'KALDI'}  {k}")
    print(f"   seviye geçişleri: {levels}")
    sys.exit(0 if all(checks.values()) else 1)


if __name__ == "__main__":
    main()
