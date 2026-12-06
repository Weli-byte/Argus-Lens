"""Argus Glass görü uç noktası: POST /glasses/describe

Girdi : JPEG (multipart/form-data, alan adı "image") ya da gövdede doğrudan image/jpeg.
Çıktı : {"objects":[{"name":"kettle","name_en":"kettle","translated":true,"box":[x,y,w,h],"conf":0.91}],
         "ms":820,"model":"florence2"}
        Kutular 0-1 arası normalleştirilmiştir; conf modelin kendi olasılığından üretilir
        (bkz. lens_detector.py). Model yoksa 503 döner; sahte sonuç üretilmez.

Gizlilik (SPEC 6.11-2): kare yalnızca bellekte işlenir. Starlette'in UploadFile'ı büyük dosyaları
geçici diske yazabildiği (SpooledTemporaryFile) için multipart burada bellekte ayrıştırılır.
Kare ve içeriği günlüğe yazılmaz; yalnızca nesne sayısı ve süre yazılır.

Çalıştırma (depo kökünden, port ortam değişkeninden):
    GLASS_LENS_PORT=8095 py -3.14 -m glass.server.glasses_api
Mevcut Argus Lens uygulamasına bağlama: main.py içinde tek satır `include_router`.
"""
from __future__ import annotations

import json
import logging
import os
from pathlib import Path

from fastapi import APIRouter, FastAPI, HTTPException, Request
from fastapi.concurrency import run_in_threadpool

from glass.server import lens_detector, stt

logger = logging.getLogger("glass.api")

MAX_BYTES = 4 * 1024 * 1024
LABELS_PATH = Path(__file__).resolve().parents[1] / "shared" / "labels_tr.json"
_LABELS: dict[str, str] = json.loads(LABELS_PATH.read_text(encoding="utf-8"))["labels"]

# Testlerde sahte dedektörle değiştirilir.
detect_fn = lens_detector.timed_detect
transcribe_fn = stt.transcribe
MAX_AUDIO_BYTES = 2 * 1024 * 1024  # ~1 dk sıkıştırılmış ses

router = APIRouter(prefix="/glasses", tags=["glasses"])


def translate(name_en: str) -> tuple[str, bool]:
    key = name_en.strip().lower()
    if key in _LABELS:
        return _LABELS[key], True
    return name_en, False


async def _read_limited(request: Request, limit: int = MAX_BYTES, what: str = "Fotoğraf") -> bytes:
    buf = bytearray()
    async for chunk in request.stream():
        buf += chunk
        if len(buf) > limit:
            raise HTTPException(413, f"{what} çok büyük (en fazla {limit // (1024 * 1024)} MB).")
    return bytes(buf)


def _image_from_multipart(body: bytes, content_type: str, field: bytes = b"image") -> bytes | None:
    """multipart gövdesini tamamen bellekte ayrıştırır; istenen alanı (yoksa ilk dosyayı) döner."""
    from python_multipart.multipart import MultipartParser, parse_options_header

    _, params = parse_options_header(content_type)
    boundary = params.get(b"boundary")
    if not boundary:
        return None
    parts: list[dict] = []
    cur: dict = {}
    header_field = bytearray()
    header_value = bytearray()

    def on_part_begin():
        cur.clear()
        cur.update(headers={}, data=bytearray())

    def on_header_field(data, start, end):
        header_field.extend(data[start:end])

    def on_header_value(data, start, end):
        header_value.extend(data[start:end])

    def on_header_end():
        cur["headers"][bytes(header_field).lower()] = bytes(header_value)
        header_field.clear()
        header_value.clear()

    def on_part_data(data, start, end):
        cur["data"].extend(data[start:end])

    def on_part_end():
        parts.append(dict(cur))

    parser = MultipartParser(boundary, {
        "on_part_begin": on_part_begin, "on_part_data": on_part_data, "on_part_end": on_part_end,
        "on_header_field": on_header_field, "on_header_value": on_header_value, "on_header_end": on_header_end,
    })
    parser.write(body)
    parser.finalize()

    chosen = None
    for p in parts:
        disp = p["headers"].get(b"content-disposition", b"")
        _, dparams = parse_options_header(disp)
        if dparams.get(b"name") == field:
            chosen = p
            break
        if chosen is None and b"filename" in dparams:
            chosen = p
    return bytes(chosen["data"]) if chosen else None


