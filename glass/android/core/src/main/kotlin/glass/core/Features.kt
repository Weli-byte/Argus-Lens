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

    /**
     * E-posta TASLAĞI: gönderilmez; telefonda e-posta uygulamasının taslak penceresi açılır, son "Gönder"i kullanıcı basar.
     * Android Intent dosya ekleyemediği için ek varsa kartta "(elle ekle)" yazar: kart, eylemin yapacağını birebir söyler.
     */
    data class DraftEmail(val to: String, val subject: String, val body: String, val attachmentName: String? = null) : Action() {
        override val kind = "mail_taslagi"
        override fun toCard() = ActionCard(
            "Mail taslağı",
            listOf("Kime: $to", "Konu: $subject", "Ek: " + (attachmentName?.let { "$it (elle ekle)" } ?: "yok")),
        )
    }

    /** Takvim etkinliği: davet gönderilmez; takvim uygulamasının ekleme ekranı dolu açılır. Zamanlar ISO (2026-12-07T15:00). */
    data class CalendarEvent(val title: String, val start: String, val end: String, val location: String? = null) : Action() {
        override val kind = "takvim"
        override fun toCard() = ActionCard("Takvim etkinliği", listOf(title, TimeText.range(start, end), "Yer: ${location ?: "yok"}"))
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

/** Eylemin dış etkisini yapan taraf (Android'de Intent; testte sahte). Yalnızca `ActionExecutor.run` çağırır. */
fun interface Platform {
    fun perform(action: Action)
}

/**
 * Sonuçlu eylemi çalıştıran TEK fonksiyon (SPEC 6.9): `run`. Onay sonucu onaylı değilse, başka bir eyleme aitse ya da
 * daha önce kullanıldıysa hiçbir dış etki olmaz. `ConsentOutcome` yalnızca `ConsentManager` tarafından üretilebilir.
 */
class ActionExecutor(private val platform: Platform) {
    private val used = mutableSetOf<String>()

    fun run(action: Action, consent: ConsentOutcome): Boolean {
        if (consent.decision != ConsentDecision.APPROVED) return false
        if (consent.action !== action) return false
        if (!used.add(consent.id)) return false
        platform.perform(action)
        return true
    }
}

/** ISO yerel zaman metni -> kartta kısa gösterim ("07.12 15:00 – 16:00"). Okunamazsa olduğu gibi. */
object TimeText {
    private val day = java.time.format.DateTimeFormatter.ofPattern("dd.MM HH:mm")
    private val hm = java.time.format.DateTimeFormatter.ofPattern("HH:mm")

    fun parse(s: String): java.time.LocalDateTime? = try { java.time.LocalDateTime.parse(s.trim()) } catch (e: Exception) { null }

    fun range(start: String, end: String): String {
        val a = parse(start); val b = parse(end)
        if (a == null || b == null) return "$start – $end"
        return a.format(day) + " – " + if (a.toLocalDate().isEqual(b.toLocalDate())) b.format(hm) else b.format(day)
    }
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

/** Yalnızca ConsentManager üretir (internal constructor): onay sonucu dışarıdan uydurulamaz. */
class ConsentOutcome internal constructor(val id: String, val action: Action, val decision: ConsentDecision, val how: ConsentHow)

/**
 * Onay akışı: kart -> pinch / çift pinch / süre / bağlantı kopması / sürüş -> AuditEntry -> ActionExecutor.run.
 * Her id en fazla bir kez sonuçlanır.
 */
class ConsentManager(
    platform: Platform,
    private val audit: AuditLog,
    private val cfg: GlassConfig = GlassConfig(),
) {
    private val executor = ActionExecutor(platform)
    /** `shownAtMs`: gözlük kartı gösterdiğini bildirdiği an (null = henüz görünmedi). */
    private data class Pending(val id: String, val action: Action, val deadlineMs: Long, val shownAtMs: Long? = null)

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
            // Kazara pinch koruması: kart gözlükte görünmeden ya da göründükten sonraki ilk `consentPinchGuardMs`
            // içinde gelen pinch yok sayılır (kart açık kalır). Görülmemiş bir eylem asla onaylanmaz.
            Gesture.PINCH -> if (p.shownAtMs == null || nowMs - p.shownAtMs < cfg.consentPinchGuardMs) null
                else finish(p, ConsentDecision.APPROVED, ConsentHow.PINCH, nowMs)
            Gesture.DOUBLE_PINCH -> finish(p, ConsentDecision.REJECTED, ConsentHow.DOUBLE_PINCH, nowMs)
        }
    }

    /** Gözlük onay kartını gösterdi (`consent_shown`). Yalnızca bekleyen kartın kimliği sayılır; ilk bildirim geçerlidir. */
    fun onShown(id: String, nowMs: Long) {
        val p = pending ?: return
        if (p.id == id && p.shownAtMs == null) pending = p.copy(shownAtMs = nowMs)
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
            AuditEntry(
                nowMs, AuditKind.CONSENT, p.action.toCard().summary, decision.name, how.name, p.action.kind,
                // Pilot ölçümü: kart gözlükte göründükten karara kadar geçen ms (görünmediyse yok)
                value = p.shownAtMs?.let { nowMs - it },
            )
        )
        val outcome = ConsentOutcome(p.id, p.action, decision, how)
        executor.run(p.action, outcome)
        return outcome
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
            // Yakın (büyük kutu) nesnede tekrar sıklığı artar: tek mesajda 2-3 kısa darbe.
            // Ayrı mesaj gönderilmez, yani "aynı nesneye 3 sn'de bir uyarı" kuralı korunur.
            val pulses = when {
                a >= cfg.nearBoxArea -> 3
                a >= cfg.nearBoxArea / 2 -> 2
                else -> 1
            }
            earcons += EarconMsg(tone, pan(x), min(1.0, a / cfg.nearBoxArea), pulses)
        }
        return Compensated(visible, earcons)
    }
}

