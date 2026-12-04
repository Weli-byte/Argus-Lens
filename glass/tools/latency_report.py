"""Gecikme raporu: fotoğraf -> /glasses/describe -> cevap -> (relay) -> gözlük ekranı.

Kullanım:
    py -3.14 glass/tools/latency_report.py --server http://localhost:8095 --images KLASÖR
    py -3.14 glass/tools/latency_report.py --server http://localhost:8095 --download-coco 30 --relay ws://localhost:8765

--download-coco: COCO val2017'den N fotoğrafı glass/tools/data/coco/ altına indirir (git'e girmez).
--relay verilirse: betik hem telefon hem gözlük olarak relay'e bağlanır ve `detect` mesajının
gözlüğe varış süresini de ölçer ("ekran" adımı). Gerçek telefon ağı ölçülmez; bilgisayardan ölçülür.

Çıktı: konsol özeti + glass/docs/latency_s1.md + glass/docs/latency_s1.json
"""
from __future__ import annotations

import argparse
import asyncio
import json
import math
import statistics
import sys
import time
import urllib.request
import uuid
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
COCO_IDS = [139, 285, 632, 724, 776, 785, 802, 872, 885, 1000, 1268, 1296, 1353, 1425, 1490, 1503, 1532,
            1584, 1675, 1761, 1818, 1993, 2006, 2149, 2153, 2157, 2261, 2299, 2431, 2473]
CFG = json.loads((ROOT / "shared" / "config.json").read_text(encoding="utf-8"))


def download_coco(n: int) -> Path:
    out = ROOT / "tools" / "data" / "coco"
    out.mkdir(parents=True, exist_ok=True)
    for i in COCO_IDS[:n]:
        f = out / f"{i:012d}.jpg"
        if not f.exists():
            urllib.request.urlretrieve(f"http://images.cocodataset.org/val2017/{f.name}", f)
    return out


def post_image(server: str, data: bytes) -> tuple[dict, float]:
    boundary = uuid.uuid4().hex
    body = (f"--{boundary}\r\nContent-Disposition: form-data; name=\"image\"; filename=\"kare.jpg\"\r\n"
            f"Content-Type: image/jpeg\r\n\r\n").encode() + data + f"\r\n--{boundary}--\r\n".encode()
    req = urllib.request.Request(f"{server.rstrip('/')}/glasses/describe", data=body, method="POST",
                                 headers={"Content-Type": f"multipart/form-data; boundary={boundary}"})
    t0 = time.perf_counter()
    with urllib.request.urlopen(req, timeout=30) as r:
        out = json.loads(r.read())
    return out, (time.perf_counter() - t0) * 1000


def tr_cap(s: str) -> str:
    """Türkçe ilk harf büyütme (i -> İ, ı -> I); Kotlin tarafındaki titlecase(tr) ile aynı."""
    if not s:
        return s
    first = {"i": "İ", "ı": "I"}.get(s[0], s[0].upper())
    return first + s[1:]


def to_detect(objects: list[dict]) -> dict:
    """Telefondaki Glass Box kuralının özeti (eşik + en fazla 5 kutu); yalnızca ölçüm için."""
    th = CFG["glassBoxThreshold"]
    objs = []
    for o in sorted(objects, key=lambda x: x["conf"], reverse=True)[: CFG["maxBoxesPerFrame"]]:
        sure = o["conf"] >= th
        objs.append({"label": f'{tr_cap(o["name"])} {min(99, math.floor(o["conf"] * 100 + 1e-9))}%' if sure else "Emin değilim",
                     "box": o["box"], "conf": o["conf"], "dashed": not sure})
    return {"type": "detect", "objects": objs}


def pct(values: list[float], p: float) -> float:
    s = sorted(values)
    k = (len(s) - 1) * p
    lo, hi = int(k), min(int(k) + 1, len(s) - 1)
    return s[lo] + (s[hi] - s[lo]) * (k - lo)


