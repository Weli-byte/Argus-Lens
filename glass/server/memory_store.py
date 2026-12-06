"""Kişisel bellek deposu (sunucu, SQLite).

Güvenlik tasarımı:
- Kullanıcı kimliği: telefon rastgele bir jeton üretir (Android Keystore'da şifreli saklanır). Sunucu jetonun
  kendisini SAKLAMAZ; yalnızca SHA-256 özeti kullanıcı kimliğidir.
- Her kaydın metni AES-256-GCM ile şifrelenir. Anahtar = HKDF(jeton, tuz=kullanıcı kimliği). Yani sunucu
  diskindeki veritabanı tek başına okunamaz; okumak için o kullanıcının telefonundaki jeton gerekir. Jeton yalnızca
  istek sırasında bellekte bulunur.
- Kategori ve "hassas" bayrağı şifresizdir (yönlendirme kararı için gerekir); içerik değildir.
- Geri bildirimlerde soru/cevap metni saklanmaz; yalnızca puan ve etiketler.

Veritabanı yolu: GLASS_MEMORY_DB (varsayılan glass/server/data/memory.db, git'e girmez).
"""
from __future__ import annotations

import base64
import hashlib
import json
import os
import sqlite3
import threading
import time
import uuid
from dataclasses import dataclass, field
from pathlib import Path

from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.ciphers.aead import AESGCM
from cryptography.hazmat.primitives.kdf.hkdf import HKDF

DEFAULT_DB = Path(__file__).resolve().parent / "data" / "memory.db"
MIN_TOKEN_LEN = 32

SCHEMA = """
CREATE TABLE IF NOT EXISTS users (id TEXT PRIMARY KEY, created REAL NOT NULL);
CREATE TABLE IF NOT EXISTS facts (
  id TEXT PRIMARY KEY, user_id TEXT NOT NULL, category TEXT NOT NULL, sensitive INTEGER NOT NULL,
  source TEXT NOT NULL, created REAL NOT NULL, nonce BLOB NOT NULL, ct BLOB NOT NULL,
  emb_nonce BLOB, emb_ct BLOB
);
CREATE INDEX IF NOT EXISTS facts_user ON facts(user_id);
CREATE TABLE IF NOT EXISTS vocab (
  id TEXT PRIMARY KEY, user_id TEXT NOT NULL, is_name INTEGER NOT NULL, created REAL NOT NULL,
  nonce BLOB NOT NULL, ct BLOB NOT NULL
);
CREATE INDEX IF NOT EXISTS vocab_user ON vocab(user_id);
CREATE TABLE IF NOT EXISTS feedback (
  id TEXT PRIMARY KEY, user_id TEXT NOT NULL, rating INTEGER NOT NULL, tags TEXT NOT NULL, route TEXT, created REAL NOT NULL
);
CREATE INDEX IF NOT EXISTS feedback_user ON feedback(user_id);
"""


class InvalidToken(ValueError):
    pass


@dataclass
class Fact:
    id: str
    text: str
    category: str
    sensitive: bool
    source: str
    created: float
    embedding: list[float] | None = field(default=None, repr=False)

    def public(self) -> dict:
        return {"id": self.id, "text": self.text, "category": self.category, "sensitive": self.sensitive,
                "source": self.source, "created": self.created}


@dataclass
class VocabItem:
    id: str
    word: str
    is_name: bool


