package glass.core

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class S7Effects : Platform {
    val done = mutableListOf<Action>()
    override fun perform(action: Action) { done += action }
}

private val note = Action.Note("Süt al")

/** Sprint 7: InputSource ve 600 ms kazara pinch koruması (SPEC Sprint 7-3). */
class PinchGuardTest {
    private fun manager(audit: AuditLog = InMemoryAuditLog()) = ConsentManager(S7Effects(), audit)

    @Test fun pinch_599ms_yok_sayilir_600ms_onaylar() {
        val audit = InMemoryAuditLog()
        val cm = manager(audit)
        val msg = assertNotNull(cm.request(note, DrivingLevel.L0, 0))
        cm.onShown(msg.id, 0)
        assertNull(cm.onInput(Gesture.PINCH, 599))
        assertEquals(msg.id, cm.pendingId, "kart hâlâ açık olmalı")
        assertTrue(audit.all().isEmpty(), "yok sayılan pinch denetim kaydı yazmaz")
        val out = assertNotNull(cm.onInput(Gesture.PINCH, 600))
        assertEquals(ConsentDecision.APPROVED, out.decision)
        assertEquals(1, audit.all().size)
    }

    @Test fun cift_pinch_korumasiz_reddeder() {
        val cm = manager()
        cm.request(note, DrivingLevel.L0, 0)
        val out = assertNotNull(cm.onInput(Gesture.DOUBLE_PINCH, 100))
        assertEquals(ConsentDecision.REJECTED, out.decision)
        assertEquals(ConsentHow.DOUBLE_PINCH, out.how)
    }

    @Test fun koruma_suresinde_zaman_asimi_bozulmaz() {
        val cm = manager()
        cm.request(note, DrivingLevel.L0, 0)
        assertNull(cm.onInput(Gesture.PINCH, 300))
        val out = assertNotNull(cm.tick(20_000))
        assertEquals(ConsentDecision.TIMEOUT, out.decision)
    }

    @Test fun koruma_her_yeni_kartta_yeniden_baslar() {
        val cm = manager()
        cm.onShown(assertNotNull(cm.request(note, DrivingLevel.L0, 0)).id, 0)
        assertNotNull(cm.onInput(Gesture.PINCH, 1_000))
        cm.onShown(assertNotNull(cm.request(note, DrivingLevel.L0, 5_000)).id, 5_000)
        assertNull(cm.onInput(Gesture.PINCH, 5_200), "yeni kartın ilk 600 ms'i de korunur")
    }

    @Test fun ozellik_1000_rastgele() {
        val rnd = Random(77)
        repeat(1000) {
            val audit = InMemoryAuditLog()
            val cm = manager(audit)
            val start = rnd.nextLong(0, 1_000_000)
            cm.onShown(assertNotNull(cm.request(note, DrivingLevel.L0, start)).id, start)
            var t = start
            var outcome: ConsentOutcome? = null
            while (outcome == null) {
                t += rnd.nextLong(1, 900)
                val g = if (rnd.nextInt(4) == 0) Gesture.DOUBLE_PINCH else Gesture.PINCH
                outcome = cm.onInput(g, t) ?: cm.tick(t)
                if (outcome?.decision == ConsentDecision.APPROVED) {
                    assertTrue(t - start >= 600, "600 ms dolmadan onay: ${t - start} ms")
                }
            }
            assertEquals(1, audit.all().size, "her kart tam bir kayıtla kapanır")
        }
    }
}

class InputSourceTest {
    private class MutableClock(var t: Long = 0) : Clock { override fun nowMs() = t }

    @Test fun fake_kaynak_onay_ret() {
        val fx = S7Effects()
        val clock = MutableClock()
        val tr = FakeTransport()
        val engine = GlassEngine(tr, fx, clock = clock)
        fun shown(m: ConsentMsg?) = tr.receive(EventMsg("consent_shown", id = assertNotNull(m).id))
        val src = FakeInputSource()
        engine.bindInput(src)

        shown(engine.requestAction(note))
        clock.t = 700
        src.emit(Gesture.PINCH)
        assertEquals(listOf<Action>(note), fx.done)

        clock.t = 10_000
        engine.requestAction(Action.Note("Ekmek al"))
        clock.t = 10_100
        src.emit(Gesture.DOUBLE_PINCH)
        assertEquals(1, fx.done.size, "ret eylemi çalıştırmaz")
        assertEquals("REJECTED", engine.audit.all().last().decision)

        src.stop()
        clock.t = 20_000
        shown(engine.requestAction(Action.Note("Çay al")))
        clock.t = 21_000
        src.emit(Gesture.PINCH)
        assertEquals(1, fx.done.size, "durdurulan kaynak etkisiz")
    }

    @Test fun baslatilmamis_kaynak_emit_etkisiz() {
        val src = FakeInputSource()
        src.emit(Gesture.PINCH) // hata vermez
    }
}

/** Görev 2: gerçek gözlük `Back` göndermediği için ret de bileklikle (Nav + Select) yapılabilmeli. */
class ConsentFocusTest {
    private var t = 0L
    private val replies = mutableListOf<Msg>()
    private val rt = GlassesRuntime({ t }, { replies += it }, {})
    private val ask = ConsentMsg("c1", "Not", listOf("Süt al"), 20)

    @Test fun varsayilan_odak_onayla_select_pinch() {
        rt.receive(ask)
        assertEquals(ConsentFocus.APPROVE, (rt.screen as Screen.Consent).focus)
        rt.select()
        assertEquals(InputMsg(Gesture.PINCH), replies.last())
    }

