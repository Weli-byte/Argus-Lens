# Gizlilik ve veri akışı (S8)

> **Bu belge hukuki görüş değildir.** Bir yazılım geliştirme çalışmasının teknik açıklamasıdır. KVKK, GDPR ya da başka
> bir mevzuata uygunluk için bir hukukçunun incelemesi gerekir. Aşağıdaki rıza metinleri taslaktır.

Tarih: 2026-12-23 · Sürüm: v0.1.0 · Kaynak: kod (`glass/`) ve testler. Her satırın dayanağı olan test ya da dosya yanında yazılı.

## 1. Değişmez kurallar (SPEC 6.11)

| Kural | Nasıl sağlanıyor | Kanıt |
|---|---|---|
| Kare ya da ses diske yazılmaz | Fotoğraf ve ses yalnızca bellekte işlenir; sunucu çok parçalı isteği bellekte ayrıştırır | Telefonda `DeviceChecksTest` (görüntü dosyası yok), sunucu ve relay testleri (`test_frame_diske_ve_gunluge_yazilmaz`) |
| Sunucu kareyi saklamaz, günlüğe yazmaz | `/glasses/describe` yalnızca kutu + etiket döndürür | `glass/server/tests` |
| Onaysız sonuçlu eylem yok | Tek yol: `ConsentManager` → `ActionExecutor`; kart gözlükte görünmeden onay yok | 1000 rastgele senaryolu özellik testi (S5, S7) |
| API anahtarları şifreli | Android Keystore (AES-GCM); günlüğe, ekrana yazılmaz | `SecretStore`, `ApiKey.toString` testi |
| Tıbbi ya da kaza önleme vaadi yok | Telafi ve sürüş ekranlarında açık not | Arayüz metinleri |

## 2. Veri akışı çizelgesi

```
 Gözlük (ekran, hoparlör, kamera*, bileklik)
   │  çizim / ses komutları  ▲  girdi (pinch, nav), "kart göründü", kamera karesi*
   ▼                         │
 Telefon (Argus Glass uygulaması)  ── karar burada verilir ──────────────────────────┐
   │ fotoğraf (bellekte)            │ soru metni                 │ sesli soru (bellekte) │
   ▼                                ▼                            ▼                       │
 Argus Lens sunucusu         Yapay zekâ sağlayıcısı        Konuşma tanıma               │
 (kendi bilgisayarın, LAN /  (Gemini / OpenAI / Claude;    (telefonda Android ya da     │
  Tailscale) Florence-2       kendi anahtarın) ya da        sunucuda Whisper)            │
                              hassassa yerel model (Ollama)                              │
                                                                                         ▼
                                                     Telefonun kendi deposu: günlük, Lens Belleği, notlar
 * Simülasyonda kamera bilgisayarın web kamerasıdır; kare aktarım sunucusundan (relay) geçer, saklanmaz.
```

## 3. Hangi veri nereye gider, ne saklanır

| Veri | Nereye gider | Saklanır mı | Süre / silme |
|---|---|---|---|
| Kamera karesi (fotoğraf) | Telefon belleği → Argus Lens sunucusu (yalnızca tespit) | Hayır | İstek bitince bellekten düşer |
| Simülatör kamera karesi | Tarayıcı → relay → telefon | Hayır (relay yalnızca düşürülen kare **sayısını** tutar) | — |
| Ses (soru) | Telefonda tanıma ya da sunucuda Whisper | Hayır | İstek bitince bellekten düşer |
| Soru metni | Seçilen yapay zekâ sağlayıcısı; hassas konular (sağlık, din, finans, konum, iletişim vb.) yerel modele | Sağlayıcının kendi politikası geçerlidir | Kişi adları dışarı gitmeden `[K1]` gibi takma adla değiştirilir |
| Kişisel bellek ("hatırla", tercihler, kelime listesi) | Argus Lens sunucusu | Evet, şifreli SQLite (AES-GCM; anahtar telefon jetonundan türetilir) | Kullanıcı tek tek ya da "Hepsini sil" ile siler; dışa aktarma var |
| Denetim günlüğü (dikkat kararları, onaylar, engellenenler, ekran süresi) | Telefon (Room) | Evet | 30 gün sonra otomatik silinir; "Temizle" düğmesi |
| Lens Belleği | Telefon (Room) | Evet: yalnızca nesne adı + oda + zaman + "belki" işareti; fotoğraf ve kişi yok | Varsayılan 24 saat (en çok 168); Ayarlar → Lens Belleği → "Hepsini sil" |
| Notlarım | Telefon | Evet | Kullanıcı siler |
| Mail taslağı / takvim | Telefonun e-posta ve takvim uygulaması (Android Intent) | Bizde hayır | Mail gönderilmez, taslak açılır; son "Gönder" kullanıcıda |
| API anahtarları | Android Keystore; yalnızca sağlayıcıya istek başlığında gider | Evet, şifreli | Ayarlardan silinir |
| Relay durumu | Relay belleği: son sürüş seviyesi, telafi profili, sahne **adı** | Bellekte, oda kapanınca silinir | — |
| Pilot ölçümleri | Telefon: `Android/data/glass.app/files/pilot/` | Evet, yalnızca sayılar (süreler, yüzdelik dilimler, adetler) | Kullanıcı dosyayı siler; metin, kişi, zaman damgası yok (`PilotMetricsTest.disa_aktarim_anonim_icerik_tasimaz`) |

