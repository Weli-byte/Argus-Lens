package glass.core

/** SPEC 6.8: aynı 20 soruyu her sağlayıcıya sorup gecikme ve cevabı yan yana gösteren karşılaştırma. */
object ProviderBench {
    val QUESTIONS = listOf(
        "Türkiye'nin başkenti neresidir?", "Kettle nasıl temizlenir?", "Çay kaç dakika demlenir?",
        "Bir fincan kaç mililitredir?", "Yarın yağmur yağarsa ne giymeliyim?", "Hocaya kısa bir teşekkür mesajı yaz.",
        "Toplantıda not almak için üç ipucu ver.", "Dur levhası ne anlama gelir?", "Bisiklet kaskı neden önemlidir?",
        "Bir yumurta kaç dakikada haşlanır?", "Kırmızı ışıkta yaya ne yapmalı?", "Süt bozulduğu nasıl anlaşılır?",
        "En yakın eczaneyi nasıl bulurum?", "Bir saat kaç saniyedir?", "Kediler çikolata yiyebilir mi?",
        "Laptop ekranı nasıl temizlenir?", "İstanbul ile Ankara arası kaç km?", "Kahve mi çay mı daha çok kafein içerir?",
        "Anahtarımı kaybetmemek için ne yapabilirim?", "Bugün kendimi yorgun hissediyorum, ne önerirsin?",
    )

    data class Row(val providerId: String, val question: String, val ms: Long, val lines: List<String>, val error: ProviderErrorKind?)

    /** Her soru için her sağlayıcı ayrı ayrı (yedeğe düşmeden) ölçülür. Engelleyen çağrı: arka planda çalıştırın. */
    fun run(
        providers: List<AiProvider>,
        cfg: GlassConfig = GlassConfig(),
        questions: List<String> = QUESTIONS,
        clock: () -> Long = System::currentTimeMillis,
        onRow: (Row) -> Unit = {},
    ): List<Row> {
        val rows = mutableListOf<Row>()
        for (p in providers.filter { it.available }) {
            val router = ProviderRouter(listOf(p), cfg)
            for (q in questions) {
                val t0 = clock()
                val s = router.askForCard(q, AskContext())
                val row = Row(p.id, q, clock() - t0, s.lines, s.errors.firstOrNull())
                rows += row
                onRow(row)
            }
        }
        return rows
    }
}
