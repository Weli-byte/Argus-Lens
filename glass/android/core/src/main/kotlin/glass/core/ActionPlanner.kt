package glass.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/**
 * Serbest komut -> yapılandırılmış eylem (SPEC 6.9). Sağlayıcıdan şemaya uygun JSON istenir; cevap burada doğrulanır.
 * - Alan eksik ya da belirsizse (kime? ne zaman?) eylem KURULMAZ, kullanıcıya kısa soru döner.
 * - Şemaya uymayan cevap reddedilir; tahminle eylem üretilmez.
 * - İlk sürümde yalnızca: mail taslağı, takvim etkinliği, not. Mesaj gönderme ve paylaşım yok.
 */
sealed class PlanResult {
    data class Ready(val action: Action) : PlanResult()
    data class NeedsInfo(val question: String) : PlanResult()
    data class Rejected(val reason: String) : PlanResult()
}

object ActionPlanner {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val EMAIL = Regex("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")
    const val UNSUPPORTED = "Bu eylemi henüz yapamıyorum. Mail taslağı, takvim ve not yapabilirim."

    fun systemPrompt(now: LocalDateTime): String {
        val day = now.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.forLanguageTag("tr"))
        return "Kullanıcının Türkçe komutunu bir eylem nesnesine çevir. YALNIZCA tek bir JSON nesnesi yaz, açıklama yazma. " +
            "Şimdiki yerel zaman: ${now.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME).take(16)} ($day).\n" +
            "Şemalar:\n" +
            "{\"type\":\"mail\",\"to\":\"e-posta adresi\",\"subject\":\"kısa konu\",\"body\":\"kısa ileti\",\"attachment\":\"dosya adı ya da null\"}\n" +
            "{\"type\":\"takvim\",\"title\":\"başlık\",\"start\":\"YYYY-MM-DDTHH:MM\",\"end\":\"YYYY-MM-DDTHH:MM ya da null\",\"location\":\"yer ya da null\"}\n" +
            "{\"type\":\"not\",\"text\":\"not metni\"}\n" +
            "{\"type\":\"eksik\",\"question\":\"kullanıcıya sorulacak kısa soru\"}\n" +
            "{\"type\":\"desteklenmiyor\"}\n" +
            "Kurallar: Alıcının e-posta adresi bilinmiyorsa uydurma; \"eksik\" ile 'Kime gönderilsin?' diye sor. " +
            "Tarih ya da saat belirsizse \"eksik\" ile sor. Mesaj gönderme, arama, paylaşım, silme, ödeme için \"desteklenmiyor\" yaz."
    }

    /** Model cevabını doğrular. Kod çiti (```json) ve çevre metin tolere edilir; yapı tolere edilmez. */
    fun parse(raw: String?): PlanResult {
        if (raw.isNullOrBlank()) return PlanResult.Rejected("Komut işlenemedi.")
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) return PlanResult.Rejected("Komut anlaşılamadı.")
        val o = try {
            json.parseToJsonElement(raw.substring(start, end + 1)).jsonObject
        } catch (e: Exception) {
            return PlanResult.Rejected("Komut anlaşılamadı.")
        }
        fun str(k: String): String? = (o[k] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() && it != "null" }
        return when (str("type")) {
            "mail" -> {
                val to = str("to")
                val subject = str("subject")
                when {
                    to == null || !EMAIL.matches(to) -> PlanResult.NeedsInfo("Kime gönderilsin? E-posta adresini söyleyin.")
                    subject == null -> PlanResult.NeedsInfo("Konu ne olsun?")
                    else -> PlanResult.Ready(Action.DraftEmail(to, subject, str("body") ?: "", str("attachment")))
                }
            }
            "takvim" -> {
                val title = str("title") ?: return PlanResult.NeedsInfo("Etkinliğin adı ne olsun?")
                val s = str("start")?.let { TimeText.parse(it) } ?: return PlanResult.NeedsInfo("Ne zaman? Gün ve saati söyleyin.")
                val e = str("end")?.let { TimeText.parse(it) }?.takeIf { it.isAfter(s) } ?: s.plusHours(1)
                PlanResult.Ready(Action.CalendarEvent(title, s.toString(), e.toString(), str("location")))
            }
            "not" -> str("text")?.let { PlanResult.Ready(Action.Note(it)) } ?: PlanResult.NeedsInfo("Not ne olsun?")
            "eksik" -> PlanResult.NeedsInfo(str("question") ?: "Biraz daha ayrıntı verir misiniz?")
            "desteklenmiyor" -> PlanResult.Rejected(UNSUPPORTED)
            else -> PlanResult.Rejected("Komut anlaşılamadı.")
        }
    }

    /**
     * Engelleyen çağrı (arka planda kullanın): `complete` destekleyen sağlayıcılar sırayla denenir; ilk cevap doğrulanır.
     * Bu fonksiyon yalnızca PLAN üretir; hiçbir eylemi çalıştırmaz (çalıştırma yalnızca onaydan sonra ActionExecutor.run).
     */
    fun plan(command: String, providers: List<AiProvider>, now: LocalDateTime = LocalDateTime.now()): PlanResult {
        val system = systemPrompt(now)
        var lastError: ProviderErrorKind? = null
        for (p in providers.filter { it.available }) {
            val raw = try {
                p.complete(system, command)
            } catch (e: ProviderException) {
                lastError = e.kind; continue
            } catch (e: Exception) {
                continue
            }
            if (raw != null) return parse(raw)
        }
        return PlanResult.Rejected(lastError?.let { "Komut işlenemedi: ${it.userText}" } ?: "Komutu işleyecek bir yapay zekâ yok.")
    }
}
