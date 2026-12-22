package glass.core

import java.time.Instant
import java.time.ZoneId

enum class MicPurpose { USER_QUESTION, AMBIENT }

const val UNKNOWN_SENSORS_PHONE =
    "Hareket bilgisi yok; güvenlik için gözlük ekranı kapalı. Sensör izinlerini verin ya da Elle moda geçip 'Araçtayım'ı kapatın."
const val UNKNOWN_SENSORS_SPEAK = "Hareket bilgisi yok, güvenlik için ekran kapalı."

fun interface Clock {
    fun nowMs(): Long
    companion object { val SYSTEM = Clock { System.currentTimeMillis() } }
}

/**
 * Telefondaki karar merkezi. Gözlüğe yalnızca `Transport` üzerinden konuşur; hangi gözlük olduğunu bilmez.
 * Tüm çizim mesajları `draw()` içinden geçer: sürüş ekrana izin vermiyorsa gönderilmez (çift katman engelinin telefon tarafı).
 */
class GlassEngine(
    private val transport: Transport,
    platform: Platform,
    val cfg: GlassConfig = GlassConfig(),
    private val clock: Clock = Clock.SYSTEM,
    val audit: AuditLog = InMemoryAuditLog(),
    val router: ProviderRouter = ProviderRouter(emptyList(), cfg),
    private val zone: ZoneId = ZoneId.systemDefault(),
    lensStore: LensMemoryStore? = null,
) {
    private val tracker = DrivingLevelTracker(cfg)
    private val attention = AttentionBudget(cfg)
    /** Rızalı mod açık mı (yanındakilerin sesini işleyen dinleme). Yalnızca onay kartı + pinch ile açılır. */
    var listeningMode = false
        private set

    // Onaylanan eylem tek yoldan çalışır; rızalı mod da bu yoldan açılır (dış etkisi olmayan iç eylem).
    private val consent = ConsentManager({ a ->
        if (a is Action.EnableListening) listeningMode = true else platform.perform(a)
    }, audit, cfg)

    /** Kullanıcının kendi girdiği kısa profil notu; sağlayıcı bağlamına eklenir (kişiselleştirme, yerel). */
    var profileNote: String = ""
    private val compensation = Compensation(cfg)
    val memory = LensMemory(cfg, lensStore)

    /** Kullanıcının seçtiği oda ("Mutfak"); yüzey bulunamazsa Lens Belleği yeri olarak kullanılır. */
    var currentRoom: String? = null

    var sensors = SensorSnapshot(speedKmh = 0.0, inVehicle = false, inMeeting = false)
        private set
    val driving: DrivingLevel get() = tracker.current
    var profile = CompensationProfile.OFF
        private set
    var recentObjects: List<String> = emptyList()
        private set

    /** Telefon ekranına düşecek bildirimler (ör. "sürüş nedeniyle ertelendi"). */
    var onPhoneNotice: (String) -> Unit = {}

    /** "Bugün ekran açık süresi": kalıcı günlükteki `shown` kayıtlarından hesaplanır (uygulama yeniden açılınca da doğru). */
    val screenOnMsToday: Long
        get() {
            val today = Instant.ofEpochMilli(now()).atZone(zone).toLocalDate()
            return audit.all().filter {
                it.kind == AuditKind.SHOWN && Instant.ofEpochMilli(it.timeMs).atZone(zone).toLocalDate().isEqual(today)
            }.sumOf { it.value ?: 0L }
        }

    init {
        transport.setListener { onMessage(it) }
    }

    private fun now() = clock.nowMs()
    private fun hour() = Instant.ofEpochMilli(now()).atZone(zone).hour
    private fun ctx() = AttentionContext(driving, sensors.inMeeting ?: false, hour(), now())

    private fun draw(msg: Msg) {
        if (!driving.screenAllowed) {
            audit.add(AuditEntry(now(), AuditKind.BLOCKED, msg::class.simpleName ?: "draw", "blocked", "telefon"))
            return
        }
        transport.send(msg)
    }

    // ---------------- Sensörler ve sürüş ----------------

    fun updateSensors(s: SensorSnapshot) {
        sensors = s
        refresh()
    }

    /** Sensör sağlayıcısından (Android ya da masaüstü benzetimi) güncel değerleri alır. */
    fun updateFrom(provider: SensorProvider) =
        updateSensors(SensorSnapshot(provider.speedKmh(), provider.inVehicle(), provider.inMeeting()))

    /** Periyodik çağrılır (ör. saniyede bir): histerezis, onay zaman aşımı, ertelenen özet. */
    fun tick() {
        refresh()
        consent.tick(now())?.let(::handleConsent)
    }

    /** Sensörler bilinmediği için kısıtlı seviyedeyken bir kez açıklama yapılır (karar: güvenli taraf, 7 Aralık 2026). */
    private var unknownNoticeGiven = false

    private fun sensorsUnknown(): Boolean =
        sensors.inVehicle == null || sensors.speedKmh == null

    private fun refresh() {
        val before = driving
        val after = tracker.update(DrivingPolicy.level(sensors, cfg), now())
        if (after != before) {
            audit.add(AuditEntry(now(), AuditKind.DRIVING, "$before -> $after", after.name))
            transport.send(DrivingMsg(after))
            if (!after.screenAllowed) transport.send(ClearMsg)
        }
        if (sensorsUnknown() && !after.screenAllowed) {
            if (!unknownNoticeGiven) {
                unknownNoticeGiven = true
                onPhoneNotice(UNKNOWN_SENSORS_PHONE)
                transport.send(SpeakMsg(UNKNOWN_SENSORS_SPEAK))
            }
        } else if (!sensorsUnknown()) {
            unknownNoticeGiven = false
        }
        attention.flushSummary(ctx())?.let { draw(it) }
    }

    fun setCompensation(p: CompensationProfile) {
        profile = p
        transport.send(CompensationMsg(p))
    }

    // ---------------- Görü ----------------

    /** Ham tespitler -> Glass Box -> Lens Belleği -> Telafi -> gözlük. Kare burada yoktur; yalnızca kutular. */
    fun onDetections(raw: List<RawDetection>, place: String? = null) {
        val t = now()
        val judged = GlassBox.frame(raw, cfg)
        // Lens Belleği: her nesne için yer = üstünde durduğu yüzey > seçili oda > büyük nesnenin yanı
        val named = raw.mapNotNull { d -> d.candidates.maxByOrNull { it.conf }?.let { it.name to d.box } }
        for (d in raw) {
            val best = d.candidates.maxByOrNull { it.conf } ?: continue
            val where = place ?: PlaceInference.placeFor(best.name to d.box, named, currentRoom)
            memory.record(best.name, where, t, maybe = !GlassBox.judge(d, cfg).certain)
        }
        recentObjects = judged.filter { it.certain }.mapNotNull { it.name }
        val comp = compensation.apply(profile, judged, t)
        if (driving != DrivingLevel.L3) comp.earcons.forEach { transport.send(it) }
        draw(DetectMsg(comp.visible.map { it.toDetectBox() }))
    }

    /**
     * Argus Lens cevabı (JSON metni) -> Glass Box -> gözlük. Bozuk cevap ya da ağ hatası (null)
     * güvenli özet üretir: "Görü alınamadı". Dönüş: gösterilen kutu sayısı, hata ise null.
     */
    fun onLensResponse(body: String?, place: String? = null): Int? {
        val result = body?.let { LensResult.parse(it) }
        if (result == null) {
            onPhoneNotice(LensText.FAILED)
            notify(LensText.FAILED, emptyList(), Importance.NORMAL)
            return null
        }
        val raw = result.toRawDetections()
        onDetections(raw, place)
        return minOf(raw.size, cfg.maxBoxesPerFrame)
    }

    // ---------------- Bildirim (Dikkat Bütçesi) ----------------

    fun notify(title: String, lines: List<String>, importance: Importance, speakText: String = title): AttentionResult {
        val r = attention.decide(title, importance, ctx())
        audit.add(AuditEntry(now(), AuditKind.ATTENTION, title, r.decision.name, r.reasons.joinToString(", ").ifEmpty { null }))
        when (r.decision) {
            Decision.SHOW -> draw(CardFormatter.card(title, lines, importance, driving, cfg))
            Decision.AUDIO_ONLY -> transport.send(SpeakMsg(CardFormatter.clip(speakText, 80)))
            Decision.DEFER -> {}
        }
        return r
    }

    // ---------------- Fısılda-Sor ----------------

    /** Sağlayıcıya gidecek bağlam (ana iş parçacığında alınır). */
    fun askContext(): AskContext = AskContext(
        recentObjects, driving, profile,
        maxLines = CardFormatter.maxLinesFor(driving, cfg), maxChars = cfg.maxLineChars, profileNote = profileNote,
    )

    /**
     * "Anahtarım nerede?" gibi soruları telefonda, Lens Belleğinden cevaplar (ağa çıkmaz). Cevaplandıysa true.
     * Bulunamazsa false döner ve soru sunucuya/sağlayıcıya gider (kişisel bellekte ipucu olabilir).
     */
    fun answerFromLensMemory(question: String): Boolean {
        if (!memory.isWhereQuestion(question)) return false
        val hit = memory.find(question, now()) ?: return false
        val text = memory.format(hit, now())
        val lines = CardFormatter.wrap(text, CardFormatter.maxLinesFor(driving, cfg), cfg.maxLineChars)
        val ans = ProviderAnswer(text, "lens-bellegi", confidence = if (hit.maybe) null else 1.0, route = "lens belleği")
        notify("Lens Belleği", lines, Importance.HIGH, speakText = text)
        lastLocalAnswer = ans
        return true
    }

    var lastLocalAnswer: ProviderAnswer? = null
        private set

    /** Engelleyen kolaylık: sor ve göster. Android'de ağ çağrısı arka planda `router.askForCard` ile yapılır. */
    fun ask(question: String): ProviderAnswer {
        if (answerFromLensMemory(question)) return lastLocalAnswer!!
        val shaped = try {
            router.askForCard(question, askContext())
        } catch (e: Exception) {
            ShapedAnswer(listOf("Cevap alınamadı."), ProviderAnswer("Cevap alınamadı.", "hata", failed = true), false, emptyList())
        }
        showAnswer(shaped)
        return shaped.answer
    }

    /** Cevabı karta (en fazla 3 satır) ve kısa sese çevirir. */
    fun showAnswer(shaped: ShapedAnswer) {
        val ans = shaped.answer
        shaped.errors.firstOrNull()?.let { if (!ans.failed || ans.note == null) onPhoneNotice(it.userText) }
        ans.note?.takeIf { it.isNotBlank() }?.let { onPhoneNotice(it) }
        val title = when {
            ans.failed -> "Cevap alınamadı"
            ans.isDemo -> "Cevap (demo)"
            else -> "Cevap" + (GlassBox.answerTag(ans.confidence)?.let { " ($it)" } ?: "")
        }
        val lines = if (ans.failed) listOfNotNull(shaped.errors.firstOrNull()?.userText).map { CardFormatter.clip(it, cfg.maxLineChars) }
        else shaped.lines
        notify(title, lines, Importance.HIGH, speakText = lines.firstOrNull() ?: title)
    }

    // ---------------- Rızalı mod (mikrofon kapısı) ----------------

    /** Kullanıcının kendi sorusu (düğme/bileklikle tetiklenir) her zaman; ortam sesi yalnızca rızalı modda. */
    fun micAllowed(purpose: MicPurpose): Boolean = when (purpose) {
        MicPurpose.USER_QUESTION -> true
        MicPurpose.AMBIENT -> listeningMode
    }

    /** Rızalı modu açmak için gözlükte bilgi kartı gösterir; pinch gelmeden açılmaz. */
    fun requestListeningMode(): ConsentMsg? = requestAction(Action.EnableListening)

    fun stopListeningMode() {
        listeningMode = false
        audit.add(AuditEntry(now(), AuditKind.CONSENT, "Rızalı mod kapatıldı", "OFF", "kullanıcı", Action.EnableListening.kind))
    }

    // ---------------- Onaylı eylem ----------------

    fun requestAction(action: Action): ConsentMsg? {
        val msg = consent.request(action, driving, now())
        if (msg == null) onPhoneNotice("Sürüş nedeniyle ertelendi: ${action.toCard().title}")
        else draw(msg)
        return msg
    }

    /**
     * Komut planının sonucu: hazırsa onay kartı (eylem ancak pinch ile çalışır); bilgi eksikse kısa soru;
     * reddedildiyse açıklama. Hiçbir yolda eylem doğrudan çalışmaz.
     */
    fun handlePlan(result: PlanResult): ConsentMsg? = when (result) {
        is PlanResult.Ready -> requestAction(result.action)
        is PlanResult.NeedsInfo -> {
            onPhoneNotice(result.question)
            notify("Soru", CardFormatter.wrap(result.question, CardFormatter.maxLinesFor(driving, cfg), cfg.maxLineChars),
                Importance.HIGH, speakText = result.question)
            null
        }
        is PlanResult.Rejected -> {
            onPhoneNotice(result.reason)
            notify("Yapılamadı", CardFormatter.wrap(result.reason, CardFormatter.maxLinesFor(driving, cfg), cfg.maxLineChars),
                Importance.NORMAL, speakText = result.reason)
            null
        }
    }

    private fun handleConsent(o: ConsentOutcome) {
        transport.send(ClearMsg)
        val word = when (o.decision) {
            ConsentDecision.APPROVED -> "onaylandı"
            ConsentDecision.REJECTED -> "reddedildi"
            ConsentDecision.TIMEOUT -> "süre doldu"
        }
        onPhoneNotice("${o.action.toCard().title}: $word")
    }

    // ---------------- Gözlükten gelenler ----------------

    /** Gözlük kamerasından gelen kare (S7). Uygulama Lens sunucusuna iletir; motor saklamaz. */
    var onFrame: ((FrameMsg) -> Unit)? = null

    /** Cevap bekleyen onay kartı var mı (ör. ses tuşu yalnızca o zaman yakalanır). */
    val consentPending: Boolean get() = consent.pendingId != null

    /** Girdi kaynağını bağlar: gelen hareket gözlükten gelen `input` mesajıyla aynı yoldan işlenir. */
    fun bindInput(source: InputSource) = source.start { g -> onMessage(InputMsg(g)) }

    fun onDisconnected() {
        consent.onDisconnect(now())?.let(::handleConsent)
    }

    private fun onMessage(m: Msg) {
        when (m) {
            is HelloMsg -> {
                transport.send(DrivingMsg(driving))
                transport.send(CompensationMsg(profile))
            }
            is ShownMsg -> audit.add(AuditEntry(now(), AuditKind.SHOWN, "ekran açık", "${m.ms} ms", value = m.ms))
            is InputMsg -> consent.onInput(m.gesture, now())?.let(::handleConsent)
            is FrameMsg -> onFrame?.invoke(m)
            is BlockedMsg -> audit.add(AuditEntry(now(), AuditKind.BLOCKED, m.what, "blocked", "gözlük"))
            // Relay: gözlük ayrıldı => bekleyen onay reddedilir (bağlantı kopması = ret).
            is EventMsg -> when {
                m.name == "peer_left" && m.decision == "glasses" -> onDisconnected()
                m.name == "consent_shown" && m.id != null -> consent.onShown(m.id, now())
            }
            else -> {}
        }
    }
}
