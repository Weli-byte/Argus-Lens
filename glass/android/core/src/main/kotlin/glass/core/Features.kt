package glass.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

private val TR = Locale.forLanguageTag("tr")

// =====================================================================
// 6.9 Eylemler ve kart-eylem eşitliği
// =====================================================================

/** Sonuçlu eylemler. Kart yalnızca `toCard()` ile üretilir; böylece kart ile eylem aynı veriden gelir. */
sealed class Action {
    abstract val kind: String
    abstract fun toCard(): ActionCard

    data class DraftEmail(val to: String, val subject: String, val body: String, val attachmentName: String? = null) : Action() {
        override val kind = "mail_taslagi"
        override fun toCard() = ActionCard("Mail taslağı", listOf("Kime: $to", "Konu: $subject", "Ek: ${attachmentName ?: "yok"}"))
    }

    data class CalendarEvent(val title: String, val start: String, val end: String, val location: String? = null) : Action() {
        override val kind = "takvim"
        override fun toCard() = ActionCard("Takvim etkinliği", listOf(title, "$start – $end", "Yer: ${location ?: "yok"}"))
    }

    /** Rızalı mod (6.7): yanındakilerin sesinin de işleneceği dinleme; yalnızca pinch ile açılır. */
    data object EnableListening : Action() {
        override val kind = "rizali_mod"
        override fun toCard() = ActionCard(
            "Yapay zekâ yardımcı açık",
            listOf("Yanınızdakilerin sesi de", "işlenecek. Onay: pinch", "Ret: çift pinch"),
        )
    }

    data class Note(val text: String) : Action() {
        override val kind = "not"
        override fun toCard() = GlassConfig().let { ActionCard("Not", CardFormatter.wrap(text, it.maxCardLines, it.maxLineChars)) }
    }
}

/** Dışarıdan kurulamaz (internal constructor): kart yalnızca bir `Action` üzerinden doğar. */
class ActionCard internal constructor(val title: String, val lines: List<String>) {
    val summary: String get() = (listOf(title) + lines).joinToString(" | ")
}

/** Eylemin dış etkisini yapan taraf (Android'de Intent). Yalnızca ConsentManager çağırır. */
fun interface ActionExecutor {
    fun execute(action: Action)
}

// =====================================================================
// Denetim kaydı
// =====================================================================

@Serializable
enum class AuditKind { ATTENTION, BLOCKED, CONSENT, DRIVING, SHOWN }

@Serializable
data class AuditEntry(
    val timeMs: Long,
    val kind: AuditKind,
    val summary: String,
    val decision: String,
    val how: String? = null,
    val actionType: String? = null,
    /** Sayısal değer (ör. SHOWN için ekranın açık kaldığı ms). */
    val value: Long? = null,
)

interface AuditLog {
    fun add(entry: AuditEntry)
    fun all(): List<AuditEntry>
}

class InMemoryAuditLog : AuditLog {
    private val items = mutableListOf<AuditEntry>()
    @Synchronized override fun add(entry: AuditEntry) { items += entry }
    @Synchronized override fun all(): List<AuditEntry> = items.toList()
}

// =====================================================================
// 6.4 Pinch-to-Consent
// =====================================================================

enum class ConsentDecision { APPROVED, REJECTED, TIMEOUT }
enum class ConsentHow { PINCH, DOUBLE_PINCH, TIMEOUT, DISCONNECT, DRIVING, SUPERSEDED }

data class ConsentOutcome(val id: String, val action: Action, val decision: ConsentDecision, val how: ConsentHow)

/**
 * Sonuçlu eylemi çalıştıran TEK yol. `executor` yalnızca burada, yalnızca APPROVED kararında
 * ve her id için en fazla bir kez çağrılır.
 */
class ConsentManager(
    private val executor: ActionExecutor,
    private val audit: AuditLog,
    private val cfg: GlassConfig = GlassConfig(),
) {
    private data class Pending(val id: String, val action: Action, val deadlineMs: Long)

    private var pending: Pending? = null
    private val finished = mutableSetOf<String>()
    private var seq = 0
    val pendingId: String? get() = pending?.id

    /** Onay kartı ister. Sürüş ekrana izin vermiyorsa kart çıkmaz, eylem otomatik reddedilir (null). */
    fun request(action: Action, driving: DrivingLevel, nowMs: Long): ConsentMsg? {
        val id = "c${++seq}-$nowMs"
        if (!driving.screenAllowed) {
            finish(Pending(id, action, nowMs), ConsentDecision.REJECTED, ConsentHow.DRIVING, nowMs)
            return null
        }
        pending?.let { finish(it, ConsentDecision.REJECTED, ConsentHow.SUPERSEDED, nowMs) }
        pending = Pending(id, action, nowMs + cfg.consentTimeoutS * 1000L)
        val card = action.toCard()
        return ConsentMsg(id, card.title, card.lines, cfg.consentTimeoutS)
    }

    fun onInput(gesture: Gesture, nowMs: Long): ConsentOutcome? {
        tick(nowMs)?.let { return it }
        val p = pending ?: return null
        return when (gesture) {
            Gesture.PINCH -> finish(p, ConsentDecision.APPROVED, ConsentHow.PINCH, nowMs)
            Gesture.DOUBLE_PINCH -> finish(p, ConsentDecision.REJECTED, ConsentHow.DOUBLE_PINCH, nowMs)
        }
    }

    fun tick(nowMs: Long): ConsentOutcome? {
        val p = pending ?: return null
        return if (nowMs >= p.deadlineMs) finish(p, ConsentDecision.TIMEOUT, ConsentHow.TIMEOUT, nowMs) else null
    }

    fun onDisconnect(nowMs: Long): ConsentOutcome? =
        pending?.let { finish(it, ConsentDecision.REJECTED, ConsentHow.DISCONNECT, nowMs) }

    private fun finish(p: Pending, decision: ConsentDecision, how: ConsentHow, nowMs: Long): ConsentOutcome? {
        if (pending?.id == p.id) pending = null
        if (!finished.add(p.id)) return null // aynı id ikinci kez sonuçlanamaz
        audit.add(
            AuditEntry(nowMs, AuditKind.CONSENT, p.action.toCard().summary, decision.name, how.name, p.action.kind)
        )
        if (decision == ConsentDecision.APPROVED) executor.execute(p.action)
        return ConsentOutcome(p.id, p.action, decision, how)
    }
}

