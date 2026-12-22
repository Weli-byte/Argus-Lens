// Argus Glass gözlük simülasyonu.
// Kural: karar telefonda. Bu sayfa yalnızca çizer, ses çalar ve girdi (pinch) toplar.
// Sürüş L2/L3'te çizim komutu gelirse çizmez, telefona `blocked` gönderir (çift katman engeli).
"use strict";

const DRAW_TYPES = new Set(["detect", "card", "consent"]);
// Meta Ray-Ban Display Web App modu (webapp.html): onay düğmeleri, "geri" = çift pinch, sahne zemini yok.
const WEBAPP = document.body.dataset.mode === "webapp";
// 3D simülatör (sim3d.html): tuşları sim3d/band.js yönetir (gerçek Neural Band hareket eşlemesi).
const SIM3D = document.body.dataset.mode === "sim3d";
const $ = (id) => document.getElementById(id);

const state = {
  ws: null,
  room: null,
  level: "L0",
  profile: "off",
  card: null,          // gösterilen kart {kind, msg, shownAt}
  queue: [],           // bekleyen kartlar
  cardTimer: null,
  countdownTimer: null,
  boxesShownAt: null,
  audio: null,
};

// ---------- Bağlantı ----------

function relayUrl() {
  const p = new URLSearchParams(location.search).get("relay");
  if (p) return p.replace(/\/$/, "");
  const proto = location.protocol === "https:" ? "wss:" : "ws:";
  return `${proto}//${location.host || "localhost:8765"}`;
}

function newRoomCode() {
  const chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
  let s = "";
  const r = crypto.getRandomValues(new Uint8Array(6));
  for (const b of r) s += chars[b % chars.length];
  return s;
}

function connect() {
  const fromUrl = new URLSearchParams(location.search).get("room");
  state.room = state.room || (fromUrl ? fromUrl.toUpperCase() : newRoomCode());
  $("room-code").textContent = state.room;
  const ws = new WebSocket(`${relayUrl()}/ws?room=${state.room}&role=glasses`);
  state.ws = ws;
  ws.onopen = () => setStatus("Telefon bekleniyor…");
  ws.onmessage = (e) => {
    let msg;
    try { msg = JSON.parse(e.data); } catch { return; }
    handle(msg);
  };
  ws.onclose = () => {
    setStatus("Aktarım bağlantısı koptu, yeniden deneniyor…");
    $("pairing").hidden = false;
    setTimeout(connect, 2000);
  };
}

function send(msg) {
  if (state.ws && state.ws.readyState === WebSocket.OPEN) state.ws.send(JSON.stringify(msg));
}

function setStatus(t) { $("status").textContent = t; }

function log(msg) {
  const li = document.createElement("li");
  li.textContent = `${new Date().toLocaleTimeString("tr-TR")}  ${JSON.stringify(msg)}`;
  $("log").prepend(li);
  while ($("log").children.length > 50) $("log").lastChild.remove();
}

// ---------- Mesajlar ----------

function handle(msg) {
  log(msg);
  if (DRAW_TYPES.has(msg.type) && (state.level === "L2" || state.level === "L3")) {
    send({ type: "blocked", what: msg.type, level: state.level });
    return;
  }
  switch (msg.type) {
    case "event": return onEvent(msg);
    case "scene": if (WEBAPP) return; $("scene").textContent = msg.name || "";
      if (msg.image) $("scene").style.backgroundImage = `url("${msg.image}")`;
      return;
    case "detect": return drawBoxes(msg.objects || []);
    case "card": return enqueueCard({ kind: "card", msg });
    case "consent": return enqueueCard({ kind: "consent", msg });
    case "driving": return setLevel(msg.level);
    case "compensation":
      state.profile = msg.profile || "off";
      $("display").dataset.profile = state.profile;
      return;
    case "speak": return speak(msg.text || "");
    case "earcon": return earcon(msg);
    case "clear": return clearAll();
  }
}

function onEvent(msg) {
  if (msg.name === "paired" || (msg.name === "peer_joined" && msg.decision === "phone")) {
    $("pairing").hidden = true;
    setStatus(`Telefon bağlı · oda ${state.room}`);
    send({ type: "hello", device: "sim" });
  } else if (msg.name === "peer_left" && msg.decision === "phone") {
    $("pairing").hidden = false;
    clearAll();
    setStatus("Telefon ayrıldı. Kod ile yeniden bağlanın.");
  }
}

