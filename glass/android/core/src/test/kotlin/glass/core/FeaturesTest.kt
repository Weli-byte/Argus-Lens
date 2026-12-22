package glass.core

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ConsentTest {
    private val mail = Action.DraftEmail("hoca@uni.edu", "Plan", "Ekte plan var", "plan.pdf")

    private class Recorder : Platform {
        val executed = mutableListOf<Action>()
        override fun perform(action: Action) { executed += action }
    }

    @Test fun pinchApprovesAndRunsOnce() {
        val r = Recorder(); val log = InMemoryAuditLog()
        val cm = ConsentManager(r, log)
        val msg = cm.request(mail, DrivingLevel.L0, 0)!!
        assertEquals(listOf("Kime: hoca@uni.edu", "Konu: Plan", "Ek: plan.pdf (elle ekle)"), msg.lines)
        assertEquals(20, msg.timeoutS)
        cm.onShown(msg.id, 0) // S7: gözlük kartı gösterdi
        assertEquals(ConsentDecision.APPROVED, cm.onInput(Gesture.PINCH, 1_000)!!.decision)
        assertNull(cm.onInput(Gesture.PINCH, 1_500)) // aynı id ikinci kez onaylanamaz
        assertEquals(1, r.executed.size)
        assertEquals(1, log.all().size)
    }

    @Test fun doublePinchTimeoutDisconnectRejectAndNeverRun() {
        val r = Recorder(); val log = InMemoryAuditLog()
        val cm = ConsentManager(r, log)
        cm.request(mail, DrivingLevel.L0, 0); cm.onInput(Gesture.DOUBLE_PINCH, 100)
        cm.request(mail, DrivingLevel.L0, 1_000); assertNull(cm.tick(20_999)); assertNotNull(cm.tick(21_000))
        cm.request(mail, DrivingLevel.L0, 30_000); cm.onDisconnect(30_100)
        // zaman aşımı sonrası gelen pinch hiçbir şey yapmaz
        cm.request(mail, DrivingLevel.L0, 40_000); cm.onInput(Gesture.PINCH, 60_000)
        assertTrue(r.executed.isEmpty())
        assertEquals(listOf("DOUBLE_PINCH", "TIMEOUT", "DISCONNECT", "TIMEOUT"), log.all().map { it.how })
        assertTrue(log.all().all { it.kind == AuditKind.CONSENT && it.actionType == "mail_taslagi" })
    }

    @Test fun drivingAutoRejectsWithoutCard() {
        val r = Recorder(); val log = InMemoryAuditLog()
        val cm = ConsentManager(r, log)
        assertNull(cm.request(mail, DrivingLevel.L3, 0))
        assertNull(cm.request(mail, DrivingLevel.L2, 0))
        assertNull(cm.onInput(Gesture.PINCH, 10))
        assertTrue(r.executed.isEmpty())
        assertEquals(listOf("DRIVING", "DRIVING"), log.all().map { it.how })
    }

    @Test fun cardIsBuiltFromActionData() {
        val ev = Action.CalendarEvent("Toplantı", "10:00", "11:00", "Oda 3")
        assertEquals(listOf("Toplantı", "10:00 – 11:00", "Yer: Oda 3"), ev.toCard().lines)
        assertTrue(Action.Note("kısa not").toCard().lines == listOf("kısa not"))
    }

    /** Özellik testi: 1000 rastgele olay dizisi. Her çalıştırma, önceden gelmiş bir pinch'e karşılık gelmeli. */
    @Test fun noActionEverRunsWithoutPinch() {
        val rnd = Random(42)
        repeat(1000) { trial ->
            val r = Recorder(); val log = InMemoryAuditLog()
            val cm = ConsentManager(r, log)
            var now = 0L
            var approvals = 0
            var requests = 0
            repeat(rnd.nextInt(1, 30)) {
                now += rnd.nextLong(0, 15_000)
                when (rnd.nextInt(6)) {
                    0 -> { requests++; cm.request(mail, DrivingLevel.entries.random(rnd), now) }
                    1 -> cm.onInput(Gesture.PINCH, now)?.let { if (it.decision == ConsentDecision.APPROVED) approvals++ }
                    2 -> cm.onInput(Gesture.DOUBLE_PINCH, now)
                    3 -> cm.tick(now)
                    4 -> cm.onDisconnect(now)
                    else -> {}
                }
            }
            assertEquals(approvals, r.executed.size, "deneme $trial")
            assertEquals(approvals, log.all().count { it.decision == "APPROVED" && it.how == "PINCH" }, "deneme $trial")
            // her istek en fazla bir kez sonuçlanır: sonuç sayısı istek sayısını aşamaz
            assertTrue(log.all().size <= requests, "deneme $trial")
        }
    }
}

