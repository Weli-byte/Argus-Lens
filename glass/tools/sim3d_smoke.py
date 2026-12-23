"""3D simülatör duman testleri (Playwright + Chromium). Sahte kamera bayraklarıyla tarayıcıda gerçek sayfa açılır,
relay ile sahte telefon bağlanır; SPEC 6.12 kuralları, bileklik girdisi ve kare gönderimi denetlenir.

    py -3.14 -m pytest -q glass/tools/sim3d_smoke.py            # depo kökünden
    GLASS_SMOKE_GPU=1 ...                                         # fps testini GPU ile zorunlu kıl

Ekran görüntüleri: glass/docs/img/s7_sim_goz.png, s7_sim_dis.png
"""
from __future__ import annotations

import json
import os
import socket
import subprocess
import sys
import threading
import time
import urllib.request
from pathlib import Path

import pytest
from playwright.sync_api import sync_playwright
from websockets.sync.client import connect as ws_connect

GLASS = Path(__file__).resolve().parents[1]
RELAY = GLASS / "relay"
IMG = GLASS / "docs" / "img"
_VENV = RELAY / ".venv" / ("Scripts/python.exe" if os.name == "nt" else "bin/python")
PY = _VENV if _VENV.exists() else Path(sys.executable)  # CI: sanal ortam yok, aynı yorumlayıcı
FAKE_CAM = ["--use-fake-ui-for-media-stream", "--use-fake-device-for-media-stream"]
GPU = ["--enable-gpu", "--ignore-gpu-blocklist", "--force_high_performance_gpu", "--use-angle=d3d11"] if os.name == "nt" else []


def _free_port() -> int:
    s = socket.socket()
    s.bind(("127.0.0.1", 0))
    p = s.getsockname()[1]
    s.close()
    return p


