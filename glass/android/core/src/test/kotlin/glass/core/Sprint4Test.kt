package glass.core

import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TurkishLocativeTest {
    @Test fun vowelHarmonyAndHardening() {
        assertEquals("masada", Turkish.locative("masa"))
        assertEquals("rafta", Turkish.locative("raf"))
        assertEquals("kanepede", Turkish.locative("kanepe"))
        assertEquals("yatakta", Turkish.locative("yatak"))
        assertEquals("evde", Turkish.locative("ev"))
        assertEquals("mutfakta", Turkish.locative("mutfak"))
        assertEquals("çalışma masasında", Turkish.locative("çalışma masası"))
        assertEquals("yemek masasında", Turkish.locative("yemek masası"))
        assertEquals("Salonda", Turkish.locative("Salon"))
    }
}

class PlaceInferenceTest {
    private val table = "masa" to listOf(0.1, 0.5, 0.8, 0.4)     // y 0.5..0.9
    private val keys = "anahtar" to listOf(0.40, 0.45, 0.05, 0.06) // alt kenar 0.51, masanın üstünde
    private val laptop = "dizüstü bilgisayar" to listOf(0.6, 0.1, 0.3, 0.3)

    @Test fun objectOnSurface() {
        assertEquals("masada", PlaceInference.placeFor(keys, listOf(table, keys, laptop), room = "Mutfak"))
    }

    @Test fun roomWhenNoSurface() {
        assertEquals("Mutfakta", PlaceInference.placeFor(keys, listOf(keys, laptop), room = "Mutfak"))
    }

    @Test fun nextToBiggestWhenNoRoom() {
        assertEquals("dizüstü bilgisayar yanında", PlaceInference.placeFor(keys, listOf(keys, laptop), room = null))
        assertEquals("çevrende", PlaceInference.placeFor(keys, listOf(keys), room = null))
    }

    @Test fun peopleAreNotRemembered() {
        assertFalse(PlaceInference.rememberable("kişi"))
        assertFalse(PlaceInference.rememberable("Yüz"))
        assertTrue(PlaceInference.rememberable("anahtar"))
    }
}

class LensMemoryStoreTest {
    private class FakeStore(val rows: MutableList<MemoryEntry> = mutableListOf()) : LensMemoryStore {
        var cleared = false
        override fun loadAll() = rows.toList()
        override fun insert(entry: MemoryEntry) { rows += entry }
        override fun deleteOlderThan(cutoffMs: Long) { rows.removeAll { it.timeMs < cutoffMs } }
        override fun clear() { rows.clear(); cleared = true }
    }

    @Test fun survivesRestart() {
        val store = FakeStore()
        LensMemory(store = store).record("Anahtar", "masada", 0, false)
        val reopened = LensMemory(store = store)
        assertEquals("Masada, 14 dk önce", reopened.answer("anahtarım nerede", 14 * 60_000L))
    }

    @Test fun ttlDeletesFromStoreToo() {
        val store = FakeStore()
        val m = LensMemory(store = store).apply { ttlMs = 60 * 60_000L }
        m.record("anahtar", "masada", 0, false)
        m.purge(60 * 60_000L)
        assertEquals(0, m.size)
        assertTrue(store.rows.isEmpty())
    }

    @Test fun clearAllClearsStore() {
        val store = FakeStore()
        val m = LensMemory(store = store)
        m.record("anahtar", "masada", 0, false)
        m.clearAll()
        assertTrue(store.cleared && m.size == 0)
    }

    @Test fun dedupeWithinMinuteAndNoPeople() {
        val store = FakeStore()
        val m = LensMemory(store = store)
        m.record("anahtar", "masada", 0, false)
        m.record("anahtar", "masada", 30_000, false)
        m.record("anahtar", "masada", 61_000, false)
        m.record("kişi", "masada", 0, false)
        assertEquals(2, store.rows.size)
    }

    @Test fun multiWordObjectMatchedByStem() {
        val m = LensMemory()
        m.record("dizüstü bilgisayar", "çalışma masasında", 0, true)
        assertEquals("Çalışma masasında, 2 dk önce (belki)", m.answer("Bilgisayarımı nereye koydum?", 120_000))
        assertTrue(m.isWhereQuestion("Bilgisayarımı nereye koydum?"))
        assertFalse(m.isWhereQuestion("Bugün hava nasıl?"))
    }
}

class LensMemoryInEngineTest {
    private class NeverCalled : AiProvider {
        var calls = 0
        override val id = "ag"; override val available = true
        override fun ask(question: String, context: AskContext): ProviderAnswer { calls++; return ProviderAnswer("x", id) }
    }

    @Test fun whereQuestionAnsweredOnPhoneWithoutNetwork() {
        var t = 10 * 3_600_000L
        val tr = FakeTransport()
        val net = NeverCalled()
        val e = GlassEngine(tr, {}, clock = { t }, zone = ZoneOffset.UTC, router = ProviderRouter(listOf(net)))
        e.onLensResponse("""{"objects":[
            {"name":"masa","box":[0.1,0.5,0.8,0.4],"conf":0.9},
            {"name":"anahtar","box":[0.40,0.45,0.05,0.06],"conf":0.55}]}""")
        t += 14 * 60_000L
        e.ask("Anahtarımı en son nerede gördüm?")
        assertEquals(0, net.calls)
        val card = tr.sent.filterIsInstance<CardMsg>().last()
        assertEquals("Lens Belleği", card.title)
        assertEquals("Masada, 14 dk önce (belki)", card.lines.joinToString(" "))
    }

    @Test fun unknownObjectFallsThroughToProvider() {
        val net = NeverCalled()
        val e = GlassEngine(FakeTransport(), {}, clock = { 0L }, zone = ZoneOffset.UTC, router = ProviderRouter(listOf(net)))
        e.ask("Cüzdanım nerede?")
        assertEquals(1, net.calls)
    }
}

class NearEarconTest {
    @Test fun nearObjectsPulseMore() {
        val comp = Compensation()
        fun j(name: String, x: Double, w: Double, h: Double) = Judged(listOf(x, 0.0, w, h), name, 0.9, true)
        val c = comp.apply(CompensationProfile.TUNNEL, listOf(j("uzak", 0.85, 0.1, 0.1), j("orta", 0.80, 0.15, 0.9), j("yakın", 0.0, 0.3, 1.0)), 0)
        assertEquals(listOf(1, 2, 3), c.earcons.map { it.pulses })
        assertEquals(EarconTone.YAKLASAN, c.earcons[2].tone)
        assertTrue(c.earcons[2].pan < 0)
    }

    @Test fun wireFormatHasPulses() {
        assertEquals("""{"type":"earcon","tone":"yaklasan","pan":1.0,"intensity":1.0,"pulses":3}""",
            Protocol.encode(EarconMsg(EarconTone.YAKLASAN, 1.0, 1.0, 3)))
        assertNull(null)
    }
}
