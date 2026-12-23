# Benzerler taraması (S8)

Tarih: 2026-12-23 · Yöntem: web araması (patent, ürün, akademik yayın), her özellik için ilk bulunan ilgili kaynaklar.
Bu belge **özgünlük iddiası değildir**. Yalnızca bulunan benzerler ve Argus Glass'ın bunlardan nerede ayrıldığı yazılmıştır.
Tarama kapsamlı bir patent araştırması (FTO) yerine geçmez; ticari kullanım öncesinde uzman patent taraması gerekir.

## Özet tablo

| Özellik | Bulunan benzerler | Argus Glass'ta nasıl | Not |
|---|---|---|---|
| Glass Box (emin değilse "Emin değilim") | Otonom araçlarda tespit belirsizliğini gösterme çalışmaları [1][2][3]; AR cerrahide izleme belirsizliği görselleştirme [4]; nesne tanıma arayüzlerinde güven [5] | Güven < 0,60 ya da ilk iki etiket farkı < 0,10 ise kesikli çerçeve ve "Emin değilim" yazısı | Bulgular çelişkili: belirsizlik gösterimi güveni bazen artırıyor bazen azaltıyor [1][2]. Başa takılan ekranda düşük güvenli kutu gösterimini ölçen çalışma bulunamadı |
| Dikkat Bütçesi (göster / yalnız ses / ertele, saatlik sınır, özet) | Akıllı gözlükte 5 günlük bildirim saha çalışması [6]; "teslim et, ertele, at" çerçevesi ve Focals çalışması [7]; sınırlı erteleme (bounded deferral) [8]; konuşmaya göre bildirim yönetimi patenti [9] | Toplantı, gece 23–07, saatte en fazla 6 ekran açılışı; ertelenenler en çok 3 maddelik özet kartı olur | Sınırlı erteleme fikri [8] bizdeki "erteleme kuyruğu + özet"e yakın. Patent [9] ses düzeyine dayalı basit kuralın fazla dışlayıcı olacağını söylüyor |
| Pinch-to-Consent (pinch = evet, çift pinch / süre / kopma = hayır) | Bileklikten pinch ile paylaşım öncesi onay ekranı (Meta başvurusu) [10]; düşük yanlış pozitifli çok aşamalı kas sinyali hareketleri [11]; başla "onay/ret" hareketleri [12]; seçilen eylemi onaylama/iptal [13] | Sonuçlu her eylem tek yoldan (ConsentManager): kart görünmeden onay yok, 600 ms kazara pinch koruması, 20 sn sonra ret, denetim kaydı | Onayı "rıza" ve tek zorunlu yol olarak çerçeveleyen kaynak bulunamadı. En yakın: [10] ve [13] |
| Sürüş politikası (L0–L3) | Meta Ray-Ban Display "Driving detection + Audio only" (yüksek hızda ekran kendiliğinden açılmaz) [14][15]; araç durumuna göre başa takılan ekranı kısıtlayan patent başvurusu [16] | 7 ve 30 km/sa eşikleri, bilinmiyorsa daha sıkı seviye, aşağı inerken 10 sn gecikme, çift katman engel (telefon + gözlük) | [14] doğrudan benzer bir ürün özelliği. Bizim farkımız kademeli seviyeler ve sensör bilinmiyorsa L3 kalma; kaza önleme vaadi yoktur |
| Telafi (tünel görüş, düşük kontrast) | Glokomlu tünel görüşte AR başa takılan ekran değerlendirmesi [17]; Peli laboratuvarı görüş alanı genişletici [18]; çevre görüş kaybı için AR/VR yaklaşımları [19] | Tünel profili: kenardaki nesneler sesle bildirilir; düşük kontrast: büyük yazı, kalın çerçeve | Bu bir erişilebilirlik yardımıdır, tıbbi tedavi ya da tanı değildir. Literatür daha ileri görüntü işleme yapıyor (görüntü küçültme [18]) |
| Uzamsal ses (konuma göre stereo) | StereoPilot (HRTF ile konumlandırılmış işaret sesi) [20]; SoundSpace (yatay konum = stereo konumu) [21]; nesneleri uzamsal sese çeviren gözlük [22]; Acoustic Touch [23] | pan = clamp((x − 0,5) × 2), önem düzeyine göre darbe sayısı | Yatay konumu stereo konuma doğrusal eşleme [21]'de de var |
| Lens Belleği ("Anahtarım nerede?") | Bärmann ve Waibel, "Where did I leave my keys?" (CVPR 2022 çalıştayı, QA-Ego4D) [24]; Encode-Store-Retrieve [25]; Apple patent başvurusu [26]; GazeMem [27] | Kare saklanmaz; yalnızca nesne adı + oda + zaman + "belki" işareti, telefonda, 24 sa sonra silinir | [26] da video kaydetmeden son görülen yeri hatırlamayı hedefliyor. Bizdeki fark: yalnızca metin kaydı, telefonda yerel, süreli |

