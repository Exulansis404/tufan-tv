package live.tufan.app.sources

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import live.tufan.app.model.Episode
import live.tufan.app.model.Playable
import live.tufan.app.model.Season
import live.tufan.app.net.Http
import live.tufan.app.net.Urls
import live.tufan.app.util.Names
import org.json.JSONObject
import org.jsoup.Jsoup

/** One entry of a web directory listing. */
data class DirEntry(
    val name: String,
    val url: String,
    val isDir: Boolean,
    val size: Long? = null,
    val modified: String? = null,
)

/**
 * Reads directory listings from h5ai (DhakaFlix, Discovery CDN, Relax index...) and plain
 * nginx/Apache autoindex pages. Used both by the file browser and to expand folders into
 * playable episodes.
 */
object DirIndex {
    private val cache = object : LinkedHashMap<String, Pair<Long, List<DirEntry>>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, List<DirEntry>>>?) = size > 120
    }

    fun clearCache() = synchronized(cache) { cache.clear() }

    suspend fun list(url: String, useCache: Boolean = true): List<DirEntry> {
        val key = Urls.safe(url)
        if (useCache) synchronized(cache) { cache[key] }?.let { (t, v) ->
            if (System.currentTimeMillis() - t < 10 * 60_000) return v
        }
        val html = Http.get(url)
        val entries = withContext(Dispatchers.Default) { parse(html, url) }
        synchronized(cache) { cache[key] = System.currentTimeMillis() to entries }
        return entries
    }

    fun parse(html: String, baseUrl: String): List<DirEntry> {
        val doc = Jsoup.parse(html, Urls.safe(baseUrl))
        val out = LinkedHashMap<String, DirEntry>()
        val base = Urls.safe(baseUrl)
        // h5ai fallback table
        val rows = doc.select("#fallback tr, table tr")
        if (rows.isNotEmpty()) {
            for (tr in rows) {
                val a = tr.selectFirst("td a[href]") ?: continue
                addEntry(out, a.attr("href"), a.text(), base, tr.selectFirst("td.fb-s")?.text(), tr.selectFirst("td.fb-d")?.text(), tr.selectFirst("img[alt]")?.attr("alt"))
            }
        }
        if (out.isEmpty()) {
            for (a in doc.select("a[href]")) addEntry(out, a.attr("href"), a.text(), base, null, null, null)
        }
        return out.values.sortedWith(compareBy({ !it.isDir }, { it.name.lowercase() }))
    }

    private fun addEntry(out: MutableMap<String, DirEntry>, hrefRaw: String, text: String, base: String, sizeTxt: String?, date: String?, iconAlt: String?) {
        val href = hrefRaw.trim()
        if (href.isBlank() || href.startsWith("?") || href.startsWith("#") || href.startsWith("javascript")) return
        if (href == ".." || href == "../" || text.trim().equals("Parent Directory", true)) return
        val abs = Urls.resolve(base, href)
        if (!abs.startsWith("http")) return
        // stay below the listed folder
        val baseNoQ = Urls.decode(base.substringBefore('?'))
        val absDec = Urls.decode(abs)
        if (!absDec.startsWith(baseNoQ) || absDec.trimEnd('/') == baseNoQ.trimEnd('/')) return
        if (abs.contains("/_h5ai/")) return
        val isDir = abs.endsWith("/") || iconAlt == "folder"
        val name = Urls.name(abs).ifBlank { text.trim() }
        if (name.isBlank()) return
        out.putIfAbsent(abs, DirEntry(name, abs, isDir, parseSize(sizeTxt), date?.trim()?.ifBlank { null }))
    }

    private fun parseSize(s: String?): Long? {
        if (s.isNullOrBlank()) return null
        val m = Regex("""([\d.]+)\s*(KB|MB|GB|B)""", RegexOption.IGNORE_CASE).find(s) ?: return null
        val v = m.groupValues[1].toDoubleOrNull() ?: return null
        return when (m.groupValues[2].uppercase()) {
            "KB" -> (v * 1024).toLong(); "MB" -> (v * 1024 * 1024).toLong(); "GB" -> (v * 1024 * 1024 * 1024).toLong(); else -> v.toLong()
        }
    }

    /** h5ai's JSON search (DhakaFlix servers have it enabled). Returns absolute URLs. */
    suspend fun h5aiSearch(rootUrl: String, query: String): List<DirEntry> {
        val origin = Urls.origin(rootUrl)
        val path = Urls.safe(rootUrl).removePrefix(origin).ifBlank { "/" }
        val body = Http.postForm(
            Urls.safe(rootUrl),
            mapOf("action" to "get", "search[href]" to path, "search[pattern]" to query, "search[ignorecase]" to "true"),
        )
        val arr = JSONObject(body).optJSONArray("search") ?: return emptyList()
        val out = mutableListOf<DirEntry>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val href = o.optString("href").replace("\\/", "/")
            if (href.isBlank()) continue
            val url = origin + href
            val isDir = href.endsWith("/")
            out += DirEntry(Urls.name(url), url, isDir, o.optLong("size").takeIf { it > 0 })
        }
        return out
    }

    /** Subtitles sitting next to a video file. */
    suspend fun siblingSubtitles(videoUrl: String): List<String> = runCatching {
        val folder = Urls.parent(videoUrl)
        list(folder).filter { !it.isDir && Names.isSubtitle(it.name) }.map { it.url }
    }.getOrDefault(emptyList())

    /**
     * Expands a folder into seasons of playable episodes (looks two levels deep for
     * "Season N" folders).
     */
    suspend fun seasonsFrom(folderUrl: String, show: String, sourceId: String?): List<Season> = coroutineScope {
        val top = list(folderUrl)
        val vids = top.filter { !it.isDir && Names.isVideo(it.name) }
        val subs = top.filter { it.isDir }
        val seasons = mutableListOf<Season>()
        if (vids.isNotEmpty()) seasons += Season(guessSeasonName(folderUrl, 1), episodes(vids, show, top, sourceId))
        val nested = subs.take(40).map { d ->
            async {
                runCatching {
                    val inner = list(d.url)
                    val v = inner.filter { !it.isDir && Names.isVideo(it.name) }
                    if (v.isEmpty()) null else Season(d.name, episodes(v, show, inner, sourceId))
                }.getOrNull()
            }
        }.awaitAll().filterNotNull()
        seasons += nested
        seasons.sortedWith(compareBy({ Names.seasonNumber(it.name) ?: 999 }, { it.name }))
    }

    private fun guessSeasonName(url: String, n: Int): String {
        val nm = Urls.name(url)
        return if (Names.seasonNumber(nm) != null) nm else "Season $n"
    }

    fun episodes(videos: List<DirEntry>, show: String, siblings: List<DirEntry>, sourceId: String?): List<Episode> {
        val subs = siblings.filter { !it.isDir && Names.isSubtitle(it.name) }
        return videos.mapIndexed { i, v ->
            val num = Names.episodeNumber(v.name) ?: (i + 1)
            val base = v.name.substringBeforeLast('.')
            val mySubs = subs.filter { it.name.startsWith(base.take(12)) }.map { it.url }
                .ifEmpty { if (videos.size == 1) subs.map { it.url } else emptyList() }
            Episode(
                title = "Episode $num",
                playable = Playable("$show · E$num", v.url, subtitles = mySubs, label = Names.humanSize(v.size), sourceId = sourceId),
                number = num,
            )
        }.sortedBy { it.number ?: 0 }
    }
}
