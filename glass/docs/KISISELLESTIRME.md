# Fısılda-Sor'u her kullanıcıya özel hale getirme: seçenekler

Amaç: asistan zamanla kullanıcıyı tanısın. Kim olduğunu, neleri sevdiğini, nasıl konuştuğunu ve hangi kelimeleri kullandığını bilsin. Aşağıdaki seçenekler ucuzdan pahalıya sıralı. Hepsi SPEC 6.11'e (kare ve ses diske yazılmaz, veri telefonda kalır, anahtar şifreli) uyacak şekilde düşünüldü.

## Kısa sonuç
"Eğitmek" denince akla modelin ağırlıklarını değiştirmek (fine-tuning) gelir. 2026 itibarıyla bu yol hem pahalı hem de sağlayıcılarda daralıyor:
- Gemini API'de ince ayar Mayıs 2025'ten beri yok; yalnızca Vertex AI'da var.
- OpenAI ince ayarı 15 Aralık 2026'da kapatıyor.

Son araştırmalar, kullanıcıya özel **bellek** (modeli değiştirmeden, her soruya kişisel bilgi eklemek) yönteminin kullanıcı başına LoRA'ya yakın sonuç verdiğini, üstelik çok daha az depolama gerektirdiğini gösteriyor. Bu yüzden önerim **önce bellek ve tercih profili** (A ve B), ses tarafında **kişisel kelime listesi** (C). Gerçek model eğitimi (E) pilot sonrasına kalsın.

## Seçenekler

| # | Yöntem | Ne öğrenir | Nerede | Maliyet/zorluk | Gizlilik |
|---|---|---|---|---|---|
| A | **Kişisel bellek (RAG)**: kullanıcı hakkında kısa olgular ("Öğrenciyim", "Hocamın adı Ayşe", "Fıstık alerjim var"). Her soruda en ilgili 3–5 olgu bulunur ve soruya eklenir | Kim olduğu, çevresindeki kişiler, alışkanlıkları | Telefonda (Room); arama yerel ya da `gemini-embedding-2` ile | Düşük; 1 sprint | İyi: her olgu görünür, tek tek ya da hepsi silinebilir |
| B | **Tercih profili**: her cevaba 👍/👎 ve "daha kısa / daha resmî / örnek ver" geri bildirimi. Bunlar birkaç kurala dönüşür (ör. "kısa yaz, sen diye hitap et") | Üslup, uzunluk, ton | Telefonda | Düşük | İyi |
| C | **Kişisel kelime listesi (ses)**: kullanıcının sık kullandığı özel adlar (kişi, ders, yer). Whisper'a ipucu (prompt) ya da hotword olarak verilir, Android tanımada da yedek düzeltme yapılır | Doğru isim yazımı | Telefon + sunucu | Düşük–orta | İyi: yalnızca kelime listesi gider |
| D | **Otomatik olgu çıkarma**: konuşmadan sonra model "bunu hatırlamaya değer mi?" diye bakar ve kullanıcıya bir kart gösterir: "Bunu hatırlayayım mı?" Kayıt yalnızca pinch ile eklenir | A'yı kendiliğinden büyütür | Telefonda; cihaz destekliyorsa Gemini Nano (ML Kit Prompt API, beta) ile hiç dışarı çıkmadan | Orta | Rıza kartıyla iyi (6.4 ile aynı desen) |
| E | **Gerçek ince ayar**: (1) kullanıcı başına Whisper LoRA (3–30 dk kullanıcı sesi), (2) kullanıcı başına küçük açık model LoRA (Gemma/Qwen sınıfı, kendi GPU sunucumuzda) | Ses tonu/aksan; konuşma tarzı | Sunucuda | Yüksek: eğitim, saklama, model yönetimi | Zayıf: eğitim için ses ve konuşma **saklanmalı**. Bu 6.11 ile çelişir; ayrı açık rıza ve "eğitim modu" gerekir |

