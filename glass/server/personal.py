"""Kişiselleştirilmiş Fısılda-Sor (A: kişisel bellek, B: tercih profili, C: kişisel kelime listesi).

Akış (POST /glasses/ask):
  1. C: soru metnindeki konuşma tanıma hataları kullanıcının kelime listesiyle düzeltilir ("Kocaya" -> "Hocaya").
  2. "hatırla: ..." komutu ise olgu belleğe eklenir.
  3. A: en ilgili olgular bulunur (anlam araması: Ollama embeddinggemma; yoksa kök eşleşmesi).
  4. B: geri bildirimlerden üslup kuralları çıkarılır.
  5. Gizlilik yönlendirmesi (privacy.py):
       - soru ya da kullanılan olgu hassassa -> yalnızca yerel model (Ollama); veri sunucudan çıkmaz.
       - değilse -> Gemini; kişi adları [K1].. ile gizlenir, cevapta geri konur.
       - Gemini hata verirse -> yerel model (yedek).
  6. Cevap gözlük kartına sığdırılır (en fazla 3 satır x 28 karakter).
"""
from __future__ import annotations

import json
import math
import os
import re
import time
import urllib.error
import urllib.request
from dataclasses import dataclass

from glass.server import privacy
from glass.server.memory_store import Fact, UserVault, VocabItem

OLLAMA = os.environ.get("GLASS_OLLAMA_URL", "http://127.0.0.1:11434")
LOCAL_MODEL = os.environ.get("GLASS_LOCAL_MODEL", "gemma4:e2b")
EMBED_MODEL = os.environ.get("GLASS_EMBED_MODEL", "embeddinggemma")
# Ücretsiz katman: modeller sırayla; 429 alan model GEMINI_COOLDOWN sn atlanır.
GEMINI_MODELS = [m.strip() for m in os.environ.get(
    "GLASS_GEMINI_MODELS", "gemini-3.1-flash-lite,gemini-3.5-flash-lite,gemini-3.6-flash").split(",") if m.strip()]
GEMINI_COOLDOWN = float(os.environ.get("GLASS_GEMINI_COOLDOWN", "600"))
_cool_until: dict[str, float] = {}
GEMINI_TIMEOUT = float(os.environ.get("GLASS_GEMINI_TIMEOUT", "8"))
LOCAL_TIMEOUT = float(os.environ.get("GLASS_LOCAL_TIMEOUT", "25"))
# Ölçüm (S4): gemma4:e2b sıcakken 0.3-0.5 sn ve hassas sorularda 6/6 doğru; daha küçük modeller (qwen2.5:1.5b,
# qwen3:1.7b, gemma3:1b) ya fıstık alerjisi sorusunu kaçırdı ya da çoğu soruda "Bilmiyorum" dedi. Asıl gecikme
# modelin bellekten atılıp yeniden yüklenmesiydi; bu yüzden model bellekte tutulur ve açılışta ısıtılır.
LOCAL_KEEP_ALIVE = os.environ.get("GLASS_LOCAL_KEEP_ALIVE", "30m")

FEEDBACK_TAGS = {"kisa": "Daha kısa", "uzun": "Daha açıklayıcı", "resmi": "Daha resmî", "samimi": "Daha samimi",
                 "yanlis": "Yanlış", "faydali": "Faydalı"}


# =============================================================================
# C: kelime listesiyle düzeltme
# =============================================================================

def _lev(a: str, b: str) -> int:
    prev = list(range(len(b) + 1))
    for i, ca in enumerate(a, 1):
        cur = [i]
        for j, cb in enumerate(b, 1):
            cur.append(min(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + (ca != cb)))
        prev = cur
    return prev[-1]


def correct_with_vocab(text: str, vocab: list[str]) -> str:
    """Kelime listesindeki sözcüğe çok yakın (kökte 1-2 harf farklı) sözcükleri düzeltir, Türkçe eki korur.

    Ör. vocab "Hoca": "Kocaya" -> "Hocaya". Kısa sözcükler (<4 harf) ve zaten doğru olanlar değişmez.
    """
    entries = [(v, privacy.tr_lower(v)) for v in vocab if len(v) >= 4 and " " not in v.strip()]
    if not entries:
        return text

    def fix(m: re.Match) -> str:
        word = m.group(0)
        low = privacy.tr_lower(word)
        for v, vl in entries:
            if low.startswith(vl):
                return word  # zaten doğru
        for v, vl in sorted(entries, key=lambda e: -len(e[1])):
            if len(low) < len(vl):
                continue
            head, tail = low[: len(vl)], word[len(vl):]
            max_edits = 1 if len(vl) <= 5 else 2
            # ya ilk harf ya da ilk harf dışındaki kısım aynı olmalı (Kocaya->Hocaya, Ayse->Ayşe)
            if _lev(head, vl) <= max_edits and (head[0] == vl[0] or head[1:] == vl[1:]):
                fixed = v if word[0].isupper() or v[0].isupper() else vl
                return fixed + tail
        return word

    return re.sub(r"[\wçğıöşüÇĞİÖŞÜ']+", fix, text)


