# Argus Glass: sunum özeti (10 slayt)

Sürüm v0.1.0 · 2026-12-23. Her slayt: başlık, söylenecekler, gösterilecek görsel/kanıt.

---

## 1. Sorun

- Ekranlı akıllı gözlük (Meta Ray-Ban Display: sağ lenste 600x600, 20°) gözün önüne bilgi koyar.
  Ama yanlış zamanda, emin olmadan ya da sorusuz eylemle bilgi gösterirse dikkat dağıtır, güveni bozar.
- Üç soru: **Ne zaman** göstermeli? **Ne kadar emin**? **Benim adıma** ne yapabilir?
- Görsel: kalabalık bildirimli bir gözlük ekranı ile Argus Glass'ın tek kartlı ekranı yan yana.

## 2. Ürün: telefonda karar veren yapay zekâ katmanı

- Karar telefonda verilir. Gözlük yalnızca çizer, ses çalar, girdi toplar.
- Altı özellik:
  - Glass Box: emin değilse söyler.
  - Dikkat Bütçesi: göster, sesle bildir ya da ertele.
  - Pinch-to-Consent: sorusuz eylem yok.
  - Sürüş L0–L3: sürüşte susar.
  - Telafi ve uzamsal ses.
  - Lens Belleği: kare saklamadan "anahtarım nerede?".
- Görsel: `img/s7_gozluk_kaplumbaga_on_34.png` (Blender modeli, logo yok).

## 3. Demo 1: Glass Box ve kamera

- 3D simülatör göz görünümü: web kamerası → telefon → Argus Lens (Florence-2) → gözlükte kutular. "Emin değilim" kesikli çizgiyle.
- Kanıt: `img/s7_e2e_goz.png`. İlk kutu "Kamerayı paylaş"tan 3,4 sn sonra.

## 4. Demo 2: Onay kartı ve bileklik

- "Hocaya planı gönder" → kart (Kime / Konu / Ek, 20 sn) → pinch = taslak açılır, çift pinch ya da süre = iptal.
- Bileklik: gerçek gözlük "geri" hareketini iletmiyor. Ret için ← → ile Reddet'e geçilip seçiliyor. Kart görünmeden ve görünür görünmez (600 ms) gelen pinch sayılmaz.
- Kanıt: `img/s7_telefon_sim3d_onay.png`; emülatörde sahte bileklikle onay/ret.

## 5. Demo 3: Toplantı ve sürüş

- Toplantıda önemsiz bildirim ertelenir, acil olan kısa sesle gelir; toplantı bitince tek özet kartı.
- 30 km/sa üstü: ekran kapalı, yalnızca kritik ses. Ekran açma denemesi "blocked" olarak günlüğe düşer.
- Kanıt: `fake_sensors.py` provası 7/7.

## 6. Mimari

```
Gözlük (2B/3D simülasyon | Ray-Ban Display via Meta DAT)
        ⇅ WebSocket relay / DAT
Telefon: glass.core (saf Kotlin, 162 test) + Compose uygulaması
        ⇅ HTTP
Argus Lens sunucusu: Florence-2 (görü), Whisper (konuşma), kişisel bellek (şifreli), yerel model (hassas sorular)
```

- Tek onay yolu (ConsentManager). Tüm eşikler tek dosyada (`config.json` = `GlassConfig`, testle eşit tutulur).

## 7. Ölçümler

| Ölçü | Değer |
|---|---|
| Görü gecikmesi (fotoğraf → gözlük) | p50 1,33 sn, p95 2,66 sn (hedef p50 ≤ 3 sn) |
| Güven eşiği (0,60) | Eşik üstü %73, eşik altı %57 doğru; ECE 0,116 |
| Konuşma tanıma (Whisper, sentetik Türkçe) | WER 0,053 (16 kHz), 0,032 (8 kHz) |
| Onaysız eylem | 1000 rastgele senaryoda 0 |
| 3D simülatör | 60 fps (RTX 4070) |
| Otomatik test | Çekirdek 162, relay 20, sunucu 38, simülatör 14, araçlar 5 |

## 8. Gizlilik

- Kare ve ses diske yazılmaz, testle kanıtlanır. Lens Belleği yalnızca nesne adı + oda + zaman tutar, 24 saat sonra silinir.
- Hassas sorular (sağlık, din, finans…) dışarı gitmez, yerel modelle cevaplanır. Kişi adları takma adla (`[K1]`) gider.
- Ayrıntı ve rıza metinleri: `GIZLILIK.md` (hukuki görüş değildir).

## 9. Sınırlar (açıkça)

- **Gerçek gözlükte ve bileklikte denenmedi.** Donanım alınamadı; Meta DAT erişimi bekleniyor. Sahte cihazla (MockDeviceKit) denendi.
- **Gerçek kişilerle pilot yapılmadı.** Yalnızca teknik prova yapıldı (`PILOT_RAPORU.md`).
- Güven skoru kaba: "Emin değilim" kutularının çoğu yine doğru (kalibrasyon önerisi var).
- Benzer fikirler var: Meta'nın sürüş modu, sınırlı erteleme, uzamsal ses çalışmaları (`BENZERLER.md`). Özgünlük iddiası yok.
- Telafi bir erişilebilirlik yardımıdır, tıbbi değildir. Sürüş modu kaza önleme vaadi taşımaz.

## 10. Yol haritası

1. Gerçek Ray-Ban Display + Neural Band ile Senaryo A, C, G (S6'nın kalan kısmı).
2. 5–10 kişilik pilot (`PILOT.md`); anket ve ölçüm dosyalarıyla rapor.
3. Güven kalibrasyonu: kutu güvenine ağırlık ya da izotonik eşleme.
4. Gerçek telefonda (Redmi 12) kamera, ses tuşu ve sensör akışları.
5. Herkese açık HTTPS dağıtımı (gözlük web uygulaması için), uzman patent ve KVKK incelemesi.
