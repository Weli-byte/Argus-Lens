import io
import logging
import os
import tempfile
from pathlib import Path

import pytest
from fastapi.testclient import TestClient
from PIL import Image

from glass.server import glasses_api, lens_detector
from glass.server.lens_detector import Detection, split_scores

REPO = Path(__file__).resolve().parents[3]
IMAGE_EXT = {".jpg", ".jpeg", ".png", ".webp", ".bmp"}
MARKER = b"ARGUS-KARE-ICERIGI"


def jpeg_bytes(w=1920, h=1080, noise=False) -> bytes:
    img = Image.new("RGB", (w, h), (120, 80, 40))
    if noise:  # sıkıştırılamayan içerik: Starlette'in 1 MB bellek sınırını aşmak için
        img = Image.frombytes("RGB", (w, h), os.urandom(w * h * 3))
    buf = io.BytesIO()
    img.save(buf, "JPEG", quality=95)
    return buf.getvalue() + MARKER  # JPEG sonu sonrası işaret: günlüğe sızarsa yakalanır


def fake_detect(data: bytes):
    img = lens_detector.decode_image(data)  # gerçek çözme yolu (bellekte)
    assert max(img.size) <= 1280 and min(img.size) <= 720
    return [
        Detection("cup", [0.4, 0.5, 0.1, 0.1], 0.78, 0.9, 0.87),
        Detection("kettle", [0.1, 0.3, 0.2, 0.3], 0.91, 0.95, 0.96),
        Detection("fume hood x", [0.7, 0.1, 0.2, 0.2], 0.31, 0.4, 0.78),
    ], 12


@pytest.fixture()
def client(monkeypatch):
    monkeypatch.setattr(glasses_api, "detect_fn", fake_detect)
    with TestClient(glasses_api.create_app(preload=False)) as c:
        yield c


def image_files(root: Path) -> set[Path]:
    out = set()
    for p in root.rglob("*"):
        if any(part in (".venv", "node_modules", ".git", "build", ".gradle") for part in p.parts):
            continue
        if p.suffix.lower() in IMAGE_EXT:
            out.add(p)
    return out


def test_describe_multipart_translates_and_sorts(client):
    r = client.post("/glasses/describe", files={"image": ("kare.jpg", jpeg_bytes(), "image/jpeg")})
    assert r.status_code == 200
    body = r.json()
    assert body["ms"] == 12 and body["model"] == "florence2"
    assert [o["name"] for o in body["objects"]] == ["su ısıtıcısı", "fincan", "fume hood x"]
    assert body["objects"][1] == {"name": "fincan", "name_en": "cup", "translated": True, "box": [0.4, 0.5, 0.1, 0.1], "conf": 0.78}
    assert body["objects"][2]["translated"] is False


def test_raw_jpeg_body_accepted(client):
    r = client.post("/glasses/describe", content=jpeg_bytes(), headers={"content-type": "image/jpeg"})
    assert r.status_code == 200


def test_frame_never_written_to_disk(client, monkeypatch):
    """1 MB'tan büyük kare: Starlette UploadFile kullanılsaydı geçici dosyaya düşerdi."""
    big = jpeg_bytes(1600, 900, noise=True)
    assert len(big) > 1024 * 1024

    def forbid(*a, **k):
        raise AssertionError("geçici dosya açıldı")

    for name in ("SpooledTemporaryFile", "NamedTemporaryFile", "TemporaryFile", "mkstemp"):
        monkeypatch.setattr(tempfile, name, forbid)

    tmp = Path(tempfile.gettempdir())
    before_repo, before_tmp = image_files(REPO / "glass"), {p for p in tmp.iterdir()}
    r = client.post("/glasses/describe", files={"image": ("kare.jpg", big, "image/jpeg")})
    assert r.status_code == 200
    assert image_files(REPO / "glass") == before_repo
    new_tmp = {p for p in tmp.iterdir()} - before_tmp
    assert not [p for p in new_tmp if p.suffix.lower() in IMAGE_EXT or p.name.startswith("tmp")]


def test_frame_not_logged(client, caplog):
    caplog.set_level(logging.DEBUG)
    r = client.post("/glasses/describe", files={"image": ("kare.jpg", jpeg_bytes(), "image/jpeg")})
    assert r.status_code == 200
    assert MARKER.decode() not in caplog.text
    assert "JFIF" not in caplog.text
    assert "describe: 3 nesne" in caplog.text


def test_model_unavailable_returns_503_not_fake(monkeypatch):
    def unavailable(data):
        raise lens_detector.ModelUnavailable("yok")

    monkeypatch.setattr(glasses_api, "detect_fn", unavailable)
    with TestClient(glasses_api.create_app(preload=False)) as c:
        r = c.post("/glasses/describe", files={"image": ("k.jpg", jpeg_bytes(), "image/jpeg")})
    assert r.status_code == 503
    assert "objects" not in r.json()


def test_bad_requests(client):
    assert client.post("/glasses/describe", content=b"x", headers={"content-type": "text/plain"}).status_code == 415
    assert client.post("/glasses/describe", content=b"not an image", headers={"content-type": "image/jpeg"}).status_code == 400
    big = b"0" * (glasses_api.MAX_BYTES + 10)
    assert client.post("/glasses/describe", content=big, headers={"content-type": "image/jpeg"}).status_code == 413


def test_split_scores_groups_label_over_boxes():
    toks = ["<s>", "car", "<loc_1>", "<loc_2>", "<loc_3>", "<loc_4>", "<loc_5>", "<loc_6>", "<loc_7>", "<loc_8>",
            "Ġred", "Ġbus", "<loc_1>", "<loc_2>", "<loc_3>", "<loc_4>", "</s>"]
    probs = [1, 0.81, 1, 1, 1, 1, 1, 1, 1, 1, 0.5, 0.5, 1, 1, 1, 1, 1]
    out = split_scores(toks, probs, [0.9, 0.8, 0.7])
    assert [round(a, 3) for a, _ in out] == [0.81, 0.81, 0.5]
    assert [b for _, b in out] == [0.9, 0.8, 0.7]


def test_labels_file_has_common_objects():
    for en, tr in {"cup": "fincan", "person": "kişi", "key": "anahtar", "bicycle": "bisiklet"}.items():
        assert glasses_api.translate(en) == (tr, True)
    assert glasses_api.translate("Zzz") == ("Zzz", False)


@pytest.mark.skipif(os.environ.get("GLASS_REAL_MODEL") != "1", reason="gerçek Florence-2 için GLASS_REAL_MODEL=1")
def test_real_model_confidences_are_not_constant():
    img = Image.new("RGB", (640, 480), (255, 255, 255))
    from PIL import ImageDraw
    d = ImageDraw.Draw(img)
    d.ellipse((200, 150, 440, 390), fill=(200, 30, 30))
    buf = io.BytesIO(); img.save(buf, "JPEG")
    sample = Path(os.environ.get("GLASS_SAMPLE_IMAGE", ""))
    data = sample.read_bytes() if sample.is_file() else buf.getvalue()
    dets, ms = lens_detector.timed_detect(data)
    assert ms > 0
    assert all(0.0 < d.conf <= 1.0 for d in dets)
    if len(dets) >= 2:
        assert len({d.conf for d in dets}) > 1
