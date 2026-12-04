package glass.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.math.floor

private const val EPS = 1e-9
private val TR_LOCALE = java.util.Locale.forLanguageTag("tr")

@Serializable
enum class Importance { LOW, NORMAL, HIGH, CRITICAL }

// =====================================================================
// 6.1 Glass Box
// =====================================================================

data class Candidate(val name: String, val conf: Double)

/** Ham tespit: bir kutu ve o kutu için bir ya da birkaç ad adayı. */
data class RawDetection(val box: List<Double>, val candidates: List<Candidate>)

data class Judged(val box: List<Double>, val name: String?, val conf: Double, val certain: Boolean) {
    fun toDetectBox(): DetectBox = DetectBox(
        label = if (certain && name != null) "${name.replaceFirstChar { it.titlecase(TR_LOCALE) }} ${GlassBox.percent(conf)}%" else GlassBox.UNSURE,
        box = box,
        conf = conf,
        dashed = !certain,
    )
}

object GlassBox {
    const val UNSURE = "Emin değilim"
    const val GUESS_TAG = "tahmin"

    /**
     * Kural: en yüksek aday seçilir. conf >= eşik ve (tek aday ya da ikinciyle fark >= minGap) ise emin.
     * Emin değilse ad gösterilmez (null), asla uydurulmaz.
     */
    fun judge(det: RawDetection, cfg: GlassConfig = GlassConfig()): Judged {
        val sorted = det.candidates.sortedByDescending { it.conf }
        val best = sorted.firstOrNull() ?: return Judged(det.box, null, 0.0, certain = false)
        val second = sorted.getOrNull(1)
        val aboveThreshold = best.conf >= cfg.glassBoxThreshold - EPS
        val clearWinner = second == null || (best.conf - second.conf) >= cfg.glassBoxMinGap - EPS
        val certain = aboveThreshold && clearWinner && best.name.isNotBlank()
        return Judged(det.box, if (certain) best.name else null, best.conf, certain)
    }

    /** Bir kare: her kutuyu yargıla, en fazla `maxBoxesPerFrame` kutu tut (en yüksek güvenliler). */
    fun frame(dets: List<RawDetection>, cfg: GlassConfig = GlassConfig()): List<Judged> =
        dets.map { judge(it, cfg) }.sortedByDescending { it.conf }.take(cfg.maxBoxesPerFrame)

    /** Gösterilen yüzde: aşağı yuvarlanır ve en fazla 99 (fazla iddialı "100%" gösterilmez). */
    fun percent(conf: Double): Int = minOf(99, floor(conf * 100 + EPS).toInt())

    /** Sağlayıcı cevabı güven taşımıyorsa "tahmin" etiketi. */
    fun answerTag(confidence: Double?): String? = if (confidence == null) GUESS_TAG else null
}

// =====================================================================
// 6.3 Sürüş politikası
// =====================================================================

@Serializable
enum class DrivingLevel(val screenAllowed: Boolean) {
    @SerialName("L0") L0(true),
    @SerialName("L1") L1(true),
    @SerialName("L2") L2(false),
    @SerialName("L3") L3(false),
}

/** Sensör değerleri; bilinmeyen değer null. */
data class SensorSnapshot(val speedKmh: Double? = null, val inVehicle: Boolean? = null, val inMeeting: Boolean? = null)

object DrivingPolicy {
    /**
     * Belirsizlikte daha kısıtlı seviye: inVehicle null => araçta say; hız null => o koldaki üst seviye.
     */
    fun level(s: SensorSnapshot, cfg: GlassConfig = GlassConfig()): DrivingLevel {
        val inVehicle = s.inVehicle ?: true
        val speed = s.speedKmh
        return if (inVehicle) {
            if (speed == null || speed >= cfg.fastVehicleSpeedKmh) DrivingLevel.L3 else DrivingLevel.L2
        } else {
            if (speed == null || speed >= cfg.walkingSpeedKmh) DrivingLevel.L1 else DrivingLevel.L0
        }
    }
}

/** Histerezis: yükselme anında, düşme ancak ham seviye `drivingDowngradeHoldMs` boyunca düşük kalırsa. */
class DrivingLevelTracker(private val cfg: GlassConfig = GlassConfig(), initial: DrivingLevel = DrivingLevel.L0) {
    var current: DrivingLevel = initial
        private set
    private var lowerSinceMs: Long? = null

    fun update(raw: DrivingLevel, nowMs: Long): DrivingLevel {
        when {
            raw > current -> { current = raw; lowerSinceMs = null }
            raw == current -> lowerSinceMs = null
            else -> {
                val since = lowerSinceMs ?: nowMs.also { lowerSinceMs = it }
                if (nowMs - since >= cfg.drivingDowngradeHoldMs) { current = raw; lowerSinceMs = null }
            }
        }
        return current
    }
}

// =====================================================================
// 6.2 Dikkat Bütçesi
// =====================================================================

/** Kısıtlılık sırası: SHOW < AUDIO_ONLY < DEFER. */
enum class Decision { SHOW, AUDIO_ONLY, DEFER }

data class AttentionContext(
    val driving: DrivingLevel,
    val inMeeting: Boolean,
    val hourOfDay: Int,
    val nowMs: Long,
)

data class AttentionResult(val decision: Decision, val reasons: List<String>)

data class DeferredItem(val title: String, val importance: Importance, val atMs: Long)

class AttentionBudget(private val cfg: GlassConfig = GlassConfig()) {
    private val screenOns = ArrayDeque<Long>()
    private val deferred = mutableListOf<DeferredItem>()
    val deferredCount: Int get() = deferred.size

