# Sprint 2: ses, Fısılda-Sor, gerçek yapay zekâ — ölçümler

## Gemini (doğrulama: resmî doküman, 6 Aralık 2026)
- `gemini-2.0-flash` (SPEC'teki varsayılan) **1 Haziran 2026'da kapatıldı**. Google'ın önerdiği yerine geçen model `gemini-3.6-flash`.
- İstek biçimi: `POST /v1beta/models/{model}:generateContent`. Anahtar `x-goog-api-key` başlığında, URL'ye konmuyor. Gövdede `systemInstruction` ve `generationConfig.thinkingConfig.thinkingLevel` alanları var.
- Ücretsiz katmanda gönderilen içerik Google ürünlerini geliştirmek için kullanılabiliyor; ücretli katmanda kullanılmıyor.

| Model (düşünme) | Süre | Türkçe |
|---|---|---|
| gemini-3.5-flash-lite (MINIMAL) | ~0.9 sn | Türkçe harfleri sık atlıyor ("baskenti") |
| **gemini-3.6-flash (MINIMAL)**, seçilen | 1.2–1.7 sn (ilk ölçüm), 3–6 sn (yoğun saatte) | Doğru |
| gemini-3.6-flash (LOW) | 3–4 sn | Düşünme token'ları çıktı sınırını tüketip cevabı yarıda kesiyor |
| gemini-3.8-flash (LOW) | – | Ölçüm sırasında 503 "high demand" |

Öneri: 8 sn zaman aşımı ve yedek sağlayıcı korunur. Gecikme kritik olursa ayarlardan `gemini-3.5-flash-lite` seçilebilir.

## Konuşma tanıma (WER), `wer_sentetik.md`
Test seti: 20 Türkçe cümle, Windows "Microsoft Tolga" sentez sesi. **Gerçek insan sesi değil**; yalnızca ön ölçüm.

| Yöntem | WER | Tam doğru | p50 |
|---|---|---|---|
| Sunucu Whisper large-v3-turbo, 16 kHz | 0.053 | 16/20 | 407 ms |
| Sunucu Whisper, 8 kHz (gözlük mikrofonu benzetimi) | 0.032 | 17/20 | 403 ms |
| Telefon (Android SpeechRecognizer) | denenmedi (telefon yok) | – | – |

Hata örnekleri: "Hocaya" → "Kocaya"; "üçte" → "3'te"; "kalacağımı" → "kalacağını". Özel adlar için kişisel kelime listesi önerilir (`KISISELLESTIRME.md`, seçenek C).

## Uçtan uca (bilgisayarda, telefon yok)
8 kHz ses → `/glasses/transcribe` (0.6–0.8 sn) → Gemini (3.3–5.9 sn, yoğun saat) → 3 satır kart. Toplam 4–7 sn.