async def run(args) -> list[dict]:
    images = sorted(p for p in Path(args.images).iterdir() if p.suffix.lower() in (".jpg", ".jpeg", ".png"))[: args.n]
    if not images:
        sys.exit("Klasörde fotoğraf yok.")
    phone = glasses = None
    if args.relay:
        import websockets
        room = "LAT" + uuid.uuid4().hex[:4].upper()
        glasses = await websockets.connect(f"{args.relay}/ws?room={room}&role=glasses")
        await glasses.recv()
        phone = await websockets.connect(f"{args.relay}/ws?room={room}&role=phone")
        await phone.recv(); await glasses.recv()

    # ısınma (ilk istek model/önbellek maliyeti taşır, rapora katılmaz)
    post_image(args.server, images[0].read_bytes())
    rows = []
    for img in images:
        data = img.read_bytes()
        t0 = time.perf_counter()
        resp, http_ms = await asyncio.to_thread(post_image, args.server, data)
        row = {"image": img.name, "bytes": len(data), "http_ms": round(http_ms, 1), "model_ms": resp["ms"],
               "objects": len(resp["objects"]),
               "sure": sum(o["conf"] >= CFG["glassBoxThreshold"] for o in resp["objects"])}
        if phone:
            await phone.send(json.dumps(to_detect(resp["objects"]), ensure_ascii=False))
            while json.loads(await glasses.recv()).get("type") != "detect":
                pass
        row["total_ms"] = round((time.perf_counter() - t0) * 1000, 1)
        rows.append(row)
        print(f'{img.name}: toplam {row["total_ms"]:.0f} ms (model {row["model_ms"]} ms), {row["objects"]} nesne, {row["sure"]} emin')
    if phone:
        await phone.close(); await glasses.close()
    return rows


def main() -> None:
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    ap = argparse.ArgumentParser(description="Argus Glass gecikme raporu")
    ap.add_argument("--server", default="http://127.0.0.1:8095")
    ap.add_argument("--images")
    ap.add_argument("--download-coco", type=int, default=0)
    ap.add_argument("--relay", default="")
    ap.add_argument("-n", type=int, default=30)
    ap.add_argument("--out", default=str(ROOT / "docs" / "latency_s1"))
    args = ap.parse_args()
    if args.download_coco:
        args.images = str(download_coco(args.download_coco))
    if not args.images:
        sys.exit("--images ya da --download-coco gerekli.")
    rows = asyncio.run(run(args))

    tot = [r["total_ms"] for r in rows]; mod = [r["model_ms"] for r in rows]; http = [r["http_ms"] for r in rows]
    summary = {
        "n": len(rows), "relay": bool(args.relay),
        "total_p50_ms": round(pct(tot, 0.5)), "total_p95_ms": round(pct(tot, 0.95)),
        "model_p50_ms": round(pct(mod, 0.5)), "model_p95_ms": round(pct(mod, 0.95)),
        "http_p50_ms": round(pct(http, 0.5)), "http_p95_ms": round(pct(http, 0.95)),
        "objects_mean": round(statistics.mean(r["objects"] for r in rows), 1),
        "sure_ratio": round(sum(r["sure"] for r in rows) / max(1, sum(r["objects"] for r in rows)), 2),
        "target_p50_ms": 3000,
    }
    summary["target_met"] = summary["total_p50_ms"] <= 3000
    out = Path(args.out)
    out.parent.mkdir(parents=True, exist_ok=True)
    out.with_suffix(".json").write_text(json.dumps({"summary": summary, "rows": rows}, ensure_ascii=False, indent=1), encoding="utf-8")
    md = [
        "# Sprint 1 gecikme raporu", "",
        f"- Fotoğraf sayısı: {summary['n']} (ilk istek ısınma, dahil değil)",
        f"- Ölçüm yolu: bilgisayar -> /glasses/describe -> cevap" + (" -> relay -> gözlük istemcisi" if args.relay else ""),
        "", "| Ölçü | p50 (ms) | p95 (ms) |", "|---|---|---|",
        f"| Toplam (hedef p50 <= 3000) | {summary['total_p50_ms']} | {summary['total_p95_ms']} |",
        f"| HTTP gidiş-dönüş | {summary['http_p50_ms']} | {summary['http_p95_ms']} |",
        f"| Model (sunucu içi) | {summary['model_p50_ms']} | {summary['model_p95_ms']} |",
        "", f"- Kare başına ortalama nesne: {summary['objects_mean']}; Glass Box eşiğini (0.60) geçen oran: {summary['sure_ratio']}",
        f"- Hedef karşılandı mı: {'evet' if summary['target_met'] else 'hayır'}",
        "- Ölçülmeyen: gerçek telefonun kamera/ağ süresi (Wi-Fi) ve gözlük ekranına çizim süresi.",
    ]
    out.with_suffix(".md").write_text("\n".join(md) + "\n", encoding="utf-8")
    print("\n" + "\n".join(md))


if __name__ == "__main__":
    main()
