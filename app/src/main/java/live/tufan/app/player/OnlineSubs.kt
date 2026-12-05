package live.tufan.app.player

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import live.tufan.app.BuildConfig
import live.tufan.app.data.Meta
import live.tufan.app.data.Store
import live.tufan.app.net.Http
import live.tufan.app.net.HttpException
import live.tufan.app.net.Urls
import live.tufan.app.util.Names
import org.json.JSONObject
import java.io.File
import java.util.Locale

/** Subtitle search and download from OpenSubtitles.com. */
object OnlineSubs {
    private const val API = "https://api.opensubtitles.com/api/v1"

    data class Result(
        val fileId: Long,
        val lang: String,
        val release: String,
        val downloads: Int,
        val hearingImpaired: Boolean,
    ) {
        val langName: String get() = langName(lang)
        val display: String
            get() = buildString {
                append(langName)
                if (hearingImpaired) append(" (SDH)")
                append(" · ")
                append(release.ifBlank { "subtitle" }.take(48))
            }
    }

    fun langName(code: String): String = when (code.lowercase()) {
        "bn" -> "Bangla"
        "en" -> "English"
        "pt-br" -> "Portuguese (BR)"
        else -> Locale(code.substringBefore('-')).getDisplayLanguage(Locale.ENGLISH).ifBlank { code }
    }

    private fun headers() = mapOf(
        "Api-Key" to BuildConfig.OS_KEY,
        "User-Agent" to "Tufan v${BuildConfig.VERSION_NAME}",
        "Accept" to "application/json",
    )

    /** Searches by IMDb id when the title can be matched (most precise), otherwise by name. */
    suspend fun search(title: String, year: String?, series: Boolean, season: Int?, episode: Int?): List<Result> {
        val clean = Names.cleanTitle(title)
        val imdb = Meta.imdbId(clean, year)?.removePrefix("tt")?.trimStart('0')
        val byId = if (imdb != null) query(buildParams(clean, year, imdb, series, season, episode)) else emptyList()
        if (byId.isNotEmpty()) return byId
        return query(buildParams(clean, year, null, series, season, episode))
    }

    private fun buildParams(title: String, year: String?, imdb: String?, series: Boolean, season: Int?, episode: Int?): Map<String, String> {
        // OpenSubtitles asks for lowercase, alphabetically sorted parameters
        val p = sortedMapOf<String, String>()
        p["languages"] = "bn,en"
        if (series && season != null && episode != null) {
            if (imdb != null) p["parent_imdb_id"] = imdb else p["query"] = title.lowercase()
            p["season_number"] = season.toString()
            p["episode_number"] = episode.toString()
        } else {
            if (imdb != null) p["imdb_id"] = imdb else {
                p["query"] = title.lowercase()
                if (year != null) p["year"] = year
            }
        }
        return p
    }

    private suspend fun query(params: Map<String, String>): List<Result> {
        val url = "$API/subtitles?" + params.entries.joinToString("&") { it.key + "=" + Urls.encode(it.value) }
        val data = Http.json(url, headers()).optJSONArray("data") ?: return emptyList()
        val out = ArrayList<Result>()
        for (i in 0 until data.length()) {
            val a = data.optJSONObject(i)?.optJSONObject("attributes") ?: continue
            val file = a.optJSONArray("files")?.optJSONObject(0) ?: continue
            out += Result(
                fileId = file.optLong("file_id"),
                lang = a.optString("language"),
                release = a.optString("release").ifBlank { file.optString("file_name") },
                downloads = a.optInt("download_count"),
                hearingImpaired = a.optBoolean("hearing_impaired"),
            )
        }
        // English first, then Bangla, then the rest; most downloaded (usually best synced) first
        val order = listOf("en", "bn")
        return out.filter { it.fileId > 0 }
            .sortedWith(compareBy<Result>({ order.indexOf(it.lang).let { i -> if (i < 0) 9 else i } }, { -it.downloads }))
            .take(40)
    }

    /** Downloads a subtitle into the app's cache and returns the file. */
    suspend fun download(ctx: Context, r: Result): File {
        val body = JSONObject().put("file_id", r.fileId).put("sub_format", "srt").toString()
        val resp = try {
            JSONObject(Http.postJson("$API/download", body, headers()))
        } catch (e: HttpException) {
            throw IllegalStateException(
                when (e.code) {
                    406 -> "Today's subtitle download limit is used up. Try again tomorrow."
                    401, 403 -> "The subtitle service refused the request."
                    429 -> "Too many requests, try again in a moment."
                    else -> "Couldn't download the subtitle (${e.code})."
                }
            )
        }
        val link = resp.optString("link")
        if (link.isBlank()) throw IllegalStateException(resp.optString("message").ifBlank { "Couldn't download the subtitle." })
        val text = Http.get(link)
        return withContext(Dispatchers.IO) {
            val dir = File(ctx.cacheDir, "subs").apply { mkdirs() }
            File(dir, "os_${r.fileId}.srt").apply { writeText(text) }
        }
    }

    /** A copy of [src] with every timestamp moved by [offsetMs] (positive = later). */
    suspend fun shifted(src: File, offsetMs: Long): File = withContext(Dispatchers.IO) {
        if (offsetMs == 0L) return@withContext src
        val re = Regex("""(\d{1,2}):(\d{2}):(\d{2})[,.](\d{3})""")
        val out = re.replace(src.readText()) { m ->
            val (h, mi, s, ms) = m.destructured
            val t = (h.toLong() * 3600_000 + mi.toLong() * 60_000 + s.toLong() * 1000 + ms.toLong() + offsetMs).coerceAtLeast(0)
            String.format(Locale.US, "%02d:%02d:%02d,%03d", t / 3600_000, (t / 60_000) % 60, (t / 1000) % 60, t % 1000)
        }
        val tag = if (offsetMs > 0) "p$offsetMs" else "m${-offsetMs}"
        File(src.parentFile, src.nameWithoutExtension.substringBefore("_t") + "_t$tag.srt").apply { writeText(out) }
    }

    // ---- remembered per title (so it loads by itself next time)

    data class Saved(val file: File, val offsetMs: Long, val lang: String)

    fun save(key: String, file: File, offsetMs: Long, lang: String) {
        Store.metaCache().edit().putString("sub:$key", "${file.absolutePath}|$offsetMs|$lang").apply()
    }

    fun saved(key: String): Saved? {
        val v = Store.metaCache().getString("sub:$key", null) ?: return null
        val parts = v.split('|')
        val f = File(parts[0])
        if (!f.exists()) return null
        return Saved(f, parts.getOrNull(1)?.toLongOrNull() ?: 0L, parts.getOrNull(2) ?: "")
    }
}
