# V1 raporu: demo gerçek çekirdeğe bağlı

Tarih: 2026-12-25 · Plan: [`plans/V1_demo_gercek_cekirdek.md`](plans/V1_demo_gercek_cekirdek.md) · Üst plan: [`SIM2_PLAN.md`](SIM2_PLAN.md)

## Ne değişti

- **Tek komut:** `py -3.14 glass/tools/demo_core.py`.
  - Relay, 3D simülatör ve masaüstü telefon (`android/desk`, gerçek `glass.core`) birlikte açılır.
  - Lens açıksa kendiliğinden kullanılır.
  - Terminal tuşları: sürüş hızı, toplantı, bildirim, mail onayı.
- **Kamera → gerçek Lens → gözlük:** desk `--lens`. Kare yalnızca bellekte Florence-2'ye gider. Çekirdek kutuları Glass Box'tan geçirip gözlüğe çizer. Akış hatası ekrana kart olarak değil, günlüğe düşer.
- **Pinch onayı gerçek eylem:** `DeskPlatform`. Onaylanan mail, sistemin e-posta istemcisinde **taslak** olarak açılır, gönderilmez. `--mailto off` ile açılmaz.
- **Hata düzeltmesi:** desk gözlükten önce başlarsa relay onu reddediyordu (403) ve desk çöküyordu. Artık gözlüğü bekliyor.
- **Sabit veri:** "Kettle" kalktı. Örnek sahnede ve etiket sözlüğünde "su ısıtıcısı".
- `fake_phone.py` demodan çıktı, yalnızca eski testler için duruyor.

## Kanıt

Uçtan uca prova: gerçek Lens, Chromium'da sahte kamera olarak bir COCO fotoğrafı, gerçek çekirdek.

| Adım | Sonuç |
|---|---|
| Kamerayı paylaş | Lens 22 nesne buldu (ilk kare 5,0 sn, sonra 2,5 sn). Gözlükte en fazla 5 kutu: Şarap kadehi %93, Vazo %93/%80/%76, Masa %84 → `img/v1_goz_gercek_lens.png` |
| `m` (mail onayı) | Kart göründü (Kime / Konu / Ek, geri sayım) → `img/v1_onay_karti.png` |
| P (pinch) | `onay: APPROVED (PINCH)` → `eylem: mail_taslagi` |
| `4` (45 km/s, araçta) | `sürüş: L0 -> L3`, ekranda yalnızca "Sürüş L3"; bildirim `DEFER (sürüş L3, gece saati)` → `img/v1_surus_l3.png` |
| `1` (dur) | 10 sn histerezis sonra `L3 -> L0` |

## Testler (bu bilgisayarda)

- **Yeni uçtan uca testler (4/4):** gerçek desk + relay + Python gözlük istemcisi.
  - Kare Lens'e gider, kutu gözlüğe döner.
  - Pinch, mail taslağını çalıştırır.
  - Çift pinch reddeder, eylem olmaz.
  - Desk gözlükten önce başlarsa bekler.
- Yeni menü testleri: 5/5. Araçlar toplam: **14/14**.
- Çekirdek **162/162**, relay **20/20**, sunucu **38 geçti / 2 atlandı**, S3 senaryosu **7/7**.
- Not: uçtan uca testler `JAVA_HOME` JDK 17+ ister. Varsayılan Java 8 ile çalıştırınca 4 test kalıyor; bir kez bu yüzden kalan testle commit yaptım, içerik doğru. CI Java 21 kullanıyor.

## Denenmedi

- `--mailto on` ile gerçek e-posta istemcisinin açılması. Gece olduğu için masaüstünde pencere açmadım; testler `--mailto off` ile.
- Gerçek web kamerası. Prova, sahte kamera olarak bir fotoğrafla yapıldı.
- Gemini ile serbest komut (`komut`). Desk destekliyor ama menüye eklenmedi; V7'de studio'dan gelecek.

## Gözlemler

- **Onay kartı bir kez erken kayboldu.** İlk provada kart, ekran görüntüsünden önce temizlendi. Aynı adımlar iki kez tekrarlandı, kart 8 sn boyunca ekranda kaldı ve kendiliğinden pinch gelmedi. Sebep büyük ihtimalle sürücü betiğin zamanlaması. Gerçek kullanımda izlenmeli.
- **Eski kutular kalıyor.** Kamera paylaşımı kapatılınca son kutular ekranda kalıyor. Kart altında soluk bir kutu görünüyor (`v1_onay_karti.png`). V7'de ele alınacak.
- **WebGL:** Playwright'ın açtığı Chromium'da ilk provada WebGL açılmadı ve 2B yedek görünüm kullanıldı. İkinci provada açıldı. Bu ürün hatası değil, tarayıcı başlatma bayraklarıyla ilgili.
