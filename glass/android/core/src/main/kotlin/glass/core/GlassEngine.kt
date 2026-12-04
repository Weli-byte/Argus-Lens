package glass.core

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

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
    executor: ActionExecutor,
    val cfg: GlassConfig = GlassConfig(),
    private val clock: Clock = Clock.SYSTEM,
    val audit: AuditLog = InMemoryAuditLog(),
    private val router: ProviderRouter = ProviderRouter(emptyList(), cfg),
    private val zone: ZoneId = ZoneId.systemDefault(),
) {
    private val tracker = DrivingLevelTracker(cfg)
    private val attention = AttentionBudget(cfg)
    private val consent = ConsentManager(executor, audit, cfg)
    private val compensation = Compensation(cfg)
    val memory = LensMemory(cfg)

    var sensors = SensorSnapshot(speedKmh = 0.0, inVehicle = false, inMeeting = false)
        private set
    val driving: DrivingLevel get() = tracker.current
    var profile = CompensationProfile.OFF
        private set
    var recentObjects: List<String> = emptyList()
        private set

    /** Telefon ekranına düşecek bildirimler (ör. "sürüş nedeniyle ertelendi"). */
    var onPhoneNotice: (String) -> Unit = {}

    private var screenDay: LocalDate? = null
    var screenOnMsToday: Long = 0
        private set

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

    /** Periyodik çağrılır (ör. saniyede bir): histerezis, onay zaman aşımı, ertelenen özet. */
    fun tick() {
        refresh()
        consent.tick(now())?.let(::handleConsent)
    }

    private fun refresh() {
        val before = driving
        val after = tracker.update(DrivingPolicy.level(sensors, cfg), now())
        if (after != before) {
            audit.add(AuditEntry(now(), AuditKind.DRIVING, "$before -> $after", after.name))
            transport.send(DrivingMsg(after))
            if (!after.screenAllowed) transport.send(ClearMsg)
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
        if (place != null) {
            for (d in raw) {
                val best = d.candidates.maxByOrNull { it.conf } ?: continue
                memory.record(best.name, place, t, maybe = !GlassBox.judge(d, cfg).certain)
            }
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

    fun ask(question: String): ProviderAnswer {
        val ans = try {
            router.ask(question, AskContext(recentObjects, driving, profile))
        } catch (e: Exception) {
            ProviderAnswer("Cevap alınamadı.", "hata")
        }
        val tag = GlassBox.answerTag(ans.confidence)
        val title = "Cevap" + (tag?.let { " ($it)" } ?: "")
        val lines = CardFormatter.wrap(ans.text, CardFormatter.maxLinesFor(driving, cfg), cfg.maxLineChars)
        notify(title, lines, Importance.HIGH, speakText = lines.firstOrNull() ?: ans.text)
        return ans
    }

    // ---------------- Onaylı eylem ----------------

    fun requestAction(action: Action): ConsentMsg? {
        val msg = consent.request(action, driving, now())
        if (msg == null) onPhoneNotice("Sürüş nedeniyle ertelendi: ${action.toCard().title}")
        else draw(msg)
        return msg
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

    fun onDisconnected() {
        consent.onDisconnect(now())?.let(::handleConsent)
    }

    private fun onMessage(m: Msg) {
        when (m) {
            is HelloMsg -> {
                transport.send(DrivingMsg(driving))
                transport.send(CompensationMsg(profile))
            }
            is ShownMsg -> {
                val today = Instant.ofEpochMilli(now()).atZone(zone).toLocalDate()
                if (screenDay?.isEqual(today) != true) { screenDay = today; screenOnMsToday = 0 }
                screenOnMsToday += m.ms
                audit.add(AuditEntry(now(), AuditKind.SHOWN, "ekran açık", "${m.ms} ms"))
            }
            is InputMsg -> consent.onInput(m.gesture, now())?.let(::handleConsent)
            is BlockedMsg -> audit.add(AuditEntry(now(), AuditKind.BLOCKED, m.what, "blocked", "gözlük"))
            // Relay: gözlük ayrıldı => bekleyen onay reddedilir (bağlantı kopması = ret).
            is EventMsg -> if (m.name == "peer_left" && m.decision == "glasses") onDisconnected()
            else -> {}
        }
    }
}
