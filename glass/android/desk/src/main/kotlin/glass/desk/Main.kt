package glass.desk

import glass.core.Action
import glass.core.AuditEntry
import glass.core.AuditLog
import glass.core.GlassEngine
import glass.core.Importance
import glass.core.Msg
import glass.core.Protocol
import glass.core.SensorFusion
import glass.core.SensorReadings
import glass.core.Transport
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URI
import java.net.http.HttpClient
import java.net.http.WebSocket
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Kullanım: desk --relay ws://127.0.0.1:8765 --room KOD
 * stdin'den satır satır JSON komut okur:
 *   {"sensors":{"speed":12.0,"inVehicle":true,"meeting":false}}   (alanlar isteğe bağlı; null = bilinmiyor)
 *   {"notify":{"title":"Yeni e-posta","importance":"NORMAL"}}
 *   {"consent":"mail"}
 * Her denetim kaydını stdout'a JSON satırı olarak yazar ({"audit":{...}}); gözlükten gelenleri {"glasses":{...}}.
 */
fun main(args: Array<String>) {
    val opts = args.toList().windowed(2, 2).associate { it[0] to it[1] }
    val relay = opts["--relay"] ?: "ws://127.0.0.1:8765"
    val room = opts["--room"] ?: error("--room gerekli")
    val loop = Executors.newSingleThreadScheduledExecutor()
    // Windows varsayılan kodlaması (cp1254) yerine her zaman UTF-8
    val out = java.io.PrintStream(java.io.FileOutputStream(java.io.FileDescriptor.out), true, "UTF-8")
    fun emit(line: String) = synchronized(out) { out.println(line); out.flush() }

    val transport = WsTransport(relay, room, loop) { line -> emit(line) }
    val audit = object : AuditLog {
        private val items = mutableListOf<AuditEntry>()
        override fun add(entry: AuditEntry) {
            items += entry
            emit("""{"audit":${Json.encodeToString(AuditEntry.serializer(), entry)}}""")
        }
        override fun all(): List<AuditEntry> = items.toList()
    }
    var readings = SensorReadings(locationSpeedKmh = 0.0, activityInVehicle = false, calendarMeeting = false)
    val engine = loop.submit<GlassEngine> {
        GlassEngine(transport, DeskPlatform(opts["--mailto"] != "off", ::emit), audit = audit)
    }.get()
    // V1: gözlük kamerası karesi -> Argus Lens (yalnızca bellekte) -> çekirdek -> gözlük
    opts["--lens"]?.let { lensUrl ->
        val bridge = LensBridge(lensUrl, emit = ::emit) { body -> loop.submit { engine.onLensResponse(body) } }
        loop.submit {
            engine.onFrame = { f ->
                runCatching { java.util.Base64.getMimeDecoder().decode(f.jpegB64) }.getOrNull()?.let { bridge.submit(it) }
            }
        }.get()
    }
    transport.connect()
    loop.scheduleAtFixedRate({ runCatching { engine.tick() } }, 500, 500, TimeUnit.MILLISECONDS)

    val json = Json { ignoreUnknownKeys = true }
    val input = java.io.BufferedReader(java.io.InputStreamReader(System.`in`, Charsets.UTF_8))
    generateSequence { input.readLine() }.forEach { line ->
        if (line.isBlank()) return@forEach
        val cmd = runCatching { json.parseToJsonElement(line).jsonObject }.getOrNull() ?: return@forEach
        loop.submit {
            cmd["sensors"]?.jsonObject?.let { s ->
                fun d(k: String) = s[k]?.jsonPrimitive?.doubleOrNull
                fun b(k: String) = s[k]?.jsonPrimitive?.booleanOrNull
                readings = readings.copy(
                    locationSpeedKmh = if ("speed" in s) d("speed") else readings.locationSpeedKmh,
                    activityInVehicle = if ("inVehicle" in s) b("inVehicle") else readings.activityInVehicle,
                    calendarMeeting = if ("meeting" in s) b("meeting") else readings.calendarMeeting,
                )
                val r = readings
                engine.updateFrom(SensorFusion { r })
                emit("""{"state":{"driving":"${engine.driving}","speed":${r.locationSpeedKmh},"inVehicle":${r.activityInVehicle},"meeting":${r.calendarMeeting}}}""")
            }
            cmd["notify"]?.jsonObject?.let { n ->
                val title = n["title"]!!.jsonPrimitive.content
                val imp = Importance.valueOf(n["importance"]?.jsonPrimitive?.content ?: "NORMAL")
                engine.notify(title, listOf(n["line"]?.jsonPrimitive?.content ?: "Deneme bildirimi"), imp)
            }
            cmd["komut"]?.let { k ->
                val command = k.jsonPrimitive.content
                // Plan ağ çağrısıdır: motor iş parçacığını bekletmemek için ayrı iş parçacığında, sonuç motora döner.
                Thread {
                    val result = glass.core.ActionPlanner.plan(command, planners())
                    emit("""{"plan":${Json.encodeToString(kotlinx.serialization.json.JsonPrimitive.serializer(), kotlinx.serialization.json.JsonPrimitive(result.toString()))}}""")
                    loop.submit { engine.handlePlan(result) }
                }.start()
            }
            cmd["consent"]?.let { engine.requestAction(Action.DraftEmail("hoca@ornek.edu", "Proje planı", "Plan ektedir.", "plan.pdf")) }
            cmd["detect"]?.let {
                engine.onLensResponse("""{"objects":[{"name":"vazo","box":[0.1,0.3,0.2,0.3],"conf":0.91}],"ms":1}""")
            }
        }.get()
    }
    loop.shutdown()
}

