package glass.app

import android.os.Handler
import android.os.Looper
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Argus Lens `/glasses/describe` istemcisi. Zaman aşımı 6 sn (SPEC S1).
 * Sonuç ana iş parçacığında döner: başarılıysa JSON gövdesi, değilse null (çağıran "Görü alınamadı" gösterir).
 * Kare gövdesi istekten sonra hiçbir yerde tutulmaz.
 */
class LensClient {
    private val client = OkHttpClient.Builder()
        .callTimeout(6, TimeUnit.SECONDS)
        .build()
    private val sttClient = client.newBuilder().callTimeout(15, TimeUnit.SECONDS).build()
    private val main = Handler(Looper.getMainLooper())

    /** Sunucuda Whisper: WAV baytları -> JSON {"text": ...}; hata ise null. Ses istekten sonra tutulmaz. */
    fun transcribe(baseUrl: String, wav: ByteArray, token: String? = null, onResult: (String?) -> Unit) {
        val url = baseUrl.trim().trimEnd('/') + "/glasses/transcribe"
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("audio", "soru.wav", wav.toRequestBody("audio/wav".toMediaType()))
            .build()
        val request = try {
            Request.Builder().url(url).post(body).apply { token?.let { header("X-Glass-Token", it) } }.build()
        } catch (e: IllegalArgumentException) {
            main.post { onResult(null) }
            return
        }
        sttClient.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { main.post { onResult(null) } }
            override fun onResponse(call: Call, response: Response) {
                val text = response.use { if (it.isSuccessful) it.body?.string() else null }
                main.post { onResult(text) }
            }
        })
    }

    fun describe(baseUrl: String, jpeg: ByteArray, onResult: (String?) -> Unit) {
        val url = baseUrl.trim().trimEnd('/') + "/glasses/describe"
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("image", "kare.jpg", jpeg.toRequestBody("image/jpeg".toMediaType()))
            .build()
        val request = try {
            Request.Builder().url(url).post(body).build()
        } catch (e: IllegalArgumentException) {
            main.post { onResult(null) }
            return
        }
        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                main.post { onResult(null) }
            }

            override fun onResponse(call: Call, response: Response) {
                val text = response.use { if (it.isSuccessful) it.body?.string() else null }
                main.post { onResult(text) }
            }
        })
    }
}
