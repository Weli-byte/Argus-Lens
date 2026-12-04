package glass.core

import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** API anahtarı: toString hiçbir zaman değeri göstermez (günlüğe sızmasın, SPEC 6.11-4). */
class ApiKey(private val value: String) {
    fun reveal(): String = value
    val isBlank: Boolean get() = value.isBlank()
    override fun toString(): String = "ApiKey(***)"
}

data class AskContext(
    val recentObjects: List<String> = emptyList(),
    val driving: DrivingLevel = DrivingLevel.L0,
    val compensation: CompensationProfile = CompensationProfile.OFF,
)

data class ProviderAnswer(
    val text: String,
    val providerId: String,
    /** Sağlayıcı güven vermiyorsa null => "tahmin" etiketi (6.1). */
    val confidence: Double? = null,
    val isDemo: Boolean = false,
)

interface AiProvider {
    val id: String
    /** Anahtar yoksa false; router bu sağlayıcıyı atlar. */
    val available: Boolean
    fun ask(question: String, context: AskContext): ProviderAnswer
}

/** Anahtar yokken devreye giren yerel cevap. Gerçek HTTP sağlayıcıları Sprint 2'de. */
class DemoProvider : AiProvider {
    override val id = "demo"
    override val available = true
    override fun ask(question: String, context: AskContext): ProviderAnswer {
        val seen = if (context.recentObjects.isEmpty()) "Şu an bir nesne görmüyorum."
        else "Gördüklerim: ${context.recentObjects.take(3).joinToString(", ")}."
        return ProviderAnswer("$seen (demo cevabı)", id, confidence = null, isDemo = true)
    }
}

/**
 * Yönlendirme: sıradaki ilk uygun sağlayıcı; hata ya da zaman aşımında sonraki; en sonda DemoProvider.
 * Hata metinleri anahtar içermez (yalnızca sağlayıcı id'si ve hata sınıfı tutulur).
 */
class ProviderRouter(
    private val providers: List<AiProvider>,
    private val cfg: GlassConfig = GlassConfig(),
    private val fallback: AiProvider = DemoProvider(),
) {
    val lastErrors = mutableListOf<String>()
    private val pool = Executors.newCachedThreadPool { r -> Thread(r, "glass-provider").apply { isDaemon = true } }

    fun ask(question: String, context: AskContext): ProviderAnswer {
        lastErrors.clear()
        for (p in providers.filter { it.available }) {
            val f = pool.submit<ProviderAnswer> { p.ask(question, context) }
            try {
                return f.get(cfg.providerTimeoutMs, TimeUnit.MILLISECONDS)
            } catch (e: TimeoutException) {
                f.cancel(true)
                lastErrors += "${p.id}: zaman aşımı"
            } catch (e: Exception) {
                lastErrors += "${p.id}: ${(e.cause ?: e)::class.simpleName}"
            }
        }
        return fallback.ask(question, context)
    }
}