def whisper_prompt(vocab: list[str]) -> str:
    """Whisper'a ipucu: kullanıcının özel sözcükleri (en fazla ~40)."""
    words = [v.strip() for v in vocab if v.strip()][:40]
    return ("Sözlük: " + ", ".join(words) + ".") if words else ""


# =============================================================================
# A: bellek araması
# =============================================================================

def _stems(text: str) -> set[str]:
    words = re.findall(r"[a-zçğıöşü0-9]+", privacy.tr_lower(text))
    stop = {"bir", "bu", "şu", "ne", "mi", "mı", "mu", "mü", "ve", "ile", "için", "ben", "benim", "var", "yok", "en", "da", "de"}
    return {w[:5] for w in words if len(w) >= 3 and w not in stop}


def lexical_score(query: str, fact: str) -> float:
    q, f = _stems(query), _stems(fact)
    if not q or not f:
        return 0.0
    return len(q & f) / math.sqrt(len(q) * len(f))


def cosine(a: list[float], b: list[float]) -> float:
    dot = sum(x * y for x, y in zip(a, b))
    na = math.sqrt(sum(x * x for x in a)); nb = math.sqrt(sum(y * y for y in b))
    return dot / (na * nb) if na and nb else 0.0


def embed(texts: list[str]) -> list[list[float]] | None:
    """Ollama embeddinggemma (yerel; metin sunucudan çıkmaz). Yoksa None."""
    try:
        body = json.dumps({"model": EMBED_MODEL, "input": texts, "keep_alive": LOCAL_KEEP_ALIVE}).encode()
        req = urllib.request.Request(f"{OLLAMA}/api/embed", body, {"Content-Type": "application/json"})
        with urllib.request.urlopen(req, timeout=15) as r:
            return json.loads(r.read())["embeddings"]
    except Exception:
        return None


def retrieve(question: str, facts: list[Fact], k: int = 4, min_score: float = 0.35) -> list[tuple[Fact, float]]:
    if not facts:
        return []
    qv = None
    if any(f.embedding for f in facts):
        e = embed([question])
        qv = e[0] if e else None
    scored = []
    for f in facts:
        lex = lexical_score(question, f.text)
        sem = cosine(qv, f.embedding) if (qv and f.embedding) else 0.0
        # anlam skoru 0.3-0.8 aralığında yoğunlaşır; 0-1'e yayılıp sözcük skoruyla birleştirilir
        sem_n = max(0.0, (sem - 0.3) / 0.5)
        scored.append((f, max(lex, sem_n)))
    scored.sort(key=lambda x: -x[1])
    return [(f, round(s, 3)) for f, s in scored[:k] if s >= min_score]


# =============================================================================
# B: tercih profili
# =============================================================================

def style_rules(feedback: list[dict], window: int = 50) -> list[str]:
    recent = feedback[:window]
    count = {t: 0 for t in FEEDBACK_TAGS}
    for fb in recent:
        for t in fb["tags"]:
            if t in count:
                count[t] += 1
    rules = []
    if count["kisa"] - count["uzun"] >= 2:
        rules.append("Cevapları olabildiğince kısa tut; gereksiz açıklama yapma.")
    elif count["uzun"] - count["kisa"] >= 2:
        rules.append("Satır sınırı içinde biraz daha açıklayıcı ol.")
    if count["resmi"] - count["samimi"] >= 2:
        rules.append("Resmî dil kullan, 'siz' diye hitap et.")
    elif count["samimi"] - count["resmi"] >= 2:
        rules.append("Samimi ol, 'sen' diye hitap et.")
    neg = sum(1 for fb in recent if fb["rating"] < 0)
    if len(recent) >= 5 and neg / len(recent) > 0.4 or count["yanlis"] >= 2:
        rules.append("Emin olmadığın konularda bunu açıkça söyle; tahmin yürütme.")
    return rules