@router.get("/health")
def health() -> dict:
    d = lens_detector._detector
    return {"ready": bool(d and d._pipe), "device": d.device if d else "?", "stt_ready": bool(stt._stt and stt._stt.ready)}


@router.post("/transcribe")
async def transcribe(request: Request) -> dict:
    vocab: list[str] = []
    token = request.headers.get("x-glass-token")
    if token:
        from glass.server.personal_api import vault
        vocab = [x.word for x in vault(token).vocab()]
    """Ses (multipart alan "audio" ya da gövdede audio/*) -> Türkçe metin. Ses diske ve günlüğe yazılmaz."""
    ctype = request.headers.get("content-type", "")
    body = await _read_limited(request, MAX_AUDIO_BYTES, "Ses kaydı")
    if ctype.startswith("multipart/form-data"):
        data = _image_from_multipart(body, ctype, field=b"audio")
    elif ctype.startswith("audio/") or ctype == "application/octet-stream":
        data = body
    else:
        raise HTTPException(415, "Ses kaydı bekleniyor (multipart alan adı: audio).")
    del body
    if not data:
        raise HTTPException(400, "İstekte ses bulunamadı.")
    try:
        text, ms, seconds = await run_in_threadpool(transcribe_fn, data, vocab)
    except stt.AudioDecodeError:
        raise HTTPException(400, "Ses kaydı okunamadı.")
    except stt.SttUnavailable:
        raise HTTPException(503, "Konuşma tanıma şu an hazır değil.")
    finally:
        data = None
    logger.info("transcribe: %.1f sn ses, %d ms", seconds, ms)  # metin günlüğe yazılmaz
    raw = text
    if vocab:
        from glass.server.personal import correct_with_vocab
        text = correct_with_vocab(text, vocab)
    return {"text": text, "ms": ms, "seconds": seconds, "model": stt.DEFAULT_MODEL, "corrected": text != raw}


@router.post("/describe")
async def describe(request: Request) -> dict:
    ctype = request.headers.get("content-type", "")
    body = await _read_limited(request)
    if ctype.startswith("multipart/form-data"):
        data = _image_from_multipart(body, ctype)
    elif ctype.startswith("image/"):
        data = body
    else:
        raise HTTPException(415, "JPEG fotoğraf bekleniyor (multipart alan adı: image).")
    del body
    if not data:
        raise HTTPException(400, "İstekte fotoğraf bulunamadı.")

    try:
        dets, ms = await run_in_threadpool(detect_fn, data)
    except lens_detector.ModelUnavailable:
        raise HTTPException(503, "Görü modeli şu an hazır değil.")
    except HTTPException:
        raise
    except Exception as exc:  # bozuk görüntü vb.
        if exc.__class__.__name__ == "UnidentifiedImageError":
            raise HTTPException(400, "Fotoğraf okunamadı.")
        logger.error("describe hatası: %s", exc.__class__.__name__)
        raise HTTPException(500, "Görü işlenemedi.")
    finally:
        data = None  # kare referansı bırakılır

    objects = []
    for d in sorted(dets, key=lambda x: x.conf, reverse=True):
        tr, ok = translate(d.name)
        objects.append({"name": tr, "name_en": d.name, "translated": ok, "box": d.box, "conf": d.conf})
    logger.info("describe: %d nesne, %d ms", len(objects), ms)
    return {"objects": objects, "ms": ms, "model": "florence2"}


def create_app(preload: bool = True) -> FastAPI:
    from contextlib import asynccontextmanager

    @asynccontextmanager
    async def lifespan(_app):
        if preload:
            try:
                await run_in_threadpool(lens_detector.get_detector().load)
            except Exception as exc:
                logger.error("model ön yüklemesi başarısız: %s", exc.__class__.__name__)
            from glass.server.personal import warm_up
            await run_in_threadpool(warm_up)
        yield

    a = FastAPI(title="Argus Glass görü", lifespan=lifespan)
    a.include_router(router)
    from glass.server.personal_api import router as personal_router
    a.include_router(personal_router)
    return a


if __name__ == "__main__":
    import uvicorn

    logging.basicConfig(level=logging.INFO)
    uvicorn.run(
        create_app(),
        host=os.environ.get("GLASS_LENS_HOST", "0.0.0.0"),
        port=int(os.environ.get("GLASS_LENS_PORT", "8095")),
    )