    fun isNight(hour: Int): Boolean =
        if (cfg.nightStartHour > cfg.nightEndHour) hour >= cfg.nightStartHour || hour < cfg.nightEndHour
        else hour in cfg.nightStartHour until cfg.nightEndHour

    private fun screenOnsLastHour(nowMs: Long): Int {
        while (screenOns.isNotEmpty() && nowMs - screenOns.first() >= 3_600_000) screenOns.removeFirst()
        return screenOns.size
    }

    /** Kararı verir; SHOW ise ekran açılışını bütçeden düşer; DEFER ise kuyruğa ekler. */
    fun decide(title: String, importance: Importance, ctx: AttentionContext): AttentionResult {
        val r = evaluate(importance, ctx)
        when (r.decision) {
            Decision.SHOW -> screenOns.addLast(ctx.nowMs)
            Decision.DEFER -> deferred += DeferredItem(title, importance, ctx.nowMs)
            Decision.AUDIO_ONLY -> {}
        }
        return r
    }

    /** Yan etkisiz değerlendirme. Her kural bir alt sınır koyar; en kısıtlı olan kazanır. */
    fun evaluate(importance: Importance, ctx: AttentionContext): AttentionResult {
        var d = Decision.SHOW
        val reasons = mutableListOf<String>()
        fun atLeast(x: Decision, why: String) {
            if (x > d) d = x
            if (x != Decision.SHOW) reasons += why
        }
        // Sürüş
        when (ctx.driving) {
            DrivingLevel.L3 -> atLeast(if (importance == Importance.CRITICAL) Decision.AUDIO_ONLY else Decision.DEFER, "sürüş L3")
            DrivingLevel.L2 -> atLeast(if (importance >= cfg.l2MinAudioImportance) Decision.AUDIO_ONLY else Decision.DEFER, "sürüş L2")
            else -> {}
        }
        // Toplantı
        if (ctx.inMeeting) {
            atLeast(if (importance >= Importance.HIGH) Decision.AUDIO_ONLY else Decision.DEFER, "toplantı")
        }
        // Gece
        if (isNight(ctx.hourOfDay) && importance <= Importance.NORMAL) atLeast(Decision.DEFER, "gece saati")
        // Bütçe: yalnızca hâlâ ekran açılacaksa sayılır
        if (d == Decision.SHOW && importance <= Importance.NORMAL &&
            screenOnsLastHour(ctx.nowMs) >= cfg.maxScreenOnsPerHour
        ) atLeast(Decision.DEFER, "saatlik ekran bütçesi doldu")
        // CRITICAL her zaman iletilir (sürüşün izin verdiği kanaldan)
        if (importance == Importance.CRITICAL && d == Decision.DEFER) d = Decision.AUDIO_ONLY
        return AttentionResult(d, reasons)
    }

    /**
     * Ertelenenleri tek özet kartına çevirir (en fazla `deferSummaryMaxItems` satır) ve kuyruğu boşaltır.
     * Bağlam hâlâ ekrana izin vermiyorsa null döner, kuyruk korunur.
     */
    fun flushSummary(ctx: AttentionContext): CardMsg? {
        if (deferred.isEmpty() || evaluate(Importance.NORMAL, ctx).decision != Decision.SHOW) return null
        val items = deferred.sortedByDescending { it.importance }
        val max = cfg.deferSummaryMaxItems
        val lines = if (items.size <= max) items.map { it.title }
        else items.take(max - 1).map { it.title } + "+${items.size - (max - 1)} bildirim daha"
        deferred.clear()
        screenOns.addLast(ctx.nowMs)
        return CardFormatter.card("Özet", lines, Importance.NORMAL, ctx.driving, cfg)
    }
}

// =====================================================================
// 6.12 Kart biçimi
// =====================================================================

object CardFormatter {
    fun clip(text: String, max: Int): String =
        if (text.length <= max) text else text.take(max - 1).trimEnd() + "…"

    /** Metni kelime sınırından satırlara böler; satır ve karakter sınırını uygular. */
    fun wrap(text: String, maxLines: Int, maxChars: Int): List<String> {
        val words = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val lines = mutableListOf<String>()
        var cur = ""
        for (w in words) {
            val next = if (cur.isEmpty()) w else "$cur $w"
            if (next.length <= maxChars) cur = next
            else { if (cur.isNotEmpty()) lines += cur; cur = w }
        }
        if (cur.isNotEmpty()) lines += cur
        val clipped = lines.map { clip(it, maxChars) }
        if (clipped.size <= maxLines) return clipped
        val kept = clipped.take(maxLines).toMutableList()
        // Kesildiğini göster: son satır "…" ile biter ve yine sınırı aşmaz.
        kept[maxLines - 1] = clip(kept[maxLines - 1], maxChars - 1).removeSuffix("…") + "…"
        return kept
    }

    fun maxLinesFor(level: DrivingLevel, cfg: GlassConfig): Int =
        if (level == DrivingLevel.L1) cfg.walkingMaxCardLines else cfg.maxCardLines

    fun card(title: String, lines: List<String>, importance: Importance, level: DrivingLevel, cfg: GlassConfig = GlassConfig()): CardMsg =
        CardMsg(
            title = clip(title, cfg.maxLineChars),
            lines = lines.map { clip(it, cfg.maxLineChars) }.take(maxLinesFor(level, cfg)),
            importance = importance,
            durationMs = cfg.infoCardMs,
        )
}