## Önerilen yol
1. **Aşama 1 (bir sonraki sprint ya da S4 ile birlikte):** A + B + C. Telefonda "Hakkımda" ekranı, olgu listesi, 👍/👎 düğmeleri, kişisel kelime listesi.
   - Bugün eklenen "Kişisel not" alanı bunun ilk adımı. Not soruyla birlikte sağlayıcıya gidiyor.
2. **Aşama 2:** D. "Bunu hatırlayayım mı?" kartı pinch ile çalışır, yani mevcut onay altyapısı aynen kullanılır.
3. **Aşama 3 (pilottan sonra, ölçülerek):** E.
   - Önce ses: kişisel kelime listesi WER'i yeterince düşürmüyorsa Whisper LoRA denenir.
   - Konuşma modeli ince ayarı ancak A–D yetersiz kalırsa yapılır.

## Ölçüm
- **Ses:** kullanıcının kendi 20 cümlesiyle WER; liste öncesi ve sonrası (`tools/wer_eval.py`).
- **Cevap:** "kişisel soru" seti (ör. "hocamın adı ne?", "bana uygun atıştırmalık?"). Bellek açık ve kapalıyken doğru cevap oranı; ayrıca 👍 oranı.

## Karar vermen gerekenler
1. Kişisel veriler yalnızca telefonda mı kalsın, yoksa birden fazla cihaz için hesaba bağlı bir sunucuda da mı tutulsun?
2. Gemini'nin **ücretsiz katmanında** gönderilen içerik Google ürünlerini geliştirmek için kullanılabiliyor; ücretli katmanda kullanılmıyor. Kişisel bellek prompta eklenecekse ücretli katmanı öneriyorum.
3. E (ince ayar) için ses saklamaya izin verecek ayrı bir "eğitim modu" ister misin?

## Kaynaklar
- Gemini API'de ince ayarın durumu: [aistudio.google.com/docs/model-tuning](https://aistudio.google.com/docs/model-tuning), [forum](https://discuss.ai.google.dev/t/gemini-api-fine-tuning-disabled/92763)
- İnce ayar API'lerinin karşılaştırması (2026): [developersdigest.tech](https://www.developersdigest.tech/models/fine-tuning)
- OpenAI ince ayar kapanışı: [developersdigest.tech](https://www.developersdigest.tech/blog/openai-fine-tuning-shutdown-alternatives)
- Bellek ve LoRA karşılaştırması: [Latent Personal Memory, arXiv 2606.20911](https://arxiv.org/html/2606.20911), [TAP-PER, arXiv 2606.04547](https://arxiv.org/html/2606.04547), ["Does Every User Need a Private LoRA?" arXiv 2610.02353](https://arxiv.org/pdf/2610.02353), [AlpsBench](https://arxiv.org/pdf/2603.26680)
- Cihazda LoRA: [EMNLP 2026 Industry](https://aclanthology.org/2026.emnlp-industry.88.pdf)
- Whisper kişiselleştirme ve kelime yönlendirme: [Contextual biasing, arXiv 2410.18363](https://arxiv.org/pdf/2410.18363), [LoRA Whisper (Nature 2026)](https://www.nature.com/articles/s41598-026-38201-7), [tek konuşmacı LoRA, arXiv 2610.24572](https://arxiv.org/pdf/2610.24572), [OWSM-Biasing](https://arxiv.org/pdf/2506.09448)
- Gemini Nano / ML Kit Prompt API: [Android Developers Blog](https://developer.android.com/blog/posts/ml-kit-s-prompt-api-unlock-custom-on-device-gemini-nano-experiences), [On-device inference (2026)](https://android-developers.googleblog.com/2026/07/android-on-device-inference.html)
- Gemini Embedding ve önbellek: [Embeddings](https://ai.google.dev/gemini-api/docs/embeddings), [Gemini Embedding blog](https://developers.googleblog.com/en/gemini-embedding-powering-rag-context-engineering/), [Caching](https://aistudio.google.com/docs/caching)

Not: Bazı makale kimlikleri ve sayılar ikincil özetlerden alındı. Uygulamaya geçmeden önce asıl makaleler okunmalı.
