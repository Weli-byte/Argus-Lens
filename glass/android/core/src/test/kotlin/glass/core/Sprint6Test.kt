package glass.core

import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class GlassesRuntimeTest {
    private var t = 0L
    private val replies = mutableListOf<Msg>()
    private val screens = mutableListOf<Screen>()
    private val sounds = mutableListOf<Msg>()
    private val rt = GlassesRuntime({ t }, { replies += it }, { screens += it }, { sounds += it })

    @Test fun drawingBlockedWhileDriving() {
        rt.receive(DrivingMsg(DrivingLevel.L3))
        rt.receive(CardMsg("Kart", listOf("a")))
        rt.receive(DetectMsg(listOf(DetectBox("Kettle 91%", listOf(0.1, 0.1, 0.2, 0.2), 0.91, false))))
        rt.receive(SpeakMsg("Acil arama"))
        assertEquals(listOf<Msg>(BlockedMsg("card", DrivingLevel.L3), BlockedMsg("detect", DrivingLevel.L3)), replies)
        assertEquals(Screen.Empty, rt.screen)
        assertEquals(listOf<Msg>(SpeakMsg("Acil arama")), sounds) // ses sürüşte de çalar
    }

    @Test fun drivingClearsVisibleCardAndReportsShown() {
        rt.receive(CardMsg("Kart", listOf("a"), durationMs = 4000))
        t = 1500
        rt.receive(DrivingMsg(DrivingLevel.L2))
        assertEquals(ShownMsg(1500), replies.single())
        assertEquals(Screen.Empty, rt.screen)
    }

    @Test fun oneCardAtATimeQueueAndAutoClose() {
        rt.receive(CardMsg("Bir", listOf(), durationMs = 4000))
        rt.receive(CardMsg("İki", listOf(), durationMs = 4000))
        assertEquals("Bir", (rt.screen as Screen.Info).title)
        t = 3999; rt.tick()
        assertEquals("Bir", (rt.screen as Screen.Info).title)
        t = 4000; rt.tick()
        assertEquals("İki", (rt.screen as Screen.Info).title)
        assertEquals(ShownMsg(4000), replies.last())
        t = 8000; rt.tick()
        assertEquals(Screen.Empty, rt.screen)
    }

    @Test fun criticalJumpsAheadButNotOverConsent() {
        rt.receive(CardMsg("Normal", listOf()))
        rt.receive(CardMsg("Acil", listOf(), Importance.CRITICAL))
        assertEquals("Acil", (rt.screen as Screen.Info).title)
        assertTrue((rt.screen as Screen.Info).critical)
        val rt2 = GlassesRuntime({ t }, {}, {})
        rt2.receive(ConsentMsg("c1", "Mail taslağı", listOf("Kime: a@b.co"), 20))
        rt2.receive(CardMsg("Acil", listOf(), Importance.CRITICAL))
        assertIs<Screen.Consent>(rt2.screen)
    }

    @Test fun consentCountdownAndTimeoutCloses() {
        rt.receive(ConsentMsg("c1", "Mail taslağı", listOf("Kime: a@b.co", "Konu: Plan", "Ek: yok"), 20))
        assertEquals(20, (rt.screen as Screen.Consent).secondsLeft)
        t = 12_300; rt.tick()
        assertEquals(10, (rt.screen as Screen.Consent).secondsLeft) // 7.7 sn -> 5'lik adım
        t = 15_500; rt.tick()
        assertEquals(5, (rt.screen as Screen.Consent).secondsLeft)
        t = 20_000; rt.tick()
        assertEquals(Screen.Empty, rt.screen)
    }

    @Test fun inputGoesToPhoneUnchanged() {
        rt.input(Gesture.PINCH); rt.input(Gesture.DOUBLE_PINCH)
        assertEquals(listOf<Msg>(InputMsg(Gesture.PINCH), InputMsg(Gesture.DOUBLE_PINCH)), replies)
    }

    @Test fun detectionsAndLowContrast() {
        rt.receive(CompensationMsg(CompensationProfile.LOWCONTRAST))
        rt.receive(DetectMsg((1..7).map { DetectBox("n$it", listOf(0.0, 0.0, 0.1, 0.1), 0.9, false) }))
        val s = rt.screen as Screen.Detections
        assertEquals(5, s.items.size)
        assertTrue(s.lowContrast)
    }
}

/** Uçtan uca: motor (telefon) + DAT tarafındaki gözlük çalışma zamanı, ağ olmadan. */
class EngineWithRuntimeTest {
    @Test fun scenarioC_viaDisplayButtons() {
        var t = 12 * 3_600_000L
        val done = mutableListOf<Action>()
        lateinit var rt: GlassesRuntime
        var engineListener: (Msg) -> Unit = {}
        val transport = object : Transport {
            override fun send(msg: Msg) = rt.receive(msg)
            override fun setListener(listener: (Msg) -> Unit) { engineListener = listener }
            override val connected = true
        }
        rt = GlassesRuntime({ t }, { engineListener(it) }, {})
        val e = GlassEngine(SwitchableTransport(transport), { done += it }, clock = { t }, zone = ZoneOffset.UTC)
        e.handlePlan(PlanResult.Ready(Action.DraftEmail("ayse@uni.edu", "Plan", "Ekte")))
        val c = rt.screen as Screen.Consent
        assertEquals(listOf("Kime: ayse@uni.edu", "Konu: Plan", "Ek: yok"), c.lines)
        t += 2000
        rt.input(Gesture.PINCH) // ekrandaki "Onayla" düğmesi ya da Neural Band "seç"
        assertEquals(1, done.size)
        assertEquals(Screen.Empty, rt.screen)
        // sürüşte gözlük tarafı da engeller
        e.updateSensors(SensorSnapshot(50.0, true, false))
        e.notify("Yeni e-posta", listOf("x"), Importance.HIGH)
        assertEquals(Screen.Empty, rt.screen)
    }
}
