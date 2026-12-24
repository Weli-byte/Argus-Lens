# Sim 2 V0: kaynak ve araç doğrulama

Tarih: 2026-12-25. Durum: **açık kaynak taraması ve araç lisansları bitti.** Kullanıcının görüntü bulması bekleniyor (`SIM2_GORUNTU_ISTEGI.md`).

## 1. Yerler (OpenStreetMap / Nominatim)

| Yer | Konum | Not |
|---|---|---|
| Gazi Caddesi | 38.6743–38.6754 K, 39.2049–39.2107 D | Üniversite Mah. |
| Fırat Üniversitesi | 38.6838, 39.1875 | |
| Elysium Park AVM çevresi | 38.6710, 39.1867 | Malatya Caddesi |
| Harput Kalesi | 38.7035, 39.2572 | |
| Saat Kulesi meydanı | **Bulunamadı** | OSM'de il merkezinde "Saat Kulesi" yok; ilk sonuç Maden ilçesindeki kule. Kullanıcıya soruldu |

## 2. Açık lisanslı görüntü taraması (her yerin 0,5–1 km çevresi)

| Kaynak | Lisans | Gazi Cd. | Fırat Ünv. | Elysium | Harput | Merkez |
|---|---|---|---|---|---|---|
| Wikimedia Commons (konumlu dosya, 1 km) | Çoğu CC BY-SA | 9 | 0 | 2 | **184** | 26 |
| Commons video | — | 0 | 0 | 0 | 0 | 0 |
| Mapillary (kapsama karoları) | CC BY-SA 4.0 | Tüm Elazığ çevresinde **1 dizi** (2023, araç kamerası, kalite puanı 0,05) | | | | |
| Panoramax | açık | 0 | 0 | 0 | 0 | 0 |
| KartaView | CC BY-SA | 0 | 0 | 0 | 0 | 0 |
| Pexels / Pixabay | serbest | Elazığ videosu bulunamadı | | | | |
| Getty / Adobe Stock | ücretli | ~400 video / ~1.000 sonuç (Harput drone dahil) | | | | |
| Google Street View | Google şartları | Kapsama var, ama indirmek ve 3D'ye çevirmek yasak | | | | |
| World Labs Marble (tek fotoğraftan 3D dünya) | Ücretsiz planda dışa aktarma yok, ticari değil | — | | | | |

**Sonuç:** Elazığ için açık lisanslı sokak seviyesi görüntü neredeyse yok. Ücretsiz ve yasal yoldan fotogerçekçi splat yalnızca **Harput** için denenebilir (184 Commons fotoğrafı; farklı yıllar ve ışıklar, sonuç riskli). Diğer yerler için splatting kaynağı yok.

## 3. Yöntem notları

- Wikimedia API (geosearch), Nominatim, Overpass, Panoramax ve KartaView API'leri kullanıldı.
- Mapillary için Esri'nin herkese açık "Mapillary Coverage" karo katmanı okundu (z12/z14).
- Hiçbir görüntü indirilmedi.

## 4. Karar (kullanıcı, 2026-12-25)

C yolu sürer. Görüntüleri kullanıcı bulacak; neyin arandığı `SIM2_GORUNTU_ISTEGI.md` içinde. Dosyalar `~/.cache/glass/sim2_kaynak/<yer>/` altına konur. Lisansı "izin gerekli" olan dosyalar izin gelmeden eğitime alınmaz.

## 5. Araç lisansları (sıfır maliyet)

| Araç | İş | Lisans | Hesap gerekir mi | Not |
|---|---|---|---|---|
| Three.js, React, Vite, Tailwind, R3F/drei, Motion | Web temeli | MIT | Hayır | |
| GSAP (+ ScrollTrigger, SplitText…) | Kaydırma ve animasyon | Standard "No Charge" (ücretsiz, ticari dahil; açık kaynak değil) | Hayır | 3.13'ten beri tüm eklentiler ücretsiz |
| Lenis | Yumuşak kaydırma | MIT | Hayır | |
| Spark (sparkjsdev) | Web'de splat gösterimi | MIT | Hayır | Aktif; birinci tercih |
| GaussianSplats3D | Web'de splat (yedek) | MIT | Hayır | Son güncelleme 2025-10 |
| COLMAP / GLOMAP | Kamera konumu çözme | BSD-3 | Hayır | |
| Brush | Splat eğitimi (Windows, yerel GPU) | Apache-2.0 | Hayır | Birinci tercih |
| gsplat (nerfstudio) | Splat eğitimi (yedek) | Apache-2.0 | Hayır | |
| 3DTilesRendererJS | Uzaydan iniş (Three.js) | Apache-2.0 | Hayır | Cesium ion destekli |
| Cesium ion Community | Google 3D şehir + uydu + arazi | 0 $; kişisel, ticari değil | **Evet** (kullanıcı açar) | Ayda 1.000 Google 3D oturumu. Kartsız kayıt, kayıt sırasında doğrulanır |
| EOX Sentinel-2 cloudless 2016 + AWS Terrain / Mapterhorn | Uzaydan iniş yedeği | CC BY 4.0 / açık | Hayır | |
| Blender 5.3 | Modelleme ve render | GPL (çıktılar serbest) | Hayır | Kurulu |
| MPFB2 | Karakter | Kod GPLv3; çekirdek varlıklar CC0 | Hayır | Yalnızca CC0 sistem paketi kullanılır |
| Mixamo | Hazır animasyonlar | Ücretsiz, telifsiz kullanım | **Evet** (Adobe ID, kullanıcı açar) | Ham dosyalar dağıtılmaz. Hesap açılmazsa Blender'da elle animasyon |
| Poly Haven | Dokular ve HDRI | CC0 | Hayır | |
| Remotion | Sinematik videolar | Bireysel kullanımda ücretsiz | Hayır | |

