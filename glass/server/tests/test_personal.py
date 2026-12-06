import logging
import sqlite3

import pytest
from fastapi.testclient import TestClient

from glass.server import glasses_api, personal, personal_api, privacy
from glass.server.memory_store import MemoryStore, new_token
from glass.server.personal import correct_with_vocab, fit_card, retrieve, style_rules

TOKEN = new_token()
OTHER = new_token()


# ------------------------------------------------------------------ privacy

def test_classify_sensitive_categories():
    assert privacy.classify("Fıstık alerjim var").category == "sağlık"
    assert privacy.classify("Fıstık alerjim var").sensitive
    assert privacy.classify("Numaram 0532 123 45 67").sensitive
    assert privacy.classify("ornek@mail.com adresime yaz").sensitive
    assert privacy.classify("TC kimlik 12345678901").sensitive
    assert privacy.classify("Adresim Moda Caddesi 12").sensitive
    c = privacy.classify("Hocamın adı Ayşe Yılmaz")
    assert c.category == "kişi" and not c.sensitive
    assert privacy.classify("Kahveyi sütsüz severim").category == "tercih"
    assert privacy.classify("Bugün hava güzel").category == "genel"


def test_pseudonymize_keeps_suffixes_and_restores():
    names = privacy.extract_names(["Hocamın adı Ayşe Yılmaz.", "Kardeşimin adı Mert."])
    assert "Ayşe Yılmaz" in names and "Mert" in names
    text, mapping = privacy.pseudonymize("Ayşe Yılmaz bugün gelir mi? Ayşe'ye ve Mert'e sor.", names)
    assert "Ayşe" not in text and "Mert" not in text
    assert "[K1]'ye" in text or "[K2]'ye" in text
    restored = privacy.restore(text.replace("bugün", "yarın"), mapping)
    assert "Ayşe" in restored and "Mert'e" in restored


def test_restore_strips_unknown_placeholders():
    assert privacy.restore("Ankara'dır [K1].", {}) == "Ankara'dır."
    assert privacy.restore("[K1] gelir, [K2] gelmez", {"[K1]": "Ayşe"}) == "Ayşe gelir, gelmez"


def test_names_not_taken_from_sentence_start_or_stoplist():
    names = privacy.extract_names(["Ankara'da yaşıyorum. Pazartesi gelirim."])
    assert names == []


# ------------------------------------------------------------------ C: kelime listesi

def test_vocab_corrects_close_words_and_keeps_suffix():
    assert correct_with_vocab("Kocaya proje planını gönder", ["Hoca"]) == "Hocaya proje planını gönder"
    assert correct_with_vocab("Ayse'ye haber ver", ["Ayşe"]) == "Ayşe'ye haber ver"
    assert correct_with_vocab("Hocaya proje planını gönder", ["Hoca"]) == "Hocaya proje planını gönder"
    assert correct_with_vocab("Kocaya proje planını gönder", []) == "Kocaya proje planını gönder"
    assert correct_with_vocab("masa ve kapı", ["Hoca"]) == "masa ve kapı"


# ------------------------------------------------------------------ A, B

def test_store_encrypts_at_rest_and_isolates_users(tmp_path):
    db = tmp_path / "m.db"
    s = MemoryStore(db)
    v = s.vault(TOKEN)
    v.add_fact("Fıstık alerjim var", "sağlık", True)
    v.add_vocab("Ayşe", True)
    raw = db.read_bytes()
    assert b"alerj" not in raw and "Ayşe".encode() not in raw and TOKEN.encode() not in raw
    assert [f.text for f in s.vault(TOKEN).facts()] == ["Fıstık alerjim var"]
    assert s.vault(OTHER).facts() == []
    # başka jetonla şifreli kaydı okumak mümkün değil
    con = sqlite3.connect(db)
    nonce, ct = con.execute("SELECT nonce, ct FROM facts").fetchone()
    with pytest.raises(Exception):
        s.vault(OTHER)._dec(nonce, ct)
    v.delete_all()
    assert s.vault(TOKEN).facts() == [] and s.vault(TOKEN).vocab() == []


def test_retrieve_lexical():
    from glass.server.memory_store import Fact
    facts = [Fact("1", "Fıstık alerjim var", "sağlık", True, "elle", 0), Fact("2", "Hocamın adı Ayşe", "kişi", False, "elle", 0),
             Fact("3", "Kahveyi sütsüz severim", "tercih", False, "elle", 0)]
    assert [f.id for f, _ in retrieve("Hocamın adı neydi?", facts)] == ["2"]
    assert [f.id for f, _ in retrieve("Bu yemekte fıstık var mı?", facts)] == ["1"]


