package glass.core

import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class Effects : Platform {
    val done = mutableListOf<Action>()
    override fun perform(action: Action) { done += action }
}

class ActionExecutorTest {
    private val mail = Action.DraftEmail("hoca@uni.edu", "Plan", "Ekte", "plan.pdf")

    @Test fun onlyApprovedMatchingUnusedOutcomeRuns() {
        val fx = Effects()
        val ex = ActionExecutor(fx)
        assertFalse(ex.run(mail, ConsentOutcome("a", mail, ConsentDecision.REJECTED, ConsentHow.DOUBLE_PINCH)))
        assertFalse(ex.run(mail, ConsentOutcome("b", mail, ConsentDecision.TIMEOUT, ConsentHow.TIMEOUT)))
        // onay başka bir eyleme aitse (aynı içerik bile olsa farklı nesne) çalışmaz
        assertFalse(ex.run(mail, ConsentOutcome("c", mail.copy(), ConsentDecision.APPROVED, ConsentHow.PINCH)))
        val ok = ConsentOutcome("d", mail, ConsentDecision.APPROVED, ConsentHow.PINCH)
        assertTrue(ex.run(mail, ok))
        assertFalse(ex.run(mail, ok)) // aynı onay ikinci kez kullanılamaz
        assertEquals(1, fx.done.size)
    }
}

class CardActionEqualityTest {
    @Test fun cardLinesComeFromActionFields() {
        val rnd = Random(7)
        repeat(200) {
            val word = { (1..rnd.nextInt(3, 9)).map { "abcçdefgğhıijklmnoöprsştuüvyz".random(rnd) }.joinToString("") }
            val m = Action.DraftEmail("${word()}@ornek.edu", word(), word(), if (rnd.nextBoolean()) "${word()}.pdf" else null)
            val c = m.toCard()
            assertEquals("Kime: ${m.to}", c.lines[0])
            assertEquals("Konu: ${m.subject}", c.lines[1])
            assertEquals(if (m.attachmentName == null) "Ek: yok" else "Ek: ${m.attachmentName} (elle ekle)", c.lines[2])
        }
        val ev = Action.CalendarEvent("Ders", "2026-12-07T15:00", "2026-12-07T16:30", "B-204")
        assertEquals(listOf("Ders", "07.12 15:00 – 16:30", "Yer: B-204"), ev.toCard().lines)
    }
}

class ActionPlannerTest {
    @Test fun validMail() {
        val r = ActionPlanner.parse("""```json
            {"type":"mail","to":"ayse@uni.edu","subject":"Proje planı","body":"Plan ektedir.","attachment":"plan.pdf"}
            ```""")
        assertEquals(PlanResult.Ready(Action.DraftEmail("ayse@uni.edu", "Proje planı", "Plan ektedir.", "plan.pdf")), r)
    }

    @Test fun missingOrFakeRecipientAsksInsteadOfBuilding() {
        assertIs<PlanResult.NeedsInfo>(ActionPlanner.parse("""{"type":"mail","to":"hoca","subject":"Plan"}"""))
        assertIs<PlanResult.NeedsInfo>(ActionPlanner.parse("""{"type":"mail","to":null,"subject":"Plan"}"""))
        assertEquals(PlanResult.NeedsInfo("Kime gönderilsin?"), ActionPlanner.parse("""{"type":"eksik","question":"Kime gönderilsin?"}"""))
    }

    @Test fun calendarTimes() {
        val r = ActionPlanner.parse("""{"type":"takvim","title":"Toplantı","start":"2026-12-08T15:00","end":null,"location":null}""")
        assertEquals(PlanResult.Ready(Action.CalendarEvent("Toplantı", "2026-12-08T15:00", "2026-12-08T16:00", null)), r)
        assertIs<PlanResult.NeedsInfo>(ActionPlanner.parse("""{"type":"takvim","title":"Toplantı","start":"yarın"}"""))
    }

    @Test fun schemaViolationsRejected() {
        assertIs<PlanResult.Rejected>(ActionPlanner.parse("Tamam, gönderiyorum!"))
        assertIs<PlanResult.Rejected>(ActionPlanner.parse("""{"type":"mesaj","to":"anne"}"""))
        assertIs<PlanResult.Rejected>(ActionPlanner.parse("""{"type":"mail", bozuk"""))
        assertEquals(PlanResult.Rejected(ActionPlanner.UNSUPPORTED), ActionPlanner.parse("""{"type":"desteklenmiyor"}"""))
        assertIs<PlanResult.NeedsInfo>(ActionPlanner.parse("""{"type":"not","text":""}"""))
    }

    @Test fun promptContainsDateAndSchemas() {
        val p = ActionPlanner.systemPrompt(LocalDateTime.of(2026, 12, 7, 10, 30))
        assertTrue(p.contains("2026-12-07T10:30") && p.contains("Pazartesi") && p.contains("\"type\":\"takvim\""))
    }

    @Test fun planUsesFirstProviderThatCompletes() {
        class P(override val id: String, val reply: String?, val fail: Boolean = false) : AiProvider {
            override val available = true
            override fun ask(question: String, context: AskContext) = ProviderAnswer("", id)
            override fun complete(system: String, user: String): String? =
                if (fail) throw ProviderException(ProviderErrorKind.RATE_LIMIT) else reply
        }
        val r = ActionPlanner.plan("not al: süt", listOf(P("a", null, fail = true), P("b", """{"type":"not","text":"süt al"}""")))
        assertEquals(PlanResult.Ready(Action.Note("süt al")), r)
        assertIs<PlanResult.Rejected>(ActionPlanner.plan("x", listOf(P("a", null, fail = true))))
    }
}

