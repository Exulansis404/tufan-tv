package live.tufan.app.sources

import live.tufan.app.model.Detail
import live.tufan.app.model.Episode
import live.tufan.app.model.Kind
import live.tufan.app.model.MediaItem
import live.tufan.app.model.Page
import live.tufan.app.model.Playable
import live.tufan.app.model.Season
import live.tufan.app.net.Http
import live.tufan.app.net.Urls
import live.tufan.app.util.Names
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/** Moviemazic (OVOO CMS): movies, series and live TV with tokenised HLS. */
class MovieMazicSource : Source("mazic", "Moviemazic") {
    private val base = "http://moviemazic.xyz"
    override val probeUrl = "$base/"

    internal fun cards(html: String, baseUrl: String = base): List<MediaItem> {
        val doc = Jsoup.parse(html, baseUrl)
        val out = LinkedHashMap<String, MediaItem>()
        for (a in doc.select("a[href*=/watch/]")) {
            val href = a.absUrl("href").substringBefore('?')
            if (href.isBlank() || out.containsKey(href)) continue
            val img = a.selectFirst("img") ?: continue
            val card = a.closest("div.product") ?: a.parent()
            val title = card?.selectFirst(".product-title a, h6 a")?.text()?.trim()
                ?: img.attr("alt").trim()
            if (title.isBlank()) continue
            val quality = card?.selectFirst(".m-quality")?.text()?.trim()
            val year = card?.select("a[href*=/year/]")?.firstOrNull()?.text()?.trim()
                ?: Names.year(href)
            out[href] = MediaItem(
                sourceId = id, ref = href, title = title,
                kind = if (href.endsWith("-tv.html")) Kind.SERIES else Kind.MOVIE,
                poster = img.absUrl("src").ifBlank { null }?.let(::biggerPoster),
                year = year?.takeIf { it.length == 4 && it != "1970" },
                quality = quality?.let { Names.quality(it) ?: it },
            )
        }
        return out.values.toList()
    }

    /** resizer.php thumbnails are tiny; ask for a larger version. */
    private fun biggerPoster(u: String): String =
        if (u.contains("resizer.php")) u.replace(Regex("width=\\d+"), "width=300").replace(Regex("height=\\d+"), "height=450")
        else u

    /** feedId: "movies" or "series" (newest first). */
    override suspend fun feed(feedId: String, page: Int): Page {
        val path = if (feedId == "series") "filter_tvseries" else "filter_movies"
        val body = Http.postForm(
            "$base/$path/$page",
            mapOf("action" to "fetch_data", "minimum_rating" to "0", "maximum_rating" to "10", "sort" to "desc", "page" to page.toString()),
        )
        val o = JSONObject(body)
        val list = cards(o.optString("movie_list"))
        val more = o.optString("pagination_link").contains("data-ci-pagination-page=\"${page + 1}\"")
        return Page(list, more)
    }

