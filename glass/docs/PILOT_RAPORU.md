# Pilot raporu (S8)

Tarih: 2026-12-23 · Plan: [`PILOT.md`](PILOT.md)

> **Gerçek kişilerle pilot henüz yapılmadı.** Şartnamenin kabul ölçütü ("pilot gerçekleşti") bu yüzden **karşılanmadı**.
> Bu rapor iki şey içerir: (1) pilotun teknik **provası**: aynı görevler betiklerle ve gerçek modellerle çalıştırıldı;
> (2) gerçek pilot yapıldığında doldurulacak boş bölüm. Anket sonucu yoktur ve uydurulmamıştır.

## 1. Prova: görev listesi (Senaryo A–G)

| # | Nasıl çalıştırıldı | Sonuç |
|---|---|---|
| A Mutfak / Glass Box | `latency_report.py` (30 COCO fotoğrafı, gerçek Florence-2, relay + gözlük istemcisi) ve `calibration.py` (300 COCO görüntüsü) | Gecikme p50 1331 ms, p95 2660 ms ([`latency_s8.md`](latency_s8.md)). Kare başına 11,1 nesne, %54'ü eşiğin üstünde. Kalibrasyon: [`KALIBRASYON.md`](KALIBRASYON.md) |
| B Toplantı | `fake_sensors.py --headless --hizli` (gerçek Kotlin çekirdeği, masaüstü telefon, relay) | GEÇTİ: NORMAL ertelendi, HIGH sesle, toplantı bitince tek özet kartı |
| C Mail onayı | `scenario_c.py` (gerçek çekirdek + Gemini) | 4/4 GEÇTİ: e-posta bilinmiyorsa soru, takvim, not (pinch → 1 eylem), desteklenmeyen → soru. Emülatörde sahte bileklikle onay ve ret (S8) |
| D Sürüş | `fake_sensors.py --headless --hizli` | GEÇTİ: L0→L1→L2→L3→L0; L2/L3'te telefon çizim göndermedi, gözlük çizim almadı; sürüşte onay kartı otomatik ret; L3'te kritik bildirim sesli |
| E Tünel görüş | Çekirdek testleri (Telafi, uzamsal ses) | GEÇTİ (çekirdek 162/162). Gerçek kulaklıkla yön algısı denenmedi |
| F Anahtar nerede? | Çekirdek testleri (Lens Belleği) | GEÇTİ. Telefonda Room kalıcılığı S6'da 5/5 |
| G Fısılda-Sor | `wer_eval.py` (sentetik Türkçe set, sunucuda Whisper) | WER 16 kHz 0,053, 8 kHz (gözlük benzetimi) 0,032; p50 ~0,5 sn ([`wer_prova_s8.md`](wer_prova_s8.md)) |

Ayrıca: 3D simülatör duman testi 14/14 (kare akışı, onay odağı, ekran kapalıyken seçim engeli, sap örtmesi).

## 2. Prova: uygulamanın pilot ölçüm dosyası

Emülatörde (Android 15, sahte Ray-Ban Display) bir provada "Oturumu başlat → iki onay kartı → Kaydet" yapıldı. Çıkan dosya:

```json
{
  "schema": 1, "sessionMin": 3.01, "screenOnMs": 14015, "screenOnCount": 2, "screenOnSecPerHour": 279.4,
  "latency": {},
  "consent": { "n": 2, "approved": 1, "rejected": 1, "timeout": 0, "decisionP50Ms": 5832, "decisionP95Ms": 8182 },
  "blocked": 0, "deferred": 0
}
```

Dosyada kart metni, kişi ya da zaman damgası yok (testli: `PilotMetricsTest`). Karar süreleri burada anlamlı değildir:
düğmelere betik bastı ve aradaki ekran dökümleri zaman aldı. Gecikme boştur çünkü bu provada fotoğraf ve soru gönderilmedi.

## 3. Provada bulunan sorunlar

1. **Gözlük ekranında odak görünümü belirsiz (sahte cihaz).** Bileklikle "Reddet"e geçince odak mantığı doğru çalıştı
   (sonuç REJECTED), ama sahte cihazın önizlemesinde vurgulu düğme hâlâ "Onayla" görünüyordu. Gözlüğün kendi odak
   halkası ile bizim düğme stilimiz ayrı sistemler olabilir. Gerçek gözlükte denenmeli. Pilotta katılımcı yanlış düğmeyi
   seçtiğini sanabilir.
2. **Tam satır tıklanan radyo düğmeleri kaydırmayla seçilebilir mi?** Emülatörde, kaydırma hareketi radyo satırının
   üstünden başladığında gözlük modu bir kez değişti (bekleyen onay doğru şekilde reddedildi). Komutla verilen hızlı
   kaydırmadan mı kaynaklandı, gerçek dokunuşta da olur mu, belirsiz. Gerçek telefonda denenmeli.
3. **"Emin değilim" çok sık.** Tespitlerin %46–48'i eşiğin altında. Pilotta kesikli kutu kalabalığı rahatsızlık
   sorusunu etkileyebilir (kalibrasyon önerisi A).

## 4. Gerçek pilot (doldurulacak)

| Alan | Değer |
|---|---|
| Tarih, yer | — |
| Katılımcı sayısı | — (hedef 5–10) |
| Görev başarısı (A–G) | — |
| Anket ortancaları (madde 1–11) | — |
| Lens gecikmesi p50 / p95 (kişi ortancası) | — |
| Onay karar süresi p50 / p95 | — |
| Onay / ret / süre doldu | — |
| Temalar (en fazla 5) | — |
