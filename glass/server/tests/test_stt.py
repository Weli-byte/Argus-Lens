import io
import logging
import math
import shutil
import struct
import sys
import tempfile
import wave
from pathlib import Path

import pytest
from fastapi.testclient import TestClient

from glass.server import glasses_api, stt

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "tools"))
from wer import normalize, wer  # noqa: E402

HAS_FFMPEG = shutil.which("ffmpeg") is not None
SECRET_TEXT = "gizli toplanti notu"


def wav_bytes(seconds=1.0, rate=8000) -> bytes:
    buf = io.BytesIO()
    with wave.open(buf, "wb") as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(rate)
        frames = b"".join(struct.pack("<h", int(8000 * math.sin(2 * math.pi * 440 * i / rate))) for i in range(int(seconds * rate)))
        w.writeframes(frames)
    return buf.getvalue()


@pytest.fixture()
def client(monkeypatch):
    monkeypatch.setattr(glasses_api, "transcribe_fn", lambda data, vocab=None: (SECRET_TEXT, 42, 1.0))
    with TestClient(glasses_api.create_app(preload=False)) as c:
        yield c


def test_transcribe_multipart(client):
    r = client.post("/glasses/transcribe", files={"audio": ("soru.wav", wav_bytes(), "audio/wav")})
    assert r.status_code == 200
    assert r.json()["text"] == SECRET_TEXT and r.json()["ms"] == 42


def test_transcript_and_audio_not_logged_nor_written(client, monkeypatch, caplog):
    caplog.set_level(logging.DEBUG)

    def forbid(*a, **k):
        raise AssertionError("geçici dosya açıldı")

    for name in ("SpooledTemporaryFile", "NamedTemporaryFile", "TemporaryFile", "mkstemp"):
        monkeypatch.setattr(tempfile, name, forbid)
    big = wav_bytes(40.0, 16000)  # ~1.3 MB: UploadFile kullanılsaydı diske taşardı
    r = client.post("/glasses/transcribe", files={"audio": ("soru.wav", big, "audio/wav")})
    assert r.status_code == 200
    assert SECRET_TEXT not in caplog.text
    assert "transcribe: 1.0 sn ses" in caplog.text


def test_transcribe_errors(client, monkeypatch):
    assert client.post("/glasses/transcribe", content=b"x", headers={"content-type": "text/plain"}).status_code == 415
    too_big = b"0" * (glasses_api.MAX_AUDIO_BYTES + 1)
    assert client.post("/glasses/transcribe", content=too_big, headers={"content-type": "audio/wav"}).status_code == 413

    def unavailable(data, vocab=None):
        raise stt.SttUnavailable("yok")

    monkeypatch.setattr(glasses_api, "transcribe_fn", unavailable)
    assert client.post("/glasses/transcribe", content=wav_bytes(), headers={"content-type": "audio/wav"}).status_code == 503


@pytest.mark.skipif(not HAS_FFMPEG, reason="ffmpeg yok")
def test_decode_audio_in_memory_resamples_to_16k():
    audio = stt.decode_audio(wav_bytes(1.0, 8000))
    assert abs(len(audio) - 16000) < 200
    with pytest.raises(stt.AudioDecodeError):
        stt.decode_audio(b"bu bir ses degil")


@pytest.mark.skipif(not HAS_FFMPEG, reason="ffmpeg yok")
def test_bad_audio_returns_400(monkeypatch):
    monkeypatch.setattr(glasses_api, "transcribe_fn", lambda data, vocab=None: (stt.decode_audio(data), 0, 0))
    with TestClient(glasses_api.create_app(preload=False)) as c:
        r = c.post("/glasses/transcribe", content=b"bozuk", headers={"content-type": "audio/wav"})
    assert r.status_code == 400


def test_wer_basics():
    assert wer("Anahtarım nerede?", "anahtarım nerede") == 0.0
    assert wer("bir iki üç dört", "bir iki dört") == 0.25
    assert wer("bir iki", "bir iki üç dört") == 1.0
    assert normalize("İSTANBUL'a, Iğdır!") == "istanbul'a ığdır"


@pytest.mark.skipif(__import__("os").environ.get("GLASS_REAL_MODEL") != "1", reason="gerçek Whisper için GLASS_REAL_MODEL=1")
def test_real_whisper_runs():
    text, ms, seconds = stt.transcribe(wav_bytes(1.0, 16000))
    assert isinstance(text, str) and ms > 0 and seconds == 1.0
