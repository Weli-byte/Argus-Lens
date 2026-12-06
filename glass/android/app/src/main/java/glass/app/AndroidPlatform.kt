package glass.app

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.CalendarContract
import glass.core.Action
import glass.core.Platform
import glass.core.TimeText
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import java.time.ZoneId

/**
 * Eylemlerin gerçek dış etkisi (SPEC 6.9, karar: OAuth/Gmail API yok, Android Intent). Yalnızca
 * `ActionExecutor.run` onaylı bir sonuçla çağırır.
 * - Mail: ACTION_SENDTO ile e-posta uygulamasının TASLAK penceresi açılır; gönderilmez, son "Gönder" kullanıcıda.
 * - Takvim: ACTION_INSERT ile takvim uygulamasının ekleme ekranı dolu açılır; kayıt ve davet kullanıcıda.
 * - Not: uygulamanın kendi not listesine (telefonda) eklenir.
 */
class AndroidPlatform(private val context: Context, private val notice: (String) -> Unit, private val onNote: () -> Unit) : Platform {
    private val prefs = context.getSharedPreferences("glass_notes", Context.MODE_PRIVATE)

    override fun perform(action: Action) {
        when (action) {
            is Action.DraftEmail -> start(
                Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")).apply {
                    putExtra(Intent.EXTRA_EMAIL, arrayOf(action.to))
                    putExtra(Intent.EXTRA_SUBJECT, action.subject)
                    putExtra(Intent.EXTRA_TEXT, action.body)
                },
                "Mail taslağı açıldı. Göndermek için telefonda Gönder'e basın." +
                    (action.attachmentName?.let { " Eki ($it) elle ekleyin." } ?: ""),
            )
            is Action.CalendarEvent -> {
                val zone = ZoneId.systemDefault()
                fun ms(s: String) = TimeText.parse(s)?.atZone(zone)?.toInstant()?.toEpochMilli()
                start(
                    Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI).apply {
                        putExtra(CalendarContract.Events.TITLE, action.title)
                        ms(action.start)?.let { putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, it) }
                        ms(action.end)?.let { putExtra(CalendarContract.EXTRA_EVENT_END_TIME, it) }
                        action.location?.let { putExtra(CalendarContract.Events.EVENT_LOCATION, it) }
                    },
                    "Takvim ekranı açıldı. Kaydetmek için Kaydet'e basın.",
                )
            }
            is Action.Note -> {
                val list = notes() + action.text
                prefs.edit().putString("notes", JsonArray(list.map { JsonPrimitive(it) }).toString()).apply()
                notice("Not eklendi.")
                onNote()
            }
            Action.EnableListening -> Unit // motor içinde işlenir; dış etkisi yok
        }
    }

    fun notes(): List<String> = try {
        (Json.parseToJsonElement(prefs.getString("notes", "[]")!!) as JsonArray).map { it.jsonPrimitive.content }
    } catch (e: Exception) {
        emptyList()
    }

    fun deleteNote(index: Int) {
        val list = notes().toMutableList()
        if (index in list.indices) list.removeAt(index)
        prefs.edit().putString("notes", JsonArray(list.map { JsonPrimitive(it) }).toString()).apply()
    }

    private fun start(intent: Intent, ok: String) {
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            notice(ok)
        } catch (e: ActivityNotFoundException) {
            notice("Bu işlem için telefonda uygun uygulama bulunamadı.")
        }
    }
}
