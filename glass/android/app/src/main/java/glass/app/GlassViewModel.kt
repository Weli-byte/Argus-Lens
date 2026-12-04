package glass.app

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import glass.core.Action
import glass.core.ActionExecutor
import glass.core.AuditEntry
import glass.core.Candidate
import glass.core.CompensationProfile
import glass.core.DrivingLevel
import glass.core.GlassEngine
import glass.core.Importance
import glass.core.LensText
import glass.core.RawDetection
import glass.core.SensorSnapshot

/** Telefon arayüzünün durumu. Kararlar `GlassEngine`'de; burası yalnızca bağlar. */
class GlassViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("glass", 0)

    var relayUrl by mutableStateOf(prefs.getString("relayUrl", "") ?: "")
        private set
    /** Argus Lens sunucusu, ör. http://192.168.1.20:8095 (varsayılan boş). */
    var lensUrl by mutableStateOf(prefs.getString("lensUrl", "") ?: "")
        private set
    var visionBusy by mutableStateOf(false)
        private set
    var visionStatus by mutableStateOf("")
        private set
    var cameraReady by mutableStateOf(false)
        private set
    var room by mutableStateOf(prefs.getString("room", "") ?: "")
        private set
    var connected by mutableStateOf(false)
        private set
    var driving by mutableStateOf(DrivingLevel.L0)
        private set
    var profile by mutableStateOf(CompensationProfile.OFF)
        private set
    var speedKmh by mutableStateOf(0f)
        private set
    var inVehicle by mutableStateOf(false)
        private set
    var inMeeting by mutableStateOf(false)
        private set
    var lastAnswer by mutableStateOf("")
        private set
    var screenOnMsToday by mutableStateOf(0L)
        private set
    val notices = mutableStateListOf<String>()
    val auditEntries = mutableStateListOf<AuditEntry>()

    private val transport: RelayTransport = RelayTransport(
        onState = { connected = it },
        onDisconnected = { engine.onDisconnected(); sync() },
    )

    /** Sprint 0: eylem gerçek dış etki yapmaz; yalnızca bildirim. Gerçek Intent'ler Sprint 5'te. */
    private val executor: ActionExecutor = ActionExecutor { action -> notice("Eylem çalıştı (deneme): ${action.toCard().title}") }

    private val engine: GlassEngine = GlassEngine(transport, executor).also { e ->
        e.onPhoneNotice = { notice(it) }
    }

    private val lensClient = LensClient()
    private val camera = CameraCapture(app)

    fun updateLensUrl(url: String) {
        lensUrl = url.trim()
        prefs.edit().putString("lensUrl", lensUrl).apply()
    }

    fun bindCamera(owner: androidx.lifecycle.LifecycleOwner) = camera.bind(owner) { cameraReady = it }

    fun cameraDenied() { visionStatus = "Kamera izni verilmedi. Galeriden fotoğraf seçebilirsiniz." }

    /** Kameradan tek kare -> Argus Lens. */
    fun captureAndSend() {
        if (!cameraReady) { notice("Kamera hazır değil. Galeriden fotoğraf seçebilirsiniz."); return }
        visionBusy = true
        visionStatus = "Fotoğraf çekiliyor…"
        camera.takeJpeg { jpeg -> sendFrame(jpeg) }
    }

    /** Galeriden seçilen fotoğrafın baytları (bellekte) -> 720p -> Argus Lens. */
    fun sendPicked(raw: ByteArray?) {
        visionBusy = true
        sendFrame(raw?.let { FrameCodec.toJpeg720(it) })
    }

    private fun sendFrame(jpeg: ByteArray?) {
        if (lensUrl.isBlank()) {
            visionBusy = false
            visionStatus = "Ayarlar'da Argus Lens sunucu adresini yazın."
            return
        }
        if (jpeg == null) {
            visionBusy = false
            visionStatus = LensText.FAILED
            engine.onLensResponse(null)
            sync()
            return
        }
        visionStatus = "Gönderiliyor…"
        val t0 = android.os.SystemClock.elapsedRealtime()
        lensClient.describe(lensUrl, jpeg) { body ->
            // Kare bu noktadan sonra hiçbir yerde tutulmaz (yalnızca bu kapanışta yaşadı).
            val shown = engine.onLensResponse(body)
            val ms = android.os.SystemClock.elapsedRealtime() - t0
            visionStatus = if (shown == null) LensText.FAILED else "$shown nesne · $ms ms"
            visionBusy = false
            sync()
        }
    }

    private fun notice(text: String) {
        notices.add(0, text)
        if (notices.size > 20) notices.removeAt(notices.lastIndex)
    }

    private fun sync() {
        driving = engine.driving
        screenOnMsToday = engine.screenOnMsToday
        val all = engine.audit.all()
        if (all.size != auditEntries.size) {
            auditEntries.clear()
            auditEntries.addAll(all.asReversed())
        }
    }

    fun tick() { engine.tick(); sync() }

    fun updateConnection(url: String, code: String) {
        relayUrl = url; room = code
        prefs.edit().putString("relayUrl", url).putString("room", code).apply()
    }

    fun connect() {
        if (relayUrl.isBlank() || room.isBlank()) { notice("Önce aktarım adresini ve oda kodunu yazın."); return }
        transport.connect(relayUrl, room)
    }

    fun disconnect() = transport.close()

    fun setSensors(speed: Float = speedKmh, vehicle: Boolean = inVehicle, meeting: Boolean = inMeeting) {
        speedKmh = speed; inVehicle = vehicle; inMeeting = meeting
        engine.updateSensors(SensorSnapshot(speed.toDouble(), vehicle, meeting))
        sync()
    }

    fun setCompensation(p: CompensationProfile) {
        profile = p
        engine.setCompensation(p)
    }

    /** Sahte tespit (Sprint 1'de gerçek kamera + Argus Lens gelecek). */
    fun sendKitchenDemo() {
        engine.onDetections(
            listOf(
                RawDetection(listOf(0.10, 0.30, 0.25, 0.35), listOf(Candidate("Kettle", 0.91))),
                RawDetection(listOf(0.45, 0.50, 0.15, 0.20), listOf(Candidate("Fincan", 0.78))),
                RawDetection(listOf(0.80, 0.40, 0.15, 0.25), listOf(Candidate("Şişe", 0.52), Candidate("Vazo", 0.48))),
            ),
            place = "mutfakta",
        )
        sync()
    }

    fun sendNotification(importance: Importance) {
        val title = when (importance) {
            Importance.LOW -> "Kargo yolda"
            Importance.NORMAL -> "Yeni e-posta"
            Importance.HIGH -> "Toplantı 5 dk sonra"
            Importance.CRITICAL -> "Acil arama"
        }
        engine.notify(title, listOf("Deneme bildirimi"), importance)
        sync()
    }

    fun requestMailDraft() {
        engine.requestAction(Action.DraftEmail("hoca@ornek.edu", "Proje planı", "Plan ektedir.", "plan.pdf"))
        sync()
    }

    /** Sprint 0'da yalnızca DemoProvider var (anında döner). Gerçek ağ çağrısı gelince (S2) arka plana alınacak. */
    fun ask(question: String) {
        if (question.isBlank()) return
        lastAnswer = engine.ask(question).text
        sync()
    }

    override fun onCleared() {
        transport.close()
    }
}