class CompensationTest {
    private fun j(x: Double, w: Double = 0.1, name: String = "bisiklet") =
        Judged(listOf(x, 0.4, w, 0.1), name, 0.9, true)

    @Test fun panEdges() {
        assertEquals(-1.0, Compensation.pan(0.0))
        assertEquals(0.0, Compensation.pan(0.5))
        assertEquals(1.0, Compensation.pan(1.0))
        assertEquals(1.0, Compensation.pan(1.7))
        assertEquals(-1.0, Compensation.pan(-0.3))
    }

    @Test fun offAndLowContrastChangeNothing() {
        val js = listOf(j(0.0), j(0.45), j(0.9))
        for (p in listOf(CompensationProfile.OFF, CompensationProfile.LOWCONTRAST)) {
            val c = Compensation().apply(p, js, 0)
            assertEquals(js, c.visible)
            assertTrue(c.earcons.isEmpty())
        }
    }

    @Test fun tunnelMovesOffCenterToEarcon() {
        val c = Compensation().apply(CompensationProfile.TUNNEL, listOf(j(0.85), j(0.45), j(0.0)), 0)
        assertEquals(1, c.visible.size)
        assertEquals(2, c.earcons.size)
        assertEquals(0.8, c.earcons[0].pan, 1e-9) // sağdaki sağ kulak
        assertTrue(c.earcons[1].pan < 0)
    }

    @Test fun tunnelCooldownPerObject() {
        val comp = Compensation()
        assertEquals(1, comp.apply(CompensationProfile.TUNNEL, listOf(j(0.85)), 0).earcons.size)
        assertEquals(0, comp.apply(CompensationProfile.TUNNEL, listOf(j(0.85)), 2_999).earcons.size)
        assertEquals(1, comp.apply(CompensationProfile.TUNNEL, listOf(j(0.85)), 3_000).earcons.size)
    }

    @Test fun nearObjectUsesApproachingTone() {
        val big = Judged(listOf(0.8, 0.0, 0.2, 1.0), "araba", 0.9, true) // merkez 0.9, alan 0.2
        val bigger = Judged(listOf(0.76, 0.0, 0.24, 1.0), "kamyon", 0.9, true)
        val c = Compensation().apply(CompensationProfile.TUNNEL, listOf(big, bigger), 0)
        assertEquals(EarconTone.DIKKAT, c.earcons[0].tone)
        assertEquals(EarconTone.DIKKAT, c.earcons[1].tone)
        val near = Judged(listOf(0.7, 0.0, 0.3, 1.0), "otobüs", 0.9, true) // merkez 0.85, alan 0.3
        assertEquals(EarconTone.YAKLASAN, Compensation().apply(CompensationProfile.TUNNEL, listOf(near), 0).earcons[0].tone)
    }
}

class LensMemoryTest {
    private val min = 60_000L

    @Test fun answersLatestSighting() {
        val m = LensMemory()
        m.record("Anahtar", "kapının yanında", 0, maybe = false)
        m.record("Anahtar", "masada", 10 * min, maybe = false)
        assertEquals("Masada, 14 dk önce", m.answer("Anahtarımı en son nerede gördüm?", 24 * min))
    }

    @Test fun maybeFlag() {
        val m = LensMemory()
        m.record("anahtar", "masada", 0, maybe = true)
        assertEquals("Masada, 14 dk önce (belki)", m.answer("anahtarım nerede", 14 * min))
    }

    @Test fun ttlPurges() {
        val m = LensMemory()
        m.record("anahtar", "masada", 0, false)
        assertEquals(1, m.all(24 * 60 * min - 1).size)
        assertEquals(0, m.all(24 * 60 * min).size)
        assertEquals("Bunu yakın zamanda görmedim.", m.answer("anahtar", 24 * 60 * min))
    }

    @Test fun clearAll() {
        val m = LensMemory()
        m.record("anahtar", "masada", 0, false)
        m.clearAll()
        assertEquals(0, m.size)
    }

    @Test fun hoursFormat() {
        val m = LensMemory()
        m.record("cüzdan", "çantada", 0, false)
        assertEquals("Çantada, 2 sa önce", m.answer("cüzdan nerede", 125 * min))
    }
}
