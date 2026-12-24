"""Argus Glass demo: tek komut, gerçek çekirdek.

Relay'i (çalışmıyorsa) başlatır, oda kodu üretir, tarayıcıda 3D gözlük simülatörünü açar ve masaüstü telefonu
(`android/desk`, gerçek `glass.core`) bağlar. Kararların hepsi çekirdekten gelir; sabit sahne verisi yoktur.

Kullanım (depo kökünden):
    py -3.14 -m glass.server.glasses_api          # (isteğe bağlı) Argus Lens, kamera kareleri için
    py -3.14 glass/tools/demo_core.py              # Lens açıksa kendiliğinden kullanır
Seçenekler: --lens URL  --no-browser  --mailto off  --port 8765

Terminal tuşları: t toplantı aç/kapat · 1/2/3/4 hız 0/8/15/45 km/s · b / B / k bildirim (normal/yüksek/kritik)
                  m mail onay kartı · q çıkış
Tarayıcıda: "Kamerayı paylaş" (kareler Lens'e), P = pinch (onay), ←/→ odak, B = geri.
"""
from __future__ import annotations

import argparse
import json
import os
import secrets
import socket
import subprocess
import sys
import threading
import time
import urllib.request
import webbrowser
from pathlib import Path

TOOLS = Path(__file__).resolve().parent
sys.path.insert(0, str(TOOLS))
from fake_sensors import DESK, java_env  # noqa: E402

RELAY_DIR = TOOLS.parent / "relay"

_SPEEDS = {"1": (0, False), "2": (8, False), "3": (15, True), "4": (45, True)}
_NOTIFY = {
    "b": ("Yeni e-posta", "NORMAL"),
    "B": ("Toplantı 5 dk sonra", "HIGH"),
    "k": ("Acil arama", "CRITICAL"),
}
_KIND_TR = {"CONSENT": "onay", "ATTENTION": "dikkat", "DRIVING": "sürüş", "BLOCKED": "engellendi", "SHOWN": "ekran"}

MENU = ("Tuşlar: t toplantı · 1/2/3/4 hız 0/8/15/45 · b/B/k bildirim · m mail onayı · q çıkış")


def command_for(key: str, state: dict) -> dict | None:
    """Menü tuşu -> masaüstü telefon komutu. Bilinmeyen tuş: None."""
    if key == "t":
        return {"sensors": {"meeting": not state.get("meeting", False)}}
    if key in _SPEEDS:
        speed, in_vehicle = _SPEEDS[key]
        return {"sensors": {"speed": speed, "inVehicle": in_vehicle}}
    if key in _NOTIFY:
        title, imp = _NOTIFY[key]
        return {"notify": {"title": title, "importance": imp}}
    if key == "m":
        return {"consent": "mail"}
    return None


def audit_line_tr(line: str) -> str | None:
    """Masaüstü telefon çıktı satırı -> kısa Türkçe satır. Gürültü (gözlük mesajları) ve bozuk satır: None."""
    try:
        ev = json.loads(line)
    except (json.JSONDecodeError, TypeError):
        return None
    if not isinstance(ev, dict):
        return None
    if "audit" in ev:
        a = ev["audit"]
        how = f" ({a['how']})" if a.get("how") else ""
        return f"karar · {_KIND_TR.get(a.get('kind'), a.get('kind'))}: {a.get('decision')} · {a.get('summary')}{how}"
    if "executed" in ev:
        return f"eylem · {ev['executed']}: {ev.get('detail', '')}"
    if "lens" in ev:
        lens = ev["lens"]
        if "error" in lens:
            return f"görü · hata: {lens['error']}"
        return f"görü · {lens.get('n', 0)} nesne, {lens.get('ms')} ms"
    if "state" in ev:
        s = ev["state"]
        return f"durum · sürüş {s.get('driving')}, hız {s.get('speed')}, araçta {s.get('inVehicle')}, toplantı {s.get('meeting')}"
    if "waiting" in ev:
        return f"telefon · {ev['waiting']} (tarayıcıda simülatörü açın)"
    if "closed" in ev:
        return "bağlantı kapandı"
    return None


