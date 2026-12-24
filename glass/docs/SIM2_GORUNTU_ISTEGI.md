# Sim 2: Elazığ görüntü isteği (kullanıcı bulacak)

Amaç: Gaussian splatting ile fotoğraf kadar gerçekçi, içinde yürünebilen 3D sokaklar üretmek.
Bu yöntem rastgele güzel fotoğraflardan değil, **aynı yeri birçok açıdan ve örtüşerek gösteren** görüntülerden çalışır.

## Dosyalar nereye

`C:\Users\weli1\.cache\glass\sim2_kaynak\<yer>\` (depo dışı, git'e girmez). Alt klasörler:
`gazi_caddesi`, `firat_universitesi`, `elysium`, `saat_kulesi`, `harput`.

Her klasöre bir `kaynak.txt`: her dosya için bağlantı, sahibi, lisans ya da izin bilgisi.

## Kopyalanacak prompt

Aşağıdaki metni bir yapay zekâ arama asistanına (ChatGPT, Gemini, Perplexity…) ya da kendi aramana rehber olarak verebilirsin.

```text
Sen bir görüntü araştırmacısısın. Elazığ'da (Türkiye) beş yer için 3D yeniden yapılandırmaya
(fotogrametri / Gaussian splatting) uygun fotoğraf ve video arıyorum. Yerler:

1. Gazi Caddesi (Üniversite Mahallesi, yaklaşık 38.6748 K, 39.2080 D): cadde boyunca yaya
   seviyesinde, kaldırımlar, vitrinler, tabelalar, ağaçlar.
2. Fırat Üniversitesi kampüsü (38.6838 K, 39.1875 D): ana giriş, kampüs yolları,
   fakülte binalarının önü, meydanlar.
3. Elysium Park AVM çevresi (Malatya Caddesi, 38.6710 K, 39.1867 D): AVM dış cephesi,
   önündeki cadde ve kaldırımlar, giriş meydanı.
4. Saat Kulesi meydanı (Elazığ merkez): kule ve çevresindeki meydan, her yönden.
5. Harput (Harput Kalesi 38.7035 K, 39.2572 D): kale surları, Ulu Camii, Arap Baba Türbesi,
   Harput sokakları.

İHTİYACIM OLAN GÖRÜNTÜ TÜRÜ (önem sırasıyla):
- En iyisi: kesintisiz, tek çekim video. Kamera yavaşça yürüyerek ya da drone ile yavaşça
  dönerek aynı yeri dolaşıyor. Kesme, geçiş efekti, hızlandırma, yazı ya da logo yok.
  En az 30 saniye, tercihen 1–5 dakika. 1080p ya da 4K.
- İkinci seçenek: aynı yerin aynı gün çekilmiş, birbiriyle büyük ölçüde örtüşen 50+ fotoğrafı
  (her fotoğraf bir öncekinin en az %60'ını içermeli, farklı açılardan).
- Drone için: yapının ya da meydanın etrafında tam tur dönen (orbit) çekimler.
- Sokak için: kaldırımda göz hizasında yürüyerek çekilmiş videolar ("walking tour",
  "yürüyüş turu", "POV walk" gibi).
- Gündüz, bulutlu ya da yumuşak ışık en iyisi. Gece, sis, yoğun kar, yağmur uygun değil.
- Az insan ve az araç olan anlar daha iyi; hareketli kalabalık sonucu bozar.
- Renk filtresi, sinematik efekt, ağır sıkıştırma, balık gözü ya da zoom değişimi olmamalı.

UYGUN OLMAYANLAR:
- Kısa kesitlerden oluşan tanıtım ve haber videoları, slayt gösterileri.
- Tek tük, farklı yıllardan karışık fotoğraflar.
- Üstünde filigran olan stok önizlemeleri.

LİSANS (zorunlu):
Her sonuç için şunları yaz: bağlantı, sahibi, lisans.
- Kabul: CC0, CC BY, CC BY-SA, Pexels/Pixabay lisansı, ya da sahibinden yazılı izin.
- YouTube'da "Creative Commons" filtresiyle işaretli videolar kabul (CC BY).
- Haber ajansı, kurum tanıtımı ya da lisansı belirtilmemiş video: listele ama
  "izin gerekli" diye işaretle, sahibinin iletişim bilgisini ekle.

ÇIKTI BİÇİMİ: her yer için ayrı tablo
| Bağlantı | Tür (video/foto dizisi/drone) | Süre ya da adet | Çözünürlük | Çekim tarzı | Lisans | Uygunluk notu |
```

## Nereye bakılır (ipucu)

- YouTube: "Elazığ yürüyüş", "Elazığ walking tour", "Harput drone", "Fırat Üniversitesi kampüs turu", "Gazi Caddesi Elazığ". Filtre: Özellikler → Creative Commons.
- Vimeo (lisans filtresi), Wikimedia Commons, Flickr (lisans filtresi: "Ticari kullanım ve değişikliklere izin verilen").
- Fırat Üniversitesi ve Elazığ Belediyesi'nin kendi kanalları. Bunlar için izin e-postası taslağını Claude yazar.

## Teslimden sonra Claude ne yapar

1. Her dosyanın uygunluğunu dener: kare çıkarma + COLMAP ile kamera konumu çözme. Kareler yalnızca bu klasörde kalır.
2. Her yer için "fotogerçekçi / Blender modeli" kararını tabloyla sunar.
3. Lisansı "izin gerekli" olanları eğitime **almaz**, önce izin bekler.