// =====================================================================
// 6.6 Lens Belleği (kare yok: ad + yer + zaman + belki)
// =====================================================================

data class MemoryEntry(val objectName: String, val place: String, val timeMs: Long, val maybe: Boolean)

/**
 * Lens Belleği (SPEC 6.6): kare yok; yalnızca nesne adı + yer + zaman + "belki". Telefonda kalır (`store` = Room),
 * sunucuya gönderilmez. Süre (TTL) dolan kayıtlar silinir.
 */
class LensMemory(private val cfg: GlassConfig = GlassConfig(), private val store: LensMemoryStore? = null) {
    private val entries = mutableListOf<MemoryEntry>()
    val size: Int get() = entries.size
    /** Kullanıcı ayarı; varsayılan 24 saat. */
    var ttlMs: Long = cfg.lensMemoryTtlMs

    init {
        store?.loadAll()?.let { entries.addAll(it) }
    }

    /** `place` yer bildiren hâliyle saklanır ("masada"). Aynı nesne aynı yerde 60 sn içinde tekrar yazılmaz. */
    fun record(objectName: String, place: String, timeMs: Long, maybe: Boolean) {
        val name = objectName.lowercase(TR)
        if (!PlaceInference.rememberable(name)) return
        val recent = entries.lastOrNull { it.objectName == name && it.place == place }
        if (recent != null && timeMs - recent.timeMs < 60_000 && recent.maybe == maybe) return
        val e = MemoryEntry(name, place, timeMs, maybe)
        entries += e
        store?.insert(e)
    }

    fun purge(nowMs: Long) {
        val cutoff = nowMs - ttlMs
        if (entries.removeAll { it.timeMs <= cutoff }) store?.deleteOlderThan(cutoff + 1)
    }

    fun clearAll() { entries.clear(); store?.clear() }
    fun all(nowMs: Long): List<MemoryEntry> { purge(nowMs); return entries.toList() }

    fun lastSeen(objectName: String, nowMs: Long): MemoryEntry? {
        purge(nowMs)
        val n = objectName.lowercase(TR)
        return entries.filter { it.objectName == n }.maxByOrNull { it.timeMs }
    }

    /** "nerede / gördüm / bıraktım / koydum" içeren sorular. */
    fun isWhereQuestion(question: String): Boolean =
        Regex("nerede|nerde|nereye|gördüm|bıraktım|koydum|unuttum").containsMatchIn(question.lowercase(TR))

    private fun matches(question: String, name: String): Boolean {
        if (question.contains(name)) return true
        val qWords = question.split(Regex("[^\\p{L}]+")).filter { it.length >= 4 }
        return name.split(" ").filter { it.length >= 4 }.any { w -> qWords.any { it.startsWith(w.take(5)) } }
    }

    /** Soruda geçen nesnenin son görüldüğü yer; bulunamazsa null. */
    fun find(question: String, nowMs: Long): MemoryEntry? {
        purge(nowMs)
        val q = question.lowercase(TR)
        return entries.filter { matches(q, it.objectName) }.maxByOrNull { it.timeMs }
    }

    fun answer(question: String, nowMs: Long): String {
        val hit = find(question, nowMs) ?: return "Bunu yakın zamanda görmedim."
        return format(hit, nowMs)
    }

    fun format(hit: MemoryEntry, nowMs: Long): String {
        val place = hit.place.replaceFirstChar { it.titlecase(TR) }
        return "$place, ${ago(nowMs - hit.timeMs)}" + if (hit.maybe) " (belki)" else ""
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