def _port_open(port: int) -> bool:
    with socket.socket() as s:
        return s.connect_ex(("127.0.0.1", port)) == 0


def _lens_alive(url: str) -> bool:
    try:
        with urllib.request.urlopen(url.rstrip("/") + "/docs", timeout=2) as r:
            return r.status == 200
    except OSError:
        return False


def _read_key() -> str:
    if os.name == "nt" and sys.stdin.isatty():
        import msvcrt
        return msvcrt.getwch()
    line = sys.stdin.readline()
    return line[:1] if line else "q"


def main() -> None:
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    ap = argparse.ArgumentParser(description="Argus Glass demo (gerçek çekirdek)")
    ap.add_argument("--port", type=int, default=8765)
    ap.add_argument("--lens", default="", help="Argus Lens adresi (varsayılan: http://127.0.0.1:8095 açıksa)")
    ap.add_argument("--no-browser", action="store_true")
    ap.add_argument("--mailto", choices=["on", "off"], default="on")
    a = ap.parse_args()
    if not DESK.exists():
        sys.exit(f"Masaüstü telefon bulunamadı: {DESK}\nÖnce: cd glass/android && ./gradlew :desk:installDist")

    procs: list[subprocess.Popen] = []
    if not _port_open(a.port):
        print(f"Relay başlatılıyor (:{a.port})…")
        procs.append(subprocess.Popen([sys.executable, "-m", "uvicorn", "relay:app", "--host", "127.0.0.1", "--port", str(a.port)],
                                      cwd=RELAY_DIR, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL))
        for _ in range(50):
            if _port_open(a.port):
                break
            time.sleep(0.2)
    relay = f"ws://127.0.0.1:{a.port}"
    lens = a.lens or ("http://127.0.0.1:8095" if _lens_alive("http://127.0.0.1:8095") else "")
    room = "D" + secrets.token_hex(3).upper()[:5]

    url = f"http://127.0.0.1:{a.port}/sim3d.html?room={room}"
    print(f"Oda: {room}  ·  Simülatör: {url}")
    print(f"Görü: {lens or 'kapalı (Lens çalışmıyor; kamera kareleri işlenmez)'}")
    if not a.no_browser:
        webbrowser.open(url)

    cmd = [str(DESK), "--relay", relay, "--room", room, "--mailto", a.mailto] + (["--lens", lens] if lens else [])
    desk = subprocess.Popen(cmd, stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                            text=True, encoding="utf-8", env=java_env())
    procs.append(desk)
    state = {"meeting": False}

    def reader():
        for line in desk.stdout:
            line = line.strip()
            if not line:
                continue
            if not line.startswith("{"):
                print("   [telefon]", line)
                continue
            try:
                ev = json.loads(line)
            except json.JSONDecodeError:
                continue
            if isinstance(ev, dict) and "state" in ev:
                state["meeting"] = bool(ev["state"].get("meeting"))
            tr = audit_line_tr(line)
            if tr:
                print("  ", tr)

    threading.Thread(target=reader, daemon=True).start()
    print(MENU)
    try:
        while desk.poll() is None:
            key = _read_key()
            if key in ("q", "\x03"):
                break
            c = command_for(key, state)
            if c is None:
                if key.strip():
                    print(MENU)
                continue
            desk.stdin.write(json.dumps(c, ensure_ascii=False) + "\n")
            desk.stdin.flush()
    except KeyboardInterrupt:
        pass
    finally:
        print("Kapatılıyor…")
        for p in reversed(procs):
            try:
                if p is desk and p.stdin:
                    p.stdin.close()
                p.terminate()
                p.wait(timeout=10)
            except Exception:
                p.kill()


if __name__ == "__main__":
    main()
