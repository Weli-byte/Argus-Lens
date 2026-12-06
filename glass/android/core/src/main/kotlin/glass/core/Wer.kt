package glass.core

import java.util.Locale

/** Kelime hata oranı; `glass/tools/wer.py` ile aynı normalleştirme (Türkçe küçük harf, noktalama yok). */
object Wer {
    private val TR = Locale.forLanguageTag("tr")

    fun normalize(text: String): String =
        text.lowercase(TR).replace(Regex("[^\\p{L}\\p{N}\\s']"), " ").split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")

    fun compute(reference: String, hypothesis: String): Double {
        val r = normalize(reference).split(" ").filter { it.isNotEmpty() }
        val h = normalize(hypothesis).split(" ").filter { it.isNotEmpty() }
        if (r.isEmpty()) return if (h.isEmpty()) 0.0 else 1.0
        var prev = IntArray(h.size + 1) { it }
        for (i in 1..r.size) {
            val cur = IntArray(h.size + 1)
            cur[0] = i
            for (j in 1..h.size) {
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (r[i - 1] == h[j - 1]) 0 else 1)
            }
            prev = cur
        }
        return prev[h.size].toDouble() / r.size
    }

    /** 20 cümlelik WER test seti (`glass/shared/wer_sentences_tr.txt` ile aynı). */
    val SENTENCES = listOf(
        "Anahtarımı en son nerede gördüm", "Masadaki fincanın içinde ne var", "Bugün hava nasıl olacak",
        "Hocaya proje planını gönder", "Yarın saat üçte toplantı ekle", "Bu ilacın adı ne yazıyor",
        "Önümdeki tabelada ne yazıyor", "Karşıdaki otobüs kaç numara", "Süt almayı unutma diye not al",
        "Çaydanlığı ocakta bıraktım mı", "Şu an hangi sokaktayım", "İstanbul'a kaç kilometre kaldı",
        "Bu ürünün son kullanma tarihi ne", "Gözlüğümün şarjı yüzde kaç", "Toplantıdaki kişinin adı neydi",
        "Kırmızı ışık yanıyor mu", "Ödevimi teslim etmem gereken gün hangisi", "Buzdolabında yumurta kaldı mı",
        "Bu yemeğin içinde fıstık var mı", "Annemi ara ve geç kalacağımı söyle",
    )
}
