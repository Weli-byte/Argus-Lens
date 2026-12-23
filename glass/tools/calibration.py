"""Argus Lens güven kalibrasyonu (S1'den açık kalan ölçüm): Florence-2 güveni gerçek doğrulukla örtüşüyor mu?

    py -3.14 glass/tools/calibration.py --n 300            # depo kökünden; GPU'da gerçek model
    py -3.14 glass/tools/calibration.py --n 300 --out glass/docs/kalibrasyon.json

Yöntem:
  - COCO val2017 etiketleri (instances_val2017.json) ve ilk N görüntü (sıralı kimlik, en az bir etiketli nesne).
  - Tespit "doğru" = aynı COCO sınıfı ve IoU >= 0,5 olan, daha önce eşleşmemiş bir gerçek kutu (yüksek güven önce).
  - Florence etiketi COCO sınıflarına eşlenemezse (ör. "lamp") o tespit değerlendirme dışıdır, sayısı raporlanır.
  - Çıktı: güven aralıklarına göre doğruluk, ECE (beklenen kalibrasyon hatası), 0,60 eşiğinin üstü/altı kesinlik;
    birleşik güven (conf), etiket güveni ve kutu güveni ayrı ayrı.
Veriler ~/.cache/glass/coco altına iner (depoya girmez). Görüntüler yalnızca bellekte işlenir.
"""
from __future__ import annotations

import argparse
import json
import os
import sys
import urllib.request
import zipfile
from pathlib import Path

COCO = [
    "person", "bicycle", "car", "motorcycle", "airplane", "bus", "train", "truck", "boat", "traffic light",
    "fire hydrant", "stop sign", "parking meter", "bench", "bird", "cat", "dog", "horse", "sheep", "cow",
    "elephant", "bear", "zebra", "giraffe", "backpack", "umbrella", "handbag", "tie", "suitcase", "frisbee",
    "skis", "snowboard", "sports ball", "kite", "baseball bat", "baseball glove", "skateboard", "surfboard",
    "tennis racket", "bottle", "wine glass", "cup", "fork", "knife", "spoon", "bowl", "banana", "apple",
    "sandwich", "orange", "broccoli", "carrot", "hot dog", "pizza", "donut", "cake", "chair", "couch",
    "potted plant", "bed", "dining table", "toilet", "tv", "laptop", "mouse", "remote", "keyboard", "cell phone",
    "microwave", "oven", "toaster", "sink", "refrigerator", "book", "clock", "vase", "scissors", "teddy bear",
    "hair drier", "toothbrush",
]
# Florence'ın sık ürettiği eş anlamlılar -> COCO adı (yalnızca açık eşdeğerler)
SYNONYMS = {
    "man": "person", "woman": "person", "boy": "person", "girl": "person", "people": "person", "child": "person",
    "motorbike": "motorcycle", "aeroplane": "airplane", "sofa": "couch", "television": "tv", "tv monitor": "tv",
    "mobile phone": "cell phone", "telephone": "cell phone", "table": "dining table", "doughnut": "donut",
    "houseplant": "potted plant", "plant": "potted plant", "computer mouse": "mouse", "computer keyboard": "keyboard",
    "teddy": "teddy bear", "fridge": "refrigerator", "ball": "sports ball", "bag": "handbag", "glass": "wine glass",
    "mug": "cup", "coffee cup": "cup", "hair dryer": "hair drier", "remote control": "remote",
}
_COCO_SET = set(COCO)

CACHE = Path(os.environ.get("GLASS_COCO_CACHE", Path.home() / ".cache" / "glass" / "coco"))
ANN_URL = "http://images.cocodataset.org/annotations/annotations_trainval2017.zip"
IMG_URL = "http://images.cocodataset.org/val2017/{:012d}.jpg"


def coco_name(label: str) -> str | None:
    s = label.strip().lower()
    if s in _COCO_SET:
        return s
    return SYNONYMS.get(s)


def iou(a: list[float], b: list[float]) -> float:
    """Kutular [x, y, w, h] (aynı birimde)."""
    ax2, ay2, bx2, by2 = a[0] + a[2], a[1] + a[3], b[0] + b[2], b[1] + b[3]
    iw = max(0.0, min(ax2, bx2) - max(a[0], b[0]))
    ih = max(0.0, min(ay2, by2) - max(a[1], b[1]))
    inter = iw * ih
    union = a[2] * a[3] + b[2] * b[3] - inter
    return inter / union if union > 0 else 0.0


def match(dets: list[tuple[str, list[float], float]], gts: list[tuple[str, list[float]]], thr: float = 0.5):
    """Açgözlü eşleşme: yüksek güven önce. Dönüş: giriş sırasıyla değil, güven sırasıyla (güven, doğru mu)."""
    used = [False] * len(gts)
    out = []
    for name, box, conf in sorted(dets, key=lambda d: -d[2]):
        best, best_i = 0.0, -1
        for i, (gname, gbox) in enumerate(gts):
            if used[i] or gname != name:
                continue
            v = iou(box, gbox)
            if v > best:
                best, best_i = v, i
        ok = best >= thr
        if ok:
            used[best_i] = True
        out.append((conf, ok))
    return out


