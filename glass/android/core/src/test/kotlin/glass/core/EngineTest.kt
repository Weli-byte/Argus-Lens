package glass.core

import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProtocolTest {
    @Test fun roundTripAllTypes() {
        val msgs: List<Msg> = listOf(
            SceneMsg("mutfak"),
            DetectMsg(listOf(DetectBox("Kettle 91%", listOf(0.1, 0.2, 0.3, 0.4), 0.91, false))),
            CardMsg("Başlık", listOf("a")),
            ConsentMsg("c1", "Mail taslağı", listOf("Kime: x"), 20),
            DrivingMsg(DrivingLevel.L2),
            CompensationMsg(CompensationProfile.TUNNEL),
            SpeakMsg("merhaba"),
            EarconMsg(EarconTone.YAKLASAN, 0.8),
            ClearMsg,
            HelloMsg("sim"), ShownMsg(1200), InputMsg(Gesture.DOUBLE_PINCH),
            EventMsg("consent_result", "c1", "approved"), BlockedMsg("card", DrivingLevel.L3),
        )
        for (m in msgs) assertEquals(m, Protocol.decode(Protocol.encode(m)))
    }

    @Test fun wireFormatMatchesSpec() {
        assertEquals("""{"type":"driving","level":"L3"}""", Protocol.encode(DrivingMsg(DrivingLevel.L3)))
        assertEquals("""{"type":"input","gesture":"double_pinch"}""", Protocol.encode(InputMsg(Gesture.DOUBLE_PINCH)))
        assertEquals("""{"type":"clear"}""", Protocol.encode(ClearMsg))
        assertEquals(InputMsg(Gesture.PINCH), Protocol.decode("""{"type":"input","gesture":"pinch","extra":1}"""))
    }

    @Test fun badInputReturnsNull() {
        assertNull(Protocol.decode("not json"))
        assertNull(Protocol.decode("""{"type":"bilinmeyen"}"""))
    }
}

class ProvidersTest {
    private class Slow : AiProvider {
        override val id = "yavas"; override val available = true
        override fun ask(question: String, context: AskContext): ProviderAnswer { Thread.sleep(2_000); return ProviderAnswer("geç", id) }
    }
    private class Failing(private val key: ApiKey) : AiProvider {
        override val id = "bozuk"; override val available = true
        override fun ask(question: String, context: AskContext): ProviderAnswer = throw IllegalStateException("401 for key $key")
    }
    private class Ok : AiProvider {
        override val id = "iyi"; override val available = true
        override fun ask(question: String, context: AskContext) = ProviderAnswer("tamam", id, 0.8)
    }
    private class NoKey : AiProvider {
        override val id = "anahtarsiz"; override val available = false
        override fun ask(question: String, context: AskContext): ProviderAnswer = error("çağrılmamalı")
    }

    @Test fun fallbackOrderAndTimeout() {
        val key = ApiKey("sk-GIZLI-123456")
        val r = ProviderRouter(listOf(NoKey(), Slow(), Failing(key), Ok()), GlassConfig(providerTimeoutMs = 200))
        val a = r.ask("soru", AskContext())
        assertEquals("iyi", a.providerId)
        assertEquals(listOf("yavas: zaman aşımı", "bozuk: IllegalStateException"), r.lastErrors)
        assertFalse(r.lastErrors.joinToString().contains("GIZLI"))
    }

    @Test fun demoWhenNothingAvailable() {
        val a = ProviderRouter(listOf(NoKey())).ask("ne görüyorsun", AskContext(listOf("Kettle")))
        assertTrue(a.isDemo)
        assertTrue(a.text.contains("demo cevabı"))
        assertNull(a.confidence)
    }

    @Test fun apiKeyNeverPrinted() {
        val k = ApiKey("sk-GIZLI-123456")
        assertFalse(k.toString().contains("GIZLI"))
        assertFalse("$k".contains("123456"))
        assertEquals("sk-GIZLI-123456", k.reveal())
    }
}

class EngineTest {
    private class MutableClock(var t: Long = 12 * 3_600_000L) : Clock { override fun nowMs() = t }

    private val clock = MutableClock()

    private fun setup(): Triple<GlassEngine, FakeTransport, MutableList<Action>> {
        val tr = FakeTransport()
        val runs = mutableListOf<Action>()
        val e = GlassEngine(tr, { runs += it }, clock = clock, zone = ZoneOffset.UTC)
        return Triple(e, tr, runs)
    }

    @Test fun phoneDoesNotDrawWhileDriving() {
        val (e, tr, _) = setup()
        e.updateSensors(SensorSnapshot(50.0, true, false))
        assertEquals(DrivingLevel.L3, e.driving)
        tr.sent.clear()
        e.onDetections(listOf(RawDetection(listOf(0.4, 0.4, 0.2, 0.2), listOf(Candidate("Kettle", 0.9)))))
        e.notify("Yeni mesaj", listOf("x"), Importance.NORMAL)
        assertTrue(tr.sent.none { it is DrawMsg })
        assertTrue(e.audit.all().any { it.kind == AuditKind.BLOCKED && it.how == "telefon" })
    }

