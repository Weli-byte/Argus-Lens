# Argus Glass: Ürün Şartnamesi ve Sprint Planı

Bu belge doğrudan Claude Code'a verilir. Önce ürünün ne olduğunu ve Meta Ray-Ban Display üzerinde ne yapacağını anlatır; sonra her özelliğin davranışını ölçülebilir kurallarla tanımlar; sonra sprintlere böler ve her sprint için Claude Code'a yapıştırılacak istemi verir.

## 1. Proje özeti

Argus Glass, Meta Ray-Ban Display gözlüğü için telefon merkezli, açık ve denetlenebilir bir yapay zekâ katmanıdır. Meta AI'nin yerine geçmez; gözlükle birlikte çalışan üçüncü taraf bir uygulamadır. Argus Lens, mevcut projemizdeki görü çekirdeğidir (Florence-2 ile nesne tespiti) ve Argus Glass'ın "gözü" olarak kalır.

Temel ilke: **karar telefonda verilir.** Gözlük yalnızca çizer, ses çalar ve girdi toplar. Böylece gözlük değişse bile (web simülasyonu, Ray-Ban Display, başka bir gözlük) mantık aynı kalır; yalnızca iletişim katmanı değişir.

Gözlüklerdeki mevcut asistanların altı sorunu var; Argus Glass'ın her özelliği birine cevap verir:

| Sorun | Argus Glass'ın cevabı |
|---|---|
| Asistan neden öyle dediğini göstermez, emin olmadığında da emin konuşur | Glass Box: güven oranı görünür; emin değilse "Emin değilim" der |
| Ne zaman araya girmesi gerektiğini bilmez, gözü yorar | Dikkat Bütçesi: ekran varsayılan kapalı; bağlam karar verir |
| Kullanıcı adına onaysız eylem riski | Pinch-to-Consent: sonuçlu eylem kartla gösterilir, parmak sıkmadan çalışmaz |
| Sürüşte ekran tehlikeli | Sürüş politikası: hıza ve araca göre L0–L3, sürüşte ekran kapanır |
| Görme zorluğu olan kullanıcıya özel değil | Telafi modu + uzamsal ses: tünel görüş ve düşük kontrast için sesle yönlendirme |
| "Hafıza" özelliği kamera kaydı demektir | Lens Belleği: kare değil, yalnızca nesne adı + sahne + zaman; telefonda, süreli |

Ek olarak: Fısılda-Sor (sessizce soru sor, cevabı kart ve kısa sesle al), sağlayıcı yönlendirme (OpenAI, Gemini, Claude; kullanıcının kendi anahtarıyla), ajan eylemleri (mail/takvim/not taslağı, onayla çalışır) ve bileklik girişi (pinch, çift pinch) vardır.

## 2. Donanım ve platform gerçekleri

Aşağıdaki sınırlar tasarımı belirler. Sürümler hızlı değiştiği için Sprint 6'da Meta'nın güncel resmî dokümanına göre Claude Code tarafından yeniden doğrulanacak.

| Konu | Bilinen değer | Tasarıma etkisi |
|---|---|---|
| Ekran | 600x600, sağ mercekte, küçük alan | En fazla 3 kısa satır, büyük yazı, yüksek kontrast, kendiliğinden kapanan kartlar |
| Kamera (üçüncü taraf) | En fazla 720p | Nesne tespiti düşük çözünürlükte çalışmalı; kare telefona gider |
| Mikrofon | 8 kHz tek kanal | Konuşma tanıma gürültüye ve düşük örneklemeye dayanmalı; hata oranı ölçülecek |
| Bağlantı | Meta Wearables Device Access Toolkit (DAT) ile Meta AI uygulaması üzerinden köprü | Gözlük doğrudan telefonumuza değil Meta AI uygulamasına bağlıdır; o uygulama silinmez |
| Geliştirme gereksinimi | Kotlin 2.2+, Android 10+ | Android yerel (Kotlin) seçimi bu yüzden |
| Meta'ya kapalı olanlar | "Hey Meta" uyandırma sözü, Instagram/WhatsApp entegrasyonları | Kendi uyandırma (bileklik/düğme) ve kendi akışlarımızı kurarız |
| Ülke erişimi | Gözlük ve geliştirici kiti her ülkede açık olmayabilir | Sprint 1–5 gözlüksüz bitebilmeli; gerçek gözlük Sprint 6'dır |

## 3. Sonuçta ne üreteceğiz

| Çıktı | Açıklama |
|---|---|
| Argus Glass Android uygulaması | Kotlin + Jetpack Compose. Telefondaki beyin: karar, ayarlar, günlük, sağlayıcı seçimi, sensörler |
| Gözlük arayüzü, iki hedef | (1) Web simülasyonu: Ray-Ban Display gibi davranır, yalnızca telefondan gelen komutlarla çalışır. (2) Gerçek Ray-Ban Display uygulaması (Sprint 6) |
| Argus Lens sunucusu | Fotoğraf alır, Florence-2 ile nesne kutuları ve güven döner (`/glasses/describe`) |
| Aktarım sunucusu (relay) | Telefon ile simülasyonu kodla eşleştirir |
| Otomatik test paketi | Çekirdek mantığın tüm kuralları, protokol, "onaysız eylem yok", "kare saklanmaz" |
| Demo senaryosu | Aşağıdaki senaryoların 5 dakikalık canlı gösterimi |
| Pilot raporu | 5–10 kişilik kullanıcı testi sonuçları, gecikme ve hata ölçümleri |

Sonuçta ortaya çıkacak şey tek cümleyle: telefonuna kurulan bir uygulama, gözlüğün kamerasından ve mikrofonundan gelenleri anlar; ne zaman, nasıl ve hangi kanaldan (ekran ya da ses) göstereceğine kendisi karar verir; kendinden emin olmadığında bunu söyler; senin adına bir şey yapacaksa önce kartla sorar; sürüşte susar.

## 4. Uçtan uca senaryolar (demo bunlardır)

