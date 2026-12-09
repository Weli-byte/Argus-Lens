# Sprint 6: Gerçek Ray-Ban Display (gözlüksüz kısım: madde 4 ve 5)

Gözlük, Meta geliştirici hesabı ve Meta AI uygulaması henüz yok. Sprint 6 atlanmadı: gözlük gerektirmeyen her şey yapıldı ve Meta'nın sahte cihaz kitiyle uçtan uca doğrulandı.

## Adım 0: Meta DAT, resmî doküman ve gerçek kütüphane (9 Aralık 2026)

| Konu | SPEC 2 | Gerçek |
|---|---|---|
| Kit | "DAT" | `com.meta.wearable:mwdat-*` **1.1.0** (Maven Central, token gerekmez), geliştirici önizlemesi |
| Gereksinim | Kotlin 2.2+, Android 10+ | Aynı (minSdk 29, Kotlin 2.2) |
| Ekran | 600x600 | 600x600, ama **serbest çizim yok**: yalnızca bileşenler (`flexBox`, `text`, `button`, `image`, `icon`). Tespit kutuları ekranda konumlu çizilemez, liste olarak gösterilir |
| Girdi | pinch | `Inputs` modülü (Select/Back/Nav) **yalnızca dev/beta kanalda**. Bu yüzden onay kartında "Onayla / Reddet" düğmeleri de var; ekran düğmeleri her kanalda çalışır |
| Kamera | ≤720p | `VideoQuality` HIGH 720x1280, MEDIUM 504x896, LOW 360x640 (bu sprintte bağlanmadı) |
| Mikrofon | 8 kHz | Ses akışı ve konuşma deneysel; yayına çıkamaz |
| Ses çıkışı | – | Gözlük telefona Bluetooth kulaklık olarak bağlı; `TextToSpeech` ve stereo uzamsal ses telefondan çalınıyor |
| Hesap | – | **9 Aralık 2026'dan itibaren** geliştirici modu için hesabın kimlik/işletme doğrulaması ve ayrı bir test hesabı zorunlu |
| Ülke | – | Ray-Ban Display yalnızca ABD'de satılıyor (799 $). Geliştirici erişimi için resmî ülke listesi bulunamadı |
| Dağıtım | – | Geliştirici modu, ya da "Beta" sürüm kanalı (100 test kullanıcısı). Deneysel API'ler yayına çıkamaz |

## Madde 4: DatTransport
- `core/GlassesRuntime.kt`: Gözlük tarafı kuralları; web simülasyonundaki `glass.js` ile aynı, Android'siz ve testli.
  - L2/L3'te çizim yapılmaz, `blocked` döner.
  - Aynı anda tek kart; CRITICAL bildirim öne geçer, onay kartı ezilmez.
  - Bilgi kartı 4 sn sonra kapanır; onay kartında geri sayım var. Bluetooth trafiğini azaltmak için sayım 5 sn adımlarla güncellenir, son 5 sn'de her saniye.
  - Ekran kapanınca `shown` ile ne kadar açık kaldığı bildirilir; ses ekrandan bağımsız çalar.
- `core/SwitchableTransport`: Motor değişmeden aktarım çalışma anında değişir (simülasyon ⇄ gözlük).
- `app/DatTransport.kt`: `Wearables.initialize` → kayıt → `createSession(AutoDeviceSelector())` → `addDisplay` → çıkan ekran kitin bileşenleriyle çizilir.
  - `addInputs` ile Select = pinch, Back = çift pinch.
  - Bağlantı koparsa motora iletilir ve bekleyen onay reddedilir.
- `app/GlassAudio.kt`: Türkçe TTS ve stereo uzamsal ses (pan ve darbe sayısı).
- Ayarlar → "Gözlük bağlantısı": Web simülasyonu / Ray-Ban Display / **Sahte Ray-Ban Display**. Gerçek gözlük için "Gözlüğü kaydet (Meta AI)" düğmesi ve `argusglass://` dönüş adresi hazır.

### Doğrulama (Android 15 emülatörü, Meta MockDeviceKit, `META_RAYBAN_DISPLAY`)
- Sahte gözlükle oturum açıldı: "Ray-Ban Display bağlı".
- "Ekmek almayı not al" komutu → kitin ekran önizlemesinde "Not / Ekmek al / sn / Onayla / Reddet" kartı göründü → gözlük ekranındaki **Onayla**'ya dokunuldu → günlükte `APPROVED (PINCH)` kaydı oluştu, not eklendi.
- Süre dolunca → `TIMEOUT`, eylem yok.
- Çekirdekte 135 test geçti; buna gözlük kuralları ve motor + gözlük uçtan uca testi dahil.

## Madde 5: Web Apps
- `web/webapp.html` + `webapp.css`: Ray-Ban Display Web App biçimi (`mrbd-web-app-capable`).
  - Ekran toplamalı ışıkla çalışır (siyah = saydam), bu yüzden zemin tam siyah ve yazılar parlak.
  - Sahne görüntüsü gösterilmez.
- Onay kartında odaklanabilen "Onayla / Reddet" düğmeleri var; gözlüğün "geri" hareketi tarayıcı geçmişi olarak gelir ve çift pinch'e çevrilir.
- Tarayıcıda 600x600'de denendi: "Onayla" → telefona `pinch`; "geri" → `double_pinch` ulaştı.
- Gözlüğe kurulum için herkese açık bir **HTTPS** adresi gerekiyor. Seçenekler: Tailscale Funnel ya da Cloudflare Pages + aktarım sunucusuna `wss` bağlantısı. Bu karar gözlük gelince verilecek.

## Telefon (Redmi 12) ve emülatörde yapılan denemeler
- Telefonda çalışan testler 5/5 geçti: kalıcı günlük, Lens Belleği, şifreli anahtar deposu, görüntü dosyası yazılmaması.
- Xiaomi, güvenlik ayarı açılmadan komutla izin verilmesini ve ekrana dokunulmasını engelliyor. Bu yüzden arayüz akışları Android 15 emülatöründe denendi:
  - Kamera → Argus Lens → simülasyonda "Oyuncak 62%"
  - Komut → onay kartı → simülasyonda pinch → not eklendi
  - Fısılda-Sor → Gemini ("Ankara'dır.")
  - "nerede" sorusu Lens Belleği'nden cevaplandı
  - Sensörler okundu (L1/L0)
- Telefonun sunucuya bağlantısı USB üzerinden (`adb reverse`), çünkü mevcut ağ Tailscale'i engelliyor.
- Bulunan ve düzeltilen hatalar:
  - Bildirim düğmeleri ekrana sığmıyordu.
  - Sekme değişince yazılan metin siliniyordu.
  - DAT kimlik ayarı sayı olarak okunuyordu, metin kaynağına çevrildi. Kit hâlâ "okunamadı" uyarısı yazıyor; geliştirici modunda "0" değeri bekleniyor ve sahte cihazla çalışmayı etkilemiyor.

## Denenmedi (gözlük ve hesap gerekiyor)
- Gerçek gözlükle eşleşme ve Meta AI kayıt akışı.
- Gerçek Neural Band ile Select/Back.
- Gözlük kamerası ve 8 kHz mikrofonla WER ölçümü.
- Pil süresi; Meta asistanının bizim oturumla birlikte çalışıp çalışmadığı.
- Web App'in gerçek gözlükte açılması.
- Telefonda kamera, ses ve sensör akışları (izin pencerelerinde senin onayın gerekiyor).
