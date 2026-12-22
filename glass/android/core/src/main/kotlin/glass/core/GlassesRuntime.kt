package glass.core

/**
 * Gözlük tarafı kuralları (SPEC 5, 6.3, 6.12): web simülasyonundaki `glass.js` ile aynı davranış, Android'siz.
 * Gerçek Ray-Ban Display'de bizim kodumuz gözlükte çalışmaz; telefon ekranı çizer. Bu sınıf, telefondaki
 * `DatTransport` içinde "gözlük" rolünü oynar ve çizilecek ekranı (`Screen`) üretir.
 *
 * - L2/L3'te çizim mesajı gelirse çizmez, `blocked` döner (çift katman engelinin gözlük tarafı).
 * - Aynı anda tek kart; yenisi sıraya girer, CRITICAL bilgi kartı öne geçer, onay kartı ezilmez.
 * - Bilgi kartı süresi dolunca (varsayılan 4 sn) kapanır; onay kartı geri sayım bitene kadar kalır.
 * - Ekran kapanınca ne kadar açık kaldığı `shown` ile bildirilir.
 * - Uzamsal ses ve konuşma ekrandan bağımsızdır (sürüşte de çalar).
 */
sealed class Screen {
    data object Empty : Screen()
    data class Detections(val items: List<DetectBox>, val lowContrast: Boolean) : Screen()
    data class Info(val title: String, val lines: List<String>, val critical: Boolean, val lowContrast: Boolean) : Screen()
    data class Consent(
        val id: String, val title: String, val lines: List<String>, val secondsLeft: Int,
        val focus: ConsentFocus = ConsentFocus.APPROVE,
    ) : Screen()
}

/** Onay kartında odaktaki düğme. Varsayılan Onayla: "pinch = onay" kuralı (6.4) korunur. */
enum class ConsentFocus { APPROVE, REJECT }

/** Bileklik/dokunmatik yön olayı (DAT `Nav`). */
enum class NavDir { UP, DOWN, LEFT, RIGHT }

