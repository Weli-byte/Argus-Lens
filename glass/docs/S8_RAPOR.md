# Sprint 8 raporu: pilot, hukuk, tarama, sunum + eksiklerin kapatılması

Tarih: 2026-12-23 · Dal: `glass-baslangic` · Sürüm: `v0.1.0`

## Kabul ölçütleri

| Ölçüt | Durum |
|---|---|
| Pilot gerçekleşti ve rapor yazıldı | **Kısmen.** Plan (`PILOT.md`) ve uygulamada anonim ölçüm dışa aktarma tamam; teknik prova yapıldı (`PILOT_RAPORU.md`). **Gerçek kişilerle pilot yapılmadı** |
| Gizlilik belgesi kaynaklı | Tamam: `GIZLILIK.md` (veri akışı, saklama tablosu, rıza taslakları; hukuki görüş değildir) |
| Benzerler tablosu kaynaklı | Tamam: `BENZERLER.md` (27 kaynak; özgünlük iddiası yok) |
| Sunum özeti | Tamam: `SUNUM.md` (10 slayt) |
| Son temizlik, testler yeşil, `v0.1.0` | Tamam: aşağıda |

## S8 işleri

- **Pilot ölçümleri** (`core/PilotMetrics.kt`, uygulamada Günlük → Pilot ölçümleri):
  - Ölçülenler: ekran açık süresi ve sayısı, Lens ve soru gecikmesi p50/p95, onay karar süresi (kart göründü → karar), onay/ret/süre doldu sayısı, engellenen ve ertelenen sayısı.
  - Dosyada metin, kişi ve zaman damgası yok.
  - Uygulamada diske yazan tek yer `PilotExport.kt`. "Kare diske yazılmaz" testi bu dosyada görüntü ya da ses türü geçmediğini ayrıca denetliyor.
- **Onay karar süresi** denetim kaydına eklendi (`AuditEntry.value`, kart görünmediyse boş).
- **Belgeler:** `PILOT.md`, `PILOT_RAPORU.md`, `GIZLILIK.md`, `BENZERLER.md`, `SUNUM.md`, `KALIBRASYON.md`; README güncel.

## Kapatılan eksikler (önceki sprintlerden)

| Eksik | Ne yapıldı | Kanıt |
|---|---|---|
| CI'da S3 senaryosu gece kırmızı | Masaüstü telefon öğlen saat diliminde çalıştırılıyor | Sabitleme olmadan gece diliminde KALDI, sabitleme ile 7/7 GEÇTİ; `test_fake_sensors_tz` |
| Güven kalibrasyonu ölçülmedi (S1) | `tools/calibration.py`, 300 COCO görüntüsü | `KALIBRASYON.md`: ECE 0,116; eşik üstü %73, altı %57 doğru |
| Sahte gözlükte bileklik yön hareketi bağlanmadı (S7) | Ayarlar'da "Sahte bileklik" düğmeleri (MockDeviceKit `MockInputKit`) | Emülatörde: Nav → Reddet → Seç = REJECTED (DOUBLE_PINCH); Nav ← → Seç = APPROVED (PINCH) |
| Gözlük modu yazısı tıklanmıyordu | Tüm radyo satırları `RadioRow` (satırın tamamı) | Emülatörde yazıya dokununca mod değişti |
| Dış görünümde ekran katmanı sapın önünde | Merkez + 4 köşe ışın testi; örtülünce gizlenir; yeni varsayılan açı | Duman testi `test_dis_gorunumde_sap_ekrani_orter` |
| Modelde kaş/çerçeve basamağı | Sebep: çerçeve kalınlığı y=0'da ani değişiyordu. Yumuşak geçiş | Yeni render'lar `img/s7_gozluk_*.png` |
| Düşürülen kare sayacı okunmuyordu | `/health` içinde `frames_dropped` | `test_dusurulen_kare_sayisi_health_de_gorunur` |
| Temizlik | pyflakes uyarıları (3), Kotlin `LocalDate` uyarısı | pyflakes temiz; derleyici uyarısı yok |

## Testler (bu bilgisayarda)

- Çekirdek: **162/162**. Relay: **20/20**. Sunucu: **38 geçti, 2 atlandı**. 3D simülatör: **14/14**. Araçlar: **5/5**.
- Senaryolar: S3 (B, D) 7/7. Senaryo C (Gemini) 4/4. Senaryo A gecikmesi p50 1331 ms / p95 2660 ms. Senaryo G WER 0,053 / 0,032.
- `assembleDebug` geçti, APK emülatöre kuruldu.

## Senin yerine verdiğim kararlar (ve bedelleri)

- **Pilot "prova" olarak yazıldı, gerçek pilot yapılmış gibi gösterilmedi.** Bedel: S8 kabul ölçütü kısmen açık kalıyor.
- **Kalibrasyon ölçüldü ama Glass Box kuralı değiştirilmedi.** Öneri A (kutu güvenine ağırlık) senin kararın. Bedel: "Emin değilim" kutuları şimdilik fazla ve yarısından çoğu doğru.
- **S3 testi saat dilimi sabitlenerek düzeltildi.** Gece davranışı çekirdek testlerinde ayrıca denetleniyor. Bedel: senaryo gece kuralını uçtan uca denemiyor.
- **Pilot dosyası için "kare diske yazılmaz" testine tek dosyalık istisna açıldı.** Dosyanın içeriği ayrıca denetleniyor. Bedel: istisna dosyası büyürse koruma zayıflar.
- **Dış görünümde ekran, kısmen örtüldüğünde tamamen gizleniyor.** CSS katmanı kırpılamıyor. Bedel: bazı açılarda ekran beklenenden erken kayboluyor.
- **3D simülatörün varsayılan kamera açısı değişti** (-0.095 → -0.07). Ekran tamamen görünsün diye.
- **`v0.1.0` etiketi GitHub'a gönderildi, GitHub Release açılmadı.** Release herkese açık bir yayın; senin onayın gerekiyor.

## Denenmedi

- Gerçek kişilerle pilot ve anket.
- Gerçek Ray-Ban Display ve Neural Band.
- Gerçek telefonda pilot ölçüm dosyası, ses tuşu, sahte bileklik düğmeleri (yalnızca emülatörde).
- Gerçek gözlükte odak görünümü: sahte cihazda vurgu Nav ile değişmedi (mantık doğru çalıştı). Ayrıntı `PILOT_RAPORU.md` §3.
- Radyo satırlarının kaydırmayla yanlışlıkla seçilmesi: emülatörde bir kez oldu, gerçek dokunuşta denenmedi.
- Kalibrasyon önerisi A'nın etkisi (kod değişmedi).
- Gerçek kulaklıkla uzamsal ses (Senaryo E).
