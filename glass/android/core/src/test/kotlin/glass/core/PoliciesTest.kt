package glass.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val BOX = listOf(0.4, 0.4, 0.2, 0.2)
private fun det(vararg c: Pair<String, Double>) = RawDetection(BOX, c.map { Candidate(it.first, it.second) })

class GlassBoxTest {
    @Test fun aboveThresholdShowsNameAndPercent() {
        val j = GlassBox.judge(det("Kettle" to 0.91))
        assertTrue(j.certain)
        assertEquals("Kettle 91%", j.toDetectBox().label)
        assertFalse(j.toDetectBox().dashed)
    }

    @Test fun exactThresholdIsShown() {
        assertTrue(GlassBox.judge(det("Fincan" to 0.60)).certain)
    }

    @Test fun belowThresholdIsUnsureAndNameNotLeaked() {
        val j = GlassBox.judge(det("Fincan" to 0.59))
        assertFalse(j.certain)
        assertNull(j.name)
        val b = j.toDetectBox()
        assertEquals(GlassBox.UNSURE, b.label)
        assertTrue(b.dashed)
        assertFalse(b.label.contains("%"))
        assertFalse(b.label.contains("Fincan"))
    }

    @Test fun smallGapBetweenTopTwoIsUnsure() {
        assertFalse(GlassBox.judge(det("Kedi" to 0.80, "Köpek" to 0.75)).certain)
    }

    @Test fun gapOfExactlyMinGapIsCertain() {
        val j = GlassBox.judge(det("Kedi" to 0.70, "Köpek" to 0.60))
        assertTrue(j.certain)
        assertEquals("Kedi", j.name)
    }

    @Test fun highestCandidateWinsRegardlessOfOrder() {
        assertEquals("Kettle", GlassBox.judge(det("Fincan" to 0.20, "Kettle" to 0.90)).name)
    }

    @Test fun noCandidatesIsUnsure() {
        assertFalse(GlassBox.judge(RawDetection(BOX, emptyList())).certain)
    }

    @Test fun frameKeepsAtMostFiveHighestConf() {
        val dets = (1..8).map { det("n$it" to it / 10.0) }
        val f = GlassBox.frame(dets)
        assertEquals(5, f.size)
        assertEquals(listOf(0.8, 0.7, 0.6, 0.5, 0.4), f.map { it.conf })
    }

    @Test fun percentIsFlooredAndCappedAt99() {
        assertEquals(99, GlassBox.percent(0.997))
        assertEquals(99, GlassBox.percent(1.0))
        assertEquals(60, GlassBox.percent(0.60))
        assertEquals(91, GlassBox.percent(0.919))
        assertEquals("Uçak 99%", GlassBox.judge(det("uçak" to 0.997)).toDetectBox().label)
    }

    @Test fun answerWithoutConfidenceIsTaggedGuess() {
        assertEquals("tahmin", GlassBox.answerTag(null))
        assertNull(GlassBox.answerTag(0.9))
    }
}

class DrivingPolicyTest {
    private fun lvl(speed: Double?, inVehicle: Boolean?) = DrivingPolicy.level(SensorSnapshot(speed, inVehicle))

    @Test fun walkingThreshold() {
        assertEquals(DrivingLevel.L0, lvl(6.99, false))
        assertEquals(DrivingLevel.L1, lvl(7.0, false))
    }

    @Test fun vehicleThreshold() {
        assertEquals(DrivingLevel.L2, lvl(29.99, true))
        assertEquals(DrivingLevel.L3, lvl(30.0, true))
    }

    @Test fun unknownPicksStricterLevel() {
        assertEquals(DrivingLevel.L1, lvl(null, false))
        assertEquals(DrivingLevel.L3, lvl(null, true))
        assertEquals(DrivingLevel.L2, lvl(10.0, null))
        assertEquals(DrivingLevel.L3, lvl(null, null))
    }

    @Test fun screenAllowedOnlyL0L1() {
        assertTrue(DrivingLevel.L0.screenAllowed && DrivingLevel.L1.screenAllowed)
        assertFalse(DrivingLevel.L2.screenAllowed || DrivingLevel.L3.screenAllowed)
    }

    @Test fun hysteresisUpImmediatelyDownAfterHold() {
        val t = DrivingLevelTracker()
        assertEquals(DrivingLevel.L3, t.update(DrivingLevel.L3, 0))
        assertEquals(DrivingLevel.L3, t.update(DrivingLevel.L0, 1_000))
        assertEquals(DrivingLevel.L3, t.update(DrivingLevel.L0, 10_999))
        assertEquals(DrivingLevel.L0, t.update(DrivingLevel.L0, 11_000))
    }

    @Test fun hysteresisResetsWhenLevelBounces() {
        val t = DrivingLevelTracker()
        t.update(DrivingLevel.L2, 0)
        t.update(DrivingLevel.L0, 1_000)
        t.update(DrivingLevel.L2, 5_000) // geri döndü: sayaç sıfırlanır
        t.update(DrivingLevel.L0, 6_000)
        assertEquals(DrivingLevel.L2, t.update(DrivingLevel.L0, 15_000))
        assertEquals(DrivingLevel.L0, t.update(DrivingLevel.L0, 16_000))
    }
}

