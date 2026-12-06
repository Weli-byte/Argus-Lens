package glass.app

import glass.core.HttpPort
import glass.core.HttpRequest
import glass.core.HttpResponse
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/** Çekirdeğin `HttpPort`'u için OkHttp. İstek/yanıt gövdeleri ve başlıklar günlüğe yazılmaz. */
class OkHttpPort : HttpPort {
    private val base = OkHttpClient.Builder().connectTimeout(5, TimeUnit.SECONDS).build()

    override fun post(request: HttpRequest, timeoutMs: Long): HttpResponse {
        val client = base.newBuilder().callTimeout(timeoutMs, TimeUnit.MILLISECONDS).build()
        val b = Request.Builder().url(request.url)
            .post(request.body.toRequestBody("application/json; charset=utf-8".toMediaType()))
        request.headers.forEach { (k, v) -> b.header(k, v) }
        client.newCall(b.build()).execute().use { r -> return HttpResponse(r.code, r.body?.string().orEmpty()) }
    }
}