def test_style_rules():
    fb = [{"rating": -1, "tags": ["kisa"]}] * 3
    assert any("kısa" in r for r in style_rules(fb))
    assert any("samimi" in r.lower() for r in style_rules([{"rating": 1, "tags": ["samimi"]}] * 2))
    assert style_rules([]) == []


def test_fit_card():
    assert fit_card("Ankara\nBaşkent") == ["Ankara", "Başkent"]
    lines = fit_card("Bu çok uzun bir cevap. " * 10)
    assert len(lines) == 3 and all(len(l) <= 28 for l in lines) and lines[-1].endswith("…")


# ------------------------------------------------------------------ API + gizlilik yönlendirmesi

class Spy:
    def __init__(self, reply="Cevap", fail=None):
        self.calls, self.reply, self.fail = [], reply, fail

    def __call__(self, system, user, *a, **k):
        self.calls.append(system + "\n" + user)
        if self.fail:
            raise personal.ProviderError(self.fail)
        return self.reply(system, user) if callable(self.reply) else self.reply


@pytest.fixture()
def env(tmp_path, monkeypatch):
    monkeypatch.setattr(personal_api, "_store", MemoryStore(tmp_path / "m.db"))
    monkeypatch.setattr(personal, "embed", lambda texts: None)
    gem, loc = Spy(lambda s, u: "Hocanızın adı [K1].\nPazartesi gelir."), Spy("Fıstıklı yemeği yemeyin.")
    state = {"local_ok": True}
    monkeypatch.setitem(personal_api.providers, "gemini", gem)
    monkeypatch.setitem(personal_api.providers, "local", loc)
    monkeypatch.setitem(personal_api.providers, "local_ok", lambda: state["local_ok"])
    with TestClient(glasses_api.create_app(preload=False)) as c:
        c.headers.update({"X-Glass-Token": TOKEN})
        c.post("/glasses/me/facts", json={"text": "Hocamın adı Ayşe Yılmaz"})
        c.post("/glasses/me/facts", json={"text": "Fıstık alerjim var"})
        yield c, gem, loc, state


def test_token_required(env):
    c, *_ = env
    assert c.get("/glasses/me/facts", headers={"X-Glass-Token": ""}).status_code == 401
    assert c.get("/glasses/me/facts", headers={"X-Glass-Token": "kisa"}).status_code == 401


def test_facts_auto_classified(env):
    c, *_ = env
    facts = {f["text"]: f for f in c.get("/glasses/me/facts").json()["facts"]}
    assert facts["Fıstık alerjim var"]["sensitive"] is True
    assert facts["Hocamın adı Ayşe Yılmaz"]["sensitive"] is False


def test_names_pseudonymized_for_gemini_and_restored(env):
    c, gem, loc, _ = env
    r = c.post("/glasses/ask", json={"question": "Hocamın adı neydi?"}).json()
    assert r["route"] == "gemini"
    assert "Ayşe" not in gem.calls[-1] and "[K1]" in gem.calls[-1]
    assert "Ayşe Yılmaz" in " ".join(r["lines"])
    assert loc.calls == []


def test_sensitive_question_goes_local_only(env):
    c, gem, loc, _ = env
    r = c.post("/glasses/ask", json={"question": "Bu yemekte fıstık var, yiyebilir miyim?"}).json()
    assert r["route"] == "yerel"
    assert gem.calls == []
    assert "Fıstık alerjim var" in loc.calls[-1]
    assert r["privacy_note"]


def test_sensitive_question_blocked_when_local_down(env):
    c, gem, loc, state = env
    state["local_ok"] = False
    r = c.post("/glasses/ask", json={"question": "Alerjim yüzünden fıstık yiyebilir miyim?"}).json()
    assert r["route"] == "engellendi" and gem.calls == [] and loc.calls == []


def test_sensitive_fact_never_reaches_gemini(env):
    c, gem, _, state = env
    state["local_ok"] = False
    c.post("/glasses/ask", json={"question": "Fıstık nerede yetişir?"})  # soru genel, olgu hassas
    for q in ["Hocamın adı neydi?", "Fıstık nerede yetişir?", "Bugün ne yesem?"]:
        c.post("/glasses/ask", json={"question": q})
    assert gem.calls and all("alerji" not in call for call in gem.calls)


def test_gemini_failure_falls_back_to_local(env, monkeypatch):
    c, _, loc, _ = env
    monkeypatch.setitem(personal_api.providers, "gemini", Spy(fail="TIMEOUT_OR_NETWORK"))
    r = c.post("/glasses/ask", json={"question": "Türkiye'nin başkenti?"}).json()
    assert r["route"] == "yerel (yedek)" and loc.calls


def test_remember_command_stores_fact(env):
    c, gem, *_ = env
    r = c.post("/glasses/ask", json={"question": "Bunu hatırla: arabam gri renkli"}).json()
    assert r["route"] == "bellek" and r["lines"][0] == "Hatırladım."
    assert any(f["text"] == "arabam gri renkli" for f in c.get("/glasses/me/facts").json()["facts"])
    assert gem.calls == []


