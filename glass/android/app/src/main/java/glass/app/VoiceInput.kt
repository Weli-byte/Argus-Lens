package glass.app

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread

/** Aday (a): Android SpeechRecognizer, Türkçe. Ses uygulamaya hiç gelmez; yalnızca metin döner. */
class PhoneStt(private val context: Context) {
    private var recognizer: SpeechRecognizer? = null

    val available: Boolean get() = SpeechRecognizer.isRecognitionAvailable(context)

    fun listen(onResult: (String?, String?) -> Unit) {
        if (!available) return onResult(null, "Bu telefonda konuşma tanıma yok.")
        recognizer?.destroy()
        val r = SpeechRecognizer.createSpeechRecognizer(context)
        recognizer = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle) {
                val text = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                onResult(text, if (text.isNullOrBlank()) "Konuşma anlaşılamadı." else null)
            }
            override fun onError(error: Int) = onResult(null, errorText(error))
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "tr-TR")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        })
    }

    fun stop() { recognizer?.stopListening() }
    fun release() { recognizer?.destroy(); recognizer = null }

    private fun errorText(code: Int) = when (code) {
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "İnternet bağlantısı yok."
        SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Konuşma anlaşılamadı."
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Mikrofon izni verilmedi."
        else -> "Konuşma tanıma şu an çalışmıyor."
    }
}

/**
 * Aday (b) için kısa kayıt: 16 kHz mono PCM, YALNIZCA bellekte (ByteArrayOutputStream). En fazla 15 sn.
 * Dosyaya yazan kod yolu yoktur; `stop()` WAV baytlarını döner ve tampon bırakılır.
 */
class MemoryRecorder {
    private val rate = 16_000
    @Volatile private var running = false
    private var worker: Thread? = null
    private var pcm = ByteArrayOutputStream()

    val recording: Boolean get() = running

    @SuppressLint("MissingPermission") // izin, çağıran tarafından kontrol edilir
    fun start(): Boolean {
        if (running) return true
        val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = try {
            AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, min * 2)
        } catch (e: Exception) {
            return false
        }
        if (rec.state != AudioRecord.STATE_INITIALIZED) { rec.release(); return false }
        pcm = ByteArrayOutputStream()
        running = true
        rec.startRecording()
        worker = thread(name = "glass-mic") {
            val buf = ByteArray(min)
            val maxBytes = rate * 2 * 15
            try {
                while (running && pcm.size() < maxBytes) {
                    val n = rec.read(buf, 0, buf.size)
                    if (n > 0) pcm.write(buf, 0, n)
                }
            } finally {
                rec.stop(); rec.release()
                running = false
            }
        }
        return true
    }

    /** Kaydı bitirir; WAV baytları (bellekte) ya da boşsa null. */
    fun stop(): ByteArray? {
        running = false
        worker?.join(1_000)
        val data = pcm.toByteArray()
        pcm = ByteArrayOutputStream()
        return if (data.isEmpty()) null else wav(data)
    }

    private fun wav(pcm: ByteArray): ByteArray {
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + pcm.size); put("WAVE".toByteArray())
            put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(1); putInt(rate); putInt(rate * 2); putShort(2); putShort(16)
            put("data".toByteArray()); putInt(pcm.size)
        }.array()
        return header + pcm
    }
}
