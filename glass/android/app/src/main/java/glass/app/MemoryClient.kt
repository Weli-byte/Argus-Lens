package glass.app

import android.os.Handler
import android.os.Looper
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Kişisel bellek uç noktaları (`/glasses/me/...`). Jeton başlıkta; gövdeler günlüğe yazılmaz. Sonuç ana iş parçacığında. */
class MemoryClient {
    private val client = OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS).build()
    private val main = Handler(Looper.getMainLooper())

    fun call(baseUrl: String, token: String, method: String, path: String, json: String? = null, onResult: (Int, String?) -> Unit) {
        val url = baseUrl.trim().trimEnd('/') + path
        val body = json?.toRequestBody("application/json; charset=utf-8".toMediaType())
        val request = try {
            Request.Builder().url(url).header("X-Glass-Token", token).method(method, body).build()
        } catch (e: IllegalArgumentException) {
            main.post { onResult(0, null) }
            return
        }
        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { main.post { onResult(0, null) } }
            override fun onResponse(call: Call, response: Response) {
                val code = response.code
                val text = response.use { it.body?.string() }
                main.post { onResult(code, text) }
            }
        })
    }
}
