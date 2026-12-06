package glass.core

import java.util.Locale

private val TRL = Locale.forLanguageTag("tr")

/** Türkçe bulunma hâli eki: masa -> masada, raf -> rafta, kanepe -> kanepede, çalışma masası -> çalışma masasında. */
object Turkish {
    private const val VOWELS = "aeıioöuü"

    fun locative(word: String): String {
        val w = word.trim()
        if (w.isEmpty()) return w
        val low = w.lowercase(TRL)
        val last = low.last()
        val lastVowel = low.lastOrNull { it in VOWELS } ?: 'a'
        val a = if (lastVowel in "aıou") 'a' else 'e'
        val compoundPossessive = w.contains(' ') && last in "ıiuü" && low.length > 2 && low[low.length - 2] == 's'
        return when {
            compoundPossessive -> "${w}nd$a"
            last in "fstkçşhp" -> "${w}t$a"
            else -> "${w}d$a"
        }
    }
}

/**
 * Lens Belleği için "nerede" bilgisi (kare saklamadan): nesnenin üstünde durduğu yüzey (masa, raf, yatak...)
 * aynı karedeki kutulardan çıkarılır. Yüzey yoksa kullanıcının seçtiği oda ("Mutfak" -> "Mutfakta"), o da yoksa
 * karedeki en büyük nesnenin yanı ("Laptop yanında").
 * Kişi ve vücut parçaları belleğe hiç alınmaz (gizlilik).
 */
object PlaceInference {
    val SURFACES = setOf(
        "masa", "yemek masası", "çalışma masası", "sehpa", "raf", "kitaplık", "yatak", "kanepe", "çekyat", "sandalye",
        "dolap", "çekmece", "lavabo", "buzdolabı", "tezgâh", "tezgah", "çanta", "sırt çantası", "el çantası", "bavul",
        "kutu", "sepet", "tabak", "kase", "bank", "koltuk",
    )
    val NOT_REMEMBERED = setOf(
        "kişi", "adam", "kadın", "erkek çocuk", "kız çocuk", "çocuk", "yüz", "el", "baş", "saç", "göz", "kol", "bacak",
        "burun", "ağız", "kulak", "ayak", "vücut", "sakal", "giysi", "yaya",
    )

    fun rememberable(name: String): Boolean = name.lowercase(TRL) !in NOT_REMEMBERED

    private fun area(b: List<Double>) = b[2] * b[3]

    /** `obj` için yer ifadesi; `all` aynı karedeki (Glass Box'tan geçmiş) tüm nesneler. */
    fun placeFor(obj: Pair<String, List<Double>>, all: List<Pair<String, List<Double>>>, room: String?): String {
        val (name, b) = obj
        val cx = b[0] + b[2] / 2
        val bottom = b[1] + b[3]
        val surface = all.asSequence()
            .filter { (n, s) -> n != name && n.lowercase(TRL) in SURFACES && area(s) > area(b) * 1.5 }
            .filter { (_, s) -> cx >= s[0] && cx <= s[0] + s[2] && bottom >= s[1] - 0.05 && bottom <= s[1] + s[3] + 0.02 }
            .minByOrNull { (_, s) -> area(s) }
        if (surface != null) return Turkish.locative(surface.first.lowercase(TRL))
        if (!room.isNullOrBlank()) return Turkish.locative(room.trim())
        val big = all.filter { it.first != name && rememberable(it.first) }.maxByOrNull { area(it.second) }
        return if (big != null) "${big.first.lowercase(TRL)} yanında" else "çevrende"
    }
}

/** Lens Belleği kalıcı deposu (telefonda Room). Çekirdek Android'siz kalsın diye arayüz. */
interface LensMemoryStore {
    fun loadAll(): List<MemoryEntry>
    fun insert(entry: MemoryEntry)
    fun deleteOlderThan(cutoffMs: Long)
    fun clear()
}
