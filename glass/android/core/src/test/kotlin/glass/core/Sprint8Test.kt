package glass.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class S8Effects : Platform {
    override fun perform(action: Action) {}
}

/** Sprint 8: pilot ölçümleri (anonim, yerel). SPEC Sprint 8-1. */
class PilotMetricsTest {
    @Test fun gecikme_p50_p95_en_yakin_sira() {
        val m = PilotMetrics()
        for (ms in (1..100).shuffled()) m.recordLatency("lens", ms.toLong())
        val s = assertNotNull(m.summary(emptyList(), sessionMs = 60_000).latency["lens"])
        assertEquals(100, s.n)
        assertEquals(50L, s.p50)
        assertEquals(95L, s.p95)
    }

    @Test fun olcum_yoksa_bos() {
        val s = PilotMetrics().summary(emptyList(), sessionMs = 0)
        assertTrue(s.latency.isEmpty())
        assertEquals(0, s.consent.n)
        assertNull(s.consent.decisionP50Ms)
        assertEquals(0L, s.screenOnMs)
    }

    @Test fun ekran_acik_suresi_ve_saatlik_oran() {
        val audit = listOf(
            AuditEntry(1, AuditKind.SHOWN, "ekran açık", "4000 ms", value = 4000),
            AuditEntry(2, AuditKind.SHOWN, "ekran açık", "2000 ms", value = 2000),
            AuditEntry(3, AuditKind.BLOCKED, "card", "blocked", "telefon"),
            AuditEntry(4, AuditKind.ATTENTION, "x", "DEFER"),
            AuditEntry(5, AuditKind.ATTENTION, "y", "SHOW"),
        )
        val s = PilotMetrics().summary(audit, sessionMs = 30 * 60_000)
        assertEquals(6000L, s.screenOnMs)
        assertEquals(2, s.screenOnCount)
        assertEquals(12.0, s.screenOnSecPerHour, 1e-9) // 6 sn / 0,5 sa
        assertEquals(1, s.blocked)
        assertEquals(1, s.deferred)
    }

    @Test fun onay_sayilari_ve_karar_suresi() {
        val audit = listOf(
            AuditEntry(1, AuditKind.CONSENT, "Not: süt", "APPROVED", "PINCH", "note", value = 1200),
            AuditEntry(2, AuditKind.CONSENT, "Not: ekmek", "REJECTED", "DOUBLE_PINCH", "note", value = 800),
            AuditEntry(3, AuditKind.CONSENT, "Not: su", "TIMEOUT", "TIMEOUT", "note", value = 20_000),
            AuditEntry(4, AuditKind.CONSENT, "Not: çay", "REJECTED", "DRIVING", "note"), // kart hiç görünmedi
        )
        val c = PilotMetrics().summary(audit, sessionMs = 60_000).consent
        assertEquals(4, c.n)
        assertEquals(1, c.approved)
        assertEquals(2, c.rejected)
        assertEquals(1, c.timeout)
        // Karar süresi yalnızca kullanıcının verdiği kararlardan (pinch / çift pinch): 800, 1200
        assertEquals(800L, c.decisionP50Ms)
        assertEquals(1200L, c.decisionP95Ms)
    }

    @Test fun disa_aktarim_anonim_icerik_tasimaz() {
        val m = PilotMetrics()
        m.recordLatency("lens", 900)
        val audit = listOf(
            AuditEntry(1, AuditKind.CONSENT, "Kime: ayse.yilmaz@uni.edu", "APPROVED", "PINCH", "email", value = 1000),
            AuditEntry(2, AuditKind.ATTENTION, "Hocadan acil mesaj", "SHOW"),
        )
        val json = m.toJson(m.summary(audit, sessionMs = 60_000))
        assertFalse("ayse" in json, json)
        assertFalse("Hocadan" in json, json)
        assertFalse("uni.edu" in json, json)
        assertTrue("\"p50\"" in json, json)
    }

    @Test fun onay_kaydi_karar_suresini_tasir() {
        val audit = InMemoryAuditLog()
        val cm = ConsentManager(S8Effects(), audit)
        val msg = assertNotNull(cm.request(Action.Note("Süt al"), DrivingLevel.L0, 1_000))
        cm.onShown(msg.id, 1_500)
        cm.onInput(Gesture.PINCH, 2_700)
        assertEquals(1_200L, audit.all().single().value, "gösterilmeden karara kadar geçen süre")
    }

    @Test fun gorunmeyen_onayda_karar_suresi_yok() {
        val audit = InMemoryAuditLog()
        val cm = ConsentManager(S8Effects(), audit)
        cm.request(Action.Note("Süt al"), DrivingLevel.L0, 0)
        cm.onInput(Gesture.DOUBLE_PINCH, 300)
        assertNull(audit.all().single().value)
    }
}
