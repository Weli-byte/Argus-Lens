"""Argus Glass için Florence-2 nesne tespiti (yalnızca bellekte çalışır).

Model yükleme mevcut Argus Lens kodundan (`ai.grounding_dino.inference.GroundingDinoPipeline`)
yeniden kullanılır; o dosya değiştirilmez.

GÜVEN NASIL ÜRETİLİR (SPEC 6.1, uydurma sabit yok)
-----------------------------------------------------
Florence-2 üretici bir modeldir; YOLO gibi hazır bir "confidence" vermez. `<OD>` görevinin çıktısı:

    car<loc_52><loc_310><loc_420><loc_700>person<loc_...>x4 ...

Üretilen diziyi öğretmen zorlamasıyla modele bir kez daha veririz ve her adımdaki tam olasılık
dağılımını alırız. Her tespit için iki log-olasılık sinyali çıkar:

  1. etiket güveni  p_label : o tespitin ait olduğu etiket token'larının olasılıklarının geometrik
                              ortalaması ("bu sınıf adını ne kadar kesin yazdı").
  2. kutu güveni    p_box   : kutunun 4 konum token'ının, ±2 kutucuk komşuluk kütlesiyle alınmış
                              olasılıklarının geometrik ortalaması (Argus Lens'in mevcut yöntemi,
                              `_detection_confidences`).

  conf = p_label * p_box     (ikisinin birlikte doğru olma olasılığına yaklaşık)

Bir etiket birden fazla kutu için bir kez yazıldığında, o etiketin güveni grubundaki her kutuya
uygulanır. Ölçüm sonuçları: `glass/docs/S1_RAPOR.md`.

Kare diske yazılmaz: girdi `bytes`, PIL nesnesi bellekte açılır ve iş bitince atılır.
"""
from __future__ import annotations

import io
import logging
import math
import threading
import time
from dataclasses import dataclass

logger = logging.getLogger("glass.lens")

MAX_W, MAX_H = 1280, 720  # SPEC 2: üçüncü taraf kamera en fazla 720p
MODEL_INPUT = 768


class ModelUnavailable(RuntimeError):
    """Gerçek model yüklenemedi; sahte sonuç ÜRETİLMEZ."""


@dataclass
class Detection:
    name: str
    box: list[float]  # [x, y, w, h], 0-1
    conf: float
    label_conf: float
    box_conf: float


def decode_image(data: bytes):
    """JPEG/PNG baytlarını bellekte açar, en fazla 1280x720'ye küçültür. Diske dokunmaz."""
    from PIL import Image

    img = Image.open(io.BytesIO(data))
    img = img.convert("RGB")
    img.thumbnail((MAX_W, MAX_H) if img.width >= img.height else (MAX_H, MAX_W))
    return img


def _geo_mean(ps: list[float]) -> float:
    if not ps:
        return 0.0
    return math.exp(sum(math.log(max(p, 1e-6)) for p in ps) / len(ps))


def split_scores(tokens: list[str], token_probs: list[float], box_confs: list[float]) -> list[tuple[float, float]]:
    """Token dizisinden tespit başına (etiket güveni, kutu güveni) çıkarır.

    `tokens` / `token_probs`: üretilen her token ve o token'ın olasılığı.
    `box_confs`: her 4'lü konum grubu için kutu güveni (sırayla).
    Saf fonksiyon: model olmadan test edilir.
    """
    out: list[tuple[float, float]] = []
    span: list[float] = []
    current_label = 0.0
    loc_count = 0
    in_label = False
    for tok, p in zip(tokens, token_probs):
        if tok in ("<s>", "</s>", "<pad>") or not tok:
            continue
        if tok.startswith("<loc_"):
            if in_label:
                current_label = _geo_mean(span)
                span = []
                in_label = False
            loc_count += 1
            if loc_count % 4 == 0:
                idx = loc_count // 4 - 1
                bc = box_confs[idx] if idx < len(box_confs) else 0.0
                out.append((current_label, bc))
        else:
            if not in_label:
                span = []
                in_label = True
            span.append(p)
    return out


class FlorenceDetector:
    def __init__(self) -> None:
        self._pipe = None
        self._lock = threading.Lock()

    @property
    def device(self) -> str:
        return self._pipe.get_device() if self._pipe else "?"

    def load(self) -> None:
        with self._lock:
            if self._pipe is not None:
                return
            from ai.grounding_dino.inference import GroundingDinoPipeline

            pipe = GroundingDinoPipeline()
            pipe._load_best_model()
            if pipe._model_type != "florence":
                raise ModelUnavailable("Florence-2 yüklenemedi")
            self._pipe = pipe

    def detect(self, img) -> list[Detection]:
        """img: PIL.Image (RGB). Dönüş: normalleştirilmiş kutular ve gerçek güvenler."""
        import torch
        from ai.grounding_dino.inference import _detection_confidences

        self.load()
        pipe = self._pipe
        proc, model, dev = pipe._florence_processor, pipe._model, pipe._device
        w, h = img.size
        task = "<OD>"
        with self._lock, torch.no_grad():
            inputs = proc(text=task, images=img.resize((MODEL_INPUT, MODEL_INPUT)), return_tensors="pt")
            inputs = {k: v.to(dev) for k, v in inputs.items()}
            seq = model.generate(
                input_ids=inputs["input_ids"], pixel_values=inputs["pixel_values"],
                max_new_tokens=1024, num_beams=3,
            )
            fwd = model(input_ids=inputs["input_ids"], pixel_values=inputs["pixel_values"], decoder_input_ids=seq[:, :-1])
            probs = torch.softmax(fwd.logits[0].float(), dim=-1)
            target = seq[0, 1:].tolist()
            n = min(probs.shape[0], len(target))
            target = target[:n]
            tokens = proc.tokenizer.convert_ids_to_tokens(target)
            token_probs = [float(probs[i, t]) for i, t in enumerate(target)]
            box_confs = _detection_confidences(proc.tokenizer, tokens, probs, target, pipe._loc_token_ids())
            text = proc.batch_decode(seq, skip_special_tokens=False)[0]
        parsed = proc.post_process_generation(text, task=task, image_size=(w, h)).get(task, {})
        scores = split_scores(tokens, token_probs, box_confs)

        dets: list[Detection] = []
        for i, (bb, label) in enumerate(zip(parsed.get("bboxes", []), parsed.get("labels", []))):
            if i >= len(scores):
                break  # hizalama tutmazsa güven uydurmak yerine o kutuyu atla
            lc, bc = scores[i]
            x1, y1, x2, y2 = (float(v) for v in bb)
            box = [
                max(0.0, x1 / w), max(0.0, y1 / h),
                max(0.0, min(1.0, (x2 - x1) / w)), max(0.0, min(1.0, (y2 - y1) / h)),
            ]
            dets.append(Detection(label.strip().lower(), [round(v, 4) for v in box], round(lc * bc, 4), round(lc, 4), round(bc, 4)))
        return dets


_detector: FlorenceDetector | None = None


def get_detector() -> FlorenceDetector:
    global _detector
    if _detector is None:
        _detector = FlorenceDetector()
    return _detector


def timed_detect(data: bytes) -> tuple[list[Detection], int]:
    t0 = time.monotonic()
    img = decode_image(data)
    try:
        dets = get_detector().detect(img)
    finally:
        img.close()
        del img
    return dets, int((time.monotonic() - t0) * 1000)