@pytest.fixture(scope="module")
def relay():
    port = _free_port()
    proc = subprocess.Popen([str(PY), "-m", "uvicorn", "relay:app", "--host", "127.0.0.1", "--port", str(port)],
                            cwd=RELAY, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    base = f"http://127.0.0.1:{port}"
    for _ in range(100):
        try:
            urllib.request.urlopen(base + "/health", timeout=1)
            break
        except Exception:
            time.sleep(0.1)
    yield base
    proc.terminate()
    proc.wait(5)


@pytest.fixture(scope="module")
def pw():
    with sync_playwright() as p:
        yield p


class Phone:
    """Sahte telefon: relay'e telefon rolüyle bağlanır, gelenleri toplar."""

    def __init__(self, base: str, room: str):
        self.ws = ws_connect(base.replace("http", "ws") + f"/ws?room={room}&role=phone", max_size=None)
        self.got: list[dict] = []
        self._t = threading.Thread(target=self._read, daemon=True)
        self._t.start()

    def _read(self):
        try:
            for raw in self.ws:
                self.got.append(json.loads(raw))
        except Exception:
            pass

    def send(self, msg: dict):
        self.ws.send(json.dumps(msg, ensure_ascii=False))

    def of(self, typ: str) -> list[dict]:
        return [m for m in self.got if m.get("type") == typ]

    def close(self):
        self.ws.close()


def open_sim(pw, relay, room, args=(), camera=True):
    browser = pw.chromium.launch(args=[*(FAKE_CAM if camera else []), *GPU, *args])
    ctx = browser.new_context(viewport={"width": 1600, "height": 900},
                              permissions=["camera"] if camera else [])
    page = ctx.new_page()
    page.goto(f"{relay}/sim3d.html?room={room}")
    page.wait_for_function("window.glassSim3d && window.glassSim3d.ready", timeout=30_000)
    phone = Phone(relay, room)
    page.wait_for_function("document.getElementById('pairing').hidden === true || document.getElementById('status').textContent.length > 0")
    time.sleep(0.4)
    return browser, page, phone


def wait_for(pred, timeout=5.0):
    end = time.time() + timeout
    while time.time() < end:
        if pred():
            return True
        time.sleep(0.05)
    return False


def consent(phone):
    phone.send({"type": "consent", "id": "c1", "title": "Mail taslağı", "lines": ["Kime: hoca@ornek.edu"], "timeoutS": 20})


# ------------------------------------------------------------------ testler ---

def test_kart_3_satir_28_karakter(pw, relay):
    b, page, phone = open_sim(pw, relay, "SMK001")
    phone.send({"type": "card", "title": "Özet", "importance": "NORMAL", "durationMs": 4000,
                "lines": ["Kargo yolda", "Yeni e-posta", "Toplantı 15:00", "Fazla satır", "Bir fazla daha"]})
    page.wait_for_selector("#card:not([hidden])")
    assert page.locator("#card-lines li").count() == 3
    phone.close(); b.close()


def test_en_fazla_5_kutu(pw, relay):
    b, page, phone = open_sim(pw, relay, "SMK002")
    objs = [{"label": f"nesne {i}", "box": [0.05 + i * 0.1, 0.1, 0.08, 0.08], "conf": 0.9, "dashed": False} for i in range(8)]
    phone.send({"type": "detect", "objects": objs})
    page.wait_for_function("document.querySelectorAll('#boxes rect:not(.label-bg)').length > 0")
    assert page.locator("#boxes rect:not(.label-bg)").count() == 5
    phone.close(); b.close()


def test_pinch_onay_kartini_kapatir(pw, relay):
    b, page, phone = open_sim(pw, relay, "SMK003")
    consent(phone)
    page.wait_for_selector("#card.consent:not([hidden])")
    assert page.locator("#card-actions").is_visible()
    time.sleep(0.7)  # telefondaki 600 ms korumasını geç
    page.keyboard.press("p")
    assert wait_for(lambda: phone.of("input"))
    assert phone.of("input")[-1]["gesture"] == "pinch"
    phone.close(); b.close()


def test_ok_ile_reddet_odagi_cift_pinch(pw, relay):
    b, page, phone = open_sim(pw, relay, "SMK004")
    consent(phone)
    page.wait_for_selector("#card.consent:not([hidden])")
    page.keyboard.press("ArrowRight")
    page.wait_for_selector("#act-focus-no.focus")
    page.keyboard.press("p")
    assert wait_for(lambda: phone.of("input"))
    assert phone.of("input")[-1]["gesture"] == "double_pinch"
    phone.close(); b.close()


def test_tus_tekrari_tek_pinch(pw, relay):
    b, page, phone = open_sim(pw, relay, "SMK005")
    page.evaluate("""() => {
        const ev = (r) => new KeyboardEvent('keydown', { key: 'p', repeat: r, bubbles: true });
        document.dispatchEvent(ev(false));
        for (let i = 0; i < 6; i++) document.dispatchEvent(ev(true));
    }""")
    time.sleep(0.8)
    assert len(phone.of("input")) == 1
    phone.close(); b.close()


def test_kamera_izni_yok_oda_moduna_gecer(pw, relay):
    b, page, phone = open_sim(pw, relay, "SMK006", camera=False)
    page.wait_for_function("window.glassSim3d.cameraDone", timeout=20_000)
    assert page.evaluate("document.body.dataset.bg") == "oda"
    assert page.locator("#sim-note").is_visible()
    assert "Kamera izni yok" in page.locator("#sim-note").inner_text()
    assert page.locator("#share-cam").is_disabled()
    phone.close(); b.close()


def test_webgl_yok_2d_baglanti(pw, relay):
    b, page, phone = open_sim(pw, relay, "SMK007", args=["--disable-webgl", "--disable-3d-apis"])
    page.wait_for_function("window.glassSim3d.sceneDone", timeout=30_000)
    assert page.locator("#sim-note a[href='index.html']").count() == 1
    assert page.locator("#view-dis").is_disabled()
    phone.close(); b.close()


def test_sekme_gizliyken_kare_gitmez(pw, relay):
    b, page, phone = open_sim(pw, relay, "SMK008")
    page.wait_for_function("window.glassSim3d.cameraDone", timeout=20_000)
    assert page.evaluate("document.body.dataset.bg") == "kamera"
    page.click("#share-cam")
    assert wait_for(lambda: len(phone.of("frame")) >= 2, timeout=6)
    f = phone.of("frame")[-1]
    assert f["w"] <= 640 and len(f["jpeg_b64"]) < 256 * 1024
    page.evaluate("Object.defineProperty(document, 'hidden', { configurable: true, get: () => true })")
    time.sleep(1.2)
    n = len(phone.of("frame"))
    time.sleep(2.5)
    assert len(phone.of("frame")) == n, "gizli sekmede kare gitmemeli"
    page.evaluate("Object.defineProperty(document, 'hidden', { configurable: true, get: () => false })")
    assert wait_for(lambda: len(phone.of("frame")) > n, timeout=4)
    page.click("#share-cam")  # kapat
    phone.close(); b.close()


def test_gorunumler_ve_ekran_goruntusu(pw, relay):
    IMG.mkdir(parents=True, exist_ok=True)
    b, page, phone = open_sim(pw, relay, "SMK009")
    page.wait_for_function("window.glassSim3d.sceneDone", timeout=90_000)
    if not page.evaluate("window.glassSim3d.scene"):
        phone.close(); b.close()
        pytest.skip("WebGL/3D sahne yok (GPU'suz ortam)")
    phone.send({"type": "detect", "objects": [
        {"label": "fincan 91%", "box": [0.18, 0.40, 0.25, 0.28], "conf": 0.91, "dashed": False},
        {"label": "Emin değilim", "box": [0.58, 0.30, 0.22, 0.22], "conf": 0.5, "dashed": True}]})
    consent(phone)
    page.wait_for_selector("#card.consent:not([hidden])")
    time.sleep(0.6)
    page.screenshot(path=str(IMG / "s7_sim_goz.png"))
    page.click("#view-dis")
    page.wait_for_function("window.glassSim3d.view === 'dis'")
    # CSS3DRenderer öğeyi bir sonraki karede kendi katmanına taşır
    page.wait_for_function("!!document.getElementById('display').closest('#three-host')", timeout=30_000)
    time.sleep(2.0)
    page.screenshot(path=str(IMG / "s7_sim_dis.png"))
    # Yazılım çiziminde (CI) ana iş parçacığı meşgul: tıklama doğrudan JS ile
    page.evaluate("document.getElementById('view-goz').click()")
    assert page.evaluate("!!document.getElementById('display').closest('#eye-overlay')"), "ekran göz katmanına dönmeli"
    phone.close(); b.close()


def test_fps_30_uzeri(pw, relay):
    b, page, phone = open_sim(pw, relay, "SMK010")
    page.wait_for_function("window.glassSim3d.sceneDone", timeout=90_000)
    if not page.evaluate("window.glassSim3d.scene"):
        phone.close(); b.close()
        pytest.skip("WebGL/3D sahne yok (GPU'suz ortam)")
    page.click("#view-dis")
    time.sleep(5)
    fps = page.evaluate("window.glassSim3d.fps")
    renderer = page.evaluate("""() => { const gl = document.createElement('canvas').getContext('webgl2');
        const ext = gl && gl.getExtension('WEBGL_debug_renderer_info');
        return ext ? gl.getParameter(ext.UNMASKED_RENDERER_WEBGL) : 'bilinmiyor'; }""")
    print(f"\nFPS (dış görünüm, 1600x900): {fps:.1f} — {renderer}")
    phone.close(); b.close()
    soft = "SwiftShader" in renderer and not os.environ.get("GLASS_SMOKE_GPU")
    if soft and fps < 30:
        pytest.skip(f"GPU yok (yazılım çizimi {renderer}); fps={fps:.1f}")
    assert fps >= 30, f"fps={fps:.1f} ({renderer})"


def test_kamera_istemi_yanitsiz_sayfa_donmaz(pw, relay):
    """İzin istemi yanıtsız kalsa da bileklik hemen çalışır (getUserMedia hiç dönmüyor)."""
    browser = pw.chromium.launch(args=GPU)
    page = browser.new_context(viewport={"width": 1600, "height": 900}).new_page()
    page.add_init_script("navigator.mediaDevices.getUserMedia = () => new Promise(() => {});")
    page.goto(f"{relay}/sim3d.html?room=SMK011")
    page.wait_for_function("window.glassSim3d && window.glassSim3d.ready", timeout=10_000)
    phone = Phone(relay, "SMK011")
    time.sleep(0.4)
    page.keyboard.press("p")
    assert wait_for(lambda: phone.of("input"))
    page.wait_for_function("window.glassSim3d.cameraDone", timeout=15_000)
    assert page.evaluate("document.body.dataset.bg") == "oda"
    phone.close(); browser.close()


def test_panel_pinch_dugmesi_odaga_uyar(pw, relay):
    b, page, phone = open_sim(pw, relay, "SMK012")
    consent(phone)
    page.wait_for_selector("#card.consent:not([hidden])")
    assert wait_for(lambda: any(m.get("name") == "consent_shown" for m in phone.of("event")))
    page.keyboard.press("ArrowRight")
    page.click("#btn-pinch")
    assert wait_for(lambda: phone.of("input"))
    assert phone.of("input")[-1]["gesture"] == "double_pinch"
    phone.close(); b.close()


def test_ekran_kapaliyken_secim_gitmez(pw, relay):
    b, page, phone = open_sim(pw, relay, "SMK013")
    consent(phone)
    page.wait_for_selector("#card.consent:not([hidden])")
    page.keyboard.press("w")
    page.keyboard.press("p")
    time.sleep(0.6)
    assert phone.of("input") == []
    page.keyboard.press("w")
    page.keyboard.press("p")
    assert wait_for(lambda: phone.of("input"))
    phone.close(); b.close()


def test_dis_gorunumde_sap_ekrani_orter(pw, relay):
    b, page, phone = open_sim(pw, relay, "SMK014")
    page.wait_for_function("window.glassSim3d.sceneDone", timeout=90_000)
    if not page.evaluate("window.glassSim3d.scene"):
        phone.close(); b.close()
        pytest.skip("WebGL/3D sahne yok (GPU'suz ortam)")
    page.evaluate("document.getElementById('view-dis').click()")
    page.wait_for_function("window.glassSim3d.view === 'dis'")
    vis = "getComputedStyle(document.getElementById('display')).visibility"
    assert page.evaluate("window.glassSim3d.lookFrom(-0.095, 0.035, -0.17), window.glassSim3d.hudHidden()") is False
    assert page.evaluate(vis) == "visible"
    # Sağ sapın yanından: sap ekranın önünde, CSS3D katmanı gizlenmeli
    assert page.evaluate("window.glassSim3d.lookFrom(-0.33, 0.0, 0.0), window.glassSim3d.hudHidden()") is True
    assert page.evaluate(vis) == "hidden"
    page.evaluate("document.getElementById('view-goz').click()")
    assert page.evaluate(vis) == "visible", "göz görünümünde ekran her zaman görünür"
    phone.close(); b.close()