    @Test fun drivingChangeSendsLevelAndClear() {
        val (e, tr, _) = setup()
        e.updateSensors(SensorSnapshot(20.0, true, false))
        assertEquals(listOf(DrivingMsg(DrivingLevel.L2), ClearMsg), tr.sent)
    }

    @Test fun glassesBlockedIsLogged() {
        val (e, tr, _) = setup()
        tr.receive(BlockedMsg("card", DrivingLevel.L3))
        assertEquals("gözlük", e.audit.all().single().how)
    }

    @Test fun detectionsGoThroughGlassBox() {
        val (e, tr, _) = setup()
        e.onDetections(
            listOf(
                RawDetection(listOf(0.1, 0.1, 0.2, 0.2), listOf(Candidate("Kettle", 0.91))),
                RawDetection(listOf(0.5, 0.5, 0.2, 0.2), listOf(Candidate("Fincan", 0.4))),
            ),
            place = "mutfakta",
        )
        val d = tr.sent.filterIsInstance<DetectMsg>().single()
        assertEquals(listOf("Kettle 91%", "Emin değilim"), d.objects.map { it.label })
        assertEquals(listOf("Kettle"), e.recentObjects)
        assertEquals("Mutfakta, az önce (belki)", e.memory.answer("fincan nerede", 0 + 12 * 3_600_000L))
    }

    @Test fun pinchFromGlassesApprovesAction() {
        val (e, tr, runs) = setup()
        val msg = e.requestAction(Action.Note("süt al"))
        assertIs<ConsentMsg>(msg)
        tr.receive(EventMsg("consent_shown", id = msg.id)) // S7: gözlük kartı gösterdi
        clock.t += 600 // S7: göründükten sonraki ilk 600 ms'deki pinch yok sayılır
        tr.receive(InputMsg(Gesture.PINCH))
        assertEquals(1, runs.size)
        assertTrue(tr.sent.last() is ClearMsg)
    }

    @Test fun disconnectRejects() {
        val (e, _, runs) = setup()
        e.requestAction(Action.Note("süt al"))
        e.onDisconnected()
        assertTrue(runs.isEmpty())
        assertEquals("DISCONNECT", e.audit.all().last().how)
    }

    @Test fun glassesLeavingRelayRejects() {
        val (e, tr, runs) = setup()
        e.requestAction(Action.Note("süt al"))
        tr.receive(EventMsg("peer_left", decision = "glasses"))
        tr.receive(InputMsg(Gesture.PINCH))
        assertTrue(runs.isEmpty())
        assertEquals("DISCONNECT", e.audit.all().last().how)
    }

    @Test fun drivingActionNotifiesPhone() {
        val (e, _, runs) = setup()
        val notices = mutableListOf<String>()
        e.onPhoneNotice = { notices += it }
        e.updateSensors(SensorSnapshot(40.0, true, false))
        assertNull(e.requestAction(Action.Note("süt al")))
        assertTrue(runs.isEmpty())
        assertEquals("Sürüş nedeniyle ertelendi: Not", notices.single())
    }

    @Test fun helloResendsState() {
        val (e, tr, _) = setup()
        e.setCompensation(CompensationProfile.TUNNEL)
        tr.sent.clear()
        tr.receive(HelloMsg())
        assertEquals(listOf(DrivingMsg(DrivingLevel.L0), CompensationMsg(CompensationProfile.TUNNEL)), tr.sent)
    }

    @Test fun shownAccumulatesScreenTime() {
        val (e, tr, _) = setup()
        tr.receive(ShownMsg(1_500)); tr.receive(ShownMsg(2_500))
        assertEquals(4_000, e.screenOnMsToday)
    }

    @Test fun askShowsAtMostThreeLinesWithGuessTag() {
        val (e, tr, _) = setup()
        e.onDetections(listOf(RawDetection(listOf(0.4, 0.4, 0.2, 0.2), listOf(Candidate("Kettle", 0.9)))))
        e.ask("ne görüyorsun")
        val card = tr.sent.filterIsInstance<CardMsg>().last()
        assertEquals("Cevap (demo)", card.title)
        assertTrue(card.lines.size <= 3 && card.lines.all { it.length <= 28 })
    }

    @Test fun deferredSummaryAfterMeetingEnds() {
        val (e, tr, _) = setup()
        e.updateSensors(SensorSnapshot(0.0, false, inMeeting = true))
        e.notify("Kargo yolda", emptyList(), Importance.LOW)
        e.notify("Yeni e-posta", emptyList(), Importance.NORMAL)
        assertTrue(tr.sent.none { it is CardMsg })
        e.updateSensors(SensorSnapshot(0.0, false, inMeeting = false))
        val card = tr.sent.filterIsInstance<CardMsg>().single()
        assertEquals("Özet", card.title)
        assertEquals(2, card.lines.size)
    }
}

class ConfigFileTest {
    /** `glass/shared/config.json` koddaki varsayılanlarla aynı kalmalı (tek gerçek kaynak). */
    @Test fun sharedConfigMatchesDefaults() {
        val f = java.io.File("../../shared/config.json")
        assertTrue(f.exists(), "config.json bulunamadı: ${f.absolutePath}")
        assertEquals(GlassConfig(), GlassConfig.fromJson(f.readText()))
    }
}
