package glass.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** SPEC 5: telefon <-> gözlük JSON mesajları. `type` alanı ayırıcıdır. */
@Serializable
sealed class Msg

// ---------- Telefondan gözlüğe ----------

/** Çizim yapan mesajlar: sürüş L2/L3'te gönderilmez (çift katman engelinin telefon tarafı). */
sealed interface DrawMsg

@Serializable @SerialName("scene")
data class SceneMsg(val name: String, val image: String? = null) : Msg()

/** Gözlükte çizilecek tek kutu. Etiket telefonda Glass Box kuralıyla üretilmiştir. */
@Serializable
data class DetectBox(
    val label: String,
    /** [x, y, w, h], 0–1 normalleştirilmiş. */
    val box: List<Double>,
    val conf: Double,
    /** true: kesikli çerçeve ("Emin değilim"). */
    val dashed: Boolean,
)

@Serializable @SerialName("detect")
data class DetectMsg(val objects: List<DetectBox>) : Msg(), DrawMsg

@Serializable @SerialName("card")
data class CardMsg(
    val title: String,
    val lines: List<String>,
    val importance: Importance = Importance.NORMAL,
    val durationMs: Long = 4_000,
) : Msg(), DrawMsg

@Serializable @SerialName("consent")
data class ConsentMsg(
    val id: String,
    val title: String,
    val lines: List<String>,
    val timeoutS: Int,
) : Msg(), DrawMsg

@Serializable @SerialName("driving")
data class DrivingMsg(val level: DrivingLevel) : Msg()

@Serializable @SerialName("compensation")
data class CompensationMsg(val profile: CompensationProfile) : Msg()

@Serializable @SerialName("speak")
data class SpeakMsg(val text: String) : Msg()

@Serializable @SerialName("earcon")
data class EarconMsg(val tone: EarconTone, val pan: Double, val intensity: Double = 0.5, val pulses: Int = 1) : Msg()

@Serializable @SerialName("clear")
data object ClearMsg : Msg()

// ---------- Gözlükten telefona ----------

@Serializable @SerialName("hello")
data class HelloMsg(val device: String = "sim") : Msg()

@Serializable @SerialName("shown")
data class ShownMsg(val ms: Long) : Msg()

@Serializable @SerialName("input")
data class InputMsg(val gesture: Gesture) : Msg()

/**
 * S7: gözlük kamerası karesi (gözlük -> telefon). Simülatörde web kamerası, gerçekte DAT kamera akışı.
 * Yalnızca bellekte yaşar; telefon Lens sunucusuna iletir, diske/günlüğe yazılmaz.
 */
@Serializable @SerialName("frame")
data class FrameMsg(
    @SerialName("jpeg_b64") val jpegB64: String,
    val w: Int,
    val h: Int,
    val ts: Long,
) : Msg() {
    override fun toString() = "FrameMsg(${w}x$h, ts=$ts)" // içerik günlüğe düşmesin
}

@Serializable @SerialName("event")
data class EventMsg(val name: String, val id: String? = null, val decision: String? = null) : Msg()

@Serializable @SerialName("blocked")
data class BlockedMsg(val what: String, val level: DrivingLevel? = null) : Msg()

@Serializable
enum class Gesture { @SerialName("pinch") PINCH, @SerialName("double_pinch") DOUBLE_PINCH }

@Serializable
enum class EarconTone { @SerialName("dikkat") DIKKAT, @SerialName("yaklasan") YAKLASAN, @SerialName("bilgi") BILGI }

object Protocol {
    val json = Json {
        classDiscriminator = "type"
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encode(msg: Msg): String = json.encodeToString(Msg.serializer(), msg)

    /** Bilinmeyen ya da bozuk mesajda null döner; asla fırlatmaz. */
    fun decode(text: String): Msg? = try {
        json.decodeFromString(Msg.serializer(), text)
    } catch (e: Exception) {
        null
    }
}

/** Gözlükle iletişim katmanı. RelayTransport (WebSocket) ve ileride DatTransport (S6) uygular. */
interface Transport {
    fun send(msg: Msg)
    fun setListener(listener: (Msg) -> Unit)
    val connected: Boolean
}

/** Testler için: gönderilenleri biriktirir, gelenleri elle enjekte eder. */
class FakeTransport : Transport {
    val sent = mutableListOf<Msg>()
    private var listener: (Msg) -> Unit = {}
    override var connected: Boolean = true
    override fun send(msg: Msg) { sent += msg }
    override fun setListener(listener: (Msg) -> Unit) { this.listener = listener }
    fun receive(msg: Msg) = listener(msg)
}
