package live.tufan.app.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import live.tufan.app.BuildConfig
import live.tufan.app.net.Http
import okhttp3.Request
import org.json.JSONObject
import java.io.File

data class UpdateInfo(val versionCode: Int, val versionName: String, val notes: String, val apkUrl: String, val sizeBytes: Long)

/** Checks GitHub Releases for a newer build and installs it. */
object Updater {
    private const val LATEST = "https://api.github.com/repos/Exulansis404/tufan-tv/releases/latest"

    val available = mutableStateOf<UpdateInfo?>(null)
    val progress = mutableStateOf<Float?>(null)   // null = not downloading
    val status = mutableStateOf<String?>(null)
    private var checkedThisRun = false

    private const val VERSION_FILE = "https://github.com/Exulansis404/tufan-tv/releases/latest/download/version.json"

    /** Set when the last check failed (network, GitHub unreachable...). */
    val lastError = mutableStateOf<String?>(null)

    /**
     * Returns the update if there is one (also published through [available]).
     * Uses a small version.json on GitHub's download servers (no API rate limit);
     * falls back to the REST API.
     */
    suspend fun check(force: Boolean = false): UpdateInfo? {
        if (checkedThisRun && !force) return available.value
        checkedThisRun = true
        lastError.value = null
        val info = try {
            fromVersionFile()
        } catch (e: Exception) {
            try { fromApi() } catch (e2: Exception) {
                lastError.value = "Couldn't reach GitHub (${e.message ?: e2.message ?: "network error"})"
                return null
            }
        }
        available.value = info?.takeIf { it.versionCode > BuildConfig.VERSION_CODE }
        return available.value
    }

    private fun abiKey(): String {
        val abi = Build.SUPPORTED_ABIS.firstOrNull() ?: ""
        return when {
            abi.startsWith("arm64") -> "arm64"
            abi.startsWith("armeabi") -> "tv32"
            else -> "universal"
        }
    }

    private suspend fun fromVersionFile(): UpdateInfo {
        val o = JSONObject(Http.get(VERSION_FILE))
        val key = abiKey()
        val url = o.optString(key).ifBlank { o.optString("universal") }
        return UpdateInfo(o.getInt("code"), o.optString("name"), o.optString("notes"), url, 0L)
    }

    private suspend fun fromApi(): UpdateInfo? {
        val o = JSONObject(Http.get(LATEST, mapOf("Accept" to "application/vnd.github+json")))
        val tag = o.optString("tag_name")
        val code = tag.substringAfterLast('.').toIntOrNull() ?: return null
        val assets = o.optJSONArray("assets") ?: return null
        val list = (0 until assets.length()).mapNotNull { assets.optJSONObject(it) }
        val want = when (abiKey()) { "arm64" -> "arm64"; "tv32" -> "32bit"; else -> "universal" }
        val pick = list.firstOrNull { it.optString("name").contains(want) }
            ?: list.firstOrNull { it.optString("name").contains("universal") } ?: return null
        return UpdateInfo(code, tag.removePrefix("v"), o.optString("body").lines().filter { it.isNotBlank() }.take(6).joinToString("\n"),
            pick.optString("browser_download_url"), pick.optLong("size"))
    }

    suspend fun downloadAndInstall(ctx: Context, info: UpdateInfo) {
        if (progress.value != null) return
        if (Build.VERSION.SDK_INT >= 26 && !ctx.packageManager.canRequestPackageInstalls()) {
            status.value = "Allow Tufan to install apps, then press Update again."
            ctx.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return
        }
        progress.value = 0f
        status.value = "Downloading ${info.versionName}…"
        try {
            val file = withContext(Dispatchers.IO) {
                val dir = File(ctx.cacheDir, "updates").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
                val out = File(dir, "Tufan-${info.versionName}.apk")
                Http.media.newCall(Request.Builder().url(info.apkUrl).build()).execute().use { r ->
                    if (!r.isSuccessful) throw IllegalStateException("HTTP ${r.code}")
                    val body = r.body ?: throw IllegalStateException("Empty download")
                    val total = body.contentLength().takeIf { it > 0 } ?: info.sizeBytes
                    body.byteStream().use { input ->
                        out.outputStream().use { o ->
                            val buf = ByteArray(64 * 1024)
                            var read = 0L
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                o.write(buf, 0, n)
                                read += n
                                if (total > 0) progress.value = (read.toFloat() / total).coerceIn(0f, 1f)
                            }
                        }
                    }
                }
                out
            }
            status.value = "Installing…"
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", file)
            ctx.startActivity(
                Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            status.value = null
        } catch (e: Exception) {
            status.value = "Download failed: ${e.message ?: "network error"}"
        } finally {
            progress.value = null
        }
    }
}