| # | Senaryo | Ne olur | Hangi özellik |
|---|---|---|---|
| A | Mutfak | Kullanıcı mutfağa bakar. Gözlük ekranında "Kettle %91", "Fincan %78" kutuları çıkar. Bulanık bir nesne kesikli çizgiyle "Emin değilim" gösterir | Glass Box |
| B | Toplantı | Toplantıdayken önemsiz bildirim gelir: ekran açılmaz, ertelenir. Acil bildirim gelirse ekran yerine kısa ses çalınır | Dikkat Bütçesi |
| C | Mail onayı | Kullanıcı "hocaya planı gönder" der. Gözlükte kart: Kime / Konu / Ek, 20 sn geri sayım. Pinch = taslak oluşur; çift pinch ya da süre bitimi = iptal. Karar günlüğe yazılır | Pinch-to-Consent, ajan |
| D | Sürüş | Araç hareket ediyor ve hız 30 km/s üzeri: ekran kapalı, yalnızca kritik sesli uyarı. Ekran açma denemesi "blocked" olarak günlüğe düşer | Sürüş politikası |
| E | Sokak, tünel görüş | Telafi açık. Sağ dışındaki bisiklet sağ kulaktan "sığ" tonuyla uyarılır; ekranda kenar göstergesi çıkar | Telafi, uzamsal ses |
| F | Anahtar nerede? | "Anahtarımı en son nerede gördüm?" Cevap: "Masada, 14 dk önce (belki)". Kare saklanmadı, yalnızca nesne adı + sahne + zaman | Lens Belleği |
| G | Fısılda-Sor | Kullanıcı fısıltayla sorar, gözlükte 3 satır cevap ve çok kısa ses gelir. Karşıdakine bilgi veren "rızalı mod" açık değilse mikrofon dinlemez | Fısılda-Sor |

## 5. Mimari ve protokol

```
[Ray-Ban Display / Web simülasyonu]  <--Transport-->  [Telefon: Argus Glass]  --HTTP-->  [Argus Lens sunucusu]
       çizer, ses çalar, pinch toplar          karar, ayar, günlük, sensör        Florence-2 nesne tespiti
```

- **RelayTransport:** WebSocket ile web simülasyonuna (prototipte hazır).
- **DatTransport:** Meta Wearables Device Access Toolkit ile gerçek gözlüğe (Sprint 6).
- İkisi de aynı `Transport` arayüzünü uygular; çekirdek hangisinin kullanıldığını bilmez.

Depo yapısı (mevcut Argus Lens deposunda, mevcut dosyalar silinmeden ve değiştirilmeden, yalnızca eklenerek; `glass/` klasörü):

| Klasör | İçerik |
|---|---|
| `glass/android/core` | Saf Kotlin çekirdek. Android bağımlılığı yok; JVM'de test edilir |
| `glass/android/app` | Compose arayüzü, OkHttp, sensörler, kamera/ses |
| `glass/relay` | FastAPI WebSocket aktarımı: `/ws?room=KOD&role=phone\|glasses` |
| `glass/web` | Gözlük simülasyonu (HTML, CSS, JS) |
| `glass/shared` | `scenes.json` ortak sahne verisi |
| `glass/tools` | Sahte telefon ve yardımcı betikler |

Protokol: JSON mesajları, `type` alanı ile. Telefondan gözlüğe:

| type | Anlam |
|---|---|
| `scene` | Sahne adı ve zemin görüntüsü (simülasyonda) |
| `detect` | Nesne listesi: ad, normalleştirilmiş kutu, conf |
| `card` | Kısa bilgi kartı: başlık, en fazla 3 satır, önem, süre |
| `consent` | Onay kartı: id, başlık, satırlar, timeoutS |
| `driving` | Sürüş seviyesi L0–L3 |
| `compensation` | Telafi modu ve profili |
| `speak` | Konuşma metni |
| `earcon` | Uzamsal kısa ses: tip ve pan (-1 sol, +1 sağ) |
| `clear` | Ekranı temizle |

Gözlükten telefona: `hello` (eşleşme), `shown` (ekran açık kalma süresi ms), `input` (pinch / double_pinch), `event` (consent_result), `blocked` (sürüş nedeniyle engellenen çizim).

## 6. Özellik şartnameleri

Her özelliğin davranışı buradaki kurallara göre yazılır ve test edilir. Sayılar başlangıç değerleridir; ayar dosyasında tutulur, kodun içine gömülmez. Mevcut prototipte bu kuralların bir kısmı `glass/android/core` içinde gerçekleşmiştir (`Policies.kt`, `Features.kt`, `Providers.kt`, `GlassEngine.kt`); Claude Code önce bu dosyaları okumalı, buradaki kurallarla farkı raporlamalı ve yeniden yazmak yerine genişletmelidir.

### 6.1 Glass Box (şeffaf güven)

- Her nesne tespiti bir conf (0–1) taşır. Eşik 0.60.
- conf >= 0.60: nesne adı + yüzde gösterilir ("Kettle 91%"), düz çerçeve.
- conf < 0.60: kesikli çerçeve ve "Emin değilim" yazısı; ad tahmin edilmez, yüzde gösterilmez.
- Aynı nesne için birden fazla aday varsa en yüksek güvenli olan gösterilir; en yüksek ile ikincinin farkı 0.10'dan küçükse "Emin değilim" olarak işlenir.
- Yapay zekâ sağlayıcı cevabında güven bilgisi yoksa cevap "tahmin" etiketiyle sunulur.
- Testler: eşik altı/üstü/tam eşik (0.60 gösterilir), fark kuralı, etiketin asla uydurulmaması.

### 6.2 Dikkat Bütçesi

Bir olay (bildirim, tespit, yapay zekâ cevabı) üç karardan birini alır: SHOW (ekranda göster), AUDIO_ONLY (kısa ses), DEFER (sonraya bırak).

| Girdi | Kural |
|---|---|
| Önem (LOW, NORMAL, HIGH, CRITICAL) | CRITICAL her zaman iletilir (Sürüş politikasının izin verdiği kanaldan) |
| Sürüş seviyesi | L2 ve L3'te ekran yok; önem yeterliyse AUDIO_ONLY |
| Toplantı durumu | Toplantıda LOW ve NORMAL: DEFER; HIGH: AUDIO_ONLY; CRITICAL: AUDIO_ONLY |
| Saat | Gece saatlerinde (varsayılan 23:00–07:00) LOW ve NORMAL: DEFER |
| Bütçe | Saatte en fazla 6 ekran açılışı (ayarlanabilir). Bütçe bitince NORMAL ve altı DEFER |