// =====================================================================
// 6.5 Telafi ve uzamsal ses
// =====================================================================

@Serializable
enum class CompensationProfile {
    @SerialName("off") OFF,
    @SerialName("tunnel") TUNNEL,
    @SerialName("lowcontrast") LOWCONTRAST,
}

data class Compensated(val visible: List<Judged>, val earcons: List<EarconMsg>)

class Compensation(private val cfg: GlassConfig = GlassConfig()) {
    private val lastEarcon = mutableMapOf<String, Long>()

    companion object {
        fun pan(xCenter: Double): Double = max(-1.0, min(1.0, (xCenter - 0.5) * 2))
        fun centerX(box: List<Double>): Double = box[0] + box[2] / 2
        fun area(box: List<Double>): Double = box[2] * box[3]
    }

    /** OFF ve LOWCONTRAST kutuları değiştirmez (lowcontrast yalnızca çizim stilidir). */
    fun apply(profile: CompensationProfile, judged: List<Judged>, nowMs: Long): Compensated {
        if (profile != CompensationProfile.TUNNEL) return Compensated(judged, emptyList())
        val visible = mutableListOf<Judged>()
        val earcons = mutableListOf<EarconMsg>()
        for (j in judged) {
            val x = centerX(j.box)
            if (x >= cfg.tunnelCenterMin && x <= cfg.tunnelCenterMax) { visible += j; continue }
            val key = (j.name ?: "?") + if (x < 0.5) "-sol" else "-sag"
            val last = lastEarcon[key]
            if (last != null && nowMs - last < cfg.earconCooldownMs) continue
            lastEarcon[key] = nowMs
            val a = area(j.box)
            val tone = if (a >= cfg.nearBoxArea) EarconTone.YAKLASAN else EarconTone.DIKKAT
            earcons += EarconMsg(tone, pan(x), min(1.0, a / cfg.nearBoxArea))
        }
        return Compensated(visible, earcons)
    }
}

// =====================================================================
// 6.6 Lens Belleği (kare yok: ad + yer + zaman + belki)
// =====================================================================

data class MemoryEntry(val objectName: String, val place: String, val timeMs: Long, val maybe: Boolean)

class LensMemory(private val cfg: GlassConfig = GlassConfig()) {
    private val entries = mutableListOf<MemoryEntry>()
    val size: Int get() = entries.size

    /** `place` yer bildiren hâliyle saklanır ("masada"). */
    fun record(objectName: String, place: String, timeMs: Long, maybe: Boolean) {
        entries += MemoryEntry(objectName.lowercase(TR), place, timeMs, maybe)
    }

    fun purge(nowMs: Long) { entries.removeAll { nowMs - it.timeMs >= cfg.lensMemoryTtlMs } }
    fun clearAll() = entries.clear()
    fun all(nowMs: Long): List<MemoryEntry> { purge(nowMs); return entries.toList() }

    fun lastSeen(objectName: String, nowMs: Long): MemoryEntry? {
        purge(nowMs)
        val n = objectName.lowercase(TR)
        return entries.filter { it.objectName == n }.maxByOrNull { it.timeMs }
    }

    /** Serbest metin soru: bilinen nesne adlarından soruda geçeni bulur. */
    fun answer(question: String, nowMs: Long): String {
        purge(nowMs)
        val q = question.lowercase(TR)
        val hit = entries.filter { q.contains(it.objectName) }.maxByOrNull { it.timeMs }
            ?: return "Bunu yakın zamanda görmedim."
        val place = hit.place.replaceFirstChar { it.titlecase(TR) }
        val ago = ago(nowMs - hit.timeMs)
        return "$place, $ago" + if (hit.maybe) " (belki)" else ""
    }

    private fun ago(ms: Long): String {
        val min = ms / 60_000
        return when {
            min < 1 -> "az önce"
            min < 60 -> "$min dk önce"
            else -> "${min / 60} sa önce"
        }
    }
}