# =============================================================================
# Sağlayıcılar (sunucu tarafı)
# =============================================================================

class ProviderError(RuntimeError):
    def __init__(self, kind: str):
        super().__init__(kind)
        self.kind = kind


def _gemini_once(model: str, key: str, system: str, user: str, max_tokens: int) -> str:
    gen = {"maxOutputTokens": max_tokens, "responseMimeType": "text/plain"}
    if model.startswith("gemini-3") and "3.8-flash" not in model:
        gen["thinkingConfig"] = {"thinkingLevel": "MINIMAL"}
    body = {"systemInstruction": {"parts": [{"text": system}]},
            "contents": [{"role": "user", "parts": [{"text": user}]}], "generationConfig": gen}
    req = urllib.request.Request(
        f"https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent",
        json.dumps(body).encode(), {"x-goog-api-key": key, "Content-Type": "application/json"})
    try:
        with urllib.request.urlopen(req, timeout=GEMINI_TIMEOUT) as r:
            data = json.loads(r.read())
    except urllib.error.HTTPError as e:
        raise ProviderError({401: "BAD_KEY", 403: "BAD_KEY", 429: "RATE_LIMIT"}.get(e.code, "SERVER")) from None
    except (TimeoutError, OSError):
        raise ProviderError("TIMEOUT_OR_NETWORK") from None
    try:
        parts = data["candidates"][0]["content"]["parts"]
        return "".join(p.get("text", "") for p in parts if not p.get("thought")).strip()
    except (KeyError, IndexError):
        raise ProviderError("BAD_RESPONSE") from None


def gemini_chat(system: str, user: str, max_tokens: int = 512, once=_gemini_once, now=time.monotonic) -> str:
    """Modelleri sırayla dener; kotası dolanı (429) bir süre atlar. Son hata yükseltilir."""
    key = os.environ.get("GEMINI_API_KEY", "")
    if not key:
        raise ProviderError("NO_KEY")
    last = ProviderError("RATE_LIMIT")
    for model in GEMINI_MODELS:
        if _cool_until.get(model, 0) > now():
            continue
        try:
            return once(model, key, system, user, max_tokens)
        except ProviderError as e:
            last = e
            if e.kind == "RATE_LIMIT":
                _cool_until[model] = now() + GEMINI_COOLDOWN
            elif e.kind == "BAD_KEY":
                raise
    raise last


def local_available() -> bool:
    try:
        with urllib.request.urlopen(f"{OLLAMA}/api/tags", timeout=2) as r:
            return any(m["name"].startswith(LOCAL_MODEL) for m in json.loads(r.read()).get("models", []))
    except Exception:
        return False


def local_chat(system: str, user: str, max_tokens: int = 160, json_mode: bool = False) -> str:
    body = {"model": LOCAL_MODEL, "stream": False, "think": False, "keep_alive": LOCAL_KEEP_ALIVE,
            **({"format": "json"} if json_mode else {}),
            "options": {"num_predict": max_tokens, "temperature": 0.3, "repeat_penalty": 1.3},
            "messages": [{"role": "system", "content": system}, {"role": "user", "content": user}]}
    req = urllib.request.Request(f"{OLLAMA}/api/chat", json.dumps(body).encode(), {"Content-Type": "application/json"})
    try:
        with urllib.request.urlopen(req, timeout=LOCAL_TIMEOUT) as r:
            return json.loads(r.read())["message"]["content"].strip()
    except Exception:
        raise ProviderError("LOCAL_UNAVAILABLE") from None


def warm_up() -> None:
    """Sunucu açılışında yerel modelleri GPU'ya yükler; ilk hassas soru beklemesin. Hata olursa sessizce geçer."""
    if not local_available():
        return
    try:
        local_chat("Kısa cevap ver.", "Merhaba", max_tokens=4)
    except ProviderError:
        pass
    embed(["ısınma"])


# =============================================================================
# Kart biçimi (Kotlin ProviderRouter.fit ile aynı kural)
# =============================================================================

def _wrap(text: str, max_chars: int) -> list[str]:
    lines, cur = [], ""
    for w in text.split():
        nxt = f"{cur} {w}".strip()
        if len(nxt) <= max_chars:
            cur = nxt
        else:
            if cur:
                lines.append(cur)
            cur = w if len(w) <= max_chars else w[: max_chars - 1] + "…"
    if cur:
        lines.append(cur)
    return lines