def ece(pairs: list[tuple[float, bool]], bins: int = 10) -> float:
    if not pairs:
        return 0.0
    total = 0.0
    for b in range(bins):
        lo, hi = b / bins, (b + 1) / bins
        sel = [(c, ok) for c, ok in pairs if (lo <= c < hi) or (b == bins - 1 and c == 1.0)]
        if sel:
            conf = sum(c for c, _ in sel) / len(sel)
            acc = sum(1 for _, ok in sel if ok) / len(sel)
            total += len(sel) / len(pairs) * abs(conf - acc)
    return total


def reliability(pairs, bins: int = 10) -> list[dict]:
    rows = []
    for b in range(bins):
        lo, hi = b / bins, (b + 1) / bins
        sel = [(c, ok) for c, ok in pairs if (lo <= c < hi) or (b == bins - 1 and c == 1.0)]
        rows.append({"aralik": f"{lo:.1f}-{hi:.1f}", "n": len(sel),
                     "ort_guven": round(sum(c for c, _ in sel) / len(sel), 3) if sel else None,
                     "dogruluk": round(sum(1 for _, ok in sel if ok) / len(sel), 3) if sel else None})
    return rows


def precision(pairs, pred) -> dict:
    sel = [ok for c, ok in pairs if pred(c)]
    return {"n": len(sel), "kesinlik": round(sum(sel) / len(sel), 3) if sel else None}


def _download(url: str, dest: Path) -> None:
    if dest.exists():
        return
    dest.parent.mkdir(parents=True, exist_ok=True)
    tmp = dest.with_suffix(dest.suffix + ".part")
    urllib.request.urlretrieve(url, tmp)
    tmp.replace(dest)


def load_annotations() -> dict:
    js = CACHE / "instances_val2017.json"
    if not js.exists():
        z = CACHE / "annotations_trainval2017.zip"
        print("COCO etiketleri indiriliyor (~250 MB, bir kez)…", flush=True)
        _download(ANN_URL, z)
        with zipfile.ZipFile(z) as zf:
            js.write_bytes(zf.read("annotations/instances_val2017.json"))
    return json.loads(js.read_text(encoding="utf-8"))


def main() -> None:
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    ap = argparse.ArgumentParser()
    ap.add_argument("--n", type=int, default=300)
    ap.add_argument("--out", default="")
    a = ap.parse_args()

    ann = load_annotations()
    cats = {c["id"]: c["name"] for c in ann["categories"]}
    imgs = {im["id"]: im for im in ann["images"]}
    by_img: dict[int, list] = {}
    for o in ann["annotations"]:
        if not o.get("iscrowd"):
            by_img.setdefault(o["image_id"], []).append(o)
    ids = sorted(by_img)[: a.n]

    sys.path.insert(0, str(Path(__file__).resolve().parents[2]))
    from glass.server.lens_detector import decode_image, get_detector

    det = get_detector()
    det.load()
    rows = {"conf": [], "label_conf": [], "box_conf": []}
    out_of_vocab = 0
    total = 0
    for k, iid in enumerate(ids, 1):
        im = imgs[iid]
        path = CACHE / "val2017" / f"{iid:012d}.jpg"
        _download(IMG_URL.format(iid), path)
        W, H = im["width"], im["height"]
        gts = [(cats[o["category_id"]], [o["bbox"][0] / W, o["bbox"][1] / H, o["bbox"][2] / W, o["bbox"][3] / H])
               for o in by_img[iid]]
        found = det.detect(decode_image(path.read_bytes()))
        total += len(found)
        mapped = []
        for d in found:
            n = coco_name(d.name)
            if n is None:
                out_of_vocab += 1
            else:
                mapped.append((n, d))
        for key in rows:
            rows[key] += match([(n, d.box, getattr(d, key)) for n, d in mapped], gts)
        if k % 25 == 0:
            print(f"{k}/{len(ids)} görüntü", flush=True)

    thr = 0.60
    report = {
        "goruntu": len(ids), "tespit": total, "kapsam_disi_etiket": out_of_vocab,
        "degerlendirilen": len(rows["conf"]), "iou_esigi": 0.5, "guven_esigi": thr,
    }
    for key, pairs in rows.items():
        report[key] = {
            "ece": round(ece(pairs), 3),
            "esik_ustu": precision(pairs, lambda c: c >= thr),
            "esik_alti": precision(pairs, lambda c: c < thr),
            "aralik": reliability(pairs),
        }
    text = json.dumps(report, ensure_ascii=False, indent=2)
    print(text)
    if a.out:
        Path(a.out).write_text(text, encoding="utf-8")


if __name__ == "__main__":
    main()
