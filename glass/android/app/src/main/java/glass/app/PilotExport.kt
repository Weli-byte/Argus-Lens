package glass.app

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Sprint 8: anonim pilot özetini (PilotMetrics.toJson; yalnızca sayılar) uygulamanın kendi klasörüne yazar:
 * Android/data/glass.app/files/pilot/. Uygulamada diske yazan TEK yer burasıdır; çekirdek testi
 * (NoDiskWriteSourceTest) bu dosyada görüntü/ses türü geçmediğini denetler.
 */
object PilotExport {
    fun write(context: Context, json: String, nowMs: Long): File? {
        val dir = context.getExternalFilesDir("pilot") ?: return null
        val name = "pilot_" + SimpleDateFormat("yyyyMMdd_HHmm", Locale.ROOT).format(Date(nowMs)) + ".json"
        return File(dir, name).apply { writeText(json) }
    }
}