def fit_card(text: str, max_lines: int = 3, max_chars: int = 28) -> list[str]:
    raw = [l.strip(" -•*") for l in text.splitlines() if l.strip(" -•*")]
    if raw and len(raw) <= max_lines and all(len(l) <= max_chars for l in raw):
        return raw
    wrapped = _wrap(" ".join(raw), max_chars)
    if len(wrapped) <= max_lines:
        return wrapped
    kept = wrapped[:max_lines]
    kept[-1] = kept[-1][: max_chars - 1].rstrip() + "…"
    return kept


# =============================================================================
# Orkestrasyon
# =============================================================================

REMEMBER_RE = re.compile(r"^\s*(?:bunu\s+|şunu\s+)?(?:hatırla|aklında\s+tut)\s*[:,]?\s*(.+)$", re.IGNORECASE)


@dataclass
class AskContext:
    objects: list[str]
    driving: str = "L0"
    max_lines: int = 3
    max_chars: int = 28


def system_prompt(ctx: AskContext, rules: list[str], facts: list[str]) -> str:
    s = ("Sen Argus Glass akıllı gözlük asistanısın. Doğal ve doğru Türkçe yaz; ç, ğ, ı, İ, ö, ş, ü harflerini kullan. "
         f"Cevap çok kısa olsun: en fazla {ctx.max_lines} satır, her satır en fazla {ctx.max_chars} karakter, satırları yeni satırla ayır. "
         "Markdown, madde işareti, emoji kullanma. Cevabı bilmiyorsan yalnızca 'Bilmiyorum' yaz. Tıbbi tanı koyma. ")
    if facts:
        s += "Kullanıcı hakkında bildiklerin (cevapta gerekiyorsa kullan): " + " ".join(f"- {f}" for f in facts) + " "
    if rules:
        s += "Kullanıcının tercihleri: " + " ".join(rules) + " "
    if ctx.objects:
        s += f"Kullanıcının şu an gördüğü nesneler: {', '.join(ctx.objects[:5])}. "
    if ctx.driving != "L0":
        s += "Kullanıcı hareket halinde; tek kısa cümleyle cevap ver. "
    return s


def ask(vault: UserVault, question: str, ctx: AskContext,
        gemini=gemini_chat, local=local_chat, local_ok=local_available) -> dict:
    t0 = time.monotonic()
    vocab = vault.vocab()
    q = correct_with_vocab(question.strip(), [v.word for v in vocab])

    m = REMEMBER_RE.match(q)
    if m:
        text = m.group(1).strip().rstrip(".")
        cls = privacy.classify(text)
        emb = embed([text])
        fact = vault.add_fact(text, cls.category, cls.sensitive, source="sesli", embedding=emb[0] if emb else None)
        lines = fit_card(f"Hatırladım.\n{text}", ctx.max_lines, ctx.max_chars)
        return {"lines": lines, "route": "bellek", "used_facts": [fact.id], "privacy_note": "", "question": q,
                "ms": int((time.monotonic() - t0) * 1000), "remembered": fact.public()}

    facts = vault.facts(with_embeddings=True)
    hits = retrieve(q, facts)
    used = [f for f, _ in hits]
    rules = style_rules(vault.feedback())
    q_cls = privacy.classify(q)
    needs_private = q_cls.sensitive or any(f.sensitive for f in used)
    note, route = "", ""

    if needs_private:
        if local_ok():
            try:
                text = local(system_prompt(ctx, rules, [f.text for f in used]), q)
                route = "yerel"
                note = "Hassas bilgi içerdiği için yalnızca kendi sunucumuzda cevaplandı."
            except ProviderError:
                text, route = "Cevap alınamadı.", "hata"
                note = "Yerel model yanıt vermedi; hassas bilgi dışarı gönderilmedi."
        elif q_cls.sensitive:
            lines = fit_card("Bu soru hassas bilgi içeriyor. Yerel model kapalı.", ctx.max_lines, ctx.max_chars)
            return {"lines": lines, "route": "engellendi", "used_facts": [], "question": q,
                    "privacy_note": "Hassas soru dış hizmete gönderilmedi.", "ms": int((time.monotonic() - t0) * 1000)}
        else:
            used = [f for f in used if not f.sensitive]
            note = "Hassas bilgileriniz kullanılmadı (yerel model kapalı)."
            needs_private = False

    if not needs_private:
        names = privacy.extract_names([f.text for f in used], [v.word for v in vocab if v.is_name])
        sys_p, mapping = privacy.pseudonymize(system_prompt(ctx, rules, [f.text for f in used]), names)
        q_p, mapping = privacy.pseudonymize(q, names, mapping)
        if mapping:
            sys_p += ("Metindeki [K1], [K2] gibi ifadeler başka kişilerin gizlenmiş adlarıdır, kullanıcının adı değildir; "
                      "gerekirse aynen yaz, kullanıcıya bu adla hitap etme. ")
        try:
            text = privacy.restore(gemini(sys_p, q_p), mapping)
            route = "gemini"
        except ProviderError as e:
            text = None
            if local_ok():
                try:
                    text = local(system_prompt(ctx, rules, [f.text for f in used]), q)
                    route = "yerel (yedek)"
                    note = note or f"Gemini yanıt vermedi ({e.kind}); yerel model kullanıldı."
                except ProviderError:
                    text = None
            if text is None:
                text, route = "Cevap alınamadı.", "hata"
                note = note or {"NO_KEY": "Sunucuda Gemini anahtarı yok.", "BAD_KEY": "Gemini anahtarı geçersiz.",
                                "RATE_LIMIT": "Gemini kotası doldu."}.get(e.kind, "Sağlayıcı yanıt vermedi.")

    return {"lines": fit_card(text, ctx.max_lines, ctx.max_chars), "route": route, "used_facts": [f.id for f in used],
            "privacy_note": note, "question": q, "corrected": q != question.strip(),
            "ms": int((time.monotonic() - t0) * 1000)}


