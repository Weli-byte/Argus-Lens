// Gözlük kamerası taklidi: web kamerası karesi -> JPEG -> relay `frame` -> telefon -> Argus Lens.
// Kare yalnızca bellekte; diske, günlüğe, localStorage'a yazılmaz. Sekme gizliyken gönderim durur.
export function startFrames(video, send, { fps = 1, maxBytes = 256 * 1024, width = 640 } = {}) {
  const canvas = document.createElement("canvas");
  const ctx = canvas.getContext("2d");
  let sent = 0;

  function grab() {
    if (document.hidden || video.readyState < 2 || !video.videoWidth) return;
    const scale = Math.min(1, width / video.videoWidth);
    canvas.width = Math.round(video.videoWidth * scale);
    canvas.height = Math.round(video.videoHeight * scale);
    ctx.drawImage(video, 0, 0, canvas.width, canvas.height);
    for (const q of [0.7, 0.5]) {
      const b64 = canvas.toDataURL("image/jpeg", q).split(",")[1];
      if (b64.length + 80 <= maxBytes) {
        send({ type: "frame", jpeg_b64: b64, w: canvas.width, h: canvas.height, ts: Date.now() });
        sent++;
        return;
      }
    }
  }

  const timer = setInterval(grab, 1000 / fps);
  return { stop: () => clearInterval(timer), sent: () => sent };
}
