"""Konuşma tanıma hata oranı (WER) değerlendirmesi — SPEC S2.

Yöntemler:
  sunucu   : ses dosyaları -> /glasses/transcribe (Whisper)  [--server]
  sunucu-8k: aynı sesler önce 8 kHz'e düşürülür (gözlük mikrofonu benzetimi, SPEC 2)
  telefon  : uygulamanın dışa aktardığı Android SpeechRecognizer sonuçları  [--hyp-json]

Kullanım:
  py -3.14 glass/tools/wer_eval.py --server http://127.0.0.1:8095 --audio-dir glass/tools/data/wer/synth --label sentetik
  py -3.14 glass/tools/wer_eval.py --hyp-json telefon_sonuclari.json --label telefon

Ses dosyaları NN.wav adlıdır ve glass/shared/wer_sentences_tr.txt satır sırasıyla eşleşir.
Çıktı: glass/docs/wer_<label>.md ve .json
"""
from __future__ import annotations

import argparse
import json
import shutil
import statistics
import subprocess
import sys
import time
import urllib.request
import uuid
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from wer import wer  # noqa: E402

ROOT = Path(__file__).resolve().parents[1]


def sentences() -> list[str]:
    lines = (ROOT / "shared" / "wer_sentences_tr.txt").read_text(encoding="utf-8").splitlines()
    return [l.strip() for l in lines if l.strip() and not l.startswith("#")]


def to_8k(data: bytes) -> bytes:
    """8 kHz mono'ya düşürüp tekrar WAV yapar (bellekte, borularla)."""
    ff = shutil.which("ffmpeg") or sys.exit("ffmpeg gerekli")
    p = subprocess.run([ff, "-nostdin", "-loglevel", "error", "-i", "pipe:0", "-ac", "1", "-ar", "8000", "-f", "wav", "pipe:1"],
                       input=data, capture_output=True, check=True)
    return p.stdout


TOKEN = ""


def transcribe(server: str, data: bytes) -> tuple[str, float]:
    boundary = uuid.uuid4().hex
    body = (f"--{boundary}\r\nContent-Disposition: form-data; name=\"audio\"; filename=\"soru.wav\"\r\n"
            f"Content-Type: audio/wav\r\n\r\n").encode() + data + f"\r\n--{boundary}--\r\n".encode()
    req = urllib.request.Request(f"{server.rstrip('/')}/glasses/transcribe", data=body, method="POST",
                                 headers={"Content-Type": f"multipart/form-data; boundary={boundary}",
                                          **({"X-Glass-Token": TOKEN} if TOKEN else {})})
    t0 = time.perf_counter()
    with urllib.request.urlopen(req, timeout=60) as r:
        out = json.loads(r.read())
    return out["text"], (time.perf_counter() - t0) * 1000


def setup_vocab(server: str, words: list[str]) -> str:
    """Geçici bir kullanıcı jetonu oluşturup kişisel kelime listesini sunucuya yükler."""
    import base64, os
    token = base64.urlsafe_b64encode(os.urandom(32)).decode().rstrip("=")
    for w in words:
        req = urllib.request.Request(f"{server.rstrip('/')}/glasses/me/vocab", method="POST",
                                     data=json.dumps({"word": w, "is_name": w[:1].isupper()}).encode(),
                                     headers={"Content-Type": "application/json", "X-Glass-Token": token})
        urllib.request.urlopen(req, timeout=10).read()
    return token


def evaluate(refs: list[str], hyps: list[str], ms: list[float] | None = None) -> dict:
    rows = []
    for i, (r, h) in enumerate(zip(refs, hyps), 1):
        rows.append({"i": i, "ref": r, "hyp": h, "wer": round(wer(r, h), 3), "ms": round(ms[i - 1]) if ms else None})
    total_words = sum(len(r.split()) for r in refs)
    weighted = sum(wer(r, h) * len(r.split()) for r, h in zip(refs, hyps)) / max(1, total_words)
    return {"wer": round(weighted, 3), "exact": sum(1 for x in rows if x["wer"] == 0), "n": len(rows),
            "ms_p50": round(statistics.median(ms)) if ms else None, "rows": rows}


def main() -> None:
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    ap = argparse.ArgumentParser()
    ap.add_argument("--server", default="")
    ap.add_argument("--audio-dir", default=str(ROOT / "tools" / "data" / "wer" / "synth"))
    ap.add_argument("--hyp-json", default="")
    ap.add_argument("--label", default="sonuc")
    ap.add_argument("--vocab", default="", help="virgülle ayrılmış kişisel sözcükler (C: kişisel kelime listesi)")
    a = ap.parse_args()
    global TOKEN
    if a.vocab and a.server:
        TOKEN = setup_vocab(a.server, [w.strip() for w in a.vocab.split(",") if w.strip()])
    refs = sentences()
    results: dict[str, dict] = {}

    if a.server:
        files = sorted(Path(a.audio_dir).glob("*.wav"))[: len(refs)]
        if len(files) < len(refs):
            sys.exit(f"{a.audio_dir} içinde {len(refs)} ses dosyası bekleniyordu, {len(files)} bulundu.")
        transcribe(a.server, files[0].read_bytes())  # ısınma
        for name, prep in (("sunucu (16 kHz)", lambda b: b), ("sunucu (8 kHz, gözlük benzetimi)", to_8k)):
            hyps, ms = [], []
            for f in files:
                text, t = transcribe(a.server, prep(f.read_bytes()))
                hyps.append(text); ms.append(t)
            results[name] = evaluate(refs, hyps, ms)
    if a.hyp_json:
        data = json.loads(Path(a.hyp_json).read_text(encoding="utf-8"))
        by_i = {int(x["index"]): x["text"] for x in data["items"]}
        results[data.get("method", "telefon")] = evaluate(refs, [by_i.get(i, "") for i in range(1, len(refs) + 1)])
    if not results:
        sys.exit("--server ya da --hyp-json gerekli.")

    md = [f"# WER raporu: {a.label}", "", "| Yöntem | WER | Tam doğru | p50 süre (ms) |", "|---|---|---|---|"]
    for name, r in results.items():
        md.append(f"| {name} | {r['wer']:.3f} | {r['exact']}/{r['n']} | {r['ms_p50'] if r['ms_p50'] is not None else '-'} |")
    for name, r in results.items():
        md += ["", f"## {name}", "", "| # | Beklenen | Tanınan | WER |", "|---|---|---|---|"]
        md += [f"| {x['i']} | {x['ref']} | {x['hyp']} | {x['wer']:.2f} |" for x in r["rows"]]
    out = ROOT / "docs" / f"wer_{a.label}"
    out.with_suffix(".md").write_text("\n".join(md) + "\n", encoding="utf-8")
    out.with_suffix(".json").write_text(json.dumps(results, ensure_ascii=False, indent=1), encoding="utf-8")
    print("\n".join(md[:4 + len(results)]))


if __name__ == "__main__":
    main()