- Ertelenenler bir kuyruğa girer; uygun bir zamanda (örn. toplantı bittiğinde) tek "özet" kartı olarak sunulur (en fazla 3 madde).
- `shown` mesajı ekranın ne kadar açık kaldığını (ms) telefona bildirir; günlük sekmesinde "bugün ekran açık süresi" gösterilir. Bu, "ekran varsayılan kapalı" iddiasının ölçümüdür.
- Testler: her kural satırı için bir test; kural çatışmasında (örn. toplantı + CRITICAL + L3) daha kısıtlı kanal kazanır.

### 6.3 Sürüş politikası (L0–L3)

| Durum | Seviye | Anlam |
|---|---|---|
| Araçta değil, hız < 7 km/s | L0 | Normal kullanım |
| Araçta değil, hız >= 7 km/s | L1 | Yürüme/koşma: yalnızca kısa kartlar, uzun metin yok |
| Araçta, hız < 30 km/s | L2 | Ekran kapalı; yalnızca ses |
| Araçta, hız >= 30 km/s | L3 | Ekran kapalı; yalnızca CRITICAL kısa ses |

- "Araçta mı" bilgisi: başlangıçta kullanıcı elle açar; Sprint 3'te telefon sensörlerinden (konum hızı, Bluetooth araç bağlantısı, Android Activity Recognition) çıkarılır.
- Belirsiz durumda (sensör yok, hız bilinmiyor) daha kısıtlı seviye seçilir.
- Seviye geçişlerinde ping-pong olmasın diye histerezis: seviye düşmek için 10 sn boyunca düşük kalmalı.
- Gözlük L2/L3'te çizim komutu alırsa çizmez, `blocked` gönderir; telefon bunu günlüğe yazar. Yani engel iki katmanlıdır (telefon göndermez, gözlük çizmez).
- Sürüşte kaza önleme vaadi yoktur; hedef dikkat dağınıklığını azaltmaktır. Bu metin uygulamada da yazılıdır.
- Testler: tüm eşik değerleri (6.99/7.0, 29.99/30.0), belirsizlik, histerezis, çift katman engeli.

### 6.4 Pinch-to-Consent (onaylı eylem)

- Sonuçlu her eylem (mail, mesaj, takvim, paylaşım, silme, para) onay kartı ile başlar. Onay olmadan eylem çalışmaz; bu, kodda eylemi çalıştıran tek bir yolun `ConsentManager` üzerinden geçmesiyle sağlanır.
- Kart: başlık + en fazla 3 satır (Kime / Konu / Ek gibi) + geri sayım (varsayılan 20 sn).
- `pinch` = onay. `double_pinch` = ret. Süre bitimi = ret. Bağlantı kopması = ret. Üç durum da sonuç olarak aynı günlük kaydını üretir.
- Denetim kaydı (`AuditEntry`): zaman, eylem türü, kart özeti, karar (onay/ret/süre), nasıl (pinch, çift pinch, zaman aşımı). Kayıt telefonda kalıcı saklanır; günlük sekmesinde görünür ve dışa aktarılabilir.
- Sürüş L2/L3'te onay kartı ekranda çıkmaz; eylem otomatik reddedilir ve telefona "sürüş nedeniyle ertelendi" bildirimi düşer.
- Testler: "onay olmadan eylem asla çalışmaz" özellik testi (rastgele olay sırasıyla 1000 deneme), zaman aşımı, çifte onay engeli (aynı id iki kez onaylanamaz).

### 6.5 Telafi modu ve uzamsal ses

Telafi modu tıbbi bir tedavi ya da tanı iddiası taşımaz; yalnızca erişilebilirlik yardımıdır. Kullanıcı profil seçer.

| Profil | Davranış |
|---|---|
| `tunnel` (tünel görüş) | Merkez dışı tespitler ekranda gösterilmez; yerine uzamsal ses: nesne soldaysa sol kulakta, sağdaysa sağ kulakta kısa ton. Ekran kenarında yön oku |
| `lowcontrast` (düşük kontrast) | Kartlar daha büyük yazı ve kalın çerçeve ile; renk yerine şekil/kalınlıkla ayırt edilir |
| `off` | Kapalı |

- Uzamsal ses: `pan = clamp((x_merkez - 0.5) * 2, -1, 1)`. Nesne yakınlığı (kutu büyüklüğü) ton yüksekliğini veya tekrar sıklığını belirler. Ton türleri: dikkat, yaklasan, bilgi.
- Telefon, `earcon` mesajında pan gönderir; gözlük tarafı (simülasyon: WebAudio StereoPanner) çalar. Gerçek gözlükte hoparlör/kulaklık ses sistemi kullanılır.
- Testler: pan hesabı (uç değerler), profil başına çizim filtresi, kapalıyken hiçbir şey değişmemesi.

### 6.6 Lens Belleği

- Kare ya da fotoğraf saklanmaz. Saklanan: nesne adı, sahne adı, zaman damgası, "belki" bayrağı (Glass Box eşiği altındaysa).
- Telefonda yerel saklanır, sunucuya gitmez. Varsayılan süre (TTL) 24 saat; ayarlanır; kullanıcı "hepsini sil" diyebilir.
- Sorgu: "anahtarımı en son nerede gördüm?" -> en yakın kayıt, "Masada, 14 dk önce" ya da belirsizse "(belki)".
- Kamera çekim aşamasında kare yalnızca bellekte işlenir ve iş bitince atılır; diske yazan hiçbir kod yolu olmayacaktır.
- Testler: TTL sonrası silme, "hepsini sil", "belki" bayrağı, diske kare yazılmadığını kanıtlayan test (uygulama dizini taranır, görüntü dosyası yok).

### 6.7 Fısılda-Sor ve rızalı mod

