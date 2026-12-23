package glass.app

import android.app.Application
import androidx.compose.runtime.getValue
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import glass.core.Action
import glass.core.ActionPlanner
import glass.core.PlanResult
import glass.core.AuditEntry
import glass.core.Candidate
import glass.core.CompensationProfile
import glass.core.DrivingLevel
import glass.core.GlassEngine
import glass.core.Importance
import glass.core.LensText
import glass.core.RawDetection
import glass.core.SensorSnapshot
import glass.core.AiProvider
import glass.core.ClaudeFormat
import glass.core.GeminiFormat
import glass.core.HttpAiProvider
import glass.core.MicPurpose
import glass.core.OpenAiFormat
import glass.core.ProviderBench
import glass.core.ProviderFormat
import glass.core.Wer
import glass.core.SensorFusion
import glass.core.ApiKey
import glass.core.ServerProvider
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.util.concurrent.Executors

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

    /** Sprint 6: gerçek Ray-Ban Display (Meta DAT). Motor hangi aktarımın kullanıldığını bilmez. */
    private val dat: DatTransport = DatTransport(app, { s -> datStatus = s; connected = dat.connected }, { engine.onDisconnected(); sync() })
    private val link = glass.core.SwitchableTransport(transport)
    /** "simulasyon" | "gozluk" | "sahte" */
    var glassesMode by mutableStateOf(prefs.getString("glassesMode", "simulasyon") ?: "simulasyon")
        private set
    var datStatus by mutableStateOf("")
        private set
    var previewNonce by mutableStateOf(0)
        private set

    /** Sprint 5: gerçek eylemler (mail taslağı / takvim ekranı / not). Yalnızca onaylı sonuçla çağrılır. */
    private val platform = AndroidPlatform(app, { notice(it) }, { refreshNotes() })
    val notes = mutableStateListOf<String>()

    /** Kalıcı denetim kaydı (Room). */
    private val auditLog = RoomAuditLog(app)

    private val engine: GlassEngine = GlassEngine(link, platform, audit = auditLog, lensStore = RoomLensStore(app)).also { e ->
        e.onPhoneNotice = { notice(it) }
        // S7: gözlük kamerası karesi (simülatörde web kamerası) -> Argus Lens. Meşgulken gelen kare atlanır.
        e.onFrame = { f ->
            if (!visionBusy) {
                visionBusy = true
                sendFrame(runCatching { android.util.Base64.decode(f.jpegB64, android.util.Base64.DEFAULT) }.getOrNull(), stream = true)
            }
        }
    }

    /** S7 yedek girdi: ses tuşlarıyla onay/ret (ayarda kapalı başlar). */
    var volumeKeys by mutableStateOf(prefs.getBoolean("volumeKeys", false))
        private set
    private val volumeSource = VolumeKeyInputSource { engine.consentPending }.also {
        it.enabled = volumeKeys
        engine.bindInput(it)
    }

    fun toggleVolumeKeys(on: Boolean) {
        volumeKeys = on
        volumeSource.enabled = on
        prefs.edit().putBoolean("volumeKeys", on).apply()
    }

    /** MainActivity.onKeyDown'dan çağrılır; true = tuş onay için kullanıldı. */
    fun onVolumeKey(keyCode: Int, repeatCount: Int): Boolean =
        volumeSource.onKeyDown(keyCode, repeatCount).also { if (it) sync() }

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

    /**
     * `stream = true`: gözlük kamerası akışından gelen kare (saniyede ~1). Lens'e ulaşılamazsa her kare için gözlükte
     * hata kartı çıkmaz (dikkat bütçesini ve onay kartlarını tıkamasın); yalnızca telefondaki durum yazısı güncellenir.
     */
    private fun sendFrame(jpeg: ByteArray?, stream: Boolean = false) {
        if (lensUrl.isBlank()) {
            visionBusy = false
            visionStatus = "Ayarlar'da Argus Lens sunucu adresini yazın."
            return
        }
        if (jpeg == null) {
            visionBusy = false
            visionStatus = LensText.FAILED
            if (stream) return
            engine.onLensResponse(null)
            sync()
            return
        }
        visionStatus = "Gönderiliyor…"
        val t0 = android.os.SystemClock.elapsedRealtime()
        lensClient.describe(lensUrl, jpeg) { body ->
            // Kare bu noktadan sonra hiçbir yerde tutulmaz (yalnızca bu kapanışta yaşadı).
            if (stream && body == null) {
                visionStatus = LensText.FAILED
                visionBusy = false
                return@describe
            }
            val shown = engine.onLensResponse(body)
            val ms = android.os.SystemClock.elapsedRealtime() - t0
            if (shown != null) pilot.recordLatency("lens", ms)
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
        listeningMode = engine.listeningMode
        driving = engine.driving
        screenOnMsToday = engine.screenOnMsToday
        val all = engine.audit.all()
        if (all.size != auditEntries.size) {
            auditEntries.clear()
            auditEntries.addAll(all.asReversed())
        }
    }

    // =====================================================================
    // Sprint 3: sensörler (otomatik) ya da elle bağlam
    // =====================================================================

    private val sensors = AndroidSensors(app)
    /** "otomatik" (telefon sensörleri) | "elle" */
    var sensorMode by mutableStateOf(prefs.getString("sensorMode", "elle") ?: "elle")
        private set
    var sensorInfo by mutableStateOf("")
        private set
    private var ticks = 0
    private var foreground = false

    fun changeSensorMode(mode: String) {
        sensorMode = mode
        prefs.edit().putString("sensorMode", mode).apply()
        if (mode == "otomatik" && foreground) sensors.start() else sensors.stop()
        if (mode == "elle") setSensors()
    }

    /** İzinler verildikten sonra sensörleri yeniden başlat. */
    fun sensorPermissionsChanged() { sensors.stop(); if (sensorMode == "otomatik" && foreground) sensors.start() }

    fun onForeground() { foreground = true; if (sensorMode == "otomatik") sensors.start() }
    fun onBackground() { foreground = false; sensors.stop() }

    private var modeApplied = false

    fun tick() {
        if (!modeApplied) { modeApplied = true; if (glassesMode != "simulasyon") applyGlassesMode() }
        if (glassesMode != "simulasyon") connected = dat.connected
        if (sensorMode == "otomatik") {
            if (ticks++ % 3 == 0) sensors.poll()
            val r = sensors.readings(null, null)
            val fusion = SensorFusion { r }
            engine.updateFrom(fusion)
            val snap = fusion.snapshot()
            sensorInfo = "Hız: ${snap.speedKmh?.let { "%.0f km/s".format(it) } ?: "bilinmiyor"} · " +
                "Araçta: ${snap.inVehicle?.let { if (it) "evet" else "hayır" } ?: "bilinmiyor"} · " +
                "Toplantı: ${snap.inMeeting?.let { if (it) "evet" else "hayır" } ?: "bilinmiyor"}" +
                if (!sensors.hasLocation && !sensors.hasActivity) "\nİzin verilmediği için seviye kısıtlı (L3) kalır; izin verin ya da elle moda geçin." else ""
        }
        engine.tick(); sync()
    }

    fun clearAudit() { auditLog.clear(); sync() }

    // =====================================================================
    // Sprint 4: Lens Belleği ayarları
    // =====================================================================

    var lensTtlHours by mutableStateOf(prefs.getInt("lensTtlH", 24))
        private set
    var lensRoom by mutableStateOf(prefs.getString("lensRoom", "") ?: "")
        private set
    val lensEntries = mutableStateListOf<glass.core.MemoryEntry>()

    init {
        engine.memory.ttlMs = lensTtlHours * 3_600_000L
        engine.currentRoom = lensRoom.ifBlank { null }
    }

    fun updateLensTtl(hours: Int) {
        lensTtlHours = hours.coerceIn(1, 24 * 7)
        prefs.edit().putInt("lensTtlH", lensTtlHours).apply()
        engine.memory.ttlMs = lensTtlHours * 3_600_000L
        refreshLens()
    }

    fun updateLensRoom(name: String) {
        lensRoom = name.trim()
        prefs.edit().putString("lensRoom", lensRoom).apply()
        engine.currentRoom = lensRoom.ifBlank { null }
    }

    fun refreshLens() {
        lensEntries.clear()
        lensEntries.addAll(engine.memory.all(System.currentTimeMillis()).asReversed())
    }

    fun clearLens() { engine.memory.clearAll(); refreshLens(); notice("Lens Belleği silindi.") }

    // ---- Sprint 8: pilot ölçümleri (anonim; yalnızca sayılar, yerel dosya)
    private var pilot = glass.core.PilotMetrics()
    private var pilotStartMs = System.currentTimeMillis()
    var pilotStatus by mutableStateOf("")
        private set

    /** Yeni pilot oturumu: ölçümler sıfırlanır, süre bu andan sayılır. */
    fun startPilotSession() {
        pilot = glass.core.PilotMetrics()
        pilotStartMs = System.currentTimeMillis()
        pilotStatus = "Pilot oturumu başladı."
    }

    /** Anonim özeti uygulamanın kendi klasörüne yazar (Android/data/glass.app/files/pilot/). Kare, ses, metin yok. */
    fun savePilotMetrics(): java.io.File? {
        val now = System.currentTimeMillis()
        val rows = engine.audit.all().filter { it.timeMs >= pilotStartMs }
        val json = pilot.toJson(pilot.summary(rows, sessionMs = now - pilotStartMs))
        val dir = getApplication<Application>().getExternalFilesDir("pilot") ?: return null.also { pilotStatus = "Klasör açılamadı." }
        val name = "pilot_" + java.text.SimpleDateFormat("yyyyMMdd_HHmm", java.util.Locale.ROOT).format(java.util.Date(now)) + ".json"
        return java.io.File(dir, name).apply { writeText(json) }.also { pilotStatus = "Kaydedildi: files/pilot/$name" }
    }

    fun pilotJson(): String = pilot.toJson(
        pilot.summary(engine.audit.all().filter { it.timeMs >= pilotStartMs }, sessionMs = System.currentTimeMillis() - pilotStartMs)
    )

    /** Günlük dışa aktarma metni (paylaşım menüsüyle; dosyaya yazılmaz). */
    fun auditExport(format: String, kinds: Set<String>): String {
        val rows = engine.audit.all().filter { kinds.isEmpty() || it.kind.name in kinds }
        return if (format == "csv") {
            fun q(v: String?) = "\"" + (v ?: "").replace("\"", "\"\"") + "\""
            (listOf("zaman_ms,tur,ozet,karar,nasil,eylem,deger") + rows.map {
                listOf(it.timeMs.toString(), it.kind.name, q(it.summary), q(it.decision), q(it.how), q(it.actionType), (it.value ?: "").toString()).joinToString(",")
            }).joinToString("\n")
        } else Json.encodeToString(kotlinx.serialization.builtins.ListSerializer(AuditEntry.serializer()), rows)
    }

    fun updateConnection(url: String, code: String) {
        relayUrl = url; room = code
        prefs.edit().putString("relayUrl", url).putString("room", code).apply()
    }

    fun connect() {
        if (relayUrl.isBlank() || room.isBlank()) { notice("Önce aktarım adresini ve oda kodunu yazın."); return }
        transport.connect(relayUrl, room)
    }

    fun disconnect() = transport.close()

    fun changeGlassesMode(mode: String) {
        glassesMode = mode
        prefs.edit().putString("glassesMode", mode).apply()
        applyGlassesMode()
    }

    private fun applyGlassesMode() {
        when (glassesMode) {
            "simulasyon" -> { dat.stop(); link.switchTo(transport); datStatus = "" }
            else -> {
                transport.close()
                link.switchTo(dat)
                datStatus = "Bağlanıyor…"
                dat.start(mock = glassesMode == "sahte")
                previewNonce++
            }
        }
        connected = link.connected
    }

    fun registerGlasses(activity: android.app.Activity) = dat.register(activity)
    fun mockBand(action: String) = dat.mockBand(action)
    fun glassesPreview(ctx: android.content.Context): android.view.View? = dat.previewView(ctx)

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

    // =====================================================================
    // Sprint 5: komut -> plan -> onay kartı -> (pinch) -> eylem
    // =====================================================================

    var commandBusy by mutableStateOf(false)
        private set
    var commandStatus by mutableStateOf("")
        private set

    /** "Hocaya planı gönder": plan arka planda üretilir; eylem ancak gözlükte pinch ile çalışır. */
    fun runCommand(command: String) {
        if (command.isBlank() || commandBusy) return
        commandBusy = true
        commandStatus = "Komut işleniyor…"
        val providers = buildProviders()
        background.execute {
            val result = ActionPlanner.plan(command.trim(), providers)
            main.post {
                commandBusy = false
                commandStatus = when (result) {
                    is PlanResult.Ready -> "Gözlükte onay kartı: pinch = onay, çift pinch = ret (20 sn)."
                    is PlanResult.NeedsInfo -> "Soru: ${result.question}"
                    is PlanResult.Rejected -> result.reason
                }
                engine.handlePlan(result)
                sync()
            }
        }
    }

    fun startVoiceCommand() = startVoiceQuestion { text -> runCommand(text) }

    fun refreshNotes() { notes.clear(); notes.addAll(platform.notes()) }
    fun deleteNote(i: Int) { platform.deleteNote(i); refreshNotes() }

    // =====================================================================
    // Sprint 2: yapay zekâ sağlayıcıları, Fısılda-Sor, rızalı mod
    // =====================================================================

    private val secrets = SecretStore(app)
    private val http = OkHttpPort()
    private val background = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val phoneStt = PhoneStt(app)
    private val recorder = MemoryRecorder()

    /** "otomatik" | "gemini" | "openai" | "claude" */
    var providerChoice by mutableStateOf(prefs.getString("provider", "otomatik") ?: "otomatik")
        private set
    var geminiModel by mutableStateOf(prefs.getString("model_gemini", null) ?: engine.cfg.defaultModels.getValue("gemini"))
        private set
    /** Hangi sağlayıcıların anahtarı kayıtlı (değerler asla arayüze dönmez). */
    var keysSaved by mutableStateOf(PROVIDERS.associateWith { secrets.has(keyName(it)) })
        private set
    /** "telefon" (SpeechRecognizer) | "sunucu" (Whisper) */
    var sttMethod by mutableStateOf(prefs.getString("stt", "telefon") ?: "telefon")
        private set
    var profileNote by mutableStateOf(prefs.getString("profileNote", "") ?: "")
        private set
    /** Kişiselleştirilmiş sunucu yolu açık mı (Argus sunucusu adresi girilmişse varsayılan açık). */
    var personalServer by mutableStateOf(prefs.getBoolean("personalServer", true))
        private set
    /** Son cevabın yolu (geri bildirime eklenir) ve geri bildirim verildi mi. */
    var lastRoute by mutableStateOf<String?>(null)
        private set
    var feedbackSent by mutableStateOf(false)
        private set
    // Hakkımda ekranı (sunucudan)
    val facts = mutableStateListOf<MemFact>()
    val vocabItems = mutableStateListOf<MemVocab>()
    val profileRules = mutableStateListOf<String>()
    var memoryStatus by mutableStateOf("")
        private set
    var askBusy by mutableStateOf(false)
        private set
    var voiceStatus by mutableStateOf("")
        private set
    var listeningMode by mutableStateOf(false)
        private set
    val benchRows = mutableStateListOf<String>()
    var benchRunning by mutableStateOf(false)
        private set
    /** WER aracı: cümle sırası ve yöntem başına tanınan metinler. */
    var werIndex by mutableStateOf(0)
        private set
    val werResults = mutableStateMapOf<String, String>() // "telefon:3" -> metin

    init {
        engine.profileNote = profileNote
        rebuildProviders()
    }

    private fun keyName(id: String) = "key_$id"

    private fun modelFor(id: String) = when (id) {
        "gemini" -> geminiModel
        else -> prefs.getString("model_$id", null) ?: engine.cfg.defaultModels.getValue(id)
    }

    private fun formatFor(id: String): ProviderFormat = when (id) {
        "gemini" -> GeminiFormat(engine.cfg.geminiThinkingLevel)
        "openai" -> OpenAiFormat()
        else -> ClaudeFormat()
    }

    /** Telefon başına rastgele kimlik jetonu (Keystore ile şifreli). Sunucu yalnızca özetini görür. */
    private fun serverToken(): ApiKey {
        secrets.get("server_token")?.let { return it }
        val bytes = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
        val t = android.util.Base64.encodeToString(bytes, android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING)
        secrets.put("server_token", t)
        return ApiKey(t)
    }

    private fun buildProviders(): List<AiProvider> {
        val direct = mutableListOf<AiProvider>()
        val order = if (providerChoice == "otomatik") PROVIDERS else listOf(providerChoice) + PROVIDERS.filter { it != providerChoice }
        for (id in order) {
            val key = secrets.get(keyName(id))
            if (id == "gemini") {
                val models = (listOf(geminiModel) + engine.cfg.geminiModels).distinct()
                models.forEach { m ->
                    direct += HttpAiProvider(formatFor(id), key, m, http, engine.cfg.providerTimeoutMs, engine.cfg.providerMaxTokens, label = "gemini:$m")
                }
            } else {
                direct += HttpAiProvider(formatFor(id), key, modelFor(id), http, engine.cfg.providerTimeoutMs, engine.cfg.providerMaxTokens)
            }
        }
        val server = if (personalServer) listOf(ServerProvider(lensUrl, serverToken(), http)) else emptyList()
        return server + direct
    }

    private fun rebuildProviders() {
        engine.router.providers = buildProviders()
        keysSaved = PROVIDERS.associateWith { secrets.has(keyName(it)) }
    }

    fun saveKey(id: String, value: String) {
        secrets.put(keyName(id), value)
        rebuildProviders()
        notice(if (value.isBlank()) "Anahtar silindi." else "Anahtar şifreli olarak kaydedildi.")
    }

    fun setProvider(choice: String) {
        providerChoice = choice
        prefs.edit().putString("provider", choice).apply()
        rebuildProviders()
    }

    fun updateGeminiModel(model: String) {
        geminiModel = model.trim().ifEmpty { engine.cfg.defaultModels.getValue("gemini") }
        prefs.edit().putString("model_gemini", geminiModel).apply()
        rebuildProviders()
    }

    fun setStt(method: String) {
        sttMethod = method
        prefs.edit().putString("stt", method).apply()
    }

    fun updateProfileNote(note: String) {
        profileNote = note.take(300)
        engine.profileNote = profileNote
        prefs.edit().putString("profileNote", profileNote).apply()
    }

    /** Fısılda-Sor: bağlam ana iş parçacığında alınır, ağ çağrısı arka planda, gösterim yine ana iş parçacığında. */
    fun ask(question: String) {
        if (question.isBlank() || askBusy) return
        // "Anahtarım nerede?": önce telefondaki Lens Belleği (ağa çıkmaz)
        if (engine.answerFromLensMemory(question)) {
            val a = engine.lastLocalAnswer!!
            lastAnswer = a.text; lastRoute = a.route; feedbackSent = false
            sync(); return
        }
        askBusy = true
        val ctx = engine.askContext()
        val t0 = android.os.SystemClock.elapsedRealtime()
        background.execute {
            val shaped = engine.router.askForCard(question, ctx)
            main.post {
                pilot.recordLatency("soru", android.os.SystemClock.elapsedRealtime() - t0)
                engine.showAnswer(shaped)
                lastAnswer = shaped.lines.joinToString("\n")
                lastRoute = shaped.answer.route ?: shaped.answer.providerId
                feedbackSent = false
                askBusy = false
                sync()
            }
        }
    }

    /** Kullanıcının kendi sorusu: düğmeyle başlar (MicPurpose.USER_QUESTION). */
    fun startVoiceQuestion(onText: (String) -> Unit = ::ask) {
        if (!engine.micAllowed(MicPurpose.USER_QUESTION)) return
        if (sttMethod == "telefon") {
            voiceStatus = "Dinleniyor…"
            phoneStt.listen { text, err ->
                voiceStatus = err ?: "“$text”"
                if (text != null) onText(text)
            }
        } else {
            if (lensUrl.isBlank()) { voiceStatus = "Ayarlar'da sunucu adresini yazın."; return }
            voiceStatus = if (recorder.start()) "Kaydediliyor… (bitirmek için tekrar basın)" else "Mikrofon açılamadı."
        }
    }

    /** Sunucu yönteminde kaydı bitirir ve metne çevirir. Ses baytları yalnızca bu çağrı boyunca bellekte yaşar. */
    fun finishVoiceQuestion(onText: (String) -> Unit = ::ask) {
        if (sttMethod == "telefon") { phoneStt.stop(); return }
        val wav = recorder.stop() ?: run { voiceStatus = "Ses kaydedilemedi."; return }
        voiceStatus = "Metne çevriliyor…"
        lensClient.transcribe(lensUrl, wav, if (personalServer) serverToken().reveal() else null) { body ->
            val text = body?.let { runCatching { Json.parseToJsonElement(it).jsonObject["text"]?.jsonPrimitive?.content }.getOrNull() }
            if (text.isNullOrBlank()) voiceStatus = "Konuşma metne çevrilemedi." else { voiceStatus = "“$text”"; onText(text) }
        }
    }

    val recording: Boolean get() = recorder.recording

    fun requestListeningMode() {
        engine.requestListeningMode()
        sync()
    }

    fun stopListeningMode() {
        engine.stopListeningMode()
        sync()
    }

    /** SPEC 6.8 karşılaştırma aracı: 20 soru x anahtarı olan sağlayıcılar. */
    fun runBench() {
        if (benchRunning) return
        benchRunning = true
        benchRows.clear()
        val providers = buildProviders()
        background.execute {
            ProviderBench.run(providers, engine.cfg) { row ->
                val line = "${row.providerId} · ${row.ms} ms · ${row.question.take(24)} → " +
                    (row.error?.userText ?: row.lines.joinToString(" / "))
                main.post { benchRows.add(line) }
            }
            main.post {
                benchRunning = false
                if (benchRows.isEmpty()) benchRows.add("Anahtarı kayıtlı sağlayıcı yok.")
            }
        }
    }

    /** WER aracı: o anki cümleyi seçilen yöntemle tanıt ve sonucu sakla (sunucu yönteminde 1. basış başlatır, 2. bitirir). */
    fun werSpeak(method: String) {
        val idx = werIndex
        val store: (String) -> Unit = { text -> werResults["$method:$idx"] = text }
        if (method == "telefon") {
            voiceStatus = "Dinleniyor…"
            phoneStt.listen { text, err -> voiceStatus = err ?: "“$text”"; if (text != null) store(text) }
            return
        }
        if (lensUrl.isBlank()) { voiceStatus = "Ayarlar'da sunucu adresini yazın."; return }
        if (!recorder.recording) {
            voiceStatus = if (recorder.start()) "Kaydediliyor… (bitirmek için tekrar basın)" else "Mikrofon açılamadı."
            return
        }
        val wav = recorder.stop() ?: run { voiceStatus = "Ses kaydedilemedi."; return }
        voiceStatus = "Metne çevriliyor…"
        lensClient.transcribe(lensUrl, wav, if (personalServer) serverToken().reveal() else null) { body ->
            val text = body?.let { runCatching { Json.parseToJsonElement(it).jsonObject["text"]?.jsonPrimitive?.content }.getOrNull() }
            if (text.isNullOrBlank()) voiceStatus = "Konuşma metne çevrilemedi." else { voiceStatus = "“$text”"; store(text) }
        }
    }

    fun werMove(delta: Int) { werIndex = (werIndex + delta).coerceIn(0, Wer.SENTENCES.lastIndex) }

    /** Yöntem başına ağırlıklı WER (yalnızca denenen cümleler). */
    fun werSummary(): String = listOf("telefon", "sunucu").joinToString("   ") { m ->
        val done = Wer.SENTENCES.indices.filter { werResults.containsKey("$m:$it") }
        if (done.isEmpty()) "$m: -" else {
            val words = done.sumOf { Wer.SENTENCES[it].split(" ").size }
            val err = done.sumOf { Wer.compute(Wer.SENTENCES[it], werResults.getValue("$m:$it")) * Wer.SENTENCES[it].split(" ").size }
            "$m: WER %.2f (%d/20)".format(err / words, done.size)
        }
    }

    /** `tools/wer_eval.py --hyp-json` biçiminde (panoya kopyalanır; dosyaya yazılmaz). */
    fun werExportJson(method: String): String = buildJsonObject {
        put("method", method)
        putJsonArray("items") {
            Wer.SENTENCES.indices.filter { werResults.containsKey("$method:$it") }.forEach { i ->
                addJsonObject { put("index", i + 1); put("text", werResults.getValue("$method:$i")) }
            }
        }
    }.toString()

    // =====================================================================
    // Kişisel bellek (A), tercih profili (B), kelime listesi (C) — sunucuda, şifreli
    // =====================================================================

    private val memory = MemoryClient()
    private val json = Json { ignoreUnknownKeys = true }

    fun togglePersonalServer(on: Boolean) {
        personalServer = on
        prefs.edit().putBoolean("personalServer", on).apply()
        rebuildProviders()
    }

    private fun mem(method: String, path: String, body: String? = null, done: (String?) -> Unit) {
        if (lensUrl.isBlank()) { memoryStatus = "Ayarlar'da Argus sunucu adresini yazın."; return }
        memory.call(lensUrl, serverToken().reveal(), method, path, body) { code, text ->
            if (code in 200..299) { memoryStatus = ""; done(text) }
            else memoryStatus = if (code == 0) "Sunucuya ulaşılamadı." else "Sunucu hatası ($code)."
        }
    }

    fun refreshMemory() {
        mem("GET", "/glasses/me/facts") { t ->
            facts.clear()
            t?.let { json.parseToJsonElement(it).jsonObject["facts"]!!.jsonArray.forEach { f -> facts += MemFact.from(f.jsonObject) } }
        }
        mem("GET", "/glasses/me/vocab") { t ->
            vocabItems.clear()
            t?.let { json.parseToJsonElement(it).jsonObject["vocab"]!!.jsonArray.forEach { v -> vocabItems += MemVocab.from(v.jsonObject) } }
        }
        mem("GET", "/glasses/me/profile") { t ->
            profileRules.clear()
            t?.let { json.parseToJsonElement(it).jsonObject["rules"]!!.jsonArray.forEach { r -> profileRules += r.jsonPrimitive.content } }
        }
    }

    fun addFact(text: String) {
        if (text.isBlank()) return
        mem("POST", "/glasses/me/facts", buildJsonObject { put("text", text.trim()) }.toString()) { refreshMemory() }
    }

    fun setFactSensitive(id: String, sensitive: Boolean) =
        mem("PATCH", "/glasses/me/facts/$id", buildJsonObject { put("sensitive", sensitive) }.toString()) { refreshMemory() }

    fun deleteFact(id: String) = mem("DELETE", "/glasses/me/facts/$id") { refreshMemory() }

    fun addVocab(word: String, isName: Boolean) {
        if (word.isBlank()) return
        mem("POST", "/glasses/me/vocab", buildJsonObject { put("word", word.trim()); put("is_name", isName) }.toString()) { refreshMemory() }
    }

    fun deleteVocab(id: String) = mem("DELETE", "/glasses/me/vocab/$id") { refreshMemory() }

    fun deleteAllMemory() = mem("DELETE", "/glasses/me") { refreshMemory(); notice("Sunucudaki tüm kişisel bilgileriniz silindi.") }

    fun exportMemory(onJson: (String) -> Unit) = mem("GET", "/glasses/me/export") { t -> t?.let(onJson) }

    /** B: cevaba geri bildirim. Soru/cevap metni gönderilmez; yalnızca puan, etiketler ve yol. */
    fun sendFeedback(rating: Int, tags: List<String>) {
        if (feedbackSent) return
        feedbackSent = true
        mem("POST", "/glasses/me/feedback", buildJsonObject {
            put("rating", rating)
            putJsonArray("tags") { tags.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } }
            lastRoute?.let { put("route", it) }
        }.toString()) { }
    }

    companion object {
        val PROVIDERS = listOf("gemini", "openai", "claude")
    }

    override fun onCleared() {
        transport.close()
        dat.release()
        phoneStt.release()
        recorder.stop()
        background.shutdown()
    }
}
