package glass.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest as JRequest
import java.net.http.HttpResponse as JResponse
import java.time.Duration
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val SECRET = "AIzaSy-GIZLI-ANAHTAR-123456"
private val KEY = ApiKey(SECRET)

private class ScriptedHttp(private val reply: (HttpRequest) -> HttpResponse) : HttpPort {
    val calls = mutableListOf<HttpRequest>()
    override fun post(request: HttpRequest, timeoutMs: Long): HttpResponse { calls += request; return reply(request) }
}

private fun geminiReply(text: String) = HttpResponse(200, """
    {"candidates":[{"content":{"role":"model","parts":[{"text":"düşünce","thought":true},{"text":${kotlinx.serialization.json.JsonPrimitive(text)}}]}}]}
""".trimIndent())


class ProviderFormatTest {
    @Test fun geminiRequestShapeAndKeyOnlyInHeader() {
        val req = GeminiFormat().build("gemini-3.5-flash-lite", KEY, "SİSTEM", "Soru?", 200)
        assertEquals("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent", req.url)
        assertFalse(req.url.contains(SECRET))
        assertEquals(SECRET, req.headers["x-goog-api-key"])
        val body = Json.parseToJsonElement(req.body).jsonObject
        assertEquals("SİSTEM", body["systemInstruction"]!!.jsonObject["parts"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content)
        assertEquals("Soru?", body["contents"]!!.jsonArray[0].jsonObject["parts"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content)
        val gen = body["generationConfig"]!!.jsonObject
        assertEquals("200", gen["maxOutputTokens"]!!.jsonPrimitive.content)
        assertEquals("MINIMAL", gen["thinkingConfig"]!!.jsonObject["thinkingLevel"]!!.jsonPrimitive.content)
        assertFalse(req.body.contains(SECRET))
        assertFalse(req.toString().contains(SECRET))
    }

    @Test fun geminiThinkingLevelPerModel() {
        val f = GeminiFormat()
        assertEquals("LOW", f.thinkingFor("gemini-3.8-flash"))
        assertEquals("MINIMAL", f.thinkingFor("gemini-3.5-flash-lite"))
        assertEquals("MINIMAL", f.thinkingFor("gemini-3.6-flash"))
        assertNull(f.thinkingFor("gemini-2.5-flash"))
    }

    @Test fun geminiParseSkipsThoughts() {
        assertEquals("Ankara", GeminiFormat().parse(geminiReply("Ankara").body))
        assertNull(GeminiFormat().parse("""{"candidates":[]}"""))
        assertNull(GeminiFormat().parse("bozuk"))
    }

    @Test fun openAiShapeAndParse() {
        val req = OpenAiFormat().build("gpt-4o-mini", KEY, "S", "U", 100)
        assertEquals("Bearer $SECRET", req.headers["Authorization"])
        val body = Json.parseToJsonElement(req.body).jsonObject
        assertEquals("system", body["messages"]!!.jsonArray[0].jsonObject["role"]!!.jsonPrimitive.content)
        assertEquals("Merhaba", OpenAiFormat().parse("""{"choices":[{"message":{"role":"assistant","content":" Merhaba "}}]}"""))
    }

    @Test fun claudeShapeAndParse() {
        val req = ClaudeFormat().build("claude-haiku-5-5", KEY, "S", "U", 100)
        assertEquals("https://api.anthropic.com/v1/messages", req.url)
        assertEquals("2023-06-01", req.headers["anthropic-version"])
        assertEquals(SECRET, req.headers["x-api-key"])
        assertEquals("S", Json.parseToJsonElement(req.body).jsonObject["system"]!!.jsonPrimitive.content)
        assertEquals("Selam", ClaudeFormat().parse("""{"content":[{"type":"text","text":"Selam"}]}"""))
    }
}

class HttpProviderErrorTest {
    private fun provider(http: HttpPort, key: ApiKey? = KEY) = HttpAiProvider(GeminiFormat(), key, "gemini-3.5-flash-lite", http)

    private fun kindOf(reply: (HttpRequest) -> HttpResponse): ProviderException {
        val e = runCatching { provider(ScriptedHttp(reply)).ask("s", AskContext()) }.exceptionOrNull()
        return assertIs<ProviderException>(e)
    }

    @Test fun errorKinds() {
        assertEquals(ProviderErrorKind.NO_INTERNET, kindOf { throw IOException("Unable to resolve host for key $SECRET") }.kind)
        assertEquals(ProviderErrorKind.TIMEOUT, kindOf { throw SocketTimeoutException() }.kind)
        assertEquals(ProviderErrorKind.BAD_KEY, kindOf { HttpResponse(403, "denied $SECRET") }.kind)
        assertEquals(ProviderErrorKind.BAD_KEY, kindOf { HttpResponse(400, """{"error":{"status":"INVALID_ARGUMENT","details":[{"reason":"API_KEY_INVALID"}]}}""") }.kind)
        assertEquals(ProviderErrorKind.RATE_LIMIT, kindOf { HttpResponse(429, "") }.kind)
        assertEquals(ProviderErrorKind.SERVER, kindOf { HttpResponse(503, "") }.kind)
        assertEquals(ProviderErrorKind.BAD_RESPONSE, kindOf { HttpResponse(200, "<html>") }.kind)
    }

    @Test fun keyNeverInErrorsOrLogs() {
        val replies = listOf<(HttpRequest) -> HttpResponse>(
            { throw IOException("host error $SECRET") }, { HttpResponse(401, SECRET) }, { HttpResponse(200, SECRET) },
        )
        for (r in replies) {
            val e = kindOf(r)
            assertFalse(e.message!!.contains(SECRET)); assertFalse(e.toString().contains(SECRET))
            assertFalse(e.stackTraceToString().contains(SECRET))
        }
        val router = ProviderRouter(listOf(provider(ScriptedHttp { HttpResponse(401, SECRET) })))
        val ans = router.ask("s", AskContext())
        assertFalse((router.lastErrors.joinToString() + ans.text).contains(SECRET))
        assertFalse(provider(ScriptedHttp { HttpResponse(200, "") }).toString().contains(SECRET))
    }

    @Test fun noKeyMeansUnavailableAndDemo() {
        val http = ScriptedHttp { error("çağrılmamalı") }
        val p = HttpAiProvider(GeminiFormat(), ApiKey(" "), "m", http)
        assertFalse(p.available)
        val a = ProviderRouter(listOf(p, HttpAiProvider(GeminiFormat(), null, "m", http))).ask("s", AskContext())
        assertTrue(a.isDemo && a.text.contains("demo cevabı"))
        assertTrue(http.calls.isEmpty())
    }

    @Test fun keyedButFailingGivesSafeSummaryNotDemo() {
        val router = ProviderRouter(listOf(provider(ScriptedHttp { throw IOException() })))
        val a = router.ask("s", AskContext())
        assertTrue(a.failed)
        assertEquals("Cevap alınamadı. İnternet bağlantısı yok.", a.text)
        assertFalse(a.isDemo)
    }

    @Test fun fallsBackToNextProvider() {
        val bad = provider(ScriptedHttp { HttpResponse(500, "") })
        val good = HttpAiProvider(ClaudeFormat(), KEY, "claude-haiku-5-5", ScriptedHttp { HttpResponse(200, """{"content":[{"type":"text","text":"Tamam"}]}""") })
        val router = ProviderRouter(listOf(bad, good))
        assertEquals("claude", router.ask("s", AskContext()).providerId)
        assertEquals(listOf(ProviderErrorKind.SERVER), router.lastErrorKinds)
    }
}

class QuotaRotationTest {
    @Test fun rateLimitedModelIsSkippedUntilCooldownEnds() {
        var now = 0L
        val lite = ScriptedHttp { HttpResponse(429, "quota") }
        val flash = ScriptedHttp { geminiReply("Ankara") }
        val router = ProviderRouter(
            listOf(
                HttpAiProvider(GeminiFormat(), KEY, "gemini-3.1-flash-lite", lite, label = "gemini:3.1-flash-lite"),
                HttpAiProvider(GeminiFormat(), KEY, "gemini-3.6-flash", flash, label = "gemini:3.6-flash"),
            ),
            GlassConfig(rateLimitCooldownMs = 600_000), clock = { now },
        )
        assertEquals("gemini:3.6-flash", router.ask("s", AskContext()).providerId)
        assertEquals(1, lite.calls.size)
        now = 599_999
        router.ask("s", AskContext())
        assertEquals(1, lite.calls.size) // hâlâ bekleniyor, çağrılmadı
        now = 600_000
        router.ask("s", AskContext())
        assertEquals(2, lite.calls.size) // süre doldu, yeniden denendi
    }
}

class CardFittingTest {
    private class Fake(private val answer: String, private val summary: String?) : AiProvider {
        var summarizeCalls = 0
        override val id = "sahte"; override val available = true
        override fun ask(question: String, context: AskContext) = ProviderAnswer(answer, id)
        override fun summarize(text: String, maxLines: Int, maxChars: Int): String? { summarizeCalls++; return summary }
    }

    @Test fun fittingAnswerUnchanged() {
        val f = Fake("Ankara\nNüfus 5 milyon", "x")
        val s = ProviderRouter(listOf(f)).askForCard("q", AskContext())
        assertEquals(listOf("Ankara", "Nüfus 5 milyon"), s.lines)
        assertEquals(0, f.summarizeCalls)
    }

    @Test fun wrappableAnswerIsWrappedNotSummarized() {
        val f = Fake("Türkiye'nin başkenti Ankara şehridir.", "x")
        val s = ProviderRouter(listOf(f)).askForCard("q", AskContext())
        assertTrue(s.lines.size <= 3 && s.lines.all { it.length <= 28 })
        assertEquals(0, f.summarizeCalls)
    }

    @Test fun longAnswerIsSummarizedOnce() {
        val long = "Bu çok uzun bir cevap. ".repeat(20)
        val f = Fake(long, "Kısa özet\nİkinci satır")
        val s = ProviderRouter(listOf(f)).askForCard("q", AskContext())
        assertEquals(listOf("Kısa özet", "İkinci satır"), s.lines)
        assertTrue(s.summarized)
        assertEquals(1, f.summarizeCalls)
    }

    @Test fun badSummaryIsTruncatedSafely() {
        val long = "Bu çok uzun bir cevap. ".repeat(20)
        val f = Fake(long, long)
        val s = ProviderRouter(listOf(f)).askForCard("q", AskContext())
        assertEquals(3, s.lines.size)
        assertTrue(s.lines.all { it.length <= 28 })
        assertTrue(s.lines.last().endsWith("…"))
    }

    @Test fun walkingUsesOneLine() {
        val f = Fake("Ankara\nNüfus 5 milyon", "Ankara")
        val s = ProviderRouter(listOf(f)).askForCard("q", AskContext(maxLines = 1))
        assertEquals(1, s.lines.size)
        assertTrue(s.lines[0].length <= 28)
    }
}

class ListeningModeTest {
    private var t = 12 * 3_600_000L

    private fun engine(): Pair<GlassEngine, FakeTransport> {
        val tr = FakeTransport()
        return GlassEngine(tr, { error("dış eylem çalışmamalı") }, clock = { t }, zone = ZoneOffset.UTC) to tr
    }

    @Test fun ambientMicClosedUntilPinch() {
        val (e, tr) = engine()
        assertTrue(e.micAllowed(MicPurpose.USER_QUESTION))
        assertFalse(e.micAllowed(MicPurpose.AMBIENT))
        val card = e.requestListeningMode()!!
        assertEquals("Yapay zekâ yardımcı açık", card.title)
        assertFalse(e.micAllowed(MicPurpose.AMBIENT)) // kart gösterildi ama onay yok
        tr.receive(EventMsg("consent_shown", id = card.id)) // S7: gözlük kartı gösterdi
        t += 600 // S7: göründükten sonraki ilk 600 ms'deki pinch yok sayılır
        tr.receive(InputMsg(Gesture.PINCH))
        assertTrue(e.micAllowed(MicPurpose.AMBIENT))
        e.stopListeningMode()
        assertFalse(e.micAllowed(MicPurpose.AMBIENT))
    }

    @Test fun rejectTimeoutAndDrivingKeepMicClosed() {
        val (e, tr) = engine()
        e.requestListeningMode(); tr.receive(InputMsg(Gesture.DOUBLE_PINCH))
        assertFalse(e.micAllowed(MicPurpose.AMBIENT))
        e.requestListeningMode(); e.onDisconnected()
        assertFalse(e.micAllowed(MicPurpose.AMBIENT))
        e.updateSensors(SensorSnapshot(50.0, true, false))
        assertNull(e.requestListeningMode())
        tr.receive(InputMsg(Gesture.PINCH))
        assertFalse(e.micAllowed(MicPurpose.AMBIENT))
        assertTrue(e.audit.all().any { it.actionType == "rizali_mod" && it.how == "DRIVING" })
    }

    @Test fun failedAnswerShowsSafeCard() {
        val tr = FakeTransport()
        val notices = mutableListOf<String>()
        val router = ProviderRouter(listOf(HttpAiProvider(GeminiFormat(), KEY, "m", ScriptedHttp { throw IOException() })))
        val e = GlassEngine(tr, {}, clock = { 12 * 3_600_000L }, zone = ZoneOffset.UTC, router = router)
        e.onPhoneNotice = { notices += it }
        e.ask("hava nasıl")
        val card = tr.sent.filterIsInstance<CardMsg>().single()
        assertEquals("Cevap alınamadı", card.title)
        assertEquals(listOf("İnternet bağlantısı yok."), card.lines)
        assertEquals(listOf("İnternet bağlantısı yok."), notices)
    }
}

/** Gerçek Gemini çağrısı: yalnızca GEMINI_API_KEY ortam değişkeni varsa çalışır; anahtar hiçbir yere yazılmaz. */
class GeminiLiveTest {
    private class JavaHttp : HttpPort {
        private val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()
        override fun post(request: HttpRequest, timeoutMs: Long): HttpResponse {
            val b = JRequest.newBuilder(URI(request.url)).timeout(Duration.ofMillis(timeoutMs))
                .POST(JRequest.BodyPublishers.ofString(request.body))
            request.headers.forEach { (k, v) -> b.header(k, v) }
            val r = client.send(b.build(), JResponse.BodyHandlers.ofString())
            return HttpResponse(r.statusCode(), r.body())
        }
    }

    @Test fun realGeminiAnswersInTurkishWithinCard() {
        val key = System.getenv("GEMINI_API_KEY")?.takeIf { it.isNotBlank() } ?: return
        val model = System.getenv("GLASS_GEMINI_MODEL") ?: GlassConfig().defaultModels.getValue("gemini")
        val p = HttpAiProvider(GeminiFormat(), ApiKey(key), model, JavaHttp())
        val router = ProviderRouter(listOf(p))
        val transient = setOf(ProviderErrorKind.TIMEOUT, ProviderErrorKind.RATE_LIMIT, ProviderErrorKind.SERVER, ProviderErrorKind.NO_INTERNET)
        var t0 = System.nanoTime()
        var s = router.askForCard("Türkiye'nin başkenti neresidir?", AskContext(recentObjects = listOf("Kettle")))
        if (s.errors.any { it in transient }) { // geçici sağlayıcı/ağ sorunu: bir kez daha dene
            t0 = System.nanoTime()
            s = router.askForCard("Türkiye'nin başkenti neresidir?", AskContext(recentObjects = listOf("Kettle")))
        }
        val ms = (System.nanoTime() - t0) / 1_000_000
        org.junit.jupiter.api.Assumptions.assumeFalse(s.errors.any { it in transient }, "Gemini geçici olarak yanıt vermedi: ${s.errors}")
        println("GEMINI_LIVE model=$model ms=$ms summarized=${s.summarized} errors=${s.errors} lines=${s.lines}")
        java.io.File("build/gemini_live.txt").writeText(s.lines.joinToString("|") + " ms=$ms", Charsets.UTF_8)
        assertTrue(s.errors.isEmpty(), "hata: ${s.errors}")
        assertFalse(s.answer.isDemo || s.answer.failed)
        assertTrue(s.lines.joinToString(" ").contains("Ankara"))
        assertTrue(s.lines.size <= 3 && s.lines.all { it.length <= 28 })
        assertFalse(s.lines.joinToString().contains(key))
    }

    @Test fun realGeminiBadKeyIsReportedNotLeaked() {
        if (System.getenv("GEMINI_API_KEY").isNullOrBlank()) return
        val bad = "AIzaSyINVALID-${System.nanoTime()}"
        val router = ProviderRouter(listOf(HttpAiProvider(GeminiFormat(), ApiKey(bad), "gemini-3.5-flash-lite", JavaHttp())))
        val a = router.ask("selam", AskContext())
        println("GEMINI_BADKEY errors=${router.lastErrorKinds} text=${a.text}")
        assertTrue(a.failed)
        assertEquals(listOf(ProviderErrorKind.BAD_KEY), router.lastErrorKinds)
        assertFalse(a.text.contains(bad))
    }
}

class ServerProviderTest {
    private val token = ApiKey("JETON-" + "x".repeat(40))

    @Test fun requestCarriesTokenOnlyInHeader() {
        val p = ServerProvider("http://10.0.0.5:8095/", token, ScriptedHttp { HttpResponse(200, "") })
        val r = p.request("Hocamın adı neydi?", AskContext(recentObjects = listOf("Fincan"), driving = DrivingLevel.L1, maxLines = 1))
        assertEquals("http://10.0.0.5:8095/glasses/ask", r.url)
        assertEquals(token.reveal(), r.headers["X-Glass-Token"])
        assertFalse(r.body.contains("JETON") || r.toString().contains("JETON"))
        val b = Json.parseToJsonElement(r.body).jsonObject
        assertEquals("L1", b["driving"]!!.jsonPrimitive.content)
        assertEquals("1", b["max_lines"]!!.jsonPrimitive.content)
    }

    @Test fun parsesRouteAndPrivacyNote() {
        val http = ScriptedHttp {
            HttpResponse(200, """{"lines":["Fıstık alerjiniz var.","Yemeyin."],"route":"yerel","used_facts":["a"],"privacy_note":"Yerel cevaplandı.","ms":900}""")
        }
        val router = ProviderRouter(listOf(ServerProvider("http://s", token, http)))
        val s = router.askForCard("fıstık yiyebilir miyim", AskContext())
        assertEquals(listOf("Fıstık alerjiniz var.", "Yemeyin."), s.lines)
        assertEquals("yerel", s.answer.route)
        assertEquals("Yerel cevaplandı.", s.answer.note)
    }

    @Test fun blockedRouteIsFailedAndNotesShownOnPhone() {
        val http = ScriptedHttp { HttpResponse(200, """{"lines":["Bu soru hassas bilgi içeriyor."],"route":"engellendi","used_facts":[],"privacy_note":"Dışarı gönderilmedi.","ms":5}""") }
        val tr = FakeTransport()
        val notices = mutableListOf<String>()
        val e = GlassEngine(tr, {}, clock = { 12 * 3_600_000L }, zone = ZoneOffset.UTC, router = ProviderRouter(listOf(ServerProvider("http://s", token, http))))
        e.onPhoneNotice = { notices += it }
        e.ask("alerjim var mı")
        assertEquals("Cevap alınamadı", tr.sent.filterIsInstance<CardMsg>().single().title)
        assertEquals(listOf("Dışarı gönderilmedi."), notices)
    }

    @Test fun serverDownFallsBackToDirectGemini() {
        val server = ServerProvider("http://s", token, ScriptedHttp { throw IOException() })
        val gemini = HttpAiProvider(GeminiFormat(), KEY, "gemini-3.1-flash-lite", ScriptedHttp { geminiReply("Ankara") })
        val router = ProviderRouter(listOf(server, gemini))
        assertEquals("gemini", router.ask("başkent", AskContext()).providerId)
        assertFalse(router.lastErrors.joinToString().contains("JETON"))
    }

    @Test fun noTokenOrUrlMeansUnavailable() {
        assertFalse(ServerProvider("", token, ScriptedHttp { error("x") }).available)
        assertFalse(ServerProvider("http://s", null, ScriptedHttp { error("x") }).available)
    }
}
