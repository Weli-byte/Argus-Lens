package glass.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.io.IOException
import java.io.InterruptedIOException

/**
 * Kişiselleştirilmiş Fısılda-Sor: soruyu Argus sunucusuna (`POST /glasses/ask`) gönderir. Sunucu kişisel belleği,
 * tercih profilini ve kelime listesini uygular; hassas soruları yalnızca yerel modelle cevaplar.
 * Kimlik `X-Glass-Token` başlığıyla (telefonda Keystore'da şifreli duran rastgele jeton).
 */
class ServerProvider(
    private val baseUrl: String,
    private val token: ApiKey?,
    private val http: HttpPort,
    override val timeoutMs: Long? = 20_000,
) : AiProvider {
    override val id = "argus"
    override val available: Boolean get() = baseUrl.isNotBlank() && token != null && !token.isBlank

    fun request(question: String, context: AskContext): HttpRequest {
        val body = buildJsonObject {
            put("question", question)
            putJsonArray("objects") { context.recentObjects.take(5).forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } }
            put("driving", context.driving.name)
            put("max_lines", context.maxLines)
            put("max_chars", context.maxChars)
        }
        return HttpRequest(
            baseUrl.trim().trimEnd('/') + "/glasses/ask",
            mapOf("X-Glass-Token" to (token?.reveal() ?: ""), "Content-Type" to "application/json"),
            body.toString(),
        )
    }

    override fun ask(question: String, context: AskContext): ProviderAnswer {
        val resp = try {
            http.post(request(question, context), timeoutMs ?: 20_000)
        } catch (e: InterruptedIOException) {
            throw ProviderException(ProviderErrorKind.TIMEOUT)
        } catch (e: IOException) {
            throw ProviderException(ProviderErrorKind.NO_INTERNET)
        }
        when {
            resp.code == 401 -> throw ProviderException(ProviderErrorKind.BAD_KEY, 401)
            resp.code == 429 -> throw ProviderException(ProviderErrorKind.RATE_LIMIT, 429)
            resp.code !in 200..299 -> throw ProviderException(ProviderErrorKind.SERVER, resp.code)
        }
        return parse(resp.body) ?: throw ProviderException(ProviderErrorKind.BAD_RESPONSE, resp.code)
    }

    /**
     * Eylem planlama sunucuda (POST /glasses/plan): kişisel bellekten alıcı e-postası gibi bilgiler eklenir; hassas
     * bilgi gerekiyorsa yalnızca yerel model kullanılır. Dönen ham JSON telefonda ActionPlanner.parse ile doğrulanır.
     */
    override fun complete(system: String, user: String): String? {
        val body = buildJsonObject { put("command", user); put("system", system) }
        val req = HttpRequest(
            baseUrl.trim().trimEnd('/') + "/glasses/plan",
            mapOf("X-Glass-Token" to (token?.reveal() ?: ""), "Content-Type" to "application/json"),
            body.toString(),
        )
        val resp = try {
            http.post(req, timeoutMs ?: 20_000)
        } catch (e: InterruptedIOException) {
            throw ProviderException(ProviderErrorKind.TIMEOUT)
        } catch (e: IOException) {
            throw ProviderException(ProviderErrorKind.NO_INTERNET)
        }
        if (resp.code == 401) throw ProviderException(ProviderErrorKind.BAD_KEY, 401)
        if (resp.code !in 200..299) throw ProviderException(ProviderErrorKind.SERVER, resp.code)
        return try { Json.parseToJsonElement(resp.body).jsonObject["text"]?.jsonPrimitive?.content } catch (e: Exception) { null }
    }

    fun parse(body: String): ProviderAnswer? = try {
        val o = Json.parseToJsonElement(body).jsonObject
        val lines = (o["lines"] as JsonArray).map { it.jsonPrimitive.content }
        val route = o["route"]?.jsonPrimitive?.content
        ProviderAnswer(
            text = lines.joinToString("\n"),
            providerId = id,
            confidence = null,
            failed = route == "hata" || route == "engellendi",
            route = route,
            note = o["privacy_note"]?.jsonPrimitive?.content?.ifBlank { null },
        )
    } catch (e: Exception) {
        null
    }

    override fun toString(): String = "ServerProvider($baseUrl, jeton=${if (available) "var" else "yok"})"
}
