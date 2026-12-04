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

    /** Returns the update if there is one (also published through [available]). */
    suspend fun check(force: Boolean = false): UpdateInfo? {
        if (checkedThisRun && !force) return available.value
        checkedThisRun = true
        return try {
            val o = JSONObject(Http.get(LATEST, mapOf("Accept" to "application/vnd.github+json")))
            val tag = o.optString("tag_name")                      // v1.0.<build>
            val code = tag.substringAfterLast('.').toIntOrNull() ?: return null
            if (code <= BuildConfig.VERSION_CODE) { available.value = null; return null }
            val assets = o.optJSONArray("assets") ?: return null
            val names = (0 until assets.length()).mapNotNull { assets.optJSONObject(it) }
            val abi = Build.SUPPORTED_ABIS.firstOrNull() ?: ""
            val pick = when {
                abi.startsWith("arm64") -> names.firstOrNull { it.optString("name").contains("arm64") }
                abi.startsWith("armeabi") -> names.firstOrNull { it.optString("name").contains("32bit") }
                else -> null
            } ?: names.firstOrNull { it.optString("name").contains("universal") } ?: names.firstOrNull()
            pick ?: return null
            val info = UpdateInfo(
                versionCode = code,
                versionName = tag.removePrefix("v"),
                notes = o.optString("body").lines().filter { it.isNotBlank() }.take(8).joinToString("\n"),
                apkUrl = pick.optString("browser_download_url"),
                sizeBytes = pick.optLong("size"),
            )
            available.value = info
            info
        } catch (e: Exception) {
            null
        }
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
