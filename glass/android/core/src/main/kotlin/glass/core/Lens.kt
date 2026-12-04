package glass.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Argus Lens `/glasses/describe` cevabı (SPEC 5, Sprint 1). */
@Serializable
data class LensObject(
    val name: String,
    val box: List<Double>,
    val conf: Double,
    val name_en: String? = null,
    val translated: Boolean = true,
)

@Serializable
data class LensResult(val objects: List<LensObject>, val ms: Long = 0, val model: String = "") {
    /**
     * Glass Box'a ham tespit olarak verilir. Florence-2 kutu başına tek ad üretir, bu yüzden her kutu
     * tek adaylıdır; eşik kuralı (0.60) uygulanır. Bozuk kutu (4 sayı değil ya da 0-1 dışı) atılır.
     */
    fun toRawDetections(): List<RawDetection> = objects
        .filter { o -> o.box.size == 4 && o.box.all { it in 0.0..1.0 } && o.conf in 0.0..1.0 }
        .map { RawDetection(it.box, listOf(Candidate(it.name, it.conf))) }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        /** Bozuk ya da beklenmeyen cevapta null; asla fırlatmaz. */
        fun parse(text: String): LensResult? = try {
            json.decodeFromString(serializer(), text)
        } catch (e: Exception) {
            null
        }
    }
}

object LensText {
    const val FAILED = "Görü alınamadı"
}