**Elenenler:**
- Google Maps Platform (kart istiyor).
- World Labs Marble (ücretsiz planda dışa aktarma yok).
- Ücretli stok (Getty, Adobe).
- Theatre.js stüdyosu (AGPL).
- Higgsfield (kredi ücretli; yalnızca kullanıcı isterse).

## 6. Kaynak kuralı ve yer bazlı lisans durumu (kullanıcı notu, 2026-12-25)

**Google Sokak Görünümü yalnızca keşif ve rota planlama aracıdır, hiçbir zaman veri kaynağı değildir.**
- Gezinmek ve koordinat, yön, not almak serbest.
- Kare, ekran görüntüsü, panorama dikme, geometri çıkarma yasak. Gerekçe: Google Maps Platform şartları 3.2.3 (a) ve (c).
- Bu belgede ve kodda Street View'dan üretilmiş hiçbir dosya yer almaz.

**Kullanıcı notundaki iki düzeltme:**
- **Mapillary ve KartaView kapsamı (V0'da ölçüldü, §2):**
  - Mapillary: tüm Elazığ çevresinde 1 düşük kaliteli dizi.
  - KartaView: beş noktada 0.
  - Panoramax: 0.
  - Bu kaynaklar şu an veri sağlamıyor.
- **Photorealistic 3D Tiles:**
  - Doğrudan Google'dan alınırsa kartlı ve faturalı.
  - Cesium ion Community planı üzerinden 0 $ (yalnızca gösterim, uzaydan iniş için).
  - Hiçbir durumda eğitim ya da 3D yeniden yapılandırma verisi olmaz.

| Yer | Açık lisanslı malzeme | Lisans | Durum | İzin yolu |
|---|---|---|---|---|
| Gazi Caddesi | Commons 9 dağınık fotoğraf; Mapillary/KartaView yok | CC BY-SA (Commons) | **Yetersiz**: splat için örtüşen dizi yok | Elazığ Belediyesi Basın Yayın Müdürlüğü (cadde videoları) |
| Fırat Üniversitesi | Hiç yok | — | **Açık malzeme yok** | Fırat Üniversitesi Kurumsal İletişim / Basın-Yayın birimi |
| Elysium Park AVM çevresi | Commons 2 fotoğraf | CC BY-SA | **Açık malzeme yok** | AVM yönetimi (cephe ve tanıtım görüntüleri) |
| Saat Kulesi meydanı | Konum belirsiz (OSM'de merkezde kayıt yok); merkezde Commons 26 dağınık fotoğraf | CC BY-SA | **Yetersiz**, önce konum | Elazığ Belediyesi Basın Yayın Müdürlüğü |
| Harput | Commons 184 fotoğraf (kale, cami, sokaklar; farklı yıllar) | Dosya başına CC BY-SA / CC BY, atıf zorunlu | **Aday**: splat denemesi yapılabilir, sonuç riskli | Ek malzeme: Elazığ İl Kültür ve Turizm Müdürlüğü; Ulu Camii ve Arap Baba Türbesi için Vakıflar Bölge Müdürlüğü |

**İzin istenirken her kuruma aynı şey sorulur:**
1. Hangi görüntüler (bağlantı ya da dosya adı).
2. Kullanım: kişisel, ticari olmayan bir öğrenci projesinde, görüntülerden 3D model üretmek ve bu modeli bir web demosunda göstermek.
3. Atıf biçimi.
4. İznin yazılı (e-posta yeterli) olması.

İzin gelmeyen kaynak eğitime alınmaz.

**İzin e-postası taslağı** (kullanıcı kendi adıyla gönderir; Claude göndermez):

```text
Konu: Görüntü kullanım izni talebi – öğrenci projesi (3D şehir modeli)

Merhaba,

Elazığ'ı tanıtan, ticari olmayan bir öğrenci projesi geliştiriyorum: şehrin bazı noktalarının
fotoğraflardan 3D modelini çıkarıp bir web demosunda gösteriyorum. [KURUM]'a ait aşağıdaki
görüntüleri bu amaçla kullanmak için izninizi rica ediyorum:

- [bağlantı / dosya adı]

Görüntüler yalnızca 3D model üretmek için kullanılacak, ham hâliyle yeniden yayımlanmayacak;
demoda "Görüntüler: [KURUM] izniyle" atfı yer alacak. Uygun görürseniz bu e-postaya yazılı
onayınızı rica ederim. Dilerseniz daha yüksek çözünürlüklü ya da kesintisiz çekimleri de
memnuniyetle kullanırım.

Teşekkürler,
[Ad Soyad] – [okul/bölüm] – [iletişim]
```
