package glass.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Sprint 8: pilot ölçümleri (SPEC Sprint 8-1). Anonimdir: yalnızca sayılar ve süreler tutulur;
 * kart metni, kişi, e-posta, nesne adı, zaman damgası, cihaz kimliği yoktur. Dosyaya yazma uygulamanın işidir
 * (yerel dosya); çekirdek yalnızca özeti üretir.
 */
class PilotMetrics {
    private val samples = mutableMapOf<String, MutableList<Long>>()

    /** `kind`: "lens" (fotoğraf -> kutular), "soru" (soru -> kart) gibi sabit bir ad. */
    @Synchronized fun recordLatency(kind: String, ms: Long) {
        if (ms >= 0) samples.getOrPut(kind) { mutableListOf() } += ms
    }

    @Synchronized fun summary(audit: List<AuditEntry>, sessionMs: Long): PilotSummary {
        val shown = audit.filter { it.kind == AuditKind.SHOWN }
        val screenOnMs = shown.sumOf { it.value ?: 0L }
        val hours = sessionMs / 3_600_000.0
        val consents = audit.filter { it.kind == AuditKind.CONSENT }
        // Karar süresi: kartın gözlükte görünmesinden kullanıcının pinch / çift pinch kararına kadar
        val decided = consents.filter { it.how == ConsentHow.PINCH.name || it.how == ConsentHow.DOUBLE_PINCH.name }
            .mapNotNull { it.value }
        return PilotSummary(
            sessionMin = sessionMs / 60_000.0,
            screenOnMs = screenOnMs,
            screenOnCount = shown.size,
            screenOnSecPerHour = if (hours > 0) screenOnMs / 1000.0 / hours else 0.0,
            latency = samples.mapValues { (_, v) -> LatencyStats(v.size, percentile(v, 50), percentile(v, 95)) },
            consent = ConsentStats(
                n = consents.size,
                approved = consents.count { it.decision == ConsentDecision.APPROVED.name },
                rejected = consents.count { it.decision == ConsentDecision.REJECTED.name },
                timeout = consents.count { it.decision == ConsentDecision.TIMEOUT.name },
                decisionP50Ms = percentile(decided, 50),
                decisionP95Ms = percentile(decided, 95),
            ),
            blocked = audit.count { it.kind == AuditKind.BLOCKED },
            deferred = audit.count { it.kind == AuditKind.ATTENTION && it.decision == Decision.DEFER.name },
        )
    }

    fun toJson(s: PilotSummary): String = json.encodeToString(PilotSummary.serializer(), s)

    companion object {
        private val json = Json { prettyPrint = true; encodeDefaults = true }

        /** En yakın sıra yöntemi: sıralı listede ceil(p/100 * n). sıradaki öğe. */
        fun percentile(values: List<Long>, p: Int): Long? {
            if (values.isEmpty()) return null
            val sorted = values.sorted()
            val rank = kotlin.math.ceil(p / 100.0 * sorted.size).toInt().coerceIn(1, sorted.size)
            return sorted[rank - 1]
        }
    }
}

@Serializable
data class LatencyStats(val n: Int, val p50: Long?, val p95: Long?)

@Serializable
data class ConsentStats(
    val n: Int,
    val approved: Int,
    val rejected: Int,
    val timeout: Int,
    val decisionP50Ms: Long?,
    val decisionP95Ms: Long?,
)

@Serializable
data class PilotSummary(
    val schema: Int = 1,
    val sessionMin: Double,
    val screenOnMs: Long,
    val screenOnCount: Int,
    val screenOnSecPerHour: Double,
    val latency: Map<String, LatencyStats>,
    val consent: ConsentStats,
    val blocked: Int,
    val deferred: Int,
)
