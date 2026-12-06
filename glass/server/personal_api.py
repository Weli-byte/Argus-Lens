"""Kişisel bellek ve kişiselleştirilmiş soru uç noktaları (/glasses/me/*, /glasses/ask).

Kimlik: `X-Glass-Token` başlığı (telefonun ürettiği en az 32 karakterlik rastgele jeton). Jeton saklanmaz;
günlüğe yazılmaz. Olgu metinleri ve sorular günlüğe yazılmaz.
"""
from __future__ import annotations

import logging

from fastapi import APIRouter, Header, HTTPException
from fastapi.concurrency import run_in_threadpool
from pydantic import BaseModel, Field

from glass.server import personal, privacy
from glass.server.memory_store import InvalidToken, MemoryStore, UserVault

logger = logging.getLogger("glass.me")
router = APIRouter(prefix="/glasses", tags=["kisisel"])
_store: MemoryStore | None = None

# Testlerde değiştirilebilir
providers = {"gemini": personal.gemini_chat, "local": personal.local_chat, "local_ok": personal.local_available}


def store() -> MemoryStore:
    global _store
    if _store is None:
        _store = MemoryStore()
    return _store


def vault(token: str | None) -> UserVault:
    try:
        return store().vault(token or "")
    except InvalidToken:
        raise HTTPException(401, "Kimlik jetonu eksik ya da geçersiz.")


class FactIn(BaseModel):
    text: str = Field(min_length=2, max_length=500)
    sensitive: bool | None = None  # boşsa otomatik sınıflandırılır


class FactPatch(BaseModel):
    sensitive: bool | None = None
    category: str | None = None


class VocabIn(BaseModel):
    word: str = Field(min_length=2, max_length=60)
    is_name: bool = False


class FeedbackIn(BaseModel):
    rating: int = Field(ge=-1, le=1)
    tags: list[str] = []
    route: str | None = None


class AskIn(BaseModel):
    question: str = Field(min_length=1, max_length=1000)
    objects: list[str] = []
    driving: str = "L0"
    max_lines: int = Field(default=3, ge=1, le=3)
    max_chars: int = Field(default=28, ge=10, le=60)


class PlanIn(BaseModel):
    command: str = Field(min_length=1, max_length=1000)
    system: str = Field(min_length=10, max_length=4000)


@router.get("/me/facts")
def list_facts(x_glass_token: str | None = Header(default=None)) -> dict:
    return {"facts": [f.public() for f in vault(x_glass_token).facts()]}


@router.post("/me/facts")
async def add_fact(body: FactIn, x_glass_token: str | None = Header(default=None)) -> dict:
    v = vault(x_glass_token)
    cls = privacy.classify(body.text)
    sensitive = cls.sensitive if body.sensitive is None else body.sensitive
    emb = await run_in_threadpool(personal.embed, [body.text])
    f = v.add_fact(body.text.strip(), cls.category, sensitive, source="elle", embedding=emb[0] if emb else None)
    return {"fact": f.public(), "classification": {"category": cls.category, "sensitive": cls.sensitive, "reasons": cls.reasons}}


@router.patch("/me/facts/{fid}")
def patch_fact(fid: str, body: FactPatch, x_glass_token: str | None = Header(default=None)) -> dict:
    if not vault(x_glass_token).update_fact(fid, sensitive=body.sensitive, category=body.category):
        raise HTTPException(404, "Kayıt bulunamadı.")
    return {"ok": True}


@router.delete("/me/facts/{fid}")
def delete_fact(fid: str, x_glass_token: str | None = Header(default=None)) -> dict:
    if not vault(x_glass_token).delete_fact(fid):
        raise HTTPException(404, "Kayıt bulunamadı.")
    return {"ok": True}


@router.get("/me/vocab")
def list_vocab(x_glass_token: str | None = Header(default=None)) -> dict:
    return {"vocab": [{"id": x.id, "word": x.word, "is_name": x.is_name} for x in vault(x_glass_token).vocab()]}


@router.post("/me/vocab")
def add_vocab(body: VocabIn, x_glass_token: str | None = Header(default=None)) -> dict:
    x = vault(x_glass_token).add_vocab(body.word.strip(), body.is_name)
    return {"id": x.id, "word": x.word, "is_name": x.is_name}


@router.delete("/me/vocab/{vid}")
def delete_vocab(vid: str, x_glass_token: str | None = Header(default=None)) -> dict:
    if not vault(x_glass_token).delete_vocab(vid):
        raise HTTPException(404, "Kayıt bulunamadı.")
    return {"ok": True}


@router.post("/me/feedback")
def feedback(body: FeedbackIn, x_glass_token: str | None = Header(default=None)) -> dict:
    tags = [t for t in body.tags if t in personal.FEEDBACK_TAGS]
    vault(x_glass_token).add_feedback(body.rating, tags, body.route)
    return {"ok": True}


@router.get("/me/profile")
def profile(x_glass_token: str | None = Header(default=None)) -> dict:
    v = vault(x_glass_token)
    fb = v.feedback()
    facts = v.facts()
    return {
        "rules": personal.style_rules(fb),
        "feedback": {"total": len(fb), "positive": sum(1 for f in fb if f["rating"] > 0), "negative": sum(1 for f in fb if f["rating"] < 0)},
        "facts": {"total": len(facts), "sensitive": sum(1 for f in facts if f.sensitive)},
        "vocab": len(v.vocab()),
        "tags": personal.FEEDBACK_TAGS,
    }


@router.get("/me/export")
def export(x_glass_token: str | None = Header(default=None)) -> dict:
    return vault(x_glass_token).export()


@router.delete("/me")
def delete_all(x_glass_token: str | None = Header(default=None)) -> dict:
    vault(x_glass_token).delete_all()
    return {"ok": True}


@router.post("/ask")
async def ask(body: AskIn, x_glass_token: str | None = Header(default=None)) -> dict:
    v = vault(x_glass_token)
    ctx = personal.AskContext(body.objects, body.driving, body.max_lines, body.max_chars)
    out = await run_in_threadpool(
        personal.ask, v, body.question, ctx, providers["gemini"], providers["local"], providers["local_ok"])
    logger.info("ask: yol=%s, %d olgu, %d ms", out["route"], len(out["used_facts"]), out["ms"])  # metin yazılmaz
    return out


@router.post("/plan")
async def plan(body: PlanIn, x_glass_token: str | None = Header(default=None)) -> dict:
    v = vault(x_glass_token)
    try:
        out = await run_in_threadpool(
            personal.plan, v, body.command, body.system, providers["gemini"], providers["local"], providers["local_ok"])
    except personal.ProviderError as e:
        raise HTTPException(503, f"Plan üretilemedi ({e.kind}).")
    logger.info("plan: yol=%s, %d olgu, %d ms", out["route"], len(out["used_facts"]), out["ms"])  # komut yazılmaz
    return out
