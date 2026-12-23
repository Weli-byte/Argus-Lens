# Sprint 7 raporu — Bileklik girişi + gerçekçi 3D web gözlük simülatörü

Tarih: 2026-12-23 · Dal: `glass-baslangic` · Plan: `docs/S7_PLAN.md` · CI: run 51205822672

## Kabul ölçütleri

| Ölçüt | Durum |
|---|---|
| Onay kartı seçilen girdiyle onaylanır/reddedilir; 600 ms koruması testli | Tamam: çekirdek testleri (1000 rastgele senaryo dahil), emülatörde ses tuşu, simülatörde P/←→ |
| Bileklik karar belgesi kaynaklı | Tamam: `docs/BILEKLIK_KARAR.md` (bileklik "kısmen açık") |
| 3D simülatör: göz görünümü + dış görünüm; 6.12 kuralları testli | Tamam: `web/sim3d.html`, duman testi 10/10 |
| Render'lar "gerçekçi" diye onaylandı | **Senin onayını bekliyor**: `docs/img/s7_*.png` |
| Kare diske/günlüğe yazılmıyor, CI yeşil | Relay testi var. CI'da 6 işten 5'i yeşil; S3 senaryosu gece saati yüzünden kırmızı (S7'den bağımsız, aşağıda) |

## Yapılanlar (neden)

- **600 ms kazara pinch koruması** (`ConsentManager`): onay kartı çıkar çıkmaz yanlışlıkla yapılan pinch onay sayılmasın. Ret ve zaman aşımı etkilenmez.
- **Onayla/Reddet odağı (Nav + Select)**: gerçek gözlük "geri" hareketini uygulamalara iletmiyor; ret de bileklikle yapılabilsin diye. Varsayılan odak Onayla ("pinch = onay" kuralı korunur).
- **Ses tuşuyla onay** (telefon, ayarda kapalı başlar): bileklik yokken yedek yol. Sadece onay kartı açıkken çalışır.
- **Kamera karesi gözlükten telefona** (`frame`): gerçek gözlükteki kamera akışının taklidi. Relay kareyi 256 KB ve saniyede 2 ile sınırlar, içeriği hiçbir yere yazmaz.
- **Blender modelleri**: prosedürel, özgün tasarım (logo yok). Kaplumbağa ve siyah renk, kamera, LED, menteşe, hoparlör ızgarası, sağ lenste ekran bölgesi. Bileklikte sensör modülü, EMG elektrotları, toka.
- **3D simülatör**:
  - Göz görünümü: web kamerası + sağ gözde yarı saydam 600x600 ekran (20°).
  - Dış görünüm: modeller, ekran lensin üstünde. Dışarıdan bakınca ekran görünmez (gerçekteki gibi).
  - Bileklik hareketleri klavyeye eşlendi.
- **Uçtan uca**: gerçek Android uygulaması (emülatör) 3D simülatöre bağlandı. Simülatör kamerası → telefon → Florence-2 → kutular simülatörde. Onay kartı simülatörde P ile onaylandı.

## Ölçümler

- Çekirdek testleri: 154/154 · Relay testleri: 19/19 · Duman testi: 13/13 (CI'da 12 geçti, fps testi GPU olmadığından atlandı).
- Simülatör fps: 60 (RTX 4070). Chromium Intel GPU'yu seçerse ~20 fps.
- Telefonsuz demoda ilk kutu "Kamerayı paylaş"tan 3,4 sn sonra geldi; Lens isteği ~1 sn.
- Model boyutları: `glasses.glb` 4,16 MB, `band.glb` 2,29 MB.

## Son inceleme ve düzeltmeler

Taze bir inceleme ajanı tüm dalı inceledi: kritik bulgu yok, 3 önemli, 6 küçük bulgu çıktı. Önemlilerin hepsi düzeltildi:
1. **Onay koruması artık kart gözlükte göründüğünde başlıyor.** Eskiden kart sırada beklerken yapılan pinch, görülmemiş bir eylemi onaylayabiliyordu. Gözlük (simülatör ve gerçek gözlük tarafı) artık `consent_shown` bildiriyor. Bu bildirim gelmeden onay mümkün değil; sadece ret ya da süre dolması işliyor.
2. **Simülatör kamera iznini beklerken donmuyor.** CI'daki duman testi hatalarının bir sebebi buydu.
3. **Lens kapalıyken gözlüğe her kare için hata kartı gitmiyor.** Emülatörde doğrulandı: 11 kare, 0 kart.

Ayrıca CI'da `three.module.js` eksikti: `.gitignore`'daki `build/` kuralı onu dışarıda bırakmıştı. Düzeltildi.

## CI'daki kırmızı iş (S7'den bağımsız)

"Sürüş/dikkat senaryosu" CI'da 23:50 UTC sonrası çalıştığı için gece kuralı (23–07) devreye giriyor ve "tek özet kartı" kontrolü kalıyor. Yerelde gündüz saat dilimiyle 7/7 geçti. Bu eski, saate bağlı bir test kırılması. 07:00 UTC'den (10:00 TR) sonra CI yeniden çalıştırılınca yeşil olması beklenir. Kalıcı çözüm için senaryonun saati sabitlenebilir.

## Senin kararın gereken noktalar

1. Render'ları ve simülatör görüntülerini beğendin mi? (`docs/img/s7_gozluk_*.png`, `s7_bileklik.png`, `s7_sim_*.png`, `s7_e2e_goz.png`, `s7_telefon_sim3d_onay.png`)
2. Göz görünümünde kutular ekranın kendi koordinatında çiziliyor, dünyadaki nesnenin üstüne oturmuyor. Gerçek gözlükte de böyle, ama istersen kalibrasyonla hizalama eklenebilir.

## Denenmedi

- Gerçek Ray-Ban Display ve Neural Band (donanım yok).
- DAT Nav olayının gerçek/sahte gözlükte Onayla/Reddet odağını değiştirmesi: sahte cihazdan Nav gönderme bağlanmadı. Mantık çekirdek testlerinde var.
- Gerçek telefonda (Redmi 12) ses tuşu ve kare akışı; yalnızca emülatörde denendi.
- Gerçek web kamerasıyla canlı görüntü: testlerde Chromium sahte kamerası ve bir COCO fotoğrafı kullanıldı.
- Gece bellek azaldığında sistem emülatörü ve Lens sunucusunu kapattı. Testler bitmişti; yeniden başlatılmadı.

## Bilinen küçük sorunlar

- Gözlük modelinde kaş hattının çerçeveye birleştiği dış köşede küçük bir basamak var (siyah renkte daha belirgin).
- Uygulamada gözlük modu seçiminde yalnızca radyo düğmesi tıklanıyor, yanındaki yazı tıklanmıyor (eski arayüz, S6).
- Dış görünümde ekran katmanı sapın önünde kalabiliyor (CSS3D katmanı derinlikle örtülmüyor).
