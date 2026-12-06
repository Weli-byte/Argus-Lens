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
        GlassEngine(transport, { a -> emit("""{"executed":"${a.kind}"}""") }, audit = audit)
    }.get()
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
            cmd["consent"]?.let { engine.requestAction(Action.DraftEmail("hoca@ornek.edu", "Proje planı", "Plan ektedir.", "plan.pdf")) }
            cmd["detect"]?.let {
                engine.onLensResponse("""{"objects":[{"name":"Kettle","box":[0.1,0.3,0.2,0.3],"conf":0.91}],"ms":1}""")
            }
        }.get()
    }
    loop.shutdown()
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

    fun connect() {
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
