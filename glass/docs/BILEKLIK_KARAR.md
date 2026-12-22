# Bileklik karar belgesi (Sprint 7, Görev 0)

Tarih: 2026-12-23. Kaynaklar aşağıda; resmî Meta dokümanı varsa o esas alındı, diğerleri yalnızca destek.

## 1. Üçüncü taraf erişim tablosu

| Seçenek | Durum | Ne açık | Ne kapalı | Kaynak |
|---|---|---|---|---|
| Meta Neural Band (DAT Inputs, Android/iOS) | **Kısmen** (beta) | Çözülmüş olaylar: `Select`, `Nav` (yukarı/aşağı/sol/sağ), `Drag` akışı; kaynak `NEURAL_BAND` / `NEURAL_BAND_DRAG` | Ham EMG sinyali, özel hareket tanımlama, ses seviyesi etkileşimi; `Back` SDK'da tanımlı ama gerçek gözlük henüz göndermiyor | [DAT Inputs](https://wearables.developer.meta.com/docs/develop/dat/inputs/) |
| Gözlük sap dokunmatik yüzeyi (CAPTOUCH) | **Kısmen** (beta) | Aynı `Select`/`Nav`; çift dokunma = `Select` | Tek dokunma ve basılı tutma, etkileşimli içerik yokken cihaza ayrılmış | [DAT Inputs](https://wearables.developer.meta.com/docs/develop/dat/inputs/) |
| Gözlük çekim / eylem düğmesi | **Kısmen** | `Capture` (kısa, basılı, çift), `Button` | Eylem düğmesi her donanımda doğrulanmamış | [DAT Inputs](https://wearables.developer.meta.com/docs/develop/dat/inputs/) |
| Neural Band, Web Apps yolu | **Kısmen** | Baş hareketi, kaydırma, pinch girdisi | Ham sinyal | [ppc.land](https://ppc.land/meta-opens-display-glasses-to-developers-with-two-sdk-paths/) |
| Neural Band, resmî olmayan Linux/Android | Kapsam dışı | Topluluk tersine mühendisliği | Resmî değil, şartlara aykırı olabilir; kullanılmayacak | [band.896.ro](https://band.896.ro/) |
| Telefon ses tuşları | **Açık** (telefon tarafı) | Android `KeyEvent` | Gözlükteki ses etkileşimi DAT'ta açık değil | [DAT Inputs](https://wearables.developer.meta.com/docs/develop/dat/inputs/) |

Not: Projede `mwdat-inputs 1.1.0` zaten var; `DatTransport.kt` bugün `Select -> pinch`, `Back -> çift pinch` eşliyor. **Bulgu:** gerçek gözlük `Back` göndermediği için gerçek donanımda ret şu an yalnızca ekrandaki "Reddet" düğmesi (Nav + Select) ya da 20 sn zaman aşımıyla olur.

## 2. Simülatörde taklit edilecek gerçek özellikler

| Özellik | Gerçek değer | Kaynak | Simülatörde |
|---|---|---|---|
| Ekran | Tek ekran, **sağ lens**, 600x600, 20° görüş alanı, 42 piksel/derece | [Meta ürün sayfası](https://www.meta.com/gb/ai-glasses/meta-ray-ban-display-glasses-and-neural-band-black/), [VRcompare](https://vr-compare.com/headset/metaray-bandisplay) | Sağ gözde 600x600, boyut 20°'den hesaplanır |
| Tazeleme | Panel 90 Hz'e kadar, içerik 30 Hz | aynı | HUD 30 Hz güncellenir |
| Parlaklık | 30–5000 nit | aynı | Ortam ışığına göre opaklık ayarı (yaklaşık) |
| Dışa sızma | %2'nin altında | [visionxo](https://visionxo.com/products/ray-ban-meta-display) (ikincil) | Dış görünümde ekran dışarıdan çok soluk |
| Kamera | 12 MP, 3x zoom, video 1440x1920 30 fps | Meta ürün sayfası | Web kamerası; kare 640 px'e küçültülür |
| Ses | 6 mikrofon, açık kulak hoparlör | Meta ürün sayfası | Bilgisayar mikrofonu/hoparlörü, uzamsal kaydırma |
| Ağırlık / batarya | 69 g, ~6 sa | [VR & AR Wiki](https://vrarwiki.com/wiki/Meta_Ray-Ban_Display) | Yalnızca bilgi panelinde |

### Neural Band hareketleri → simülatör tuşları

| Gerçek hareket | Gerçek işlev | DAT olayı | Simülatör tuşu | Argus Glass anlamı |
|---|---|---|---|---|
| Başparmak–işaret parmağı pinch | Seç | `Select` | `P` / sol tık | `pinch` (onay) |
| Başparmak–orta parmak tek pinch | Geri | `Back` (gerçekte gelmiyor) | `B` | `double_pinch` (ret) — gerçek gözlükte gelmediği simülatörde uyarıyla gösterilir |
| Orta parmak çift pinch | Ekranı aç/kapat | yok (cihaz) | `W` | yalnızca yerel |
| Başparmak işaret parmağı yanında kaydırma | Kaydır | `Nav` | ok tuşları | kartta "Onayla/Reddet" odağı |
| Pinch tut + bilek çevir | Ses / zoom | yok (açık değil) | pinch tutarken fare tekerleği | yalnızca yerel ses |
| Başparmakla işaret yanına çift dokunma | Meta AI | yok (Meta'ya ayrılmış) | — | taklit edilmez |

Kaynaklar: [UploadVR inceleme](https://www.uploadvr.com/meta-ray-ban-display-review/), [UploadVR ilk bakış](https://www.uploadvr.com/meta-ray-ban-display-hands-on-meta-neural-band/), [VR & AR Wiki Neural Band](https://vrarwiki.com/wiki/Meta_Neural_Band), [OXIVUE](https://oxivue.com/guides/meta-neural-band).

## 3. Öneri (onay bekliyor)

Durum **kısmen açık**. Öneri:

1. **Bileklik yolu (DAT Inputs) ana yol:** `Select` = pinch. `Back` eşlemesi kalır (gelince çalışır). Onay kartında `Nav` sol/sağ "Onayla/Reddet" odağını değiştirir, `Select` odaktakine basar; böylece gerçek gözlükte ret de bileklikle yapılabilir.
2. **Telefon ses tuşu yedek yol** (Görev 2): ayarda kapalı başlar; yalnızca onay kartı açıkken yakalanır.
3. **600 ms kazara pinch koruması** çekirdekte (Görev 1), kaynaktan bağımsız tüm `pinch` olaylarına uygulanır.
4. Simülatör yukarıdaki tuş tablosunu kullanır; `Back` gerçek gözlükte gelmediği için `B` tuşunda bir kez "Gerçek gözlükte bu hareket henüz uygulamalara iletilmiyor" bilgisi gösterilir.