def test_vocab_correction_and_feedback_rules_reach_prompt(env):
    c, gem, *_ = env
    c.post("/glasses/me/vocab", json={"word": "Hoca", "is_name": False})
    r = c.post("/glasses/ask", json={"question": "Kocaya proje planını gönder"}).json()
    assert r["question"].startswith("Hocaya") and r["corrected"]
    for _ in range(3):
        c.post("/glasses/me/feedback", json={"rating": -1, "tags": ["kisa"]})
    assert any("kısa" in rule for rule in c.get("/glasses/me/profile").json()["rules"])
    c.post("/glasses/ask", json={"question": "Bugün ne yesem?"})
    assert "kısa tut" in gem.calls[-1]


def test_export_and_delete_all(env):
    c, *_ = env
    data = c.get("/glasses/me/export").json()
    assert len(data["facts"]) == 2
    assert c.delete("/glasses/me").json() == {"ok": True}
    assert c.get("/glasses/me/facts").json()["facts"] == []


def test_logs_have_no_personal_text(env, caplog):
    c, *_ = env
    caplog.set_level(logging.DEBUG)
    c.post("/glasses/ask", json={"question": "Hocamın adı neydi?"})
    c.post("/glasses/ask", json={"question": "Fıstık yiyebilir miyim?"})
    assert "Ayşe" not in caplog.text and "Fıstık" not in caplog.text and TOKEN not in caplog.text
    assert "ask: yol=" in caplog.text


def test_gemini_rotation_skips_rate_limited_models(monkeypatch):
    monkeypatch.setenv("GEMINI_API_KEY", "test-anahtar")
    monkeypatch.setattr(personal, "_cool_until", {})
    t = {"now": 0.0}
    calls = []

    def once(model, key, system, user, max_tokens):
        calls.append(model)
        if model == personal.GEMINI_MODELS[0]:
            raise personal.ProviderError("RATE_LIMIT")
        return "tamam"

    assert personal.gemini_chat("s", "u", once=once, now=lambda: t["now"]) == "tamam"
    assert calls == personal.GEMINI_MODELS[:2]
    calls.clear()
    personal.gemini_chat("s", "u", once=once, now=lambda: t["now"])
    assert calls == [personal.GEMINI_MODELS[1]]  # kotası dolan atlandı
    t["now"] = personal.GEMINI_COOLDOWN + 1
    calls.clear()
    personal.gemini_chat("s", "u", once=once, now=lambda: t["now"])
    assert calls[0] == personal.GEMINI_MODELS[0]


def test_local_model_kept_in_memory(monkeypatch):
    sent = {}

    class R:
        def __enter__(self): return self
        def __exit__(self, *a): return False
        def read(self): return b'{"message":{"content":"Tamam"}}'

    def fake_urlopen(req, timeout=0):
        import json as _j
        sent.update(_j.loads(req.data))
        return R()

    monkeypatch.setattr(personal.urllib.request, "urlopen", fake_urlopen)
    assert personal.local_chat("s", "u") == "Tamam"
    assert sent["keep_alive"] == personal.LOCAL_KEEP_ALIVE and sent["think"] is False


def test_plan_uses_memory_and_keeps_contact_local(env):
    c, gem, loc, state = env
    c.post("/glasses/me/facts", json={"text": "Hocamın e-postası ayse.yilmaz@uni.edu"})
    loc.reply = '{"type":"mail","to":"ayse.yilmaz@uni.edu","subject":"Plan","body":"Ekte."}'
    r = c.post("/glasses/plan", json={"command": "Hocaya planı gönder", "system": "Şemaya uygun JSON yaz."}).json()
    assert r["route"] == "yerel" and "ayse.yilmaz@uni.edu" in r["text"]
    assert "ayse.yilmaz" in loc.calls[-1]           # bellekteki adres yerel modele verildi
    assert all("ayse.yilmaz" not in call for call in gem.calls)  # dışarı gitmedi


def test_plan_without_sensitive_goes_to_gemini_and_blocks_when_local_down(env):
    c, gem, loc, state = env
    gem.reply = '{"type":"not","text":"süt al"}'
    r = c.post("/glasses/plan", json={"command": "Süt almayı not al", "system": "Şemaya uygun JSON yaz."}).json()
    assert r["route"] == "gemini" and "süt al" in r["text"]
    c.post("/glasses/me/facts", json={"text": "Annemin telefonu 0532 111 22 33"})
    state["local_ok"] = False
    r = c.post("/glasses/plan", json={"command": "Annemin telefonuna not ekle", "system": "Şemaya uygun JSON yaz."}).json()
    assert r["route"] == "engellendi" and '"eksik"' in r["text"]