class GlassesRuntime(
    private val clock: () -> Long,
    /** Telefona (motora) geri giden mesajlar: shown, blocked, input. */
    private val reply: (Msg) -> Unit,
    /** Ekranda gösterilecek yeni durum. */
    private val render: (Screen) -> Unit,
    /** Ses: konuşma ve uzamsal kısa ses (ekrandan bağımsız). */
    private val audio: (Msg) -> Unit = {},
) {
    private sealed class Item {
        data class Info(val msg: CardMsg) : Item()
        data class Ask(val msg: ConsentMsg) : Item()
    }

    var level: DrivingLevel = DrivingLevel.L0
        private set
    var profile: CompensationProfile = CompensationProfile.OFF
        private set
    private var current: Item? = null
    private var focus = ConsentFocus.APPROVE
    private var shownAt = 0L
    private var deadline = 0L
    private val queue = ArrayDeque<Item>()
    private var detections: List<DetectBox> = emptyList()
    private var detectionsAt: Long? = null
    var screen: Screen = Screen.Empty
        private set

    private val blockedLevel get() = !level.screenAllowed

    fun receive(msg: Msg) {
        val now = clock()
        if (msg is DrawMsg && blockedLevel) {
            val what = when (msg) { is CardMsg -> "card"; is ConsentMsg -> "consent"; else -> "detect" }
            reply(BlockedMsg(what, level))
            return
        }
        when (msg) {
            is DetectMsg -> {
                reportDetectionsHidden(now)
                detections = msg.objects.take(5)
                detectionsAt = if (detections.isEmpty()) null else now
            }
            is CardMsg -> enqueue(Item.Info(msg), now)
            is ConsentMsg -> enqueue(Item.Ask(msg), now)
            is DrivingMsg -> {
                level = msg.level
                if (blockedLevel) clearAll(now)
            }
            is CompensationMsg -> profile = msg.profile
            is SpeakMsg, is EarconMsg -> audio(msg)
            is ClearMsg -> clearAll(now)
            else -> {}
        }
        publish(now)
    }

    /** Saniyede birkaç kez çağrılır: kart süreleri ve geri sayım. */
    fun tick() {
        val now = clock()
        val c = current ?: return
        if (now >= deadline) {
            hideCurrent(now, next = true)
            publish(now)
        } else if (c is Item.Ask) {
            publish(now)
        }
    }

    /** Gözlükteki girdi (bileklik / dokunmatik / ekrandaki düğme) telefona aynen iletilir; karar telefonda verilir. */
    fun input(gesture: Gesture) = reply(InputMsg(gesture))

    /**
     * Yön olayı: onay kartında odak Onayla (sol/yukarı) ile Reddet (sağ/aşağı) arasında değişir.
     * Gerçek gözlük `Back` göndermediği için ret bileklikle bu yolla yapılır (BILEKLIK_KARAR.md).
     */
    fun nav(dir: NavDir) {
        if (current !is Item.Ask) return
        focus = if (dir == NavDir.LEFT || dir == NavDir.UP) ConsentFocus.APPROVE else ConsentFocus.REJECT
        publish(clock())
    }

    /** Seç: onay kartında odaktaki düğme; kart yoksa pinch. */
    fun select() = input(if (current is Item.Ask && focus == ConsentFocus.REJECT) Gesture.DOUBLE_PINCH else Gesture.PINCH)

    private fun isCritical(i: Item) = i is Item.Info && i.msg.importance == Importance.CRITICAL

    private fun enqueue(item: Item, now: Long) {
        val cur = current
        when {
            cur == null -> show(item, now)
            isCritical(item) && cur is Item.Info && !isCritical(cur) -> {
                queue.addFirst(cur); hideCurrent(now, next = false); show(item, now)
            }
            isCritical(item) -> queue.addFirst(item)
            else -> queue.addLast(item)
        }
    }

    private fun show(item: Item, now: Long) {
        current = item
        // Onay kartı ekranda: telefona bildir (600 ms koruması bu andan başlar; görünmeyen kart onaylanamaz).
        if (item is Item.Ask) reply(EventMsg("consent_shown", id = item.msg.id))
        focus = ConsentFocus.APPROVE
        shownAt = now
        deadline = now + when (item) {
            is Item.Info -> item.msg.durationMs.coerceAtLeast(1_000)
            is Item.Ask -> item.msg.timeoutS * 1000L
        }
    }

    private fun hideCurrent(now: Long, next: Boolean) {
        if (current != null) reply(ShownMsg(now - shownAt))
        current = null
        if (next) queue.removeFirstOrNull()?.let { show(it, now) }
    }

    private fun reportDetectionsHidden(now: Long) {
        detectionsAt?.let { reply(ShownMsg(now - it)) }
        detectionsAt = null
    }

    private fun clearAll(now: Long) {
        queue.clear()
        hideCurrent(now, next = false)
        reportDetectionsHidden(now)
        detections = emptyList()
    }

    private fun publish(now: Long) {
        val low = profile == CompensationProfile.LOWCONTRAST
        val next = when (val c = current) {
            is Item.Info -> Screen.Info(c.msg.title, c.msg.lines.take(3), isCritical(c), low)
            is Item.Ask -> {
                // Bluetooth trafiğini azaltmak için geri sayım 5 sn adımlarla, son 5 sn'de her saniye güncellenir.
                val left = ((deadline - now + 999) / 1000).toInt().coerceAtLeast(0)
                Screen.Consent(c.msg.id, c.msg.title, c.msg.lines.take(3), if (left > 5) ((left + 4) / 5) * 5 else left, focus)
            }
            null -> if (detections.isNotEmpty() && !blockedLevel) Screen.Detections(detections, low) else Screen.Empty
        }
        if (next != screen) {
            screen = next
            render(next)
        }
    }
}

/** Telefon tarafında aktarım katmanını çalışma anında değiştirmeye yarar (relay ⇄ gerçek gözlük). Motor değişmez. */
class SwitchableTransport(initial: Transport) : Transport {
    @Volatile var target: Transport = initial
        private set
    private var listener: (Msg) -> Unit = {}

    init { initial.setListener { listener(it) } }

    fun switchTo(t: Transport) {
        target = t
        t.setListener { listener(it) }
    }

    override fun send(msg: Msg) = target.send(msg)
    override fun setListener(listener: (Msg) -> Unit) { this.listener = listener }
    override val connected: Boolean get() = target.connected
}