/**
 * Masaüstü "telefonun" eylem tarafı. Yalnızca ConsentManager onayından sonra çağrılır (Platform.perform tek yol).
 * Mail: sistemin varsayılan e-posta istemcisinde TASLAK açılır (mailto:), gönderilmez; telefondaki ACTION_SENDTO'nun karşılığı.
 */
class DeskPlatform(private val openMail: Boolean, private val emit: (String) -> Unit) : glass.core.Platform {
    override fun perform(action: Action) {
        val detail = when (action) {
            is Action.DraftEmail -> if (!openMail) "taslak hazır (mail istemcisi kapalı)" else runCatching {
                check(java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.MAIL))
                java.awt.Desktop.getDesktop().mail(URI(mailtoUri(action)))
                "mail istemcisinde taslak açıldı"
            }.getOrElse { "mail istemcisi açılamadı" }
            is Action.CalendarEvent -> "takvim: ${action.title} ${action.start}"
            is Action.Note -> "not kaydedildi"
            else -> "tamam"
        }
        val d = Json.encodeToString(kotlinx.serialization.json.JsonPrimitive.serializer(), kotlinx.serialization.json.JsonPrimitive(detail))
        emit("""{"executed":"${action.kind}","detail":$d}""")
    }
}

/** mailto: adresi; konu ve gövde UTF-8 yüzde kodlu ("+" değil "%20"). */
fun mailtoUri(a: Action.DraftEmail): String {
    fun enc(s: String) = java.net.URLEncoder.encode(s, Charsets.UTF_8).replace("+", "%20")
    val body = a.body + (a.attachmentName?.let { "\n\nEk (elle ekle): $it" } ?: "")
    return "mailto:${a.to}?subject=${enc(a.subject)}&body=${enc(body)}"
}

/** Plan sağlayıcıları: GLASS_SERVER + GLASS_TOKEN (kişisel sunucu) varsa önce o, sonra GEMINI_API_KEY ile Gemini. */
fun planners(): List<glass.core.AiProvider> {
    val http = JavaHttpPort()
    val list = mutableListOf<glass.core.AiProvider>()
    val server = System.getenv("GLASS_SERVER"); val token = System.getenv("GLASS_TOKEN")
    if (!server.isNullOrBlank() && !token.isNullOrBlank()) list += glass.core.ServerProvider(server, glass.core.ApiKey(token), http, 30_000)
    System.getenv("GEMINI_API_KEY")?.takeIf { it.isNotBlank() }?.let { k ->
        glass.core.GlassConfig().geminiModels.forEach { m ->
            list += glass.core.HttpAiProvider(glass.core.GeminiFormat(), glass.core.ApiKey(k), m, http, label = "gemini:$m")
        }
    }
    return list
}

class JavaHttpPort : glass.core.HttpPort {
    // HTTP/1.1 sabit: varsayılan HTTP/2 isteği düz http'de "Upgrade: h2c" ekler, uvicorn bu durumda gövdeyi boş okur (422).
    private val client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(java.time.Duration.ofSeconds(5)).build()
    override fun post(request: glass.core.HttpRequest, timeoutMs: Long): glass.core.HttpResponse {
        val b = java.net.http.HttpRequest.newBuilder(URI(request.url)).timeout(java.time.Duration.ofMillis(timeoutMs))
            .POST(java.net.http.HttpRequest.BodyPublishers.ofString(request.body))
        request.headers.forEach { (k, v) -> if (!k.equals("Content-Length", true)) b.header(k, v) }
        val r = try { client.send(b.build(), java.net.http.HttpResponse.BodyHandlers.ofString()) }
        catch (e: java.net.http.HttpTimeoutException) { throw java.net.SocketTimeoutException() }
        return glass.core.HttpResponse(r.statusCode(), r.body())
    }
}

