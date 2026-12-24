# Argus Glass Sim 2: Elazığ şehir simülasyonu + hikâyeli arayüz (plan taslağı)

Durum: **onaylandı (2026-12-25).** Tarih: 2026-12-24.

## 1. Amaç

İlk izleyici kullanıcının kendisi. İki his hedefleniyor:

1. **Arayüz:** ilk bakışta "bunu yapay zekâ yapmamış" dedirten, büyüleyici efektli, kaydırdıkça ilerleyen hikâyeli, global ve modern bir site. Argus Lens'in tasarımından türer ama onu aşar.
2. **Şehir:** "GTA oynuyorum" hissi. Blender'da yapılmış bir karakter, Ray-Ban Display gözlük ve Neural Band bileklik takarak gerçekçi Elazığ sokaklarında yürür. Gözlük Argus Glass'ın özelliklerini **gerçek çekirdekle** çalıştırır.

Hikâyenin omurgası, Argus Glass'ı Meta AI'den ayıran 11 madde (§3). Her bölüm bir maddeyi şehirde yaşanan bir anla gösterir.

## 2. Hedefler, hedef olmayanlar, başarısızlık sayılanlar

**Hedefler**
- Demodaki her özellik gerçek Kotlin çekirdeğinden (`glass.core`) karar alır. Sabit veri ve sahte telefon betiği demoda kullanılmaz.
- Gözlük kamerası = karakterin başındaki sanal kamera. Bu görüntü gerçek Argus Lens'e (Florence-2) gider, kutular gözlüğe döner.
- Uzaydan Elazığ'a iniş, sokakta üçüncü şahıs kamerasıyla yürüme, gözlük görünümüne geçiş.
- Kaydırmalı hikâye sayfası: sinematik arka plan videoları, 3D, mouse efektleri.