class AttentionBudgetTest {
    private fun ctx(driving: DrivingLevel = DrivingLevel.L0, meeting: Boolean = false, hour: Int = 12, now: Long = 0) =
        AttentionContext(driving, meeting, hour, now)

    private fun d(i: Importance, c: AttentionContext) = AttentionBudget().evaluate(i, c).decision

    @Test fun normalContextShows() {
        Importance.entries.forEach { assertEquals(Decision.SHOW, d(it, ctx())) }
    }

    @Test fun meetingRules() {
        assertEquals(Decision.DEFER, d(Importance.LOW, ctx(meeting = true)))
        assertEquals(Decision.DEFER, d(Importance.NORMAL, ctx(meeting = true)))
        assertEquals(Decision.AUDIO_ONLY, d(Importance.HIGH, ctx(meeting = true)))
        assertEquals(Decision.AUDIO_ONLY, d(Importance.CRITICAL, ctx(meeting = true)))
    }

    @Test fun nightRules() {
        for (h in listOf(23, 0, 6)) {
            assertEquals(Decision.DEFER, d(Importance.LOW, ctx(hour = h)))
            assertEquals(Decision.DEFER, d(Importance.NORMAL, ctx(hour = h)))
            assertEquals(Decision.SHOW, d(Importance.HIGH, ctx(hour = h)))
        }
        assertEquals(Decision.SHOW, d(Importance.NORMAL, ctx(hour = 7)))
        assertEquals(Decision.SHOW, d(Importance.NORMAL, ctx(hour = 22)))
    }

    @Test fun drivingNeverShows() {
        for (lv in listOf(DrivingLevel.L2, DrivingLevel.L3)) for (i in Importance.entries) {
            assertTrue(d(i, ctx(driving = lv)) != Decision.SHOW)
        }
        assertEquals(Decision.AUDIO_ONLY, d(Importance.CRITICAL, ctx(driving = DrivingLevel.L3)))
        assertEquals(Decision.DEFER, d(Importance.HIGH, ctx(driving = DrivingLevel.L3)))
        assertEquals(Decision.AUDIO_ONLY, d(Importance.HIGH, ctx(driving = DrivingLevel.L2)))
        assertEquals(Decision.DEFER, d(Importance.NORMAL, ctx(driving = DrivingLevel.L2)))
    }

    @Test fun criticalNeverDeferred() {
        for (lv in DrivingLevel.entries) for (m in listOf(true, false)) for (h in listOf(2, 12)) {
            assertTrue(d(Importance.CRITICAL, ctx(lv, m, h)) != Decision.DEFER)
        }
    }

    @Test fun conflictMostRestrictiveWins() {
        // toplantı + CRITICAL + L3 => ses, asla ekran
        assertEquals(Decision.AUDIO_ONLY, d(Importance.CRITICAL, ctx(DrivingLevel.L3, meeting = true)))
        // toplantı (HIGH=ses) + L3 (HIGH=ertele) => ertele
        assertEquals(Decision.DEFER, d(Importance.HIGH, ctx(DrivingLevel.L3, meeting = true)))
    }

    @Test fun hourlyBudget() {
        val b = AttentionBudget()
        repeat(6) { assertEquals(Decision.SHOW, b.decide("n$it", Importance.NORMAL, ctx(now = it * 1000L)).decision) }
        assertEquals(Decision.DEFER, b.decide("x", Importance.NORMAL, ctx(now = 10_000)).decision)
        assertEquals(Decision.DEFER, b.decide("y", Importance.LOW, ctx(now = 10_000)).decision)
        assertEquals(Decision.SHOW, b.decide("z", Importance.HIGH, ctx(now = 10_000)).decision)
        // bir saat sonra pencere açılır
        assertEquals(Decision.SHOW, b.decide("w", Importance.NORMAL, ctx(now = 3_600_000 + 1_000)).decision)
    }

    @Test fun deferredBecomeSingleSummaryAfterMeeting() {
        val b = AttentionBudget()
        listOf("a", "b", "c", "d", "e").forEach { b.decide(it, Importance.LOW, ctx(meeting = true)) }
        assertNull(b.flushSummary(ctx(meeting = true)))
        val card = b.flushSummary(ctx(meeting = false))!!
        assertEquals("Özet", card.title)
        assertEquals(3, card.lines.size)
        assertEquals("+3 bildirim daha", card.lines[2])
        assertEquals(0, b.deferredCount)
        assertNull(b.flushSummary(ctx()))
    }
}

class CardFormatterTest {
    @Test fun wrapRespectsLimits() {
        val lines = CardFormatter.wrap("Bu çok uzun bir cevap metnidir ve kesinlikle üç satıra sığmayacak kadar uzundur, gerçekten.", 3, 28)
        assertEquals(3, lines.size)
        assertTrue(lines.all { it.length <= 28 })
        assertTrue(lines.last().endsWith("…"))
    }

    @Test fun shortTextUnchanged() {
        assertEquals(listOf("Merhaba dünya"), CardFormatter.wrap("Merhaba dünya", 3, 28))
    }

    @Test fun walkingAllowsOneLine() {
        val c = CardFormatter.card("Başlık", listOf("a", "b", "c"), Importance.NORMAL, DrivingLevel.L1)
        assertEquals(1, c.lines.size)
    }
}
