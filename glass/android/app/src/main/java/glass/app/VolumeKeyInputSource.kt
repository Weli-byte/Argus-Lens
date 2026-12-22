package glass.app

import android.view.KeyEvent
import glass.core.Gesture
import glass.core.InputSource

/**
 * Yedek girdi (BILEKLIK_KARAR.md): telefonun ses tuşları. Ses açma = pinch (onay), ses kısma = çift pinch (ret).
 * Yalnızca ayar açıkken VE cevap bekleyen onay kartı varken yakalanır; diğer zamanlarda ses tuşu normal çalışır.
 */
class VolumeKeyInputSource(private val consentPending: () -> Boolean) : InputSource {
    private var sink: ((Gesture) -> Unit)? = null
    var enabled = false

    override fun start(onGesture: (Gesture) -> Unit) { sink = onGesture }
    override fun stop() { sink = null }

    /** true dönerse tuş tüketildi (sistem sesi değişmez). Tuş tekrarı (basılı tutma) tek hareket sayılır. */
    fun onKeyDown(keyCode: Int, repeatCount: Int): Boolean {
        val s = sink ?: return false
        if (!enabled || !consentPending()) return false
        val g = when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> Gesture.PINCH
            KeyEvent.KEYCODE_VOLUME_DOWN -> Gesture.DOUBLE_PINCH
            else -> return false
        }
        if (repeatCount == 0) s(g)
        return true
    }
}
