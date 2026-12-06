package glass.core

import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** API anahtarı: toString hiçbir zaman değeri göstermez (günlüğe sızmasın, SPEC 6.11-4). */
class ApiKey(private val value: String) {
    fun reveal(): String = value
    val isBlank: Boolean get() = value.isBlank()
    override fun toString(): String = "ApiKey(***)"
    override fun equals(other: Any?): Boolean = other is ApiKey && other.value == value
    override fun hashCode(): Int = value.hashCode()
}

data class AskContext(
    val recentObjects: List<String> = emptyList(),
    val driving: DrivingLevel = DrivingLevel.L0,
    val compensation: CompensationProfile = CompensationProfile.OFF,
    /** Kartın satır sınırları (sürüşe göre değişir). */
    val maxLines: Int = 3,
    val maxChars: Int = 28,
    /** Kullanıcının kendi yazdığı kısa profil notu (kişiselleştirme; boş olabilir). */
    val profileNote: String = "",
)

data class ProviderAnswer(
    val text: String,
    val providerId: String,
    /** Sağlayıcı güven vermiyorsa null => "tahmin" etiketi (6.1). */
    val confidence: Double? = null,
    val isDemo: Boolean = false,
    val failed: Boolean = false,
    /** Sunucu yolu: "gemini" | "yerel" | "yerel (yedek)" | "bellek" | "engellendi" (kişisel sunucu). */
    val route: String? = null,
    /** Kullanıcıya gösterilecek gizlilik notu (telefon ekranı). */
    val note: String? = null,
)

interface AiProvider {
    val id: String
    /** Anahtar yoksa false; router bu sağlayıcıyı atlar. */
    val available: Boolean
    fun ask(question: String, context: AskContext): ProviderAnswer
    /** Uzun metni satır sınırına özetler; desteklemiyorsa null. */
    fun summarize(text: String, maxLines: Int, maxChars: Int): String? = null
    /** Ham tamamlama (eylem planlama için JSON). Desteklemiyorsa null. */
    fun complete(system: String, user: String): String? = null
    /** Bu sağlayıcıya özel zaman aşımı (ör. sunucu yolu yerel modele düşebilir); null ise genel ayar. */
    val timeoutMs: Long? get() = null
}

/** Anahtar yokken devreye giren yerel cevap. */
class DemoProvider : AiProvider {
    override val id = "demo"
    override val available = true
    override fun ask(question: String, context: AskContext): ProviderAnswer {
        val seen = if (context.recentObjects.isEmpty()) "Şu an bir nesne görmüyorum."
        else "Gördüklerim: ${context.recentObjects.take(3).joinToString(", ")}."
        return ProviderAnswer("$seen (demo cevabı)", id, confidence = null, isDemo = true)
    }
}

/** Karta sığdırılmış cevap. */
data class ShapedAnswer(val lines: List<String>, val answer: ProviderAnswer, val summarized: Boolean, val errors: List<ProviderErrorKind>)

/**
 * Yönlendirme (6.8): sıradaki ilk uygun sağlayıcı; hata ya da zaman aşımında sonraki.
 * - Hiç anahtarlı sağlayıcı yoksa DemoProvider ("demo cevabı").
 * - Anahtarlı sağlayıcılar vardı ama hepsi hata verdiyse güvenli özet: "Cevap alınamadı." (6.7).
 * Hata kayıtları yalnızca sağlayıcı id'si ve hata türüdür; anahtar içermez.
 */
class ProviderRouter(
    providers: List<AiProvider>,
    private val cfg: GlassConfig = GlassConfig(),
    private val fallback: AiProvider = DemoProvider(),
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** Kotası dolan (429) sağlayıcı bu zamana kadar atlanır (ücretsiz katman için model rotasyonu). */
    private val coolUntil = java.util.concurrent.ConcurrentHashMap<String, Long>()
    fun coolingDown(id: String): Boolean = (coolUntil[id] ?: 0L) > clock()
    @Volatile var providers: List<AiProvider> = providers
    val lastErrors = mutableListOf<String>()
    val lastErrorKinds = mutableListOf<ProviderErrorKind>()
    private val pool = Executors.newCachedThreadPool { r -> Thread(r, "glass-provider").apply { isDaemon = true } }

    private fun <T> withTimeout(id: String, timeoutMs: Long? = null, block: () -> T): T? {
        val f = pool.submit<T> { block() }
        return try {
            f.get(timeoutMs ?: cfg.providerTimeoutMs, TimeUnit.MILLISECONDS)
        } catch (e: TimeoutException) {
            f.cancel(true)
            lastErrors += "$id: zaman aşımı"; lastErrorKinds += ProviderErrorKind.TIMEOUT
            null
        } catch (e: Exception) {
            val cause = e.cause ?: e
            val kind = (cause as? ProviderException)?.kind
            if (kind == ProviderErrorKind.RATE_LIMIT) coolUntil[id] = clock() + cfg.rateLimitCooldownMs
            lastErrors += "$id: ${kind?.name ?: cause::class.simpleName}"
            lastErrorKinds += kind ?: ProviderErrorKind.SERVER
            null
        }
    }

    fun ask(question: String, context: AskContext): ProviderAnswer = route(question, context).second

    private fun route(question: String, context: AskContext): Pair<AiProvider?, ProviderAnswer> {
        lastErrors.clear(); lastErrorKinds.clear()
        val usable = providers.filter { it.available }
        for (p in usable) {
            if (coolingDown(p.id)) { lastErrors += "${p.id}: kota bekleniyor"; continue }
            withTimeout(p.id, p.timeoutMs) { p.ask(question, context) }?.let { return p to it }
        }
        if (usable.isEmpty()) return null to fallback.ask(question, context)
        val reason = lastErrorKinds.firstOrNull()?.userText ?: ""
        return null to ProviderAnswer("Cevap alınamadı. $reason".trim(), "hata", failed = true)
    }

    /**
     * Cevabı karta sığdırır: (1) satırlar zaten sığıyorsa aynen, (2) kelime kaydırmayla kesilmeden sığıyorsa
     * kaydırılmış hali, (3) değilse aynı sağlayıcıdan bir kez özet istenir, (4) yine sığmazsa "…" ile kesilir.
     */
    fun askForCard(question: String, context: AskContext): ShapedAnswer {
        val (provider, ans) = route(question, context)
        val errors = lastErrorKinds.toList()
        val max = context.maxLines; val chars = context.maxChars
        fit(ans.text, max, chars)?.let { return ShapedAnswer(it, ans, false, errors) }
        if (provider != null) {
            val summary = withTimeout(provider.id) { provider.summarize(ans.text, max, chars) }
            summary?.let { s -> fit(s, max, chars)?.let { return ShapedAnswer(it, ans, true, errors) } }
        }
        return ShapedAnswer(CardFormatter.wrap(ans.text.replace('\n', ' '), max, chars), ans, false, errors)
    }

    companion object {
        /** Metin kesilmeden sığıyorsa satırlar, değilse null. */
        fun fit(text: String, maxLines: Int, maxChars: Int): List<String>? {
            val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.isEmpty()) return null
            if (lines.size <= maxLines && lines.all { it.length <= maxChars }) return lines
            val wrapped = CardFormatter.wrap(lines.joinToString(" "), Int.MAX_VALUE, maxChars)
            return if (wrapped.size <= maxLines && wrapped.none { it.endsWith("…") }) wrapped else null
        }
    }
}
