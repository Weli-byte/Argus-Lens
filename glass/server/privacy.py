"""Kişisel bilgi sınıflandırma ve takma adlandırma.

Neden: Gemini'nin ücretsiz katmanında gönderilen içerik Google ürünlerini geliştirmek için kullanılabilir.
Ücretli katmana geçmeden gizliliği korumak için iki kural uygulanır:

1. Hassas bilgi (KVKK m.6 "özel nitelikli" veriler: sağlık, din, siyasi görüş, biyometrik vb. ile finans,
   kimlik numarası, adres, telefon, e-posta) DIŞARI GİTMEZ. Bu bilgiyi gerektiren sorular sunucudaki yerel
   modelle (Ollama) cevaplanır.
2. Dışarı giden metinde kişi adları takma adla değiştirilir ([K1], [K2]...), cevap gelince geri konur.

Bu modül saf Python'dur; model ya da ağ gerektirmez.
"""
from __future__ import annotations

import re
from dataclasses import dataclass

TR_LOWER = str.maketrans({"I": "ı", "İ": "i"})


def tr_lower(s: str) -> str:
    return s.translate(TR_LOWER).lower()


# Kategori -> anahtar kelime kökleri (Türkçe ekleri tolere etmek için kök eşleşmesi)
KEYWORDS: dict[str, list[str]] = {
    "sağlık": ["alerji", "hastalı", "hasta ", "ilaç", "ilac", "tansiyon", "diyabet", "şeker hasta", "astım", "kalp",
               "ameliyat", "teşhis", "tanı ", "doktor", "hamile", "gebe", "depresyon", "psikolog", "psikiyatr",
               "kan grubu", "epilepsi", "kanser", "migren", "reçete", "tedavi", "engelli", "görme kayb", "işitme"],
    "özel": ["dinim", "din ", "mezhep", "namaz", "oruç", "siyasi", "parti", "oy verdi", "sendika", "dernek üye",
             "etnik", "ırk", "cinsel", "sabıka", "mahkûm", "mahkum", "ceza aldı", "biyometrik", "parmak izi", "genetik"],
    "finans": ["maaş", "borç", "kredi", "iban", "kart numara", "şifre", "parola", "banka", "hesap numara", "bütçe"],
    "konum": ["adresim", "adres", "oturuyorum", "yaşıyorum", "evim ", "mahalle", "sokak", "apartman", "daire no"],
    "iletişim": ["telefon numara", "numaram", "e-posta", "eposta", "mail adres"],
    "kişi": ["annem", "babam", "kardeş", "eşim", "hocam", "hoca", "arkadaş", "sevgili", "patron", "müdür", "adı ", "ismi "],
    "tercih": ["severim", "sevmem", "tercih", "favori", "hoşlanırım", "hoşlanmam", "istemem", "yemem", "içmem"],
}
SENSITIVE = {"sağlık", "özel", "finans", "konum", "iletişim"}

PATTERNS: dict[str, re.Pattern] = {
    "iletişim": re.compile(r"(\+?90[\s-]?)?0?5\d{2}[\s-]?\d{3}[\s-]?\d{2}[\s-]?\d{2}|[\w.+-]+@[\w-]+\.[\w.]+"),
    "finans": re.compile(r"\bTR\d{2}[\s\d]{20,30}\b|\b(?:\d[ -]?){13,19}\b", re.IGNORECASE),
    "özel": re.compile(r"\b[1-9]\d{10}\b"),  # TC kimlik no
}


@dataclass
class Classification:
    category: str
    sensitive: bool
    reasons: list[str]


def classify(text: str) -> Classification:
    t = " " + tr_lower(text) + " "
    hits: list[str] = []
    for cat, pat in PATTERNS.items():
        if pat.search(text):
            hits.append(cat)
    for cat, words in KEYWORDS.items():
        if any(w in t for w in words):
            hits.append(cat)
    if not hits:
        return Classification("genel", False, [])
    sens = [h for h in hits if h in SENSITIVE]
    category = sens[0] if sens else hits[0]
    return Classification(category, bool(sens), sorted(set(hits)))


# ---------------------------------------------------------------------------
# Takma adlandırma
# ---------------------------------------------------------------------------

_NAME_RE = re.compile(r"\b([A-ZÇĞİÖŞÜ][a-zçğıöşü]{1,20})(?:\s+([A-ZÇĞİÖŞÜ][a-zçğıöşü]{1,20}))?")
_STOP = {"Ben", "Benim", "Bu", "Şu", "O", "Bir", "Ve", "Ama", "Türkiye", "Ankara", "İstanbul", "İzmir", "Pazartesi",
         "Salı", "Çarşamba", "Perşembe", "Cuma", "Cumartesi", "Pazar", "Ocak", "Şubat", "Mart", "Nisan", "Mayıs",
         "Haziran", "Temmuz", "Ağustos", "Eylül", "Ekim", "Kasım", "Aralık", "Hocam", "Annem", "Babam", "Argus", "Glass"}


def extract_names(texts: list[str], extra: list[str] | None = None) -> list[str]:
    """Olgu metinlerinden kişi adı adayları: cümle başı olmayan büyük harfli sözcükler (+ ardışık soyadı).

    `extra`: kullanıcının kelime listesinde "kişi" olarak işaretlediği adlar.
    """
    names: set[str] = set(n.strip() for n in (extra or []) if n.strip())
    for text in texts:
        for sent in re.split(r"[.!?\n]+", text):
            words = sent.strip()
            for m in _NAME_RE.finditer(words):
                if m.start() == 0:
                    continue
                first = m.group(1)
                if first in _STOP:
                    continue
                full = m.group(0).strip()
                names.add(full)
                names.add(first)
    # uzun adlar önce (Ayşe Yılmaz, sonra Ayşe)
    return sorted(names, key=len, reverse=True)


def pseudonymize(text: str, names: list[str], mapping: dict[str, str] | None = None) -> tuple[str, dict[str, str]]:
    """Adları [K1].. ile değiştirir. Türkçe ekler korunur: Ayşe'ye -> [K1]'ye. Aynı eşleme birden çok metinde paylaşılabilir."""
    mapping = mapping if mapping is not None else {}
    reverse = {v: k for k, v in mapping.items()}
    out = text
    for name in names:
        pattern = re.compile(r"(?<![\wçğıöşüÇĞİÖŞÜ])" + re.escape(name) + r"(?![a-zçğıöşü])")
        if not pattern.search(out):
            continue
        token = reverse.get(name)
        if token is None:
            # aynı kişinin ilk adı ve tam adı aynı takma adı alsın
            for full, tok in reverse.items():
                if full.startswith(name + " ") or name.startswith(full + " "):
                    token = tok
                    break
        if token is None:
            token = f"[K{len(set(mapping.keys())) + 1}]"
        mapping[token] = mapping.get(token, name) if len(mapping.get(token, "")) >= len(name) else name
        reverse[name] = token
        out = pattern.sub(token, out)
    return out, mapping


def restore(text: str, mapping: dict[str, str]) -> str:
    for token, name in mapping.items():
        text = text.replace(token, name)
    # model köşeli parantezi düşürürse (K1) ya da K1 yazabilir
    for token, name in mapping.items():
        bare = token.strip("[]")
        text = re.sub(rf"\(?\b{bare}\b\)?", name, text)
    # eşlemede olmayan artık takma adları (model uydurduysa) temizle
    text = re.sub(r"\s*\[K\d+\]", "", text)
    return re.sub(r"[ \t]{2,}", " ", text).strip()