    @Test fun sag_reddet_odagi_select_cift_pinch() {
        rt.receive(ask)
        rt.nav(NavDir.RIGHT)
        assertEquals(ConsentFocus.REJECT, (rt.screen as Screen.Consent).focus)
        rt.select()
        assertEquals(InputMsg(Gesture.DOUBLE_PINCH), replies.last())
        rt.nav(NavDir.LEFT)
        rt.select()
        assertEquals(InputMsg(Gesture.PINCH), replies.last())
    }

    @Test fun yeni_kart_odagi_sifirlar() {
        rt.receive(ask)
        rt.nav(NavDir.DOWN)
        rt.receive(ClearMsg)
        rt.receive(ask.copy(id = "c2"))
        assertEquals(ConsentFocus.APPROVE, (rt.screen as Screen.Consent).focus)
    }

    @Test fun kart_yokken_nav_etkisiz_select_pinch() {
        rt.nav(NavDir.RIGHT)
        assertEquals(Screen.Empty, rt.screen)
        rt.select()
        assertEquals(InputMsg(Gesture.PINCH), replies.last())
    }
}

class ConsentPendingTest {
    @Test fun motor_bekleyen_onayi_bildirir() {
        var t = 0L
        val e = GlassEngine(FakeTransport(), S7Effects(), clock = { t })
        assertEquals(false, e.consentPending)
        e.requestAction(note)
        assertEquals(true, e.consentPending)
        t = 1_000
        val src = FakeInputSource(); e.bindInput(src); src.emit(Gesture.DOUBLE_PINCH)
        assertEquals(false, e.consentPending)
    }
}

/** Görev 3: gözlük kamerası karesi (simülatörde web kamerası; gerçekte DAT kamera akışı). */
class FrameMsgTest {
    @Test fun frame_mesaji_cozulur() {
        val m = Protocol.decode("""{"type":"frame","jpeg_b64":"QUJD","w":640,"h":480,"ts":5}""")
        assertEquals(FrameMsg("QUJD", 640, 480, 5), m)
    }

    @Test fun motor_kareyi_iletir_kaydetmez() {
        val tr = FakeTransport()
        val e = GlassEngine(tr, S7Effects(), clock = { 0L })
        val got = mutableListOf<FrameMsg>()
        e.onFrame = { got += it }
        tr.receive(FrameMsg("QUJD", 640, 480, 5))
        assertEquals(1, got.size)
        assertTrue(e.audit.all().isEmpty(), "kare denetim kaydına bile yazılmaz")
        assertTrue(tr.sent.isEmpty())
    }
}

/** Final inceleme: koruma, kartın gözlükte GÖRÜNDÜĞÜ andan başlar; görünmeden gelen pinch onaylamaz. */
class ConsentShownTest {
    private fun cm(audit: AuditLog = InMemoryAuditLog()) = ConsentManager(S7Effects(), audit)

    @Test fun gorunmeyen_karta_pinch_onaylamaz() {
        val m = cm()
        val msg = assertNotNull(m.request(note, DrivingLevel.L0, 0))
        assertNull(m.onInput(Gesture.PINCH, 5_000), "gözlük kartı göstermedi: pinch yok sayılır")
        m.onShown(msg.id, 5_000)
        assertNull(m.onInput(Gesture.PINCH, 5_300), "göründükten sonraki ilk 600 ms korunur")
        assertEquals(ConsentDecision.APPROVED, assertNotNull(m.onInput(Gesture.PINCH, 5_600)).decision)
    }

    @Test fun baska_kartin_gorunmesi_sayilmaz() {
        val m = cm()
        m.request(note, DrivingLevel.L0, 0)
        m.onShown("baska-id", 100)
        assertNull(m.onInput(Gesture.PINCH, 2_000))
    }

    @Test fun gorunmeyen_kartta_ret_ve_sure_calisir() {
        val m = cm()
        m.request(note, DrivingLevel.L0, 0)
        assertEquals(ConsentDecision.REJECTED, assertNotNull(m.onInput(Gesture.DOUBLE_PINCH, 100)).decision)
        m.request(note, DrivingLevel.L0, 1_000)
        assertEquals(ConsentDecision.TIMEOUT, assertNotNull(m.tick(21_000)).decision)
    }

    @Test fun motor_gozlukten_gorundu_olayini_isler() {
        var t = 0L
        val tr = FakeTransport()
        val fx = S7Effects()
        val e = GlassEngine(tr, fx, clock = { t })
        val msg = assertNotNull(e.requestAction(note))
        t = 3_000
        tr.receive(InputMsg(Gesture.PINCH))
        assertTrue(fx.done.isEmpty(), "görünmeden onay yok")
        tr.receive(EventMsg("consent_shown", id = msg.id))
        t = 3_700
        tr.receive(InputMsg(Gesture.PINCH))
        assertEquals(1, fx.done.size)
    }

    @Test fun gozluk_tarafi_onay_karti_gorununce_bildirir() {
        var t = 0L
        val replies = mutableListOf<Msg>()
        val rt = GlassesRuntime({ t }, { replies += it }, {})
        rt.receive(CardMsg("Bilgi", listOf("x"), Importance.NORMAL, 4000))
        rt.receive(ConsentMsg("c9", "Not", listOf("Süt al"), 20))
        assertTrue(replies.none { it is EventMsg && it.name == "consent_shown" }, "kart sırada: henüz görünmedi")
        t = 5_000
        rt.tick()
        assertEquals(EventMsg("consent_shown", id = "c9"), replies.filterIsInstance<EventMsg>().last())
    }
}
