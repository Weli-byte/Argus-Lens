"""S7 Görev 3: fake_phone.py --lens — gözlükten gelen kareyi Lens sunucusuna gönderip detect döndürme."""
import base64
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "tools"))
import fake_phone  # noqa: E402


def test_lens_cevabi_glass_box_kuraliyla_detect_olur():
    resp = {"objects": [
        {"name": "su ısıtıcı", "box": [0.1, 0.1, 0.2, 0.2], "conf": 0.91},
        {"name": "fincan", "box": [0.5, 0.5, 0.1, 0.1], "conf": 0.42},
    ] + [{"name": f"n{i}", "box": [0, 0, 0.1, 0.1], "conf": 0.7} for i in range(6)]}
    m = fake_phone.lens_to_detect(resp)
    assert m["type"] == "detect"
    assert len(m["objects"]) == 5  # en fazla 5 kutu
    assert m["objects"][0]["label"] == "su ısıtıcı 91%" and not m["objects"][0]["dashed"]
    assert all(o["label"] != "fincan 42%" for o in m["objects"])  # düşük güvenli en sona düştü ve kesildi


def test_dusuk_guven_emin_degilim():
    m = fake_phone.lens_to_detect({"objects": [{"name": "fincan", "box": [0, 0, 1, 1], "conf": 0.42}]})
    assert m["objects"][0] == {"label": "Emin değilim", "box": [0, 0, 1, 1], "conf": 0.42, "dashed": True}


def test_kare_lens_istegi_bellekte(monkeypatch):
    sent = {}

    def fake_post(url, body):
        sent["url"], sent["body"] = url, body
        return {"objects": []}

    monkeypatch.setattr(fake_phone, "_post_jpeg", fake_post)
    jpeg = b"\xff\xd8sahte\xff\xd9"
    out = fake_phone.frame_to_detect("http://127.0.0.1:8095/", {"type": "frame", "jpeg_b64": base64.b64encode(jpeg).decode()})
    assert sent == {"url": "http://127.0.0.1:8095/glasses/describe", "body": jpeg}
    assert out == {"type": "detect", "objects": []}


def test_lens_hatasi_none(monkeypatch):
    def boom(url, body):
        raise OSError("bağlantı yok")
    monkeypatch.setattr(fake_phone, "_post_jpeg", boom)
    assert fake_phone.frame_to_detect("http://x", {"type": "frame", "jpeg_b64": "QUJD"}) is None