## Kaynaklar

1. Multi-Session User Experience Assessments of Computationally Optimized Automated Vehicle Functionality Visualizations — https://arxiv.org/pdf/2607.28552
2. Longitudinal effects of visualizing uncertainty of situation detection and prediction of automated vehicles — https://www.sciencedirect.com/science/article/pii/S1369847825001779
3. Trust and Safety in Autonomous Vehicles: Evaluating Contextual Visualizations (ICAT-EGVE 2025) — https://diglib.eg.org/items/3825bd98-8651-43e0-afb5-306a895057c9
4. Visualization of Tracking Uncertainty in AR-based Surgical Guidance — https://dl.acm.org/doi/full/10.1145/3772318.3791213
5. More Than Accuracy: Towards Trustworthy Machine Learning Interfaces for Object Recognition — https://arxiv.org/pdf/2008.01980
6. Five-day research-in-the-wild observation of notifications on smartglasses — https://doi.org/10.1145/3756884.3765976
7. Smart Glasses for Ubiquitous Computing: A Layered Survey and the Road Ahead — https://arxiv.org/pdf/2611.23534v1
8. Intelligent Notification Systems: A Survey of the State of the Art and Research Challenges — https://arxiv.org/pdf/1711.10171
9. US 11711332, System and method for conversation-based notification management — https://image-ppubs.uspto.gov/dirsearch-public/print/downloadPdf/11711332
10. US20230359422A1, in-air hand gestures via a wrist-wearable device to operate a camera of another device — https://patents.google.com/patent/US20230359422A1/en
11. US 12,436,620, Multi-stage gestures detected based on neuromuscular-signal sensors (low false positive rates) — https://patents.justia.com/patent/12436620
12. US20150138074A1, Head Tracking Based Gesture Control Techniques for Head Mounted Displays — https://patents.google.com/patent/US20150138074
13. US 12,248,636, Gesture recognition, adaptation, and management in a head-wearable audio device — https://image-ppubs.uspto.gov/dirsearch-public/print/downloadPdf/12248636
14. Meta Yardım: Audio only and driving detection on Meta Ray-Ban Display — https://www.meta.com/help/ai-glasses/759258657074397/
15. Engadget: Meta Display glasses Audio Only driving detection — https://www.engadget.com/2255133/meta-display-glasses-audio-only-driving-detection-feature/
16. US 20210335045, Method and control device for operating a display device worn on the head in a motor vehicle — https://patents.justia.com/patent/20210335045
17. Evaluation of an Augmented-Reality Head-Mounted Display Among Patients With Glaucomatous Tunnel Vision (TVST) — https://tvst.arvojournals.org/article.aspx?articleid=2811466
18. Peli lab, Augmented vision for central scotoma and peripheral field loss — https://pelilab.partners.org/papers/Augmented%20Vision%20proc.pdf
19. Augmented and virtual reality approaches to help with peripheral vision loss — https://www.researchgate.net/publication/321785754_Augmented_and_virtual_reality_approaches_to_help_with_peripheral_vision_loss
20. StereoPilot: A Wearable Target Location System for Blind and Visually Impaired Using Spatial Audio Rendering — https://doi.org/10.1109/tnsre.2022.3182661
21. SoundSpace: What and Where Through Sound — https://dl.acm.org/doi/10.1145/3772363.3798944
22. An assistive EyeWear prototype that interactively converts 3D object locations into spatial audio (ISWC '14) — https://dl.acm.org/doi/10.1145/2634317.2634318
23. An investigation into the effectiveness of using acoustic touch to assist people who are blind — https://www.ncbi.nlm.nih.gov/pmc/articles/PMC10599575/
24. Bärmann ve Waibel, Where did I leave my keys? Episodic-memory-based question answering on egocentric videos (CVPR 2022 çalıştayları). Bu kaynak [25] ve [27] üzerinden bulundu.
25. Encode-Store-Retrieve: Augmenting Human Memory through Language-Encoded Egocentric Perception — https://arxiv.org/html/2308.05822v2
26. Macworld: Patent hints at Apple glasses that can remember where you last saw your keys — https://www.macworld.com/article/3311867/find-my-for-anything-apple-glasses-might-do-it.html
27. GazeMem: Gaze-Guided Object Memory for Long Egocentric Video Question Answering — https://arxiv.org/pdf/2612.14510

## Sınırlar

- Arama motoru sonuçlarına dayanır; Türkçe ve Çince patentler taranmadı.
- Kaynakların özetleri arama sonuçlarından alındı; her belgenin tam metni okunmadı.
- "Bulunamadı" ifadesi "yok" demek değildir; yalnızca bu taramada çıkmadı demektir.
