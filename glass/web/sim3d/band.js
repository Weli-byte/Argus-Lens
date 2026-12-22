// Bileklik (Neural Band) taklidi: gerçek hareket seti klavye/fareye eşlenir (glass/docs/BILEKLIK_KARAR.md).
//   P / sol tık : başparmak–işaret pinch  -> Seç (onay kartında odaktaki düğme; yoksa pinch)
//   B           : başparmak–orta pinch    -> Geri (= çift pinch / ret). Gerçek gözlük bunu henüz uygulamaya iletmiyor.
//   ← →         : başparmak kaydırma      -> Nav: onay kartında Onayla/Reddet odağı
//   W           : orta parmak çift pinch  -> ekranı aç/kapat (yalnızca gözlükte, telefona gitmez)
//   P basılı + tekerlek : pinch + bilek çevirme -> ses seviyesi (yalnızca yerel)
// Basılı tutulan tuşun tekrarları (e.repeat) yok sayılır: bir basış = bir hareket.

export function bindBand({ input, state, onGesture, onWake, onVolume, onNote, clickTarget, clickEnabled, screenOff = () => false }) {
  let focus = "yes";
  let lastCard = null;
  let pinchHeld = false;
  let backNoted = false;
  let volume = 0.7;

  const isConsent = () => state.card && state.card.kind === "consent";

  function select() {
    onGesture("pinch");
    // Ekran kapalıyken kullanıcı kartı görmüyor: seç hareketi onay olarak gönderilmez
    if (screenOff()) { onNote("Ekran kapalı: önce W ile açın."); return; }
    input(isConsent() && focus === "no" ? "double_pinch" : "pinch");
  }

  function back() {
    onGesture("back");
    if (!backNoted) {
      backNoted = true;
      onNote("Not: Gerçek gözlük bu hareketi (geri) henüz uygulamalara iletmiyor; reddetmek için ok tuşuyla Reddet'e geçip pinch yapın.");
    }
    input("double_pinch");
  }

  function nav(dir) {
    onGesture("nav");
    if (isConsent()) focus = dir === "left" ? "yes" : "no";
  }

  document.addEventListener("keydown", (e) => {
    if (e.repeat || e.target instanceof HTMLInputElement) return;
    const k = e.key.toLowerCase();
    if (k === "p") { pinchHeld = true; select(); }
    else if (k === "b") back();
    else if (k === "arrowleft" || k === "arrowup") { nav("left"); e.preventDefault(); }
    else if (k === "arrowright" || k === "arrowdown") { nav("right"); e.preventDefault(); }
    else if (k === "w") { onGesture("wake"); onWake(); }
  });
  document.addEventListener("keyup", (e) => { if (e.key.toLowerCase() === "p") pinchHeld = false; });
  // Tuş bırakılırken pencere odakta değilse keyup kaçar: odak kaybında pinch tutma sıfırlanır
  window.addEventListener("blur", () => { pinchHeld = false; });
  document.addEventListener("visibilitychange", () => { pinchHeld = false; });

  window.addEventListener("wheel", (e) => {
    if (!pinchHeld) return;
    e.preventDefault();
    volume = Math.min(1, Math.max(0, volume - Math.sign(e.deltaY) * 0.05));
    onVolume(volume);
  }, { passive: false });

  // Sol tık = pinch (yalnızca göz görünümünde; dış görünümde fare modeli döndürür). Sürükleme tık sayılmaz.
  let down = null;
  clickTarget.addEventListener("pointerdown", (e) => { down = { x: e.clientX, y: e.clientY }; });
  clickTarget.addEventListener("pointerup", (e) => {
    if (!down || e.button !== 0 || !clickEnabled()) return;
    if (Math.hypot(e.clientX - down.x, e.clientY - down.y) < 5) select();
    down = null;
  });

  // Onay kartında odak göstergesi; yeni kart gelince odak Onayla'ya döner ("pinch = onay" kuralı).
  function sync() {
    const card = state.card;
    if (card !== lastCard) { focus = "yes"; lastCard = card; }
    const actions = document.getElementById("card-actions");
    if (actions) {
      actions.hidden = !isConsent();
      document.getElementById("act-focus-yes").classList.toggle("focus", focus === "yes");
      document.getElementById("act-focus-no").classList.toggle("focus", focus === "no");
    }
    requestAnimationFrame(sync);
  }
  requestAnimationFrame(sync);

  return { select, back, nav, focus: () => focus, volume: () => volume };
}
