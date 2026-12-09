package glass.app

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.speech.tts.TextToSpeech
import glass.core.EarconMsg
import glass.core.EarconTone
import glass.core.Msg
import glass.core.SpeakMsg
import java.util.Locale
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.sin

/**
 * Gözlük sesi: Ray-Ban Display telefona Bluetooth kulaklık olarak bağlıdır; telefonda çalınan ses gözlük
 * hoparlöründen çıkar. Konuşma: TextToSpeech (Türkçe). Uzamsal kısa ses: stereo PCM, pan = sol/sağ kazanç.
 * Ses kaydedilmez; yalnızca üretilir.
 */
class GlassAudio(context: Context) {
    private var ttsReady = false
    private val tts = TextToSpeech(context.applicationContext) { status ->
        ttsReady = status == TextToSpeech.SUCCESS
    }.also { it.language = Locale.forLanguageTag("tr-TR") }

    fun play(msg: Msg) {
        when (msg) {
            is SpeakMsg -> if (ttsReady) tts.speak(msg.text, TextToSpeech.QUEUE_FLUSH, null, "glass")
            is EarconMsg -> thread(name = "glass-earcon") { earcon(msg) }
            else -> {}
        }
    }

    private fun earcon(m: EarconMsg) {
        val rate = 44_100
        val freq = when (m.tone) { EarconTone.DIKKAT -> 660.0; EarconTone.YAKLASAN -> 880.0; EarconTone.BILGI -> 520.0 }
        val pan = m.pan.coerceIn(-1.0, 1.0)
        val left = (1 - pan) / 2; val right = (1 + pan) / 2
        val vol = 0.15 + 0.35 * m.intensity.coerceIn(0.0, 1.0)
        val beep = (rate * 0.12).toInt(); val gap = (rate * 0.06).toInt()
        val pulses = m.pulses.coerceIn(1, 3)
        val pcm = ShortArray((beep + gap) * pulses * 2)
        for (p in 0 until pulses) for (i in 0 until beep) {
            val env = minOf(1.0, i / (rate * 0.01), (beep - i) / (rate * 0.03))
            val v = sin(2 * PI * freq * i / rate) * env * vol * Short.MAX_VALUE
            val idx = ((p * (beep + gap)) + i) * 2
            pcm[idx] = (v * left).toInt().toShort(); pcm[idx + 1] = (v * right).toInt().toShort()
        }
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
            .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(pcm.size * 2).build()
        track.write(pcm, 0, pcm.size)
        track.play()
        Thread.sleep((pcm.size / 2 * 1000L / rate) + 50)
        track.release()
    }

    fun release() = tts.shutdown()
}
