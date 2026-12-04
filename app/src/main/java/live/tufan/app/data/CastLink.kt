package live.tufan.app.data

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import live.tufan.app.model.MediaItem
import live.tufan.app.model.Playable
import live.tufan.app.net.Http
import live.tufan.app.player.PlayRequest
import live.tufan.app.player.PlayerActivity
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.ServerSocket
import java.net.Socket

data class CastDevice(val name: String, val host: String, val port: Int)

/**
 * "Play on TV": every running copy of Tufan announces itself on the home network
 * (mDNS service _tufan._tcp) and accepts play requests from other copies.
 */
object CastLink {
    private const val TYPE = "_tufan._tcp."
    val devices = mutableStateListOf<CastDevice>()
    /** When set, the next play request is sent to this device instead of playing here. */
    val target = mutableStateOf<CastDevice?>(null)
    val status = mutableStateOf<String?>(null)

    private var nsd: NsdManager? = null
    private var myName: String = ""
    private var discovering = false
    private lateinit var appCtx: Context
    private val main = Handler(Looper.getMainLooper())

    fun start(ctx: Context) {
        appCtx = ctx.applicationContext
        nsd = ctx.getSystemService(Context.NSD_SERVICE) as? NsdManager
        Thread {
            runCatching {
                val server = ServerSocket(0)
                register(server.localPort)
                while (true) {
                    val s = server.accept()
                    Thread { handle(s) }.start()
                }
            }
        }.apply { isDaemon = true }.start()
    }

    private fun register(port: Int) {
        val tv = live.tufan.app.ui.MainActivity.isTv(appCtx)
        myName = (if (tv) "TV · " else "Phone · ") + (Build.MODEL ?: "Android")
        val info = NsdServiceInfo().apply { serviceName = myName; serviceType = TYPE; setPort(port) }
        runCatching {
            nsd?.registerService(info, NsdManager.PROTOCOL_DNS_SD, object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(i: NsdServiceInfo) { myName = i.serviceName }
                override fun onRegistrationFailed(i: NsdServiceInfo, code: Int) {}
                override fun onServiceUnregistered(i: NsdServiceInfo) {}
                override fun onUnregistrationFailed(i: NsdServiceInfo, code: Int) {}
            })
        }
    }

    fun discover() {
        if (discovering) return
        discovering = true
        runCatching {
            nsd?.discoverServices(TYPE, NsdManager.PROTOCOL_DNS_SD, object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(t: String) {}
                override fun onDiscoveryStopped(t: String) { discovering = false }
                override fun onStartDiscoveryFailed(t: String, e: Int) { discovering = false }
                override fun onStopDiscoveryFailed(t: String, e: Int) {}
                override fun onServiceLost(i: NsdServiceInfo) {
                    main.post { devices.removeAll { it.name == i.serviceName } }
                }
                override fun onServiceFound(i: NsdServiceInfo) {
                    if (i.serviceName == myName) return
                    @Suppress("DEPRECATION")
                    runCatching {
                        nsd?.resolveService(i, object : NsdManager.ResolveListener {
                            override fun onResolveFailed(i: NsdServiceInfo, e: Int) {}
                            override fun onServiceResolved(r: NsdServiceInfo) {
                                val host = r.host?.hostAddress ?: return
                                main.post {
                                    devices.removeAll { it.name == r.serviceName }
                                    devices += CastDevice(r.serviceName, host, r.port)
                                }
                            }
                        })
                    }
                }
            })
        }
    }

    // ---------------------------------------------------------------- sending

    suspend fun sendVod(d: CastDevice, item: MediaItem?, queue: List<Playable>, index: Int, labels: List<String>?): Boolean {
        val o = JSONObject().apply {
            put("type", "vod"); item?.let { put("item", it.toJson()) }
            put("queue", JSONArray().also { a -> queue.forEach { a.put(it.toJson()) } })
            put("index", index); labels?.let { put("labels", JSONArray(it)) }
        }
        return send(d, o)
    }

    suspend fun sendChannel(d: CastDevice, channelKey: String): Boolean =
        send(d, JSONObject().put("type", "channel").put("key", channelKey))

    private suspend fun send(d: CastDevice, o: JSONObject): Boolean = try {
        status.value = "Sending to ${d.name}…"
        Http.postJson("http://${d.host}:${d.port}/play", o.toString())
        status.value = "Playing on ${d.name}"
        true
    } catch (e: Exception) {
        status.value = "Couldn't reach ${d.name}. Is Tufan open on it?"
        false
    }

    // ---------------------------------------------------------------- receiving

    private fun handle(s: Socket) {
        s.use { sock ->
            sock.soTimeout = 8000
            val reader = BufferedReader(InputStreamReader(sock.getInputStream(), Charsets.UTF_8))
            var len = 0
            while (true) {
                val line = reader.readLine() ?: break
                if (line.isEmpty()) break
                if (line.startsWith("Content-Length:", true)) len = line.substringAfter(':').trim().toIntOrNull() ?: 0
            }
            val buf = CharArray(len)
            var read = 0
            while (read < len) { val n = reader.read(buf, read, len - read); if (n < 0) break; read += n }
            val ok = runCatching { receive(JSONObject(String(buf, 0, read))) }.isSuccess
            val body = if (ok) "ok" else "bad request"
            sock.getOutputStream().write(
                "HTTP/1.1 ${if (ok) 200 else 400} OK\r\nContent-Type: text/plain\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body".toByteArray()
            )
        }
    }

    private fun receive(o: JSONObject) {
        when (o.getString("type")) {
            "vod" -> {
                val q = o.getJSONArray("queue").let { a -> (0 until a.length()).map { Playable.fromJson(a.getJSONObject(it)) } }
                val item = o.optJSONObject("item")?.let { MediaItem.fromJson(it) }
                val labels = o.optJSONArray("labels")?.let { a -> (0 until a.length()).map { a.getString(it) } }
                main.post { PlayerActivity.start(appCtx, PlayRequest(item, q, o.optInt("index"), labels), newTask = true) }
            }
            "channel" -> {
                val key = o.getString("key")
                Catalog.scope.launch {
                    val all = Catalog.channels()
                    val i = all.indexOfFirst { it.key == key }
                    if (i >= 0) withContext(Dispatchers.Main) {
                        PlayerActivity.start(appCtx, PlayRequest(null, emptyList(), channels = all, channelIndex = i), newTask = true)
                    }
                }
            }
            else -> throw IllegalArgumentException()
        }
    }
}
