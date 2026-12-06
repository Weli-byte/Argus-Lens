"""Sunucuda konuşma tanıma (SPEC S2, aday b): Whisper tipi model.

- Ses baytları ffmpeg'e BORUDAN (stdin) verilir, 16 kHz mono float32 olarak borudan (stdout) okunur.
  Ses dosyası diske yazılmaz (SPEC 6.11-1); geçici dosya yoktur.
- Model: GLASS_STT_MODEL (varsayılan openai/whisper-large-v3-turbo), GPU varsa fp16.
- Dil sabit Türkçe; görev "transcribe".
"""
from __future__ import annotations

import os
import shutil
import subprocess
import threading
import time

SAMPLE_RATE = 16_000
DEFAULT_MODEL = os.environ.get("GLASS_STT_MODEL", "openai/whisper-large-v3-turbo")


class SttUnavailable(RuntimeError):
    pass


class AudioDecodeError(ValueError):
    pass


def decode_audio(data: bytes, sample_rate: int = SAMPLE_RATE):
    """Herhangi bir ses biçimini (wav/ogg/m4a/webm/amr...) bellekte 16 kHz mono float32 diziye çevirir."""
    import numpy as np

    ffmpeg = shutil.which("ffmpeg")
    if not ffmpeg:
        raise SttUnavailable("ffmpeg bulunamadı")
    proc = subprocess.run(
        [ffmpeg, "-nostdin", "-hide_banner", "-loglevel", "error", "-i", "pipe:0",
         "-f", "f32le", "-ac", "1", "-ar", str(sample_rate), "pipe:1"],
        input=data, capture_output=True, timeout=30,
    )
    if proc.returncode != 0 or not proc.stdout:
        raise AudioDecodeError("ses çözülemedi")
    return np.frombuffer(proc.stdout, dtype=np.float32).copy()


class WhisperStt:
    def __init__(self, model_id: str = DEFAULT_MODEL) -> None:
        self.model_id = model_id
        self._pipe = None
        self._lock = threading.Lock()

    @property
    def ready(self) -> bool:
        return self._pipe is not None

    def load(self) -> None:
        with self._lock:
            if self._pipe is not None:
                return
            try:
                import torch
                from transformers import pipeline

                cuda = torch.cuda.is_available()
                self._pipe = pipeline(
                    "automatic-speech-recognition",
                    model=self.model_id,
                    torch_dtype=torch.float16 if cuda else torch.float32,
                    device="cuda:0" if cuda else "cpu",
                )
            except Exception as exc:  # model yok / indirilemedi
                raise SttUnavailable(exc.__class__.__name__) from exc

    def transcribe(self, data: bytes) -> tuple[str, int, float]:
        """Dönüş: (metin, süre ms, ses uzunluğu sn)."""
        t0 = time.monotonic()
        audio = decode_audio(data)
        self.load()
        with self._lock:
            out = self._pipe(
                {"raw": audio, "sampling_rate": SAMPLE_RATE},
                generate_kwargs={"language": "turkish", "task": "transcribe"},
            )
        seconds = len(audio) / SAMPLE_RATE
        del audio
        return out["text"].strip(), int((time.monotonic() - t0) * 1000), round(seconds, 2)


_stt: WhisperStt | None = None


def get_stt() -> WhisperStt:
    global _stt
    if _stt is None:
        _stt = WhisperStt()
    return _stt


def transcribe(data: bytes) -> tuple[str, int, float]:
    return get_stt().transcribe(data)
