// 3D simülatörün giriş noktası. glass.js (mesaj işleme, kart kuralları, relay) önce yüklenir ve
// window.glassSim'i açar; bu modül yalnızca görünüm, kamera, bileklik ve kare gönderimini ekler.
import { webglAvailable, createScene } from "./scene.js";
import { layoutHud, startCamera } from "./eyeview.js";
import { bindBand } from "./band.js";
import { startFrames } from "./frames.js";

const $ = (id) => document.getElementById(id);
const sim = window.glassSim;
const stage = $("stage");
const status3d = { fps: 0, view: "goz", bg: "kamera", framesSent: 0, sharing: false, ready: false, webgl: true };
window.glassSim3d = status3d;

function note(text, ms = 6000) {
  const t = $("toast");
  t.textContent = text;
  t.hidden = false;
  clearTimeout(note.timer);
  note.timer = setTimeout(() => { t.hidden = true; }, ms);
}

function setBg(bg) {
  status3d.bg = bg;
  document.body.dataset.bg = bg;
}

function withTimeout(promise, ms, fallback) {
  return Promise.race([promise, new Promise((r) => setTimeout(() => r(fallback), ms))]);
}

async function init() {
  layoutHud(stage);
  new ResizeObserver(() => layoutHud(stage)).observe(stage);
  const video = $("cam");
  let scene = null;

  // Görünüm düğmeleri
  function setView(v) {
    if (v === "dis" && !scene) return;
    status3d.view = v;
    document.body.dataset.view = v;
    $("view-goz").classList.toggle("on", v === "goz");
    $("view-dis").classList.toggle("on", v === "dis");
    if (scene) scene.setView(v);
    if (v === "goz") layoutHud(stage);
  }
  $("view-goz").onclick = () => setView("goz");
  $("view-dis").onclick = () => setView("dis");
  $("view-dis").disabled = true; // 3D sahne yüklenince açılır

  for (const r of document.querySelectorAll('input[name="renk"]')) {
    r.onchange = () => scene && scene.setColor(r.value);
  }

  // Kamera paylaşımı (varsayılan kapalı)
  let frames = null;
  $("share-cam").onclick = () => {
    const btn = $("share-cam");
    if (frames) {
      frames.stop();
      frames = null;
      btn.setAttribute("aria-pressed", "false");
      btn.textContent = "Kamerayı paylaş";
      status3d.sharing = false;
    } else {
      frames = startFrames(video, (m) => { sim.send(m); status3d.framesSent++; }, { fps: 1 });
      btn.setAttribute("aria-pressed", "true");
      btn.textContent = "Kamera paylaşılıyor (durdur)";
      status3d.sharing = true;
    }
  };

  // Bileklik: kamera ve 3D sahneyi beklemeden hemen çalışır
  const band = bindBand({
    input: sim.input,
    state: sim.state,
    onGesture: () => scene && scene.pulseBand(),
    onWake: () => document.body.classList.toggle("screen-off"),
    onVolume: (v) => { sim.state.volume = v; $("volume").textContent = `Ses: ${Math.round(v * 100)}%`; },
    onNote: (t) => note(t, 9000),
    clickTarget: stage,
    clickEnabled: () => status3d.view === "goz",
    screenOff: () => document.body.classList.contains("screen-off"),
  });
  // Paneldeki düğmeler de bileklikle aynı yoldan (odak kuralı geçerli)
  $("btn-pinch").onclick = () => band.select();
  $("btn-double").onclick = () => band.back();
  status3d.ready = true;

  // Kamera: izin istemi yanıtsız kalırsa 8 sn sonra 3D odaya geç (sayfa donmaz)
  setBg("bekleniyor");
  const bg = await withTimeout(startCamera(video), 8000, "oda");
  setBg(bg);
  if (bg === "oda") {
    const n = $("sim-note");
    n.textContent = "Kamera izni yok ya da kamera bulunamadı; dünya yerine 3D oda gösteriliyor.";
    n.hidden = false;
    $("share-cam").disabled = true;
  }
  status3d.cameraDone = true;

  if (webglAvailable()) {
    try {
      scene = await createScene($("three-host"), $("display"), $("eye-overlay"));
      scene.setBackground(bg);
      $("view-dis").disabled = false;
    } catch (e) {
      console.error(e);
      note("3D modeller yüklenemedi; göz görünümü kullanılabilir.");
    }
  } else {
    status3d.webgl = false;
    const n = $("sim-note");
    n.innerHTML = 'Bu tarayıcıda WebGL yok; 3D görünüm açılamıyor. <a href="index.html">2B simülasyonu açın</a>.';
    n.hidden = false;
  }
  status3d.scene = !!scene;
  if (scene) {
    status3d.lookFrom = scene.lookFrom; // test/tanıtım: dış görünüm kamerası
    status3d.hudHidden = scene.hudHidden;
  }
  status3d.sceneDone = true;
  setInterval(() => { status3d.fps = scene ? scene.fps() : 0; }, 500);
}

init();