- Akış: Kullanıcı bir çağrı yapar (bileklik ya da düğme) -> mikrofon açılır -> konuşma metne çevrilir -> `GlassEngine.ask(metin, bağlam)` -> sağlayıcı cevabı -> gözlükte en fazla 3 satır kart + kısa ses.
- Bağlam: son tespit edilen nesneler, Sürüş seviyesi, Telafi profili. Kamera karesi sağlayıcıya yalnızca kullanıcı "buna bak" derse ve ayrıca onaylarsa gönderilir.
- Varsayılan: kayıt kapalı; yalnızca soru metni işlenir; ses dosyası saklanmaz.
- Rızalı mod: karşı tarafın sesi mikrofona girecekse (toplantı, yanındaki kişi), önce karşıdakine bilgi gösterilir ("Yapay zekâ yardımcı açık") ve kullanıcı pinch ile onaylamadan mikrofon bu amaçla açılmaz.
- Testler: onay olmadan mikrofonun açılmaması, ses saklanmaması, 3 satır sınırı, sağlayıcı hatasında güvenli özet ("cevap alınamadı").

### 6.8 Sağlayıcı yönlendirme (OpenAI, Gemini, Claude)

- Kullanıcı kendi API anahtarını girer; anahtar Android Keystore ile şifreli saklanır, günlüğe ve ekrana yazılmaz.
- Varsayılan modeller (düzenlenebilir): `gpt-4o-mini`, `gemini-2.0-flash`, `claude-haiku-5-5`. Model adı güncelliği Sprint 2'de resmî dokümandan doğrulanır.
- İstek biçimleri: OpenAI chat completions; Gemini generateContent (`x-goog-api-key`); Anthropic messages (`x-api-key`, `anthropic-version: 2023-06-01`).
- Yönlendirme: kullanıcı bir sağlayıcı seçer ya da "otomatik": önce seçili, hata ya da zaman aşımı (8 sn) olursa sıradaki. Anahtar yoksa `DemoProvider` devreye girer ve cevaba "demo cevabı" notu eklenir.
- Aynı 20 soruyu üç sağlayıcıya soran bir karşılaştırma aracı uygulamada ayar sekmesinde bulunur (gecikme ve cevap yan yana).
- Testler: biçim üretimi/ayrıştırma, yedekleme sırası, zaman aşımı, anahtarın günlüğe sızmaması.

### 6.9 Ajan eylemleri

Gerçek eylemler yalnızca şunlar: e-posta taslağı (göndermez, Gmail taslaklarına yazar), takvim etkinliği (davet göndermez), not. Mesaj gönderme ve paylaşım ilk sürümde yoktur.

- Her eylem 6.4'teki onay kartından geçer. Kart satırları, eylemin gerçekten yapacağı şeyin birebir özetidir (kart ile eylem aynı veri nesnesinden üretilir; fark mümkün olmaz).
- Kullanıcı komutu serbest metindir ("hocaya planı gönder"); sağlayıcı bunu yapılandırılmış bir eylem nesnesine çevirir; belirsiz alan varsa (kime?) eylem kurulmaz, kullanıcıya soru sorulur.
- Testler: kart-eylem eşitliği, belirsiz alanda eylem kurulmaması, onaysız çağrıda hiç dış istek atılmaması.

### 6.10 Bileklik girişi

- Girdiler: `pinch` (onay/seç), `double_pinch` (ret/kapat). Simülasyonda klavye/tuş eşleştirmesi vardır.
- Gerçek donanımda hangi bilekliğin (Meta Neural Band ya da başka) üçüncü taraf uygulamaya açık olduğu bilinmiyor; Sprint 7'de araştırılır ve karar belgesi yazılır. Açık değilse giriş, gözlük dokunmatik yüzeyi ya da telefon düğmesine bağlanabilir; ana mantık bozulmaz.

### 6.11 Gizlilik ve güvenlik değişmezleri

1. Kare ya da ses diske yazılmaz; testle kanıtlanır.
2. Telefondan sunucuya (Argus Lens) giden kare yalnızca tespit içindir; sunucu kareyi saklamaz ve günlüğe yazmaz.
3. Onaysız sonuçlu eylem yoktur.
4. API anahtarları şifreli saklanır; depoya, günlüğe, ekrana yazılmaz.
5. Telafi ve sürüş özellikleri tıbbi ya da kaza önleme vaadi içermez.
6. Tüm görünür metinler Türkçedir; hata mesajları anlaşılır ve kullanıcıyı suçlamaz.

### 6.12 Gözlük ekran tasarım kuralları (600x600)

- Koyu yarı saydam arka plan, açık renk yazı, kontrast en az 7:1.
- Bir kartta en fazla 3 satır, satır başına en fazla ~28 karakter; başlık 1 satır.
- Kartlar kendiliğinden kapanır: bilgi 4 sn, onay kartı geri sayım bitene kadar.
- Aynı anda tek kart; yenisi öncekini sıraya sokar (kritik olan öne geçer).
- Bir karede en fazla 5 kutu gösterilir; fazlası varsa en yüksek güvenli olanlar tutulur.
- Hareket/animasyon minimum; yanıp sönme yok (göz yorgunluğu ve nöbet riski).

## 7. Sprintler

Genel düzen: Sprint 0–5 gözlüksüz biter ve her sprint sonunda web simülasyonunda çalışan bir demo vardır. Sprint 6 gerçek gözlük gerektirir. Bu belge `glass/SPEC.md` olarak depoya konur; her istem "SPEC.md'nin ilgili bölümünü oku" diye başlar. Her istem aynı kapanışı içerir: testleri çalıştır, sonucu göster, test edemediklerini açıkça yaz.

| Sprint | Konu | Süre | Gözlük gerekir mi |
|---|---|---|---|
| S0 | Depo, ad, derleme, CI | 1 hf | Hayır |
| S1 | Gerçek görü: Argus Lens /glasses/describe, kamera, Glass Box gerçek güvenle | 2 hf | Hayır |
| S2 | Ses, Fısılda-Sor, gerçek yapay zekâ sağlayıcılar, rızalı mod | 2 hf | Hayır |
| S3 | Dikkat Bütçesi ve Sürüş politikası sensörlerle, kalıcı denetim kaydı | 2 hf | Hayır |
| S4 | Telafi modu, uzamsal ses, Lens Belleği | 2 hf | Hayır |
| S5 | Ajan eylemleri (mail/takvim/not) ve onay | 2 hf | Hayır |
| S6 | Gerçek Ray-Ban Display: Transport ve DAT | 3 hf | Evet |
| S7 | Bileklik girişi (araştırma + uygulama) | 2 hf | Kısmen |
| S8 | Pilot, hukuk, tarama, sunum | 2 hf | İsteğe bağlı |

