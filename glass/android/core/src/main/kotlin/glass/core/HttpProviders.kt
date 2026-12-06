package glass.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException

/**
 * Gerçek yapay zekâ sağlayıcıları (SPEC 6.8). Çekirdek ağ kütüphanesi bilmez: HTTP, `HttpPort` arayüzüyle
 * dışarıdan verilir (Android'de OkHttp, JVM testinde java.net.http). Böylece istek biçimi ve ayrıştırma
 * Android'siz test edilir.
 *
 * Anahtar güvenliği: anahtar yalnızca istek başlığına konur (URL'ye asla), hata metinlerine ve
 * `toString` çıktılarına hiç girmez.
 */

data class HttpRequest(val url: String, val headers: Map<String, String>, val body: String) {
    override fun toString(): String = "HttpRequest($url, başlıklar=${headers.keys}, ${body.length} bayt)"
}

data class HttpResponse(val code: Int, val body: String)

fun interface HttpPort {
    @Throws(IOException::class)
    fun post(request: HttpRequest, timeoutMs: Long): HttpResponse
}

enum class ProviderErrorKind(val userText: String) {
    NO_KEY("API anahtarı girilmemiş."),
    NO_INTERNET("İnternet bağlantısı yok."),
    TIMEOUT("Sağlayıcı zamanında yanıt vermedi."),
    BAD_KEY("API anahtarı geçersiz ya da yetkisiz."),
    RATE_LIMIT("Sağlayıcı kotası doldu, biraz sonra deneyin."),
    SERVER("Sağlayıcı şu an hata veriyor."),
    BAD_RESPONSE("Sağlayıcının cevabı okunamadı."),
}

/** Mesajı yalnızca tür ve HTTP kodundan oluşur; anahtar ya da gövde içermez. */
class ProviderException(val kind: ProviderErrorKind, val httpCode: Int? = null) :
    Exception(kind.name + (httpCode?.let { " (HTTP $it)" } ?: ""))

interface ProviderFormat {
    val id: String
    fun build(model: String, key: ApiKey, system: String, user: String, maxTokens: Int): HttpRequest
    /** Cevap metni; okunamazsa null. */
    fun parse(body: String): String?
}

private val lenient = Json { ignoreUnknownKeys = true; isLenient = true }

/** Gemini generateContent (v1beta). Kimlik: `x-goog-api-key` başlığı. */
class GeminiFormat(private val thinkingLevel: String = "MINIMAL") : ProviderFormat {
    override val id = "gemini"

    /** gemini-3.8-flash MINIMAL desteklemez (LOW en düşük); diğer 3.x Flash/Flash-Lite destekler. */
    fun thinkingFor(model: String): String? = when {
        thinkingLevel.isBlank() -> null
        model.contains("3.8-flash") && thinkingLevel == "MINIMAL" -> "LOW"
        model.startsWith("gemini-2") -> null
        else -> thinkingLevel
    }

    override fun build(model: String, key: ApiKey, system: String, user: String, maxTokens: Int): HttpRequest {
        val body = buildJsonObject {
            putJsonObject("systemInstruction") { putJsonArray("parts") { addJsonObject { put("text", system) } } }
            putJsonArray("contents") {
                addJsonObject {
                    put("role", "user")
                    putJsonArray("parts") { addJsonObject { put("text", user) } }
                }
            }
            putJsonObject("generationConfig") {
                put("maxOutputTokens", maxTokens)
                put("responseMimeType", "text/plain")
                thinkingFor(model)?.let { level -> putJsonObject("thinkingConfig") { put("thinkingLevel", level) } }
            }
        }
        return HttpRequest(
            "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent",
            mapOf("x-goog-api-key" to key.reveal(), "Content-Type" to "application/json"),
            body.toString(),
        )
    }

    override fun parse(body: String): String? = try {
        val parts = lenient.parseToJsonElement(body).jsonObject["candidates"]!!.jsonArray[0]
            .jsonObject["content"]!!.jsonObject["parts"]!!.jsonArray
        parts.map { it.jsonObject }
            .filter { it["thought"]?.jsonPrimitive?.content != "true" }
            .mapNotNull { it["text"]?.jsonPrimitive?.content }
            .joinToString("").trim().ifEmpty { null }
    } catch (e: Exception) {
        null
    }
}

/** OpenAI chat completions. */
class OpenAiFormat : ProviderFormat {
    override val id = "openai"
    override fun build(model: String, key: ApiKey, system: String, user: String, maxTokens: Int): HttpRequest {
        val body = buildJsonObject {
            put("model", model)
            put("max_completion_tokens", maxTokens)
            putJsonArray("messages") {
                addJsonObject { put("role", "system"); put("content", system) }
                addJsonObject { put("role", "user"); put("content", user) }
            }
        }
        return HttpRequest(
            "https://api.openai.com/v1/chat/completions",
            mapOf("Authorization" to "Bearer ${key.reveal()}", "Content-Type" to "application/json"),
            body.toString(),
        )
    }

    override fun parse(body: String): String? = try {
        lenient.parseToJsonElement(body).jsonObject["choices"]!!.jsonArray[0]
            .jsonObject["message"]!!.jsonObject["content"]!!.jsonPrimitive.content.trim().ifEmpty { null }
    } catch (e: Exception) {
        null
    }
}