/**
 * Kareyi Argus Lens'e (`POST {url}/glasses/describe`, image/jpeg) gönderir. Kare yalnızca bellekte tutulur,
 * içeriği günlüğe yazılmaz. Meşgulken gelen kare atlanır (en fazla bir istek).
 */
class LensBridge(
    url: String,
    private val emit: (String) -> Unit,
    private val onResult: (String?) -> Unit,
) {
    private val endpoint = url.trimEnd('/') + "/glasses/describe"
    private val client = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(java.time.Duration.ofSeconds(3)).build()
    private val busy = java.util.concurrent.atomic.AtomicBoolean(false)

    fun submit(jpeg: ByteArray): Boolean {
        if (!busy.compareAndSet(false, true)) return false
        val req = java.net.http.HttpRequest.newBuilder(URI(endpoint)).timeout(java.time.Duration.ofSeconds(6))
            .header("Content-Type", "image/jpeg")
            .POST(java.net.http.HttpRequest.BodyPublishers.ofByteArray(jpeg)).build()
        val t0 = System.nanoTime()
        client.sendAsync(req, java.net.http.HttpResponse.BodyHandlers.ofString()).whenComplete { r, err ->
            val ms = (System.nanoTime() - t0) / 1_000_000
            try {
                if (err != null || r == null || r.statusCode() != 200) {
                    val why = err?.javaClass?.simpleName ?: "HTTP ${r?.statusCode()}"
                    // Akış karesi: her hatada "Görü alınamadı" kartı göstermek ekranı doldurur; yalnızca günlüğe yaz.
                    emit("""{"lens":{"error":"$why"}}""")
                } else {
                    val n = Regex("\"name\"").findAll(r.body()).count()
                    emit("""{"lens":{"ms":$ms,"n":$n}}""")
                    onResult(r.body())
                }
            } finally {
                busy.set(false)
            }
        }
        return true
    }
}

/** java.net.http WebSocket ile relay aktarımı. Gelen mesajlar motor iş parçacığına aktarılır. */
class WsTransport(
    private val relay: String,
    private val room: String,
    private val loop: java.util.concurrent.ExecutorService,
    private val log: (String) -> Unit,
) : Transport {
    private var ws: WebSocket? = null
    private var listener: (Msg) -> Unit = {}
    override var connected = false
        private set

    /**
     * Oda gözlük bağlanınca oluşur; telefon önce gelirse relay reddeder (403). Bu durumda gözlüğü bekler
     * (saniyede bir dener, en fazla [waitMs]). Böylece demo betiği desk'i tarayıcıdan önce başlatabilir.
     */
    fun connect(waitMs: Long = 600_000) {
        val end = System.currentTimeMillis() + waitMs
        var announced = false
        while (true) {
            try {
                connectOnce(); return
            } catch (e: Exception) {
                if (System.currentTimeMillis() > end) throw e
                if (!announced) { log("""{"waiting":"gözlük bekleniyor"}"""); announced = true }
                Thread.sleep(1000)
            }
        }
    }

    private fun connectOnce() {
        val buf = StringBuilder()
        ws = HttpClient.newHttpClient().newWebSocketBuilder()
            .buildAsync(URI("$relay/ws?room=$room&role=phone"), object : WebSocket.Listener {
                override fun onOpen(webSocket: WebSocket) { connected = true; webSocket.request(1) }
                override fun onText(webSocket: WebSocket, data: CharSequence, last: Boolean): CompletionStage<*> {
                    buf.append(data)
                    if (last) {
                        val text = buf.toString(); buf.setLength(0)
                        log("""{"glasses":$text}""")
                        Protocol.decode(text)?.let { m -> loop.submit { listener(m) } }
                    }
                    webSocket.request(1)
                    return CompletableFuture.completedFuture(null)
                }
                override fun onClose(webSocket: WebSocket, statusCode: Int, reason: String): CompletionStage<*> {
                    connected = false
                    log("""{"closed":$statusCode}""")
                    return CompletableFuture.completedFuture(null)
                }
            }).get(10, TimeUnit.SECONDS)
    }

    override fun send(msg: Msg) { ws?.sendText(Protocol.encode(msg), true)?.get(5, TimeUnit.SECONDS) }
    override fun setListener(listener: (Msg) -> Unit) { this.listener = listener }
}
