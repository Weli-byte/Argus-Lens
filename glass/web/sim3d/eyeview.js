// Göz görünümü: dünya = web kamerası (gözlük kamerası yerine); ekran sağ gözde, 20° görüş alanı.
const DISPLAY_FOV_DEG = 20; // Meta ürün sayfası (glass/docs/BILEKLIK_KARAR.md)
const VIEW_FOV_DEG = 62;    // sahnenin yatay görüş açısı varsayımı (dizüstü ekranına kol mesafesi)

export function layoutHud(stage) {
  const w = stage.clientWidth;
  const h = stage.clientHeight;
  // Açısal boyut -> piksel (düz ekran izdüşümü, tan oranı)
  const ratio = Math.tan((DISPLAY_FOV_DEG / 2) * Math.PI / 180) / Math.tan((VIEW_FOV_DEG / 2) * Math.PI / 180);
  const size = Math.min(w * ratio, h * 0.8);
  document.body.style.setProperty("--hud-size", `${Math.round(size)}px`);
  // Ekran görüşün sağ-alt bölgesinde, tek göz (sağ)
  document.body.style.setProperty("--hud-left", "60%");
  document.body.style.setProperty("--hud-top", "56%");
}

export async function startCamera(video) {
  if (!navigator.mediaDevices || !navigator.mediaDevices.getUserMedia) return "oda";
  try {
    const stream = await navigator.mediaDevices.getUserMedia({
      video: { width: { ideal: 1280 }, height: { ideal: 720 } }, audio: false,
    });
    video.srcObject = stream;
    await video.play();
    return "kamera";
  } catch {
    return "oda";
  }
}