/** Anthropic messages API. */
class ClaudeFormat : ProviderFormat {
    override val id = "claude"
    override fun build(model: String, key: ApiKey, system: String, user: String, maxTokens: Int): HttpRequest {
        val body = buildJsonObject {
            put("model", model)
            put("max_tokens", maxTokens)
            put("system", system)
            putJsonArray("messages") { addJsonObject { put("role", "user"); put("content", user) } }
        }
        return HttpRequest(
            "https://api.anthropic.com/v1/messages",
            mapOf("x-api-key" to key.reveal(), "anthropic-version" to "2023-06-01", "content-type" to "application/json"),
            body.toString(),
        )
    }

    override fun parse(body: String): String? = try {
        lenient.parseToJsonElement(body).jsonObject["content"]!!.jsonArray
            .map { it.jsonObject }
            .filter { it["type"]?.jsonPrimitive?.content == "text" }
            .joinToString("") { it["text"]!!.jsonPrimitive.content }.trim().ifEmpty { null }
    } catch (e: Exception) {
        null
    }
}

object Prompts {
    /** Gözlük için sistem yönergesi: Türkçe, en fazla 3 kısa satır (6.12), tıbbi iddia yok (6.11). */
    fun system(ctx: AskContext, maxLines: Int, maxChars: Int): String = buildString {
        append("Sen Argus Glass akıllı gözlük asistanısın. Doğal ve doğru Türkçe yaz; ç, ğ, ı, İ, ö, ş, ü harflerini mutlaka kullan. ")
        append("Cevap çok kısa olsun: en fazla $maxLines satır, her satır en fazla $maxChars karakter, satırları yeni satırla ayır. ")
        append("Markdown, madde işareti, emoji kullanma. Cevabı bilmiyorsan yalnızca 'Bilmiyorum' yaz, uydurma. ")
        append("Tıbbi tanı ya da tedavi önerme. ")
        if (ctx.recentObjects.isNotEmpty()) append("Kullanıcının şu an gördüğü nesneler: ${ctx.recentObjects.joinToString(", ")}. ")
        if (ctx.driving != DrivingLevel.L0) append("Kullanıcı hareket halinde (${ctx.driving}); çok kısa cevap ver. ")
        if (ctx.profileNote.isNotBlank()) append("Kullanıcı hakkında (kullanıcının kendi girdiği): ${ctx.profileNote}")
    }

    fun summarize(text: String, maxLines: Int, maxChars: Int): String =
        "Aşağıdaki metni anlamı koruyarak en fazla $maxLines satıra, her satır en fazla $maxChars karakter olacak şekilde özetle. " +
            "Yalnızca özeti yaz.\n\n$text"
}

/** Anahtarlı HTTP sağlayıcı. Anahtar yoksa `available=false`; router atlar. */
class HttpAiProvider(
    private val format: ProviderFormat,
    private val key: ApiKey?,
    val model: String,
    private val http: HttpPort,
    private val callTimeoutMs: Long = 8_000,
    private val maxTokens: Int = 512,
    /** Aynı biçimden birden çok model (ör. Gemini modelleri) için ayırt edici ad. */
    private val label: String? = null,
) : AiProvider {
    override val id: String get() = label ?: format.id
    override val available: Boolean get() = key != null && !key.isBlank

    private fun call(system: String, user: String): String {
        val k = key ?: throw ProviderException(ProviderErrorKind.NO_KEY)
        if (k.isBlank) throw ProviderException(ProviderErrorKind.NO_KEY)
        val resp = try {
            http.post(format.build(model, k, system, user, maxTokens), callTimeoutMs)
        } catch (e: SocketTimeoutException) {
            throw ProviderException(ProviderErrorKind.TIMEOUT)
        } catch (e: InterruptedIOException) {
            throw ProviderException(ProviderErrorKind.TIMEOUT)
        } catch (e: IOException) {
            throw ProviderException(ProviderErrorKind.NO_INTERNET)
        }
        when {
            resp.code == 401 || resp.code == 403 -> throw ProviderException(ProviderErrorKind.BAD_KEY, resp.code)
            resp.code == 400 && resp.body.contains("API_KEY_INVALID") -> throw ProviderException(ProviderErrorKind.BAD_KEY, resp.code)
            resp.code == 429 -> throw ProviderException(ProviderErrorKind.RATE_LIMIT, resp.code)
            resp.code !in 200..299 -> throw ProviderException(ProviderErrorKind.SERVER, resp.code)
        }
        return format.parse(resp.body) ?: throw ProviderException(ProviderErrorKind.BAD_RESPONSE, resp.code)
    }

    override fun ask(question: String, context: AskContext): ProviderAnswer =
        ProviderAnswer(call(Prompts.system(context, context.maxLines, context.maxChars), question), id, confidence = null)

    override fun complete(system: String, user: String): String? = call(system, user)

    override fun summarize(text: String, maxLines: Int, maxChars: Int): String? =
        call("Kısa ve Türkçe özet yazan bir yardımcısın.", Prompts.summarize(text, maxLines, maxChars))

    override fun toString(): String = "HttpAiProvider($id, $model, anahtar=${if (available) "var" else "yok"})"
}
