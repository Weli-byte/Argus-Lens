"""Gerçek fotoğraf -> Argus Lens -> gözlük simülasyonu (telefon olmadan Senaryo A).

Kullanım:
    py -3.14 glass/tools/photo_to_glasses.py --image foto.jpg --room KOD
        [--lens http://127.0.0.1:8095] [--relay ws://127.0.0.1:8765]

Simülasyonda gerçek gözlüğün "gördüğü" sahneyi göstermek için fotoğrafın küçük bir kopyası `scene`
mesajıyla zemine konur (yalnızca simülasyon; gerçek gözlük saydamdır, zemin gönderilmez).
Kutular telefondaki Glass Box kuralıyla etiketlenir (eşik 0.60, en fazla 5 kutu).
"""
from __future__ import annotations

import argparse
import asyncio
import base64
import io
import json
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from latency_report import post_image, to_detect  # noqa: E402


def scene_image(data: bytes) -> str:
    from PIL import Image

    img = Image.open(io.BytesIO(data)).convert("RGB")
    # Kutular kare boyunca 0-1 normalleştirildiği için fotoğraf kareye gerilir.
    # Relay mesaj sınırı 64 KB: 480x480, kalite 55 yaklaşık 30-40 KB eder.
    small = img.resize((480, 480))
    buf = io.BytesIO()
    small.save(buf, "JPEG", quality=55)
    return "data:image/jpeg;base64," + base64.b64encode(buf.getvalue()).decode()


async def run(a) -> None:
    import websockets

    data = Path(a.image).read_bytes()
    resp, ms = post_image(a.lens, data)
    print(f"Argus Lens: {len(resp['objects'])} nesne, {ms:.0f} ms")
    for o in resp["objects"][:8]:
        print(f"  {o['name']:<22} {o['conf']:.3f}  {'emin' if o['conf'] >= 0.6 else 'Emin değilim'}")
    url = f"{a.relay}/ws?room={a.room}&role=phone"
    ws = None
    for _ in range(int(a.wait * 2) + 1):  # simülasyon odayı açana kadar bekle
        try:
            ws = await websockets.connect(url)
            break
        except websockets.exceptions.InvalidStatus:
            await asyncio.sleep(0.5)
    if ws is None:
        sys.exit("Oda bulunamadı: simülasyondaki kodu kontrol edin.")
    async with ws:
        await ws.recv()
        await ws.send(json.dumps({"type": "scene", "name": Path(a.image).name, "image": scene_image(data)}))
        await ws.send(json.dumps(to_detect(resp["objects"]), ensure_ascii=False))
        await asyncio.sleep(a.hold)


def main() -> None:
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    ap = argparse.ArgumentParser()
    ap.add_argument("--image", required=True)
    ap.add_argument("--room", required=True)
    ap.add_argument("--lens", default="http://127.0.0.1:8095")
    ap.add_argument("--relay", default="ws://127.0.0.1:8765")
    ap.add_argument("--hold", type=float, default=2.0, help="bağlantıyı açık tutma süresi (sn)")
    ap.add_argument("--wait", type=float, default=0.0, help="oda açılana kadar bekleme süresi (sn)")
    a = ap.parse_args()
    a.room = a.room.upper()
    asyncio.run(run(a))


if __name__ == "__main__":
    main()
