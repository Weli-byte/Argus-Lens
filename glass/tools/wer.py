"""Kelime hata oranı (WER) — Türkçe normalleştirme ile. Telefon uygulamasındaki Kotlin `Wer` ile aynı kural."""
from __future__ import annotations

import re

_TR_LOWER = str.maketrans({"I": "ı", "İ": "i"})


def normalize(text: str) -> str:
    t = text.translate(_TR_LOWER).lower()
    t = re.sub(r"[^\w\s']", " ", t)
    return " ".join(t.split())


def wer(reference: str, hypothesis: str) -> float:
    r, h = normalize(reference).split(), normalize(hypothesis).split()
    if not r:
        return 0.0 if not h else 1.0
    d = list(range(len(h) + 1))
    for i in range(1, len(r) + 1):
        prev, d[0] = d[0], i
        for j in range(1, len(h) + 1):
            cur = min(d[j] + 1, d[j - 1] + 1, prev + (r[i - 1] != h[j - 1]))
            prev, d[j] = d[j], cur
    return d[len(h)] / len(r)