class UserVault:
    """Bir isteğin süresi boyunca yaşayan, tek kullanıcıya bağlı şifreli erişim."""

    def __init__(self, store: "MemoryStore", token: str) -> None:
        if not token or len(token) < MIN_TOKEN_LEN:
            raise InvalidToken("jeton geçersiz")
        self.store = store
        self.user_id = hashlib.sha256(token.encode()).hexdigest()
        key = HKDF(algorithm=hashes.SHA256(), length=32, salt=self.user_id.encode(), info=b"argus-glass-memory-v1").derive(token.encode())
        self._aead = AESGCM(key)
        store._ensure_user(self.user_id)

    # --- şifreleme ---
    def _enc(self, data: bytes) -> tuple[bytes, bytes]:
        nonce = os.urandom(12)
        return nonce, self._aead.encrypt(nonce, data, self.user_id.encode())

    def _dec(self, nonce: bytes, ct: bytes) -> bytes:
        return self._aead.decrypt(nonce, ct, self.user_id.encode())

    # --- olgular ---
    def add_fact(self, text: str, category: str, sensitive: bool, source: str = "elle",
                 embedding: list[float] | None = None) -> Fact:
        fid = uuid.uuid4().hex[:12]
        now = time.time()
        n, ct = self._enc(text.encode())
        en = ec = None
        if embedding is not None:
            en, ec = self._enc(json.dumps(embedding).encode())
        with self.store._lock, self.store._conn() as c:
            c.execute("INSERT INTO facts VALUES (?,?,?,?,?,?,?,?,?,?)",
                      (fid, self.user_id, category, int(sensitive), source, now, n, ct, en, ec))
        return Fact(fid, text, category, sensitive, source, now, embedding)

    def facts(self, with_embeddings: bool = False) -> list[Fact]:
        with self.store._lock, self.store._conn() as c:
            rows = c.execute("SELECT id, category, sensitive, source, created, nonce, ct, emb_nonce, emb_ct FROM facts "
                             "WHERE user_id=? ORDER BY created", (self.user_id,)).fetchall()
        out = []
        for fid, cat, sens, src, created, n, ct, en, ec in rows:
            emb = json.loads(self._dec(en, ec)) if (with_embeddings and en) else None
            out.append(Fact(fid, self._dec(n, ct).decode(), cat, bool(sens), src, created, emb))
        return out

    def update_fact(self, fid: str, *, sensitive: bool | None = None, category: str | None = None) -> bool:
        sets, args = [], []
        if sensitive is not None:
            sets.append("sensitive=?"); args.append(int(sensitive))
        if category is not None:
            sets.append("category=?"); args.append(category)
        if not sets:
            return False
        with self.store._lock, self.store._conn() as c:
            cur = c.execute(f"UPDATE facts SET {', '.join(sets)} WHERE id=? AND user_id=?", (*args, fid, self.user_id))
            return cur.rowcount == 1

    def delete_fact(self, fid: str) -> bool:
        with self.store._lock, self.store._conn() as c:
            return c.execute("DELETE FROM facts WHERE id=? AND user_id=?", (fid, self.user_id)).rowcount == 1

    # --- kelime listesi ---
    def add_vocab(self, word: str, is_name: bool) -> VocabItem:
        vid = uuid.uuid4().hex[:12]
        n, ct = self._enc(word.encode())
        with self.store._lock, self.store._conn() as c:
            c.execute("INSERT INTO vocab VALUES (?,?,?,?,?,?)", (vid, self.user_id, int(is_name), time.time(), n, ct))
        return VocabItem(vid, word, is_name)

    def vocab(self) -> list[VocabItem]:
        with self.store._lock, self.store._conn() as c:
            rows = c.execute("SELECT id, is_name, nonce, ct FROM vocab WHERE user_id=? ORDER BY created", (self.user_id,)).fetchall()
        return [VocabItem(i, self._dec(n, ct).decode(), bool(nm)) for i, nm, n, ct in rows]

    def delete_vocab(self, vid: str) -> bool:
        with self.store._lock, self.store._conn() as c:
            return c.execute("DELETE FROM vocab WHERE id=? AND user_id=?", (vid, self.user_id)).rowcount == 1

    # --- geri bildirim ---
    def add_feedback(self, rating: int, tags: list[str], route: str | None) -> None:
        with self.store._lock, self.store._conn() as c:
            c.execute("INSERT INTO feedback VALUES (?,?,?,?,?,?)",
                      (uuid.uuid4().hex[:12], self.user_id, rating, json.dumps(tags, ensure_ascii=False), route, time.time()))

    def feedback(self, limit: int = 200) -> list[dict]:
        with self.store._lock, self.store._conn() as c:
            rows = c.execute("SELECT rating, tags, route, created FROM feedback WHERE user_id=? ORDER BY created DESC LIMIT ?",
                             (self.user_id, limit)).fetchall()
        return [{"rating": r, "tags": json.loads(t), "route": rt, "created": cr} for r, t, rt, cr in rows]

    # --- KVKK: dışa aktar / hepsini sil ---
    def export(self) -> dict:
        return {"facts": [f.public() for f in self.facts()],
                "vocab": [{"id": v.id, "word": v.word, "is_name": v.is_name} for v in self.vocab()],
                "feedback": self.feedback(10_000)}

    def delete_all(self) -> None:
        with self.store._lock, self.store._conn() as c:
            for t in ("facts", "vocab", "feedback"):
                c.execute(f"DELETE FROM {t} WHERE user_id=?", (self.user_id,))
            c.execute("DELETE FROM users WHERE id=?", (self.user_id,))


class MemoryStore:
    def __init__(self, path: str | Path | None = None) -> None:
        self.path = Path(path or os.environ.get("GLASS_MEMORY_DB", DEFAULT_DB))
        self.path.parent.mkdir(parents=True, exist_ok=True)
        self._lock = threading.RLock()
        with self._conn() as c:
            c.executescript(SCHEMA)

    def _conn(self) -> sqlite3.Connection:
        return sqlite3.connect(self.path)

    def _ensure_user(self, uid: str) -> None:
        with self._lock, self._conn() as c:
            c.execute("INSERT OR IGNORE INTO users VALUES (?, ?)", (uid, time.time()))

    def vault(self, token: str) -> UserVault:
        return UserVault(self, token)


def new_token() -> str:
    return base64.urlsafe_b64encode(os.urandom(32)).decode().rstrip("=")