    override suspend fun search(query: String): List<MediaItem> {
        // The JSON autocomplete is fast and has posters.
        val arr = JSONArray(Http.get("$base/home/autocompleteajax?term=${Urls.encode(query)}"))
        val out = mutableListOf<MediaItem>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val url = o.optString("url")
            val isTv = o.optString("type").contains("TV", true) || url.endsWith("-tv.html")
            out += MediaItem(
                sourceId = id, ref = url, title = o.optString("title"),
                kind = if (isTv) Kind.SERIES else Kind.MOVIE,
                poster = o.optString("image").ifBlank { null },
                year = Names.year(url.substringAfterLast('/')),
            )
        }
        if (out.size < 5) {
            runCatching { cards(Http.get("$base/search?q=${Urls.encode(query)}")) }.getOrNull()?.let { more ->
                val seen = out.map { it.ref }.toSet()
                out += more.filter { it.ref !in seen }
            }
        }
        return out
    }

    internal fun mountSource(html: String): Pair<String, Boolean>? {
        val m = Regex("""OvooVideojs\.mount\((\{.*?\})\);""", RegexOption.DOT_MATCHES_ALL).find(html) ?: return null
        return try {
            val o = JSONObject(m.groupValues[1])
            o.optString("source").takeIf { it.isNotBlank() }?.let { it to o.optBoolean("live") }
        } catch (e: Exception) {
            Regex(""""source":"([^"]+)"""").find(m.groupValues[1])?.groupValues?.get(1)?.replace("\\/", "/")?.let { it to false }
        }
    }

    private fun description(doc: Document): String? {
        val sel = listOf("meta[property=og:description]", "meta[name=description]")
        for (s in sel) doc.selectFirst(s)?.attr("content")?.trim()?.takeIf { it.length > 30 }?.let { return it }
        return null
    }

    override suspend fun detail(item: MediaItem): Detail {
        val html = Http.get(item.ref)
        val doc = Jsoup.parse(html, item.ref)
        val poster = doc.selectFirst("video#play")?.attr("poster")?.ifBlank { null } ?: item.poster
        val title = doc.selectFirst("meta[property=og:title]")?.attr("content")
            ?.substringBefore(" - Moviemazic")?.substringBefore(" | ")?.trim()?.ifBlank { null }
            ?: item.title
        val genres = doc.select("a[href*=/genre/]").map { it.text().trim() }.filter { it.isNotBlank() }.distinct().take(4)
        val base = item.copy(title = item.title.ifBlank { title }, backdrop = poster ?: item.backdrop, poster = item.poster ?: poster)
        val desc = description(doc)
        if (item.kind == Kind.SERIES || item.ref.endsWith("-tv.html")) {
            val seasons = parseSeasons(doc, item.title)
            return Detail(base.copy(kind = Kind.SERIES), desc, genres, seasons = seasons)
        }
        val src = mountSource(html)
        val versions = if (src != null) listOf(Playable(item.title, src.first, sourceId = id)) else emptyList()
        return Detail(base, desc, genres, versions = versions)
    }

    private fun parseSeasons(doc: Document, show: String): List<Season> {
        val seasons = mutableListOf<Season>()
        val headers = doc.select("div.font-secondary").filter { it.text().trim().startsWith("Season", true) }
        for (h in headers) {
            val name = h.text().trim()
            val section = h.closest("div.home-section") ?: continue
            var container: Element? = section.nextElementSibling()
            val eps = mutableListOf<Episode>()
            var guard = 0
            while (container != null && guard < 3 && eps.isEmpty()) {
                container.select("a[href*=key=]").forEach { a ->
                    val href = a.absUrl("href")
                    if (eps.none { it.playable.resolveRef == href } && a.selectFirst("img") != null) {
                        val t = a.selectFirst("img")?.attr("alt")?.trim().orEmpty()
                        val num = Regex("""^(\d+)""").find(t)?.groupValues?.get(1)?.toIntOrNull() ?: (eps.size + 1)
                        eps += Episode(
                            title = t.ifBlank { "Episode $num" },
                            playable = Playable("$show · ${name.replace("Season ", "S")}E$num", "", resolveRef = href, sourceId = id),
                            thumb = a.selectFirst("img")?.absUrl("src"),
                            number = num,
                        )
                    }
                }
                container = container.nextElementSibling(); guard++
            }
            if (eps.isNotEmpty()) seasons += Season(name, eps.sortedBy { it.number ?: 0 })
        }
        return seasons.sortedBy { Names.seasonNumber(it.name) ?: 0 }
    }

    override suspend fun resolve(p: Playable): Playable {
        val ref = p.resolveRef ?: return p
        val html = Http.get(ref)
        val src = mountSource(html) ?: throw IllegalStateException("No stream on page")
        return p.copy(url = src.first, live = src.second || p.live, resolveRef = null)
    }

    override suspend fun channels(): List<MediaItem> {
        val doc = Jsoup.parse(Http.get("$base/live-tv.html"), base)
        val groups = HashMap<String, String>()
        // category pages give each channel's group
        val cats = listOf("sports", "bangla", "indian", "entertainment", "movies", "general")
        for (c in cats) {
            runCatching {
                val d = Jsoup.parse(Http.get("$base/live-tv/category/$c.html"), base)
                d.select("a[href*=/live-tv/]").forEach { a ->
                    val u = a.absUrl("href")
                    if (!u.contains("/category/") && !groups.containsKey(u)) groups[u] = c
                }
            }
        }
        val out = LinkedHashMap<String, MediaItem>()
        for (a in doc.select("a[href*=/live-tv/]")) {
            val u = a.absUrl("href")
            if (u.contains("/category/") || out.containsKey(u) || !u.endsWith(".html")) continue
            val img = a.selectFirst("img") ?: continue
            val name = img.attr("alt").trim()
            if (name.isBlank()) continue
            out[u] = MediaItem(
                sourceId = id, ref = u, title = name, kind = Kind.CHANNEL,
                poster = img.absUrl("src").ifBlank { null },
                group = ChannelGroups.normalize(groups[u], name),
            )
        }
        return out.values.toList()
    }

    override fun playableFor(item: MediaItem): Playable =
        if (item.kind == Kind.CHANNEL) Playable(item.title, "", live = true, resolveRef = item.ref, sourceId = id)
        else super.playableFor(item)
}
