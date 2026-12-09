package glass.app

import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import glass.core.AuditEntry
import glass.core.AuditKind
import glass.core.DrivingPolicy
import glass.core.LensMemory
import glass.core.SensorFusion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Gerçek telefonda çalışan kontroller (S1–S5'te "denenmedi" kalanlar). Sonuçlar logcat'e "GLASS_DEVICE" etiketiyle yazılır. */
@RunWith(AndroidJUnit4::class)
class DeviceChecksTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext
    private fun log(msg: String) = Log.i("GLASS_DEVICE", msg)

    @Test fun secretStoreEncryptsAndRoundTrips() {
        val s = SecretStore(ctx)
        s.put("test_key", "AIzaGIZLI-123")
        assertEquals("AIzaGIZLI-123", s.get("test_key")!!.reveal())
        val raw = ctx.getSharedPreferences("glass_secrets", 0).getString("test_key", "")!!
        assertTrue("anahtar düz metin saklanmış", !raw.contains("GIZLI"))
        s.remove("test_key")
        log("SecretStore: Keystore AES-GCM ile şifreli, düz metin yok")
    }

    @Test fun auditLogSurvivesReopen() {
        val a = RoomAuditLog(ctx)
        Thread.sleep(500)
        val marker = System.currentTimeMillis()
        a.add(AuditEntry(marker, AuditKind.SHOWN, "cihaz testi", "1234 ms", value = 1234))
        Thread.sleep(800)
        val b = RoomAuditLog(ctx)
        val deadline = System.currentTimeMillis() + 5000
        while (!b.loaded && System.currentTimeMillis() < deadline) Thread.sleep(100)
        assertTrue("kalıcı kayıt yeniden açılınca yok", b.all().any { it.timeMs == marker && it.value == 1234L })
        log("Room denetim kaydı: yeniden açılınca korunuyor (${b.all().size} kayıt)")
    }

    @Test fun lensMemorySurvivesReopen() {
        val store = RoomLensStore(ctx)
        store.clear(); Thread.sleep(300)
        val now = System.currentTimeMillis()
        LensMemory(store = store).record("anahtar", "masada", now - 14 * 60_000L, false)
        Thread.sleep(800)
        val reopened = LensMemory(store = RoomLensStore(ctx))
        assertEquals("Masada, 14 dk önce", reopened.answer("Anahtarımı nerede bıraktım?", now))
        store.clear()
        log("Lens Belleği: Room'da kalıcı, cevap 'Masada, 14 dk önce'")
    }

    @Test fun sensorsReport() {
        val sensors = AndroidSensors(ctx)
        val main = Handler(Looper.getMainLooper())
        main.post { sensors.start() }
        Thread.sleep(6000)
        var r: glass.core.SensorReadings? = null
        val done = java.util.concurrent.CountDownLatch(1)
        main.post { sensors.poll(); r = sensors.readings(null, null); done.countDown() }
        done.await()
        val snap = SensorFusion { r!! }.snapshot()
        log("Sensör izinleri: konum=${sensors.hasLocation} hareket=${sensors.hasActivity} bt=${sensors.hasBluetooth} takvim=${sensors.hasCalendar}")
        log("Sensör okumaları: $r")
        log("Birleşik: $snap -> seviye ${DrivingPolicy.level(snap)}")
        main.post { sensors.stop() }
        assertNotNull(r)
    }
}
