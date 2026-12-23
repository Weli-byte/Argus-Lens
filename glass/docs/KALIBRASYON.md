# Argus Lens güven kalibrasyonu (S1'den açık kalan ölçüm)

Tarih: 2026-12-23 · Araç: `tools/calibration.py --n 300` · Ham sonuç: [`kalibrasyon.json`](kalibrasyon.json)

## Soru

Glass Box, güveni 0,60'ın altındaki tespitleri kesikli çizgiyle ve "Emin değilim" yazısıyla gösteriyor. Florence-2'nin
ürettiğimiz güveni gerçek doğrulukla örtüşüyor mu? (SPEC §8 riski: "Florence-2 güven skoru zayıf".)

## Yöntem

- COCO val2017, etiketli nesnesi olan ilk 300 görüntü (sıralı kimlik). Etiketler resmi `instances_val2017.json`.
- RTX 4070'te gerçek Florence-2 `<OD>`. Güven = etiket güveni × kutu güveni (`lens_detector.py`).
- Tespit **doğru** sayılır: aynı COCO sınıfı ve IoU ≥ 0,5 olan, daha önce eşleşmemiş bir gerçek kutu varsa (yüksek güven önce eşleşir).
- Florence etiketi COCO'nun 80 sınıfına (ve açık eş anlamlılara, ör. "man" → "person") eşlenemezse tespit dışarıda kalır.

## Sonuçlar

3140 tespitin 1242'si (%40) COCO dışı etikete sahipti (ör. "lamp", "window"), 1898'i değerlendirildi.

| Skor | ECE (düşük = iyi) | Eşik üstü (≥ 0,60) kesinlik | Eşik altı kesinlik |
|---|---|---|---|
| **Birleşik güven** (şu an kullanılan) | **0,116** | **%72,8** (n = 978) | **%57,0** (n = 920) |
| Yalnızca etiket güveni | 0,250 | %64,5 (n = 1472) | %67,6 (n = 426) |
| Yalnızca kutu güveni | 0,131 | %70,6 (n = 1601) | %35,7 (n = 297) |

Birleşik güven, aralıklara göre:

| Güven aralığı | n | Ortalama güven | Gerçek doğruluk |
|---|---|---|---|
| 0,0–0,1 | 17 | 0,07 | 0,71 |
| 0,1–0,2 | 95 | 0,15 | 0,65 |
| 0,2–0,3 | 110 | 0,26 | 0,58 |
| 0,3–0,4 | 183 | 0,35 | 0,48 |
| 0,4–0,5 | 222 | 0,45 | 0,55 |
| 0,5–0,6 | 293 | 0,55 | 0,60 |
| 0,6–0,7 | 315 | 0,65 | 0,69 |
| 0,7–0,8 | 264 | 0,75 | 0,68 |
| 0,8–0,9 | 247 | 0,85 | 0,77 |
| 0,9–1,0 | 152 | 0,94 | 0,83 |

## Yorum

1. **Eşik işe yarıyor ama keskin değil.** "Emin değilim" denen kutular %57, emin denenler %73 doğru. Fark 16 puan. Eşik altındaki tespitlerin çoğu yine de doğru.
2. **Düşük güven aralığı fazla karamsar.** 0,1–0,3 arasında güven ~0,2 iken doğruluk ~0,6. Bunun sebebi etiket güveni: Florence kısa ve sık etiketlerde (ör. "person") düşük token olasılığı verse de çoğu zaman haklı.
3. **Yüksek güven biraz iyimser.** 0,9 üstünde güven 0,94, doğruluk 0,83.
4. **Etiket güveni tek başına bilgi taşımıyor** (0,9 üstünde doğruluk %60,5). **Kutu güveni ayırt edici** (eşik altı %36, eşik üstü %71).
5. Tespitlerin %47'si eşiğin altında kalıyor: kullanıcı ekranda çok sayıda kesikli kutu görür.

## Sınırlar (sonuçları olduğundan kötü gösterebilir)

- COCO etiketleri eksiktir: Florence'ın doğru bulduğu ama etiketlenmemiş nesneler "yanlış" sayılır.
- Eş anlamlı listesi elle yazıldı ve dar; %40 tespit değerlendirme dışında kaldı.
- Tek veri kümesi, 300 görüntü. Gerçek kullanım (ev, mutfak, düşük ışık, gözlük açısı) farklıdır.

## Öneri (karar senin)

Kod değiştirilmedi. Glass Box hâlâ birleşik güven ≥ 0,60 kuralını kullanıyor. İki seçenek:

- **A (önerilen, küçük iş):** "Emin değilim" kararında kutu güvenini ağırlıklandırmak, ör. `conf = sqrt(label) × box` ya da yalnızca `box` ile eşik.
  Bu ölçümde kutu güveniyle eşik altı kesinlik %57'den %36'ya iner. Yani "Emin değilim" dediğimiz kutular gerçekten daha şüpheli olur. Aynı araçla yeniden ölçülür.
- **B:** Eş anlamlı listesini genişletip ve ikinci bir veri kümesi ekleyip izotonik kalibrasyon (güven → doğruluk eşlemesi). Daha büyük iş; Glass Box yüzdeleri gerçek olasılık gibi okunur.