### Sprint 0: Depo, ad, derleme, CI (1 hafta)

Amaç: Eldeki prototip `glass/` altında tek depoda, Argus Glass adıyla, Android uygulaması derlenir halde ve her push'ta çekirdek testleri çalışır.

İstem:

```
Bu depo Argus Lens (Florence-2 nesne tespiti). Yanına ürünü Argus Glass'ı ekliyoruz.
SPEC.md'nin 1, 5 ve 6.11 bölümlerini oku.

Yapılacaklar:
1. Prototip dosyalarını `glass/` altına taşı: android/core, android/app, relay, web, shared, tools,
   run_demo.sh, README.md. Mevcut Argus Lens dosyalarını SİLME, taşıma, yeniden adlandırma ve değiştirme; `glass/` yalnızca eklenir. Başlamadan `git checkout -b glass-baslangic` ile yeni dal aç ve mevcut `git status` çıktısını göster.
2. Ad değişikliği: Kotlin paketi `nazar.core` -> `glass.core`, `nazar.app` -> `glass.app`;
   `NazarEngine` -> `GlassEngine`, `NazarViewModel` -> `GlassViewModel`, `NazarTheme/NazarApp` -> `GlassTheme/GlassApp`.
   Kullanıcıya görünen tüm metinlerde "Argus Glass". Her ad değişikliğinden sonra çekirdek testi geçmeli.
3. Android uygulamasını derlenir hale getir: Gradle wrapper üret, `./gradlew assembleDebug` çalışsın.
   Derleme hatalarını tek tek düzelt (bu kod daha önce hiç derlenmedi: Compose, OkHttp, ViewModel).
   Bu ortamda Android SDK yoksa dur ve bana söyle; tahminle kod yazma.
4. `glass/relay` için pytest ekle: eşleşme, son durumun yeniden gönderilmesi, yanlış kod reddi.
5. GitHub Actions: (a) çekirdek testleri (kotlinc + `android/core/run_tests.sh`), (b) relay pytest.
   Android derlemesi ayrı bir iş olsun ve başarısız olursa çekirdek işi etkilenmesin.
6. `.gitignore`: `.env`, `local.properties`, `*.keystore`, `build/`. Depoda API anahtarı araması yap, bulursan raporla.
7. `glass/SPEC.md` adıyla eklediğim belgeyi koy; `glass/CLAUDE.md` mevcut dosyasını güncel ad ve komutlarla güncelle.

Plan yaz, onay bekle. Bitirince: testlerin çıktısını, derleme sonucunu ve yapamadıklarını göster.
```

Kabul ölçütleri: çekirdek testi 64 kontrol geçiyor; assembleDebug başarılı (ya da yapılamayan adım açıkça raporlanmış); CI yeşil; Argus Lens'in mevcut dosyaları hiç değişmedi (`git diff` yalnızca `glass/` ve CI dosyalarını gösterir); depoda nazar adı kalmadı.

### Sprint 1: Gerçek görü (2 hafta)

Amaç: Telefonun kamerasından alınan kare Argus Lens sunucusunda Florence-2 ile işlenir, sonuç `detect` olarak simülasyonda görünür. Sahte `scenes.json` yerine gerçek tespit.

İstem:

```
SPEC.md'nin 5, 6.1, 6.6 (yalnızca "kare saklanmaz" kısmı) ve 6.11 bölümlerini oku.

1) Argus Lens sunucusu (mevcut Florence-2 kodu):
   - Yeni uç nokta: `POST /glasses/describe`. GİRDİ: JPEG (multipart), çıktı: JSON
     `{"objects":[{"name":"kettle","box":[x,y,w,h],"conf":0.91}],"ms":820}`; kutular 0-1 arası normalleştirilmiş.
   - Florence-2'nin çıktısında doğrudan güven skoru yoksa bunu açık bir yoldan üret (örn. log-olasılık
     ya da ikinci bir tespit modeli) ve nasıl ürettiğini kodda belgele. Uydurma sabit güven verme.
   - Mevcut Argus Lens'in davranışını BOZMA: yeni uç nokta ayrı bir dosyada (`glasses_api.py`) router olarak yazılır ve mevcut uygulamaya en fazla bir satırla bağlanır. Mevcut sabit `127.0.0.1:8090` adresleri ve 8090/8000 port çelişkisini DÜZELTME; yalnızca bana liste halinde raporla (ayrı bir işte karar veririz). Glass uç noktasının portu ortam değişkeninden okunur.
   - İstek gövdesindeki kare diske yazılmasın, günlüğe de yazılmasın; testle kanıtla.
   - Türkçe ad eşlemesi: nesne adlarını `glass/shared/labels_tr.json` sözlüğüyle Türkçeye çevir.
2) Telefon (`android/app`):
   - CameraX ile tek kare yakalama; JPEG boyutu en fazla 720p; kare başarıyla gönderilince bellekten atılır.
   - `LensClient`: `/glasses/describe` çağrısı, zaman aşımı 6 sn, hata durumunda güvenli özet ("görü alınamadı").
   - Sunucu adresi Ayarlar sekmesinde düzenlenebilir (varsayılan boş).
   - Sonuç `GlassEngine` içinde Glass Box eşiği (0.60) ve fark kuralından geçer, sonra `detect` mesajıyla gözlüğe gider.
   - Kumanda sekmesinde "Fotoğrafı gönder (test)" düğmesi: kamera yoksa galeriden bir fotoğraf seçilebilsin.
3) Ölçüm: 30 fotoğraflık bir küçük set için `tools/latency_report.py`: p50 ve p95 gecikme (telefon -> cevap -> ekran).

Kod bilmeyen biri kullanacak: önce plan, sonra küçük dilimlerle ilerle. Planı yaz, onay bekle.
```

Kabul ölçütleri: sahte sahne verisi olmadan gerçek fotoğraftan Türkçe nesneler ve güven oranları simülasyonda görünür; eşik altı nesne "Emin değilim" olarak çıkar; gecikme raporu (hedef p50 <= 3 sn) üretildi; sunucuda ve uygulama dizininde görüntü dosyası yok (test).