class PlanFlowTest {
    private var t = 12 * 3_600_000L

    private fun engine(): Triple<GlassEngine, FakeTransport, Effects> {
        val tr = FakeTransport(); val fx = Effects()
        return Triple(GlassEngine(tr, fx, clock = { t }, zone = ZoneOffset.UTC), tr, fx)
    }

    @Test fun scenarioC_cardThenPinchCreatesDraftAndAudits() {
        val (e, tr, fx) = engine()
        val card = e.handlePlan(PlanResult.Ready(Action.DraftEmail("ayse@uni.edu", "Proje planı", "Plan ektedir.", "plan.pdf")))!!
        assertEquals(listOf("Kime: ayse@uni.edu", "Konu: Proje planı", "Ek: plan.pdf (elle ekle)"), card.lines)
        assertEquals(20, card.timeoutS)
        assertTrue(fx.done.isEmpty()) // kart çıktı ama eylem yok
        tr.receive(EventMsg("consent_shown", id = card.id)) // S7: gözlük kartı gösterdi
        t += 600 // S7: göründükten sonraki ilk 600 ms'deki pinch yok sayılır
        tr.receive(InputMsg(Gesture.PINCH))
        assertEquals(1, fx.done.size)
        val audit = e.audit.all().last()
        assertEquals("APPROVED" to "PINCH", audit.decision to audit.how)
        assertEquals("mail_taslagi", audit.actionType)
    }

    @Test fun needsInfoAndRejectedNeverAct() {
        val (e, tr, fx) = engine()
        assertNull(e.handlePlan(PlanResult.NeedsInfo("Kime gönderilsin?")))
        assertNull(e.handlePlan(PlanResult.Rejected(ActionPlanner.UNSUPPORTED)))
        tr.receive(InputMsg(Gesture.PINCH))
        assertTrue(fx.done.isEmpty())
        assertEquals(listOf("Soru", "Yapılamadı"), tr.sent.filterIsInstance<CardMsg>().map { it.title })
    }

    @Test fun drivingRejectsPlanAutomatically() {
        val (e, tr, fx) = engine()
        val notices = mutableListOf<String>()
        e.onPhoneNotice = { notices += it }
        e.updateSensors(SensorSnapshot(40.0, true, false))
        assertNull(e.handlePlan(PlanResult.Ready(Action.Note("süt al"))))
        tr.receive(InputMsg(Gesture.PINCH))
        assertTrue(fx.done.isEmpty())
        assertTrue(notices.any { it.startsWith("Sürüş nedeniyle ertelendi") })
    }

    /** SPEC S5: 1000 rastgele olay dizisi; onaysız dış etki HER ZAMAN sıfır, her onay en fazla bir etki. */
    @Test fun neverActsWithoutPinchAcrossRandomPlans() {
        val rnd = Random(2026)
        val plans = listOf(
            PlanResult.Ready(Action.Note("süt al")),
            PlanResult.Ready(Action.DraftEmail("a@b.co", "K", "M")),
            PlanResult.Ready(Action.CalendarEvent("T", "2026-12-08T10:00", "2026-12-08T11:00")),
            PlanResult.NeedsInfo("Kime?"), PlanResult.Rejected("hayır"),
        )
        repeat(1000) { trial ->
            var t = 12 * 3_600_000L
            val tr = FakeTransport(); val fx = Effects()
            val e = GlassEngine(tr, fx, clock = { t }, zone = ZoneOffset.UTC)
            var pinchApprovals = 0
            repeat(rnd.nextInt(1, 25)) {
                t += rnd.nextLong(0, 12_000)
                when (rnd.nextInt(7)) {
                    0, 1 -> e.handlePlan(plans.random(rnd))
                    2 -> { val before = e.audit.all().count { it.decision == "APPROVED" }; tr.receive(InputMsg(Gesture.PINCH))
                           pinchApprovals += e.audit.all().count { it.decision == "APPROVED" } - before }
                    3 -> tr.receive(InputMsg(Gesture.DOUBLE_PINCH))
                    4 -> e.tick()
                    5 -> e.onDisconnected()
                    else -> e.updateSensors(SensorSnapshot(if (rnd.nextBoolean()) 50.0 else 0.0, rnd.nextBoolean(), false))
                }
            }
            assertEquals(pinchApprovals, fx.done.size, "deneme $trial")
            assertTrue(e.audit.all().filter { it.decision == "APPROVED" }.all { it.how == "PINCH" }, "deneme $trial")
        }
    }
}

class UnknownSensorNoticeTest {
    @Test fun explainsOnceWhyScreenIsOff() {
        val tr = FakeTransport()
        val notices = mutableListOf<String>()
        val e = GlassEngine(tr, {}, clock = { 0L }, zone = ZoneOffset.UTC)
        e.onPhoneNotice = { notices += it }
        e.updateSensors(SensorSnapshot(null, null, null))
        e.tick(); e.tick()
        assertEquals(DrivingLevel.L3, e.driving)
        assertEquals(listOf(UNKNOWN_SENSORS_PHONE), notices)
        assertEquals(1, tr.sent.count { it == SpeakMsg(UNKNOWN_SENSORS_SPEAK) })
        e.updateSensors(SensorSnapshot(0.0, false, false)) // izin geldi: uyarı sıfırlanır
        e.updateSensors(SensorSnapshot(null, null, null))
        assertEquals(2, notices.size)
    }
}