function setLevel(level) {
  state.level = level;
  $("display").dataset.level = level;
  $("level-badge").textContent = level === "L0" ? "" : `Sürüş ${level}`;
  if (level === "L2" || level === "L3") clearAll();
}

// ---------- Kutular (Glass Box) ----------

function drawBoxes(objects) {
  const svg = $("boxes");
  reportBoxesHidden();
  svg.replaceChildren();
  const NS = "http://www.w3.org/2000/svg";
  for (const o of objects.slice(0, 5)) {
    const [x, y, w, h] = o.box.map((v) => v * 600);
    const r = document.createElementNS(NS, "rect");
    r.setAttribute("x", x); r.setAttribute("y", y);
    r.setAttribute("width", w); r.setAttribute("height", h);
    r.setAttribute("rx", 6);
    if (o.dashed) r.classList.add("dashed");
    svg.appendChild(r);
    const label = o.label;
    const charW = state.profile === "lowcontrast" ? 16 : 11; // düşük kontrastta yazı 28px
    const tw = label.length * charW + 12;
    const lh = state.profile === "lowcontrast" ? 36 : 28;
    const ly = y >= lh + 2 ? y - lh - 2 : Math.min(600 - lh, y + h + 2); // üstte yer yoksa kutunun altına
    const lx = Math.max(0, Math.min(x, 600 - tw));          // sağ kenardan taşmasın
    const bg = document.createElementNS(NS, "rect");
    bg.setAttribute("class", "label-bg");
    bg.setAttribute("x", lx); bg.setAttribute("y", ly);
    bg.setAttribute("width", tw); bg.setAttribute("height", lh); bg.setAttribute("rx", 4);
    svg.appendChild(bg);
    const t = document.createElementNS(NS, "text");
    t.setAttribute("x", lx + 6); t.setAttribute("y", ly + lh - 7);
    t.textContent = label;
    svg.appendChild(t);
  }
  if (objects.length) state.boxesShownAt = performance.now();
}

function reportBoxesHidden() {
  if (state.boxesShownAt != null) {
    send({ type: "shown", ms: Math.round(performance.now() - state.boxesShownAt) });
    state.boxesShownAt = null;
  }
}

// ---------- Kartlar (aynı anda tek kart) ----------

function isCritical(item) { return item.kind === "card" && item.msg.importance === "CRITICAL"; }

function enqueueCard(item) {
  if (!state.card) return showCard(item);
  if (isCritical(item)) {
    // kritik olan öne geçer; bilgi kartı sıraya döner, onay kartı ezilmez
    if (state.card.kind === "card" && !isCritical(state.card)) {
      state.queue.unshift(state.card);
      hideCard(false);
      return showCard(item);
    }
    state.queue.unshift(item);
    return;
  }
  state.queue.push(item);
}

function showCard(item) {
  const { msg } = item;
  state.card = { ...item, shownAt: performance.now() };
  const el = $("card");
  el.className = item.kind === "consent" ? "consent" : (isCritical(item) ? "critical" : "");
  $("card-title").textContent = msg.title || "";
  $("card-lines").replaceChildren(...(msg.lines || []).slice(0, 3).map((l) => {
    const li = document.createElement("li"); li.textContent = l; return li;
  }));
  $("card-countdown").textContent = "";
  el.hidden = false;
  const actions = $("card-actions");
  if (actions) actions.hidden = !(WEBAPP && item.kind === "consent");
  if (WEBAPP && item.kind === "consent") $("act-yes").focus();
  if (item.kind === "consent") {
    // Telefona "kart göründü": 600 ms kazara pinch koruması bu andan başlar; görünmeyen kart onaylanamaz.
    send({ type: "event", name: "consent_shown", id: msg.id });
    let left = msg.timeoutS || 20;
    const tick = () => {
      $("card-countdown").textContent = WEBAPP ? `${left} sn` : SIM3D ? `${left} sn` : `${left} sn · pinch = onay · çift pinch = ret`;
      if (left-- <= 0) { hideCard(true); }
    };
    tick();
    state.countdownTimer = setInterval(tick, 1000);
  } else {
    state.cardTimer = setTimeout(() => hideCard(true), msg.durationMs || 4000);
  }
}