### Sprint 2: Ses, Fısılda-Sor, gerçek yapay zekâ (2 hafta)

Amaç: Konuşma metne çevrilir, seçilen sağlayıcıya gider, cevap gözlükte 3 satır kart ve kısa ses olarak döner; rızalı mod çalışır.

İstem:

```
SPEC.md'nin 6.7, 6.8, 6.4 (yalnızca rızalı mod onayı için) ve 6.11 bölümlerini oku. Mevcut `Providers.kt` ve `GlassEngine.ask` kodunu önce oku.

1) Sağlayıcıları gerçekten çağır:
   - OpenAI, Gemini, Claude için gerçek HTTP çağrısı (OkHttp). Her sağlayıcının güncel resmî dokümanını açıp
     istek biçimi ve varsayılan model adını doğrula; değişiklik varsa bana raporla, sessizce değiştirme.
   - API anahtarları `EncryptedSharedPreferences`/Android Keystore ile saklanır; günlüğe/hata metnine asla geçmez
     (anahtar sızdırmayan bir test yaz).
   - Yönlendirme: seçili -> hata/8 sn zaman aşımı -> sıradaki -> DemoProvider ("demo cevabı" notuyla).
2) Ses girişi:
   - İki aday uygula: (a) Android `SpeechRecognizer` (telefonda), (b) kaydedilen kısa ses -> sunucuda Whisper tipi bir model.
     Ses dosyası iş bitince silinir (6.11).
   - Ayarlar sekmesinde yan yana karşılaştırma aracı: aynı 20 Türkçe cümleyi iki yöntemle de söyleyip
     hata oranını (WER) hesaplayan `tools/wer_eval.py` ve uygulama içi sonuç ekranı.
3) Fısılda-Sor akışı: tetik (uygulamada düğme; bileklik Sprint 7'de) -> konuşma -> metin -> `GlassEngine.ask(metin, bağlam)`
   -> cevap en fazla 3 satır `card` + `speak`. Bağlam = son tespitler + Sürüş seviyesi.
   Sağlayıcı cevabı uzunsa 3 satıra özetlet; özet kuralını test et.
4) Rızalı mod: etkin değilken karşı tarafın sesine yönelik hiçbir mikrofon kaydı başlamaz. Etkinleştirmek için
   gözlükte bilgi kartı gösterilir ve `pinch` beklenir.
5) Hata durumları: internet yok, anahtar yok, sağlayıcı hatası -> kullanıcıya anlaşılır Türkçe mesaj, uygulama çökmez.

Plan yaz, onay bekle.
```

Kabul ölçütleri: gerçek API ile 3 sağlayıcıdan cevap alınır (kullanıcı kendi anahtarlarıyla dener); WER raporu iki yöntem için var; rızalı mod onaysız mikrofon açmaz; anahtar günlükte yok; internet kopunca çökme yok.

### Sprint 3: Dikkat Bütçesi ve Sürüş politikası sensörlerle (2 hafta)

Amaç: Ekran açılma kararları gerçek bağlama göre verilir; sürüş seviyesi telefon sensörlerinden çıkar; tüm kararlar kalıcı günlükte.

İstem:

```
SPEC.md'nin 6.2, 6.3 ve 6.4'teki denetim kaydı kısmını oku. Mevcut `AttentionBudget`, `DrivingPolicy` ve `AuditEntry` kodunu önce oku.

1) `SensorProvider` arayüzü çekirdeğe (Android'siz): `speedKmh(): Double?`, `inVehicle(): Boolean?`, `inMeeting(): Boolean?`.
   Android uygulamasında gerçek uygulama: konum hızı (FusedLocation, yalnızca ön planda ve izinle), Bluetooth araç bağlantısı,
   Activity Recognition (IN_VEHICLE), takvimden "şimdi toplantı var mı" (izinle, yalnızca bool).
   Değer yoksa `null` dön; `DrivingPolicy` null'da daha kısıtlı seviyeyi seçer.
2) Çekirdekte: sürüş seviyesi histerezisi (düşmek için 10 sn); dikkat bütçesi saatlik penceresi; DEFER kuyruğu ve
   toplantı/sürüş bitince tek özet kartı (en fazla 3 madde).
3) Geçiş: seviye değiştiğinde `driving` mesajı gönder; gözlük tarafı (simülasyon) L2/L3'te çizimi reddedip `blocked` göndersin.
4) `AuditLog`: Room (SQLite) ile kalıcı; kayıt türleri: karar (SHOW/AUDIO_ONLY/DEFER + neden), blocked, onay sonuçları.
   Günlük sekmesi: filtrele, JSON/CSV dışa aktar, "bugün ekran açık süresi" göster (`shown` mesajlarından).
5) Simülasyon için `tools/fake_sensors.py`: hız/araç/toplantı değerlerini zaman çizelgesiyle gönderen betik; gerçek telefon
   olmadan tüm dört seviyenin geçişi simülasyonda izlenebilsin.
6) Testler: SPEC 6.2 tablosunun her satırı, 6.3'ün tüm eşik değerleri, histerezis, null sensör, çift katman engeli.

Plan yaz, onay bekle.
```

Kabul ölçütleri: `fake_sensors.py` ile L0→L3 geçişi simülasyonda görülür; ertelenen bildirimler toplantı sonunda tek özet olur; günlük uygulama kapanıp açılınca durur; tüm politika testleri geçer. Kullanıcının işi: telefonla gerçek bir yürüyüş/araç denemesi (araçta kendisi sürmeden).

### Sprint 4: Telafi, uzamsal ses, Lens Belleği (2 hafta)

Amaç: Görme profiline göre sesle yönlendirme ve kare saklamayan bellek.

İstem:

```
SPEC.md'nin 6.5, 6.6 ve 6.12 bölümlerini oku. Mevcut `Compensation` ve `LensMemory` kodunu önce oku.

1) Telafi: profiller `off`, `tunnel`, `lowcontrast` (Ayarlar'da seçilir). `tunnel`: merkez dışı tespitler (x < 0.25 ya da > 0.75)
   ekranda gösterilmez; yerine `earcon` mesajı (`pan`, ton türü, şiddet). `lowcontrast`: kart boyutu ve çerçeve kalınlığı artır.
   Simülasyon tarafı: WebAudio `StereoPannerNode` ile pan; ekran kenarında yön oku.
2) Uzamsal ses: pan = clamp((x_merkez-0.5)*2, -1, 1). Kutu büyüklüğü çok büyükse (yakın) tekrar sıklığı artar.
   Aynı nesne için 3 sn içinde ikinci uyarı verilmez (spam önleme).
3) Lens Belleği: Room tablosunda `(nesne, sahne, zaman, belki)`. TTL 24 sa (ayar). "Hepsini sil" düğmesi.
   Sorgu: serbest metin -> nesne adı -> en yakın kayıt -> "Masada, 14 dk önce (belki)" biçimli cevap.
   Kare ya da önizleme resmi diske yazan hiçbir kod yolu olmayacak; uygulama dizinini tarayan bir test yaz.
4) Testler: pan uç değerleri, profil filtreleri, TTL, "hepsini sil", "belki" bayrağı, görüntü dosyası bulunmadığı.
5) Telafi bir tıbbi iddia taşımaz: ekran metinleri bunu ihlal ederse düzelt.

Plan yaz, onay bekle.
```

Kabul ölçütleri: simülasyonda sağdaki nesne sağ kulakta ses üretir; Lens Belleği "anahtar nerede" sorusunu doğru yanıtlar; TTL sonrası kayıt gider; kare dosyası testi geçer.

### Sprint 5: Ajan eylemleri (2 hafta)

Amaç: "Hocaya planı gönder" gibi serbest bir komut, onay kartından geçerek gerçek bir mail taslağına, takvim etkinliğine ya da nota dönüşür. Onaysız hiçbir eylem çalışmaz.

Karar: İlk sürümde OAuth ve Gmail API kullanmayız. Android Intent kullanılır: mail için `ACTION_SENDTO` ile taslak penceresi açılır (kullanıcı telefonda son kez gönder düğmesine basınca gider; yani eylem zaten gönderilmez), takvim için `ACTION_INSERT`. Böylece izin ve gizlilik riski ve başvuru süreci minimum olur.

İstem:

```
SPEC.md'nin 6.4 ve 6.9 bölümlerini oku. Mevcut `ConsentManager`, `ActionCard`, `AuditEntry` kodunu önce oku.

1) `Action` sınıfı (sealed): `DraftEmail(to, subject, body, attachmentName?)`, `CalendarEvent(title, start, end, location?)`, `Note(text)`.
   Kart (`ActionCard`) yalnızca `Action.toCard()` ile üretilir; elle kart kurmak mümkün olmasın (kart-eylem eşitliği derleme zamanında).
2) Eylemi çalıştıran TEK fonksiyon `ActionExecutor.run(action, consentResult)`; `consentResult` onaylanmamışsa hiçbir
   dış etki yok. Android tarafı Intent'leri `ActionExecutor`'un arkasındaki `Platform` arayüzüyle yapar (testte sahte uygulama).
3) Komut -> eylem: sağlayıcıya "JSON şemasına uygun eylem üret" isteği at; alan eksikse (kime? ne zaman?) eylem kurma,
   kullanıcıya kısa bir soru sor (gözlükte kart + telefon ekranında). Şemaya uymayan cevabı reddet.
4) Onay akışı tam: kart -> 20 sn -> pinch/çift pinch/zaman aşımı -> `AuditEntry` -> eylem. Sürüş L2/L3'te otomatik ret + bildirim.
5) Özellik testi: rastgele olay sıralarıyla 1000 deneme; `ActionExecutor`'un dış etkisi onay olmadan HER ZAMAN sıfır.
   Aynı `id` iki kez onaylanamaz testi. Kart metni ile eylem alanlarının eşitliği testi.
6) Eylem türleri ilk sürümde yalnızca bu üçü; mesaj gönderme ve paylaşım ekleme.

Plan yaz, onay bekle.
```

Kabul ölçütleri: simülasyonda tam Senaryo C çalışır; telefonda mail taslak penceresi açılır ama otomatik gönderilmez; onaysız yol testi geçer; günlükte onay/ret kaydı görünür.

### Sprint 6: Gerçek Ray-Ban Display (3 hafta)

Amaç: Web simülasyonunun yaptığı her şey Ray-Ban Display'de yapılır. Çekirdek değişmez; yalnızca `DatTransport` eklenir.

Ön koşul (kullanıcının işi): gözlük elinde, Meta geliştirici hesabı ve DAT erişimi onaylı, telefonda Meta AI uygulaması kurulu. Bu yoksa Sprint 6 başlamaz; Sprint 7 ve 8 simülasyonla devam eder.

İstem:

```
SPEC.md'nin 2, 5 ve 6.12 bölümlerini oku.

Adım 0 (kod yazma): Meta Wearables Device Access Toolkit'in GÜNCEL resmî dokümanını aç ve bana raporla:
  sürüm gereksinimleri (Kotlin, Android, Gradle), gözlük ekranına çizim yolu (Display için hangi API/mimari), kamera çözünürlüğü,
  mikrofon biçimi, ses çıkışı, girdi olayları (pinch/dokunmatik), izinler, ülke kısıtları, test/yayın süreci.
  SPEC.md 2. bölümündeki değerlerle farkı liste halinde göster. Onayımı bekle.

Sonra:
1) `Transport` arayüzü çekirdeğe ayrılır: `send(msg)`, `onMessage`, `state`. `RelayTransport` bu arayüze taşınır;
   tüm testler sahte (`FakeTransport`) ile çalışır.
2) `DatTransport`: DAT ile eşleşme, bağlantı durumu, mesaj protokolünü (SPEC 5) gerçek ekrana çeviren `DisplayRenderer`.
   Kartlar 600x600'de 6.12 kurallarıyla çizilir; `detect` kutuları ekranın doğal görüş alanıyla hizalanmalı (kalibrasyon ekranı).
3) Kamera: gözlük kamera karesi (<=720p) -> telefona -> `LensClient`. Kare telefonda bellekte işlenip atılır (testle kanıtla).
4) Ses: mikrofondan 8 kHz mono gelen ses için S2'deki konuşma tanıma hata oranını yeniden ölç; çıkış sesi (`speak`, `earcon`) gözlük hoparlöründen.
5) İlk gün testleri (ölçüp raporla): bizim oturum açıkken Meta'nın kendi asistanı çalışıyor mu; kamera ve ekran birlikte çalışıyor mu;
   karşıdakinin sesi mikrofondan ne kalitede geliyor; telefon araması sesi nereye gidiyor; gerçek pil süresi.
6) Sürüş ve onay mantığının gözlükte de çift katman çalıştığını doğrula (L2/L3'te çizim reddedilir, `blocked` gelir).

Her adımdan sonra açıkça: neyi cihazda denedin, neyi deneyemedin. Cihaz olmadan test edemeyeceklerini "denenmedi" diye yaz.
```