## 4. Yanındakilerin sesi (rızalı mod)

- Varsayılan: mikrofon yalnızca kullanıcının kendi sorusu için, düğmeyle açılır.
- Rızalı mod (yanındakilerin konuşmasının da işlenmesi) yalnızca gözlükte onay kartı ve pinch ile açılır. Kapatmak tek dokunuştur.
- Sürüşte (L2/L3) onay kartı çıkmaz, istek otomatik reddedilir.

## 5. Açık rıza metinleri (taslak)

**5.1 Uygulamanın ilk açılışı**

> Argus Glass, gözlüğünün kamerasından aldığı görüntüyü nesneleri tanımak için kendi Argus Lens sunucuna gönderir.
> Görüntüler kaydedilmez, yalnızca tanıma süresince bellekte tutulur. Sorduğun sorular, seçtiğin yapay zekâ
> sağlayıcısına gider. Sağlık, din, finans gibi hassas konulardaki sorular dışarı gönderilmez, yerel modelle cevaplanır.
> Kişi adları dışarı giderken takma adla değiştirilir. Kararlar, bildirim geçmişi ve Lens Belleği bu telefonda tutulur;
> istediğin zaman silebilirsin. Devam ederek bu işlemeye açık rıza verirsin. Rızanı Ayarlar'dan geri alabilirsin.
> [Kabul ediyorum] [Vazgeç]

**5.2 Kişisel bellek ("hatırla")**

> "Hatırla" dediğin bilgiler, daha iyi cevap verebilmek için kendi sunucunda şifreli olarak saklanır. Hassas bilgiler
> yalnızca yerel modelle kullanılır. Ayarlar → Kişiselleştirme bölümünden görebilir, dışa aktarabilir ve silebilirsin.
> [İzin veriyorum] [İzin vermiyorum]

**5.3 Rızalı mod bilgilendirme metni**

> Rızalı modu açarsan yanındaki kişilerin konuşmaları da yapay zekâ yardımcısı tarafından işlenebilir. Ses
> kaydedilmez. Açmadan önce yanındakilere bilgi ver ve izinlerini al. Mod, gözlükte pinch ile onaylamadan açılmaz;
> telefondan tek dokunuşla kapanır. Sürüşte açılamaz.

**5.4 Pilot katılımcısı (S8 pilotu için)**

> Bu deneme, Argus Glass'ın anlaşılırlığını ve rahatsızlık düzeyini ölçmek içindir. Uygulama yalnızca anonim sayılar
> kaydeder: ekranın açık kaldığı süre, cevap gecikmesi ve onay kararının süresi. Adın, sesin, görüntün ve kart metinleri
> kaydedilmez. Anket cevapların isimsiz tutulur. İstediğin an bırakabilirsin. [Katılıyorum]

## 6. Bilinen sınırlar

- Yapay zekâ sağlayıcısına giden metin o sağlayıcının veri politikasına tabidir (ücretsiz katmanlarda eğitimde
  kullanılabilir). Hassas konular bu yüzden yerelde kalır. Ancak sınıflandırma kurala dayalıdır ve hata yapabilir.
- Gerçek Ray-Ban Display'de kamera ve mikrofon akışı Meta'nın DAT kütüphanesinden geçer. Meta tarafının politikası
  ayrıca geçerlidir ve gerçek cihazda denenmedi.
- Sunucu ile telefon arasındaki trafik yerel ağda düz HTTP'dir. Tailscale kullanıldığında şifrelidir. Herkese açık
  ağda düz HTTP kullanılmamalıdır.