function hideCard(next) {
  clearTimeout(state.cardTimer);
  clearInterval(state.countdownTimer);
  if (state.card) send({ type: "shown", ms: Math.round(performance.now() - state.card.shownAt) });
  state.card = null;
  $("card").hidden = true;
  if (next && state.queue.length) showCard(state.queue.shift());
}

function clearAll() {
  state.queue = [];
  hideCard(false);
  reportBoxesHidden();
  $("boxes").replaceChildren();
}

// ---------- Ses ----------

function audioCtx() {
  if (!state.audio) {
    const AC = window.AudioContext || window.webkitAudioContext;
    if (AC) state.audio = new AC();
  }
  return state.audio;
}

const TONES = { dikkat: 660, yaklasan: 880, bilgi: 520 };

function earcon(msg) {
  const ctx = audioCtx();
  const pan = Math.max(-1, Math.min(1, Number(msg.pan) || 0));
  const edge = pan < -0.2 ? $("edge-left") : pan > 0.2 ? $("edge-right") : null;
  if (edge && !(state.level === "L2" || state.level === "L3")) {
    edge.classList.add("on");
    setTimeout(() => edge.classList.remove("on"), 1200);
  }
  const pulses = Math.max(1, Math.min(3, Number(msg.pulses) || 1));
  // Test/denetim için son çalınan uzamsal ses (tarayıcı dışı doğrulama)
  window.__lastEarcon = { pan, pulses, tone: msg.tone };
  if (!ctx) return;
  const panner = ctx.createStereoPanner();
  panner.pan.value = pan;
  panner.connect(ctx.destination);
  const vol = (0.08 + 0.2 * Math.max(0, Math.min(1, Number(msg.intensity) || 0.5))) * (state.volume ?? 1);
  // Yakın nesne: 2-3 kısa darbe (tekrar sıklığı artar); yanıp sönme yok, yalnızca ses.
  for (let i = 0; i < pulses; i++) {
    const osc = ctx.createOscillator();
    const gain = ctx.createGain();
    osc.frequency.value = TONES[msg.tone] || 600;
    const t = ctx.currentTime + i * 0.18;
    gain.gain.setValueAtTime(0, t);
    gain.gain.linearRampToValueAtTime(vol, t + 0.02);
    gain.gain.linearRampToValueAtTime(0, t + 0.12);
    osc.connect(gain).connect(panner);
    osc.start(t);
    osc.stop(t + 0.15);
  }
}

function speak(text) {
  if (!("speechSynthesis" in window) || !text) return;
  const u = new SpeechSynthesisUtterance(text);
  u.volume = state.volume ?? 1; // 3D simülatörde pinch + bilek çevirme ile ayarlanır
  u.lang = "tr-TR";
  u.rate = 1.05;
  speechSynthesis.cancel();
  speechSynthesis.speak(u);
}

// ---------- Girdi (bileklik yerine klavye/düğme) ----------

function input(gesture) {
  send({ type: "input", gesture });
}

const onClick = (id, fn) => { const el = $(id); if (el) el.onclick = fn; };
onClick("btn-pinch", () => input("pinch"));
onClick("btn-double", () => input("double_pinch"));
onClick("btn-audio", () => {
  const ctx = audioCtx();
  if (ctx && ctx.state === "suspended") ctx.resume();
  earcon({ tone: "bilgi", pan: 0, intensity: 0.3 });
});
document.addEventListener("keydown", (e) => {
  if (SIM3D || e.repeat) return; // basılı tutulan tuş tek hareket sayılır
  if (e.target instanceof HTMLInputElement) return;
  const k = e.key.toLowerCase();
  if (k === "p") input("pinch");
  else if (k === "d") input("double_pinch");
});

if (WEBAPP) {
  // Seç (Neural Band / dokunmatik) odaktaki düğmeye basar; Onayla = pinch, Reddet = çift pinch.
  $("act-yes").onclick = () => input("pinch");
  $("act-no").onclick = () => input("double_pinch");
  // "Geri" hareketi tarayıcı geçmişi olarak gelir: onay kartında ret (çift pinch).
  history.pushState({ argus: 1 }, "");
  window.addEventListener("popstate", () => {
    if (state.card && state.card.kind === "consent") input("double_pinch");
    history.pushState({ argus: 1 }, "");
  });
}

// 3D simülatör modülleri için dışa açık arayüz (karar yine telefonda).
window.glassSim = { input, send, state };

connect();