# =============================================================================
# S5: komut -> eylem planı (JSON). Doğrulama telefonda (ActionPlanner.parse); burası yalnızca bağlam ekler.
# =============================================================================

def plan(vault: UserVault, command: str, system: str, gemini=gemini_chat, local=local_chat, local_ok=local_available) -> dict:
    """Komutu, kişisel bellekteki ilgili bilgilerle (ör. "Hocamın e-postası ...") birlikte modele verir.

    Hassas bilgi (e-posta, telefon, adres = iletişim/konum) kullanılacaksa YALNIZCA yerel model; yoksa Gemini
    (adlar takma adla). Hiçbir eylem burada çalışmaz; dönen metin yalnızca bir öneridir.
    """
    t0 = time.monotonic()
    vocab = vault.vocab()
    cmd = correct_with_vocab(command.strip(), [v.word for v in vocab])
    facts = vault.facts(with_embeddings=True)
    used = [f for f, _ in retrieve(cmd, facts, k=4, min_score=0.2)]
    # Kişiye yönelik komutlarda (hocaya, annemin...) Türkçe ek yüzünden 5 harflik kök tutmayabilir: 4 harfle de bak.
    roots = {w[:4] for w in re.findall(r"[a-zçğıöşü]+", privacy.tr_lower(cmd)) if len(w) >= 4}
    for f in facts:
        if f not in used and len(used) < 6 and roots & {w[:4] for w in re.findall(r"[a-zçğıöşü]+", privacy.tr_lower(f.text)) if len(w) >= 4}:
            used.append(f)
    facts_txt = ("\nKullanıcı hakkında bilinenler (alıcı adresi vb. için kullan): " + " ".join(f"- {f.text}" for f in used)) if used else ""
    private = privacy.classify(cmd).sensitive or any(f.sensitive for f in used)
    route = ""
    if private:
        if not local_ok():
            return {"text": '{"type":"eksik","question":"Bu komut kişisel bilgi gerektiriyor; yerel model kapalı. E-posta adresini söyler misiniz?"}',
                    "route": "engellendi", "used_facts": [], "ms": int((time.monotonic() - t0) * 1000)}
        text = local(system + facts_txt, cmd, 300, True)
        route = "yerel"
    else:
        names = privacy.extract_names([f.text for f in used], [v.word for v in vocab if v.is_name])
        sys_p, mapping = privacy.pseudonymize(system + facts_txt, names)
        cmd_p, mapping = privacy.pseudonymize(cmd, names, mapping)
        try:
            text = privacy.restore(gemini(sys_p, cmd_p), mapping)
            route = "gemini"
        except ProviderError:
            if not local_ok():
                raise
            text = local(system + facts_txt, cmd, 300, True)
            route = "yerel (yedek)"
    return {"text": text, "route": route, "used_facts": [f.id for f in used], "ms": int((time.monotonic() - t0) * 1000)}
