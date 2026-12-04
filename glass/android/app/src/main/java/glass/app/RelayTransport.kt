package glass.app

import android.os.Handler
import android.os.Looper
import glass.core.Msg
import glass.core.Protocol
import glass.core.Transport
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit

/**
 * Web simülasyonuna WebSocket aktarımı: `ws://HOST:PORT/ws?room=KOD&role=phone`.
 * Gelen mesajlar ana iş parçacığına taşınır; çekirdek tek iş parçacığında çalışır.
 */
class RelayTransport(
    private val onState: (Boolean) -> Unit,
    private val onDisconnected: () -> Unit,
) : Transport {
    private val client = OkHttpClient.Builder()
        .pingInterval(15, TimeUnit.SECONDS)
        .build()
    private val main = Handler(Looper.getMainLooper())
    private var ws: WebSocket? = null
    private var listener: (Msg) -> Unit = {}

    override var connected: Boolean = false
        private set

    override fun setListener(listener: (Msg) -> Unit) { this.listener = listener }

    override fun send(msg: Msg) {
        ws?.send(Protocol.encode(msg))
    }

    fun connect(baseUrl: String, room: String) {
        close()
        val url = baseUrl.trimEnd('/') + "/ws?room=" + room.trim() + "&role=phone"
        val request = try {
            Request.Builder().url(url).build()
        } catch (e: IllegalArgumentException) {
            onState(false)
            return
        }
        ws = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                main.post { setConnected(true) }
            }
            override fun onMessage(webSocket: WebSocket, text: String) {
                val msg = Protocol.decode(text) ?: return
                main.post { listener(msg) }
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                main.post { lost() }
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                main.post { lost() }
            }
        })
    }

    fun close() {
        ws?.close(1000, null)
        ws = null
        if (connected) lost()
    }

    private fun setConnected(v: Boolean) { connected = v; onState(v) }

    private fun lost() {
        val was = connected
        setConnected(false)
        if (was) onDisconnected()
    }
}