**Hedef olmayanlar**
- Tam GTA kalitesi: açık dünya, trafik yapay zekâsı, tüm şehir. Yürünebilir alan bir veya birkaç sokakla sınırlı.
- Mobil cihazda akıcı çalışma. Hedef masaüstü, RTX 4070.
- Gerçek gözlük bağlantısı (S6'nın kalan kısmı ayrı).

**Başarısızlık sayılanlar** (testler geçse bile)
- Hazır şablon görünümü: Inter fontu, mor-mavi gradyan, düz beyaz zemin, sıradan kart ızgarası.
- Tıklayınca hiçbir şey olmayan düğme. Görünen her özellik gerçekten çalışmalı.
- Sabit veriyle gösterilip "gerçek" denen herhangi bir şey.
- Lisanssız görüntü ya da model kullanımı.

## 3. Farklar: hikâye bölümleri

Kaynak: kullanıcının farklar metni (2026-12-24). Her madde bir bölüm. Sütunlar: Meta karşılığı, sahnede gösterim, çekirdekte karşılığı.

| # | Fark | Şehirde gösterim | Çekirdek |
|---|---|---|---|
| 1 | Mimari: karar telefonda, gözlük değişse de mantık aynı | Açılış: uzaydan iniş, telefon ↔ gözlük akış şeması | `GlassEngine`, `Transport` |
| 2 | Glass Box: güven oranı, %60 altı "Emin değilim" | Sokakta vitrin ve tabelalara bakınca kutular | `GlassBox` + Lens |
| 3 | Dikkat Bütçesi | Kafede "toplantı" sırasında bildirimler ertelenir, çıkınca tek özet kartı; ekran açık süresi sayacı | `AttentionBudget` |
| 4 | Pinch-to-Consent | "Hocaya planı gönder": kart, pinch ile mail taslağı açılır, denetim kaydı görünür | `ConsentManager`, `AuditLog` |
| 5 | Sürüş L0–L3 | Karakter dolmuşa ya da otobüse biner, hız artınca ekran kapanır, yalnızca kritik ses | `DrivingPolicy` |
| 6 | Telafi (tünel görüş, düşük kontrast) | Profil açılınca kenardaki bisiklet ekranda değil, sağ kulakta ton | `Compensation`, uzamsal ses |
| 7 | Lens Belleği | "Anahtarım nerede?": "Kafede, masada, 14 dk önce (belki)"; fotoğraf yok | `LensMemory` |
| 8 | Fısılda-Sor ve rızalı mod | Esnafla konuşmada önce karşı tarafa "yapay zekâ yardımcı açık" bilgisi | `micAllowed`, `EnableListening` |
| 9 | Model seçimi (OpenAI/Gemini/Claude, yedek, demo notu) | Ayarlar paneli, sağlayıcı düşünce yedeğe geçiş | `ProviderRouter` |
| 10 | Gizlilik: kare saklanmaz, onaysız eylem yok | Kare akışı görselleştirmesi: "bellekte, diske değil" | Testler |
| 11 | Açıklık: her karar nedeniyle günlükte | Canlı karar günlüğü paneli, dışa aktarma | `AuditLog`, `PilotMetrics` |

**Dürüst sınırlar bölümü** (son bölüm):
- Gerçek gözlükte denenmedi.
- "Hey Meta" ve Meta entegrasyonları üçüncü tarafa kapalı.
- Meta karşılaştırmaları kamuya açık bilgiye dayanıyor, doğrulanmalı.
- "Dünyada ilk" iddiası yok.
- Tıbbi cihaz değil.

**Not:** kullanıcının metnindeki durum bilgisi eski ("64 test", "Android derlenmedi", "gerçek API denenmedi"). Güncel durum: çekirdek 162 test, Android derlendi ve emülatörde çalıştı, Gemini canlı denendi. Sayfa güncel sayıları kullanır (V3).

## 4. Şehir: seçilen yol (C) ve kaynak riski

**Seçim (kullanıcı):** C. Gerçek görüntülerden fotogerçekçi sokak (Gaussian splatting) + uzaydan iniş. Kullanıcı fotoğraf ya da video çekmeyecek. **Uygun ve lisanslı hazır görüntüleri Claude internette bulur** (kullanıcı kararı, 2026-12-24).

**Yerler (kullanıcının favorileri):**
- Gazi Caddesi
- Fırat Üniversitesi kampüsü
- Elysium AVM çevresi
- Saat Kulesi meydanı
- Harput

Her yer için V0'da kaynak aranır. Yer, bulunan görüntünün kalitesine göre iki seviyeden birine girer:
- **Fotogerçekçi:** splat için yeterli örtüşen ve lisanslı görüntü var.
- **Blender modeli:** yalnızca referans fotoğraf var; OSM binaları + açık lisanslı dokular kullanılır.

**Kaynak arama sırası:**
1. Mapillary (CC BY-SA 4.0, sokak dizileri, ücretsiz geliştirici anahtarı).
2. Wikimedia Commons (açık lisanslı fotoğraf ve video).
3. Açık lisanslı drone videoları.
4. Kurum videoları: yalnızca açık lisans ya da yazılı izin varsa.

**Risk 1: lisans.** Bakanlık, valilik ve belediye tanıtım videoları çoğunlukla telif koruması altında. Kaynak gösterilerek izlenebilir, ama 3D modele dönüştürmek "işleme" sayılır ve izin ya da açık lisans gerekir. V0'da her kaynağın lisansı yazılı olarak kontrol edilir. İzin gerekiyorsa hazır bir izin e-postası taslağı verilir; gönderip göndermemek kullanıcının kararı.

**Risk 2: teknik uygunluk.** Splatting, sabit bir sahnenin etrafında kesintisiz hareket eden kameradan 150+ örtüşen kare ister. Tanıtım videoları kısa kesitli, hareketli insanlı ve renk efektliyse çoğu işe yaramaz. Drone ile yapılan dönüş çekimleri (ör. Harput Kalesi) iyi sonuç verir; sokak seviyesinde yürüyüş çekimi nadirdir.

**Yedekler** (V0 sonucuna göre, kullanıcı seçer):
- **C1:** Mapillary sokak dizileri (CC BY-SA 4.0). Sokak seviyesinde, kesintisiz fotoğraf dizisi, splatting için uygun. Kaynak gösterme ve aynı lisansla paylaşma şartı var. Elazığ kapsaması V0'da kontrol edilir.
- **C2:** Splat yalnızca uygun kaynak bulunan yerde (ör. Harput, Saat Kulesi meydanı). Diğer sokaklar OpenStreetMap binaları + Blender + açık lisanslı PBR dokularıyla (Poly Haven, CC0) yapılır.

**Uzaydan iniş: sıfır maliyet şartı** (kullanıcı kararı: hiç para harcanmayacak, kart bilgisi girilmeyecek).
- **Google Maps Platform'u doğrudan kullanmak elendi.** Ücretsiz kotada kalsa bile faturalı hesap ve kart istiyor.
- **Birinci seçenek: Cesium ion Community planı (0 $).**
  - Kişisel ve ticari olmayan kullanım içindir.
  - Ayda 1.000 Google Photorealistic 3D Tiles oturumu, 1.000 uydu görüntüsü oturumu, 15 GB veri akışı içerir.
  - Cesium World Terrain arazisi dahil.
  - Ekranda Google ve Cesium atıfı gösterilir; veri indirilmez, Blender'a alınmaz.
  - Kayıtta kart istenmediği V0'da doğrulanır.
  - Elazığ'da fotogerçekçi kapsama yoksa aynı hesapla uydu görüntüsü + arazi kullanılır.
- **Yedek, hesapsız ve anahtarsız:** EOX Sentinel-2 cloudless 2016 uydu katmanı (CC BY 4.0) + AWS Terrain Tiles ya da Mapterhorn arazi verisi (açık lisans). Sokak seviyesine yaklaşınca splat ya da Blender sahnesine geçilir.

## 5. Teknik yaklaşım (Claude'un çağrıları; kullanıcı düzeltebilir)

- **Konum:** yeni web uygulaması `glass/studio/`. Mevcut `glass/web` (2B/3D sim, test için) kalır. Argus Lens `frontend/` dosyalarına dokunulmaz; tasarım öğeleri **kopyalanıp** geliştirilir (renkler, `CustomCursor`, `TiltCard`, `ParticleField`, `CountUp`).
- **Yığın:** Vite + React + TypeScript + Tailwind v4 + React Three Fiber/drei + GSAP ScrollTrigger + Lenis + Motion. Next.js'e gerek yok, statik site yeter. Relay `/studio` adresinden de sunar.
- **Splat:** eğitim COLMAP/GLOMAP (kamera konumları) + gsplat ya da Brush (açık kaynak, yerel GPU). Web'de Spark ya da GaussianSplats3D (Three.js). Yürüme zemini ve çarpışma için basit bir görünmez ağ.
- **Uzaydan iniş:** `3d-tiles-renderer` (Three.js, Cesium ion desteği var) + Cesium ion Community; aynı sahnede splat'e yumuşak geçiş. Yedek: EOX 2016 + açık arazi verisi.
- **Karakter:** Blender MPFB2 (çıktısı CC0) + mevcut `glasses.glb` ve bileklik modeli + Mixamo animasyonları (yürüme, durma, pinch, otobüse binme). Üçüncü şahıs kamera, WASD, adım sesleri; G tuşu ile gözlük (birinci şahıs) görünümü.
- **Gerçek çekirdek bağlantısı:** masaüstü telefon (`android/desk`, gerçek `glass.core`) relay üzerinden studio'ya bağlanır. Studio sensör (karakter hızı, araçta mı, toplantı), kamera karesi ve bileklik girdisi gönderir; çekirdek karar verir, studio çizer. `fake_phone.py` yalnızca eski testlerde kalır.
- **Sinematik görseller:** Blender (Cycles/EEVEE) render'ları + Remotion kompozisyonları (bireysel kullanım ücretsiz). Higgsfield bağlı ama kredi ücretli; yalnızca kullanıcı isterse.
- **Bellek:** makine bugün bellek yetersizliğinden sunucuları kapattı. Splat eğitimi, Florence-2 ve tarayıcı aynı anda çalıştırılmaz; her sprintin "nasıl çalıştırılır" notunda sıra yazılır.

## 6. Sprintler (yapım sırası)

Her sprint sonunda kullanıcıya ekran görüntüsü ya da video gösterilir, onay alınmadan sonrakine geçilmez. Her sprintte testler çalıştırılır ve "denenmedi" listesi yazılır.

**V0: Kaynak ve araç doğrulama** (kod yok, karar belgesi)
- Her yer için (Gazi Caddesi, Fırat Üniversitesi, Elysium AVM çevresi, Saat Kulesi meydanı, Harput) açık lisanslı görüntü taraması.
  - Lisans tablosu.
  - Splatting uygunluk denemesi: örnek kareler ve COLMAP. Kareler yalnızca bu yerel eğitim için diske yazılır; projenin "kare diske yazılmaz" kuralı uygulamanın çalışma anı içindir, eğitim verisi ayrı klasörde ve git dışında tutulur.
  - Sonuç: her yer "fotogerçekçi" ya da "Blender modeli".
- Cesium ion Community: kart istemeden kayıt, Elazığ'da 3D kapsama. Kayıt kullanıcı adına yapılacağı için hesabı kullanıcı açar.
- Araç lisansları tek tabloda: GSAP, Lenis, Spark, gsplat/Brush, MPFB2, Mixamo, Remotion, Poly Haven, 3d-tiles-renderer.
- Kullanıcı onayıyla son araç listesi.
- Çıktı: `glass/docs/SIM2_KAYNAKLAR.md`.

**V1: Demo gerçek çekirdeğe bağlı** (onaylandı)
- Masaüstü telefon + relay + mevcut 3D sim tek komutla açılır (`run_demo_core`).
- Pinch onayı gerçekten taslak üretir. Sürüş, dikkat bütçesi ve Lens Belleği çekirdekten karar alır.
- Kamera karesi Lens'e gider; sabit sahne verisi demodan çıkar, `scenes.json`'daki "Kettle" Türkçeleşir.
- Uçtan uca test: pinch, çekirdek, denetim kaydı.

**V2: Arayüz kararları** (kullanıcıyla birlikte)
- Tarayıcıda maket ekranlar. Her parça için soru: açılış, yazı tipi, renk, imleç, düğme gölgeleri, kaydırma hissi, geçişler.
- Seçilen tasarım tokenları ve `glass/studio` iskeleti.

**V3: Hikâyeli kaydırma sayfası**
- 11 bölüm + dürüst sınırlar. Güncel sayılar; Meta karşılaştırmaları kaynaklı ve "doğrulanmalı" notlu.
- Hareket sistemi: Lenis, ScrollTrigger, mıknatıslı düğmeler, imleç ışığı, yazı belirmeleri. Geçici görsellerle.

**V4: Karakter**
- MPFB2 karakter + gözlük + bileklik, Mixamo animasyonları, `character.glb`.
- Yakın çekim render'ları (arayüzde kullanılacak).

**V5: Elazığ sokağı**
- V0'da seçilen kaynaktan splat eğitimi, temizlik, web'de gösterim, yürüme zemini.
- Gerekirse C2 yedeği (OSM + Blender).

**V6: Uzaydan iniş + "GTA hissi"**
- Google 3D Tiles ile inişten splat sokağa geçiş.
- Üçüncü şahıs kontrol, kamera takibi, ses, ışık.

**V7: Gözlük özellikleri şehirde**
- Birinci şahıs gözlük ekranı.
- Karakter kamerası → gerçek Lens → kutular.
- §3'teki 11 sahnenin hepsi gerçek çekirdekle; dolmuş ya da otobüs sürüş sahnesi.

**V8: Sinematik görseller ve cila**
- Blender + Remotion arka plan videoları, sayfaya entegrasyon.
- Performans: RTX 4070'te 60 fps hedefi, bellek bütçesi.
- Kullanıcıyla son gözden geçirme.

## 7. Açık sorular (kullanıcının)

Cevaplananlar:
- Görüntü kaynağını Claude bulur.
- Yerler: Gazi Caddesi, Fırat Üniversitesi, Elysium AVM çevresi, Saat Kulesi meydanı, Harput.
- Hiç para harcanmayacak: Cesium ion Community ya da açık veri.

Açık kalanlar:
1. Araç listesi: V0 sonunda tek tek onay.

## 8. Uygulayıcıya kalanlar

- Kütüphanelerin tam sürümleri ve klasör yapısı (V0 lisans tablosuna uygun).
- Splat temizliği ve sıkıştırma ayarları.
- Animasyon zamanlamaları: V2'deki kullanıcı kararları belirler.
