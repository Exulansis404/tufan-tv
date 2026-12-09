package live.tufan.app.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

class HttpException(val code: Int, msg: String) : Exception(msg)

/**
 * Shared network stack. The ISP-local servers often use self-signed or mismatched
 * certificates, so certificate checks are relaxed (these hosts are only reachable
 * inside the ISP network anyway).
 */
object Http {
    const val UA =
        "Mozilla/5.0 (Linux; Android 12; TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36"

    private val trustAll = object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
        override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
    }

    private fun base(): OkHttpClient.Builder {
        val ssl = SSLContext.getInstance("TLS")
        ssl.init(null, arrayOf<TrustManager>(trustAll), SecureRandom())
        return OkHttpClient.Builder()
            .sslSocketFactory(ssl.socketFactory, trustAll)
            .hostnameVerifier(HostnameVerifier { _, _ -> true })
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .connectionPool(ConnectionPool(16, 5, TimeUnit.MINUTES))
            .addInterceptor { chain ->
                val req = chain.request()
                val b = req.newBuilder()
                if (req.header("User-Agent") == null) b.header("User-Agent", UA)
                chain.proceed(b.build())
            }
    }

    val client: OkHttpClient = base()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    /** Short timeouts, used for reachability checks. */
    val quick: OkHttpClient = client.newBuilder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .build()

    /** For the video player: long read timeout, no overall limit. */
    val media: OkHttpClient = client.newBuilder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    val imageClient: OkHttpClient = client.newBuilder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    suspend fun get(
        url: String,
        headers: Map<String, String> = emptyMap(),
        c: OkHttpClient = client,
    ): String = withContext(Dispatchers.IO) {
        val rb = Request.Builder().url(Urls.safe(url))
        headers.forEach { (k, v) -> rb.header(k, v) }
        c.newCall(rb.build()).execute().use { r ->
            if (!r.isSuccessful) throw HttpException(r.code, "HTTP ${r.code} for $url")
            r.body?.string() ?: ""
        }
    }

    /** GET returning body and a response header value. */
    suspend fun getWithHeader(url: String, header: String): Pair<String, String?> =
        withContext(Dispatchers.IO) {
            client.newCall(Request.Builder().url(Urls.safe(url)).build()).execute().use { r ->
                if (!r.isSuccessful) throw HttpException(r.code, "HTTP ${r.code} for $url")
                (r.body?.string() ?: "") to r.header(header)
            }
        }

    suspend fun postForm(
        url: String,
        form: Map<String, String>,
        headers: Map<String, String> = emptyMap(),
    ): String = withContext(Dispatchers.IO) {
        val fb = FormBody.Builder()
        form.forEach { (k, v) -> fb.add(k, v) }
        val rb = Request.Builder().url(Urls.safe(url)).post(fb.build())
            .header("X-Requested-With", "XMLHttpRequest")
        headers.forEach { (k, v) -> rb.header(k, v) }
        client.newCall(rb.build()).execute().use { r ->
            if (!r.isSuccessful) throw HttpException(r.code, "HTTP ${r.code} for $url")
            r.body?.string() ?: ""
        }
    }

    suspend fun postJson(
        url: String,
        json: String,
        headers: Map<String, String> = emptyMap(),
    ): String = withContext(Dispatchers.IO) {
        val rb = Request.Builder().url(Urls.safe(url))
            .post(json.toRequestBody("application/json".toMediaType()))
        headers.forEach { (k, v) -> rb.header(k, v) }
        client.newCall(rb.build()).execute().use { r ->
            if (!r.isSuccessful) throw HttpException(r.code, "HTTP ${r.code} for $url")
            r.body?.string() ?: ""
        }
    }

    suspend fun json(url: String, headers: Map<String, String> = emptyMap()): JSONObject {
        val text = get(url, headers)
        return kotlinx.coroutines.withContext(Dispatchers.Default) { JSONObject(text) }
    }

    suspend fun jsonArray(url: String, headers: Map<String, String> = emptyMap()): JSONArray {
        val text = get(url, headers)
        return kotlinx.coroutines.withContext(Dispatchers.Default) { JSONArray(text) }
    }

    /** True if the host answers at all (any HTTP status) within a short timeout. */
    /** Very short limits so an unreachable server is detected within ~3 seconds. */
    private val probe: OkHttpClient by lazy {
        quick.newBuilder().connectTimeout(3, TimeUnit.SECONDS).readTimeout(4, TimeUnit.SECONDS)
            .callTimeout(4500, TimeUnit.MILLISECONDS).build()
    }

    suspend fun reachable(url: String): Boolean = withContext(Dispatchers.IO) {
        try {
            probe.newCall(Request.Builder().url(Urls.safe(url)).head().build()).execute()
                .use { true }
        } catch (e: Exception) {
            // no route / nothing listening: don't bother retrying with GET
            if (e is java.net.ConnectException || e is java.net.UnknownHostException ||
                e is java.net.NoRouteToHostException || e is java.net.SocketTimeoutException ||
                e is java.io.InterruptedIOException) return@withContext false
            try {
                probe.newCall(Request.Builder().url(Urls.safe(url)).build()).execute().use { true }
            } catch (e2: Exception) {
                false
            }
        }
    }
}