Kabul ölçütleri: Senaryo A, C ve G gerçek gözlükte çalışır; çekirdek testleri hiç değişmeden geçer; ilk gün test raporu yazılır; hiç çalışmayan bir parça varsa nedeni (Meta kısıtı, sürüm) kayıtlıdır.

### Sprint 7: Bileklik girişi (2 hafta)

Amaç: `pinch` ve `double_pinch` girdileri gerçek donanımdan gelir ya da açık değilse güvenli bir alternatif seçilir.

İstem:

```
SPEC.md'nin 6.4 ve 6.10 bölümlerini oku.

Adım 0 (kod yazma): Meta Neural Band ve diğer bileklik seçenekleri üçüncü taraf uygulamalara açık mı? Güncel resmî kaynaklara bak
  ve "açık / kısmen / kapalı" tablosu çıkar. Her satıra kaynak bağlantısı ekle. Onayımı bekle.

Sonra:
1) Açıksa: `InputSource` arayüzü ile bileklik girdisini `input` mesajına çevir.
2) Kapalıysa: aynı `InputSource` ile gözlük dokunmatik yüzeyi / telefon ses tuşu / ekran düğmesi alternatifini uygula.
3) Girdi gecikmesi ve yanlış tetik (onay kartında kazara pinch) için koruma: onay kartı ilk 600 ms içinde gelen pinch'i yok say.
4) Testler: sahte `InputSource` ile onay, ret, zaman aşımı ve kazara pinch.

Plan yaz, onay bekle.
```

Kabul ölçütleri: onay kartı gerçek girişle (ya da seçilen alternatifle) onaylanır/reddedilir; bileklik karar belgesi kaynaklarıyla yazıldı; kazara pinch koruması testli.

### Sprint 8: Pilot, hukuk, tarama, sunum (2 hafta)

İstem:

```
SPEC.md'nin tamamını oku.

1) `glass/docs/PILOT.md`: 5–10 kişilik test planı: görev listesi (Senaryo A–G), anket soruları (anlaşılırlık, rahatsızlık,
   güven), ölçümler (ekran açık süresi, gecikme p50/p95, onay süresi). Uygulamaya ölçüm çıktısı alma ekle (anonim, yerel dosya).
2) `glass/docs/GIZLILIK.md`: veri akışı çizelgesi (hangi veri nereye gider, ne saklanır), KVKK açısından açık rıza metinleri,
   rızalı mod bilgilendirme metni. Hukuki görüş olmadığını başa yaz.
3) `glass/docs/BENZERLER.md`: Glass Box, Dikkat Bütçesi, Pinch-to-Consent, Sürüş politikası, Telafi, Lens Belleği için web aramasıyla
   patent/ürün/literatür taraması; kaynak bağlantılı tablo. "Özgündür" deme; yalnızca bulunan benzerleri yaz.
4) `glass/docs/SUNUM.md`: 10 slayt özeti: sorun, ürün, demo, mimari, ölçümler, sınırlar, yol haritası.
5) Son temizlik: kullanılmayan kod, README'nin doğruluğu, tüm testlerin yeşil olması, sürüm etiketi `v0.1.0`.
```

Kabul ölçütleri: pilot gerçekleşti ve rapor yazıldı; gizlilik belgesi ve benzerler tablosu kaynaklı; sunum özeti var; etiketli sürüm.

## 8. Riskler ve karar noktaları

| Risk | Etki | Ne yaparız |
|---|---|---|
| Gözlük ya da DAT erişimi gelmez | Sprint 6 yapılamaz | Simülasyon "ürün" olarak gösterilir; çekirdeğin ve telefon uygulamasının Sprint 5 sonunda tam olduğunu ölçülerle kanıtlarız |
| Florence-2 güven skoru zayıf | Glass Box güvenilmez olur | Sprint 1'de güven üretimi yöntemi ölçülür; yetmezse ikinci model ya da kalibrasyon |
| 8 kHz mikrofonda konuşma tanıma kötü | Fısılda-Sor kullanılmaz olur | S2'de iki yöntem ölçülür; gerçekte S6'da tekrar ölçülür; gerekirse telefon mikrofonu |
| Meta bileklik/ses kısıtları | Girdi sınırlı kalır | Sprint 7 alternatif girdi yolu zaten öngörür |
| Gecikme 3 sn'yi aşar | Deneyim yavaş olur | Daha küçük çözünürlük, sunucuda GPU, kare boyutu ve model optimizasyonu |
| Hukuki/KVKK itirazları | Yayın riski | S8 belgeleri; karşı taraf mikrofonu yalnızca rızalı modda |
| Claude Code'un yanlış "çalışıyor" demesi | Sahte ilerleme | Her sprintte kabul ölçütleri elle denenir; "denenmedi" ifadesi zorunludur |

Karar noktaları (devam/dur): Sprint 1 sonunda gerçek tespit gecikmesi kabul edilebilir mi; Sprint 5 sonunda gözlük var mı (S6'ya geçmek); Sprint 8 öncesi pilot için kişi var mı.

## 9. Bitti sayılma kriteri

- Senaryo A–G simülasyonda sorunsuz çalışır (Sprint 5 sonu).
- Onaysız eylem ve diske kare yazma testleri hiç kırılmaz (her push'ta).
- Gecikme p50 <= 3 sn, konuşma tanıma hata oranı rapor edilmiş.
- Gerçek gözlükte Senaryo A, C, G çalışır ya da çalışmama nedeni kayıtlıdır (Sprint 6).
- Pilot raporu, gizlilik belgesi ve benzerler tablosu hazır.
