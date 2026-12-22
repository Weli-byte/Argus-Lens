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
        cm.request(note, DrivingLevel.L0, 0)
        assertNotNull(cm.onInput(Gesture.PINCH, 1_000))
        cm.request(note, DrivingLevel.L0, 5_000)
        assertNull(cm.onInput(Gesture.PINCH, 5_200), "yeni kartın ilk 600 ms'i de korunur")
    }

    @Test fun ozellik_1000_rastgele() {
        val rnd = Random(77)
        repeat(1000) {
            val audit = InMemoryAuditLog()
            val cm = manager(audit)
            val start = rnd.nextLong(0, 1_000_000)
            cm.request(note, DrivingLevel.L0, start)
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
        val engine = GlassEngine(FakeTransport(), fx, clock = clock)
        val src = FakeInputSource()
        engine.bindInput(src)

        engine.requestAction(note)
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
        engine.requestAction(Action.Note("Çay al"))
        clock.t = 21_000
        src.emit(Gesture.PINCH)
        assertEquals(1, fx.done.size, "durdurulan kaynak etkisiz")
    }

    @Test fun baslatilmamis_kaynak_emit_etkisiz() {
        val src = FakeInputSource()
        src.emit(Gesture.PINCH) // hata vermez
    }
}
