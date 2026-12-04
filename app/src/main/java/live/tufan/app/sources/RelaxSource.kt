package live.tufan.app.sources

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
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

/** Relax Time — WordPress (Vodi/MasVideos) with a REST API; video is a <video src> on each page. */
class RelaxSource : Source("relax", "Relax Time") {
    private val base = "http://10.100.100.10"
    private val rest = "$base/index.php/wp-json/wp/v2"
    override val probeUrl = "$rest/types"

    private fun imageOf(o: JSONObject): String? {
        val f = o.optJSONObject("featured_image_urls") ?: return null
        for (k in listOf("masvideos_movie_medium", "medium_large", "medium", "full")) {
            f.optJSONArray(k)?.optString(0)?.takeIf { it.startsWith("http") }?.let { return it }
        }
        return null
    }

    private fun toItem(o: JSONObject, kind: Kind): MediaItem = MediaItem(
        sourceId = id,
        ref = o.optString("link"),
        title = Names.stripHtml(o.optJSONObject("title")?.optString("rendered")) ?: "Untitled",
        kind = kind,
        poster = imageOf(o),
        backdrop = o.optJSONObject("featured_image_urls")?.optJSONArray("full")?.optString(0),
    )

    private fun parse(body: String, kind: Kind): List<MediaItem> {
        val arr = JSONArray(body)
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let { o -> toItem(o, kind) } }
    }

    /** feedId: "movie", "movie:<genreId>", "tv" */
    override suspend fun feed(feedId: String, page: Int): Page {
        val (type, kind) = if (feedId.startsWith("tv")) "tv_show" to Kind.SERIES else "movie" to Kind.MOVIE
        val genre = feedId.substringAfter(":", "")
        val url = "$rest/$type?per_page=30&page=$page" + if (genre.isNotBlank()) "&movie_genre=$genre" else ""
        val (body, total) = Http.getWithHeader(url, "X-WP-TotalPages")
        return Page(parse(body, kind), page < (total?.toIntOrNull() ?: 1))
    }

    override suspend fun search(query: String): List<MediaItem> = coroutineScope {
        val q = Urls.encode(query)
        val m = async { runCatching { parse(Http.get("$rest/movie?search=$q&per_page=20"), Kind.MOVIE) }.getOrDefault(emptyList()) }
        val t = async { runCatching { parse(Http.get("$rest/tv_show?search=$q&per_page=10"), Kind.SERIES) }.getOrDefault(emptyList()) }
        m.await() + t.await()
    }

    private fun videoSrc(doc: Document): List<String> {
        val out = mutableListOf<String>()
        doc.select("video[src], video source[src], source[src]").forEach { e ->
            val s = e.absUrl("src")
            if (s.isNotBlank() && s !in out) out += s
        }
        if (out.isEmpty()) {
            Regex("""https?:\\?/\\?/[^"'\s<>]+?\.(?:mp4|mkv|m3u8|avi|webm)""").findAll(doc.html()).forEach {
                val u = it.value.replace("\\/", "/")
                if (u !in out) out += u
            }
        }
        return out
    }

    private fun desc(doc: Document): String? =
        doc.selectFirst(".movie__description, .tv-show__description, .episode__description, .movie__info--description")
            ?.text()?.trim()?.ifBlank { null }
            ?: doc.selectFirst("meta[property=og:description]")?.attr("content")?.trim()?.ifBlank { null }

    override suspend fun detail(item: MediaItem): Detail {
        val doc = Jsoup.parse(Http.get(item.ref), item.ref)
        val genres = doc.select("a[href*=movie-genre], a[href*=tv-show-genre]").map { it.text().trim() }
            .filter { it.isNotBlank() }.distinct().take(4)
        val year = doc.selectFirst(".movie__meta--release-year, .tv-show__meta--release-year")?.text()?.let { Names.year(it) }
        val runtime = doc.selectFirst(".movie__meta--duration")?.text()?.trim()
        val it2 = item.copy(year = item.year ?: year)
        if (item.kind == Kind.SERIES) {
            val seasons = parseSeasons(doc, item.title)
            return Detail(it2, desc(doc), genres, runtime = runtime, seasons = seasons)
        }
        val v = videoSrc(doc).map { Playable(item.title, it, label = Names.quality(Urls.name(it)), sourceId = id) }
        return Detail(it2, desc(doc), genres, runtime = runtime, versions = v)
    }

    private suspend fun parseSeasons(doc: Document, show: String): List<Season> {
        val names = doc.select(".nav-tabs .nav-link, ul.nav .nav-link").map { it.text().trim() }
        val panes = doc.select("div.tab-pane")
        val seasons = mutableListOf<Season>()
        panes.forEachIndexed { i, pane ->
            val eps = pane.select("a.episode__link, a[href*=/episode/]").map { it.absUrl("href") }.distinct()
            if (eps.isEmpty()) return@forEachIndexed
            val label = names.getOrNull(i)?.takeIf { it.contains("Season", true) } ?: "Season ${i + 1}"
            seasons += Season(label, eps.mapIndexed { j, u ->
                val title = pane.select("a[href=\"$u\"]").firstOrNull { it.text().isNotBlank() }?.text()?.trim()
                Episode(
                    title = title ?: "Episode ${j + 1}",
                    playable = Playable("$show · ${label.replace("Season ", "S")}E${j + 1}", "", resolveRef = u, sourceId = id),
                    thumb = pane.select("a[href=\"$u\"] img").firstOrNull()?.absUrl("src"),
                    number = j + 1,
                )
            })
        }
        if (seasons.isEmpty()) {
            val eps = doc.select("a[href*=/episode/]").map { it.absUrl("href") }.distinct()
            if (eps.isNotEmpty()) seasons += Season("Episodes", eps.mapIndexed { j, u ->
                Episode("Episode ${j + 1}", Playable("$show · E${j + 1}", "", resolveRef = u, sourceId = id), number = j + 1)
            })
        }
        return seasons
    }

    override suspend fun resolve(p: Playable): Playable {
        val ref = p.resolveRef ?: return p
        val doc = Jsoup.parse(Http.get(ref), ref)
        val src = videoSrc(doc).firstOrNull() ?: throw IllegalStateException("This episode has no video on the server")
        return p.copy(url = src, resolveRef = null)
    }
}

/** FTPBD — WordPress (StreamVid). Pages embed HLS (.m3u8) or MP4 links. */
class FtpBdSource : Source("ftpbd", "FTPBD") {
    private val base = "https://www.ftpbd.net"
    override val probeUrl = "$base/"

    internal fun cards(html: String): List<MediaItem> {
        val doc = Jsoup.parse(html, base)
        val out = LinkedHashMap<String, MediaItem>()
        for (a in doc.select("div.post-media a[href], a[href*=/movie/] , a[href*=/tv_shows/]")) {
            val href = a.absUrl("href")
            val isMovie = Regex("""/movie/[^/]+/?$""").containsMatchIn(href)
            val isShow = Regex("""/tv_shows/[^/]+/?$""").containsMatchIn(href) && !href.contains("/page/")
            if (!isMovie && !isShow) continue
            if (out.containsKey(href)) continue
            val img = a.selectFirst("img") ?: continue
            val item = a.closest("div.jws-post-item, div.post-inner, article") ?: a.parent()
            val rawTitle = item?.selectFirst(".video_title a, h6 a, h5 a, .title a")?.text()?.trim().orEmpty()
            if (rawTitle.isBlank()) continue
            val badges = item?.select(".jws-content-badge")?.map { it.text() }.orEmpty()
            val src = img.attr("src").ifBlank { img.attr("data-src") }
            out[href] = MediaItem(
                sourceId = id, ref = href,
                title = rawTitle.substringBefore(" (").substringBefore(" I ").substringBefore(" Season ").trim().ifBlank { rawTitle },
                kind = if (isShow) Kind.SERIES else Kind.MOVIE,
                poster = src.ifBlank { null }?.let { Urls.resolve(base, it) },
                year = Names.year(rawTitle),
                quality = Names.quality(rawTitle) ?: badges.firstOrNull { it.contains("WEB", true) || it.contains("BLU", true) || it.contains("HD", true) },
                subtitle = badges.firstOrNull { it.uppercase() in setOf("HINDI", "ENGLISH", "BANGLA", "TAMIL", "TELUGU", "KOREAN", "DUAL") },
            )
        }
        return out.values.toList()
    }

    /** feedId: "movie" or "tv" */
    override suspend fun feed(feedId: String, page: Int): Page {
        val path = if (feedId == "tv") "tv_shows" else "movie"
        val url = if (page == 1) "$base/$path/" else "$base/$path/page/$page/"
        val items = cards(Http.get(url))
        return Page(items, items.isNotEmpty())
    }

    override suspend fun search(query: String): List<MediaItem> = cards(Http.get("$base/?s=${Urls.encode(query)}"))

    internal fun media(html: String): List<String> {
        val all = Regex("""https?:\\?/\\?/[^"'\s<>]+?\.(?:m3u8|mp4|mkv)(?:\?[^"'\s<>]*)?""").findAll(html)
            .map { it.value.replace("\\/", "/") }
            .filter { !it.contains("cloudflarestream") && !it.contains("movietrailers") && !it.contains("/uploads/") }
            .distinct().toList()
        // Prefer HLS versions; drop MP4s that have an HLS twin.
        val hls = all.filter { it.contains(".m3u8") }
        val mp4 = all.filter { !it.contains(".m3u8") }.filter { m ->
            val stem = Urls.name(m).substringBeforeLast('.')
            hls.none { it.contains(stem) }
        }
        return hls + mp4
    }

    private fun desc(doc: Document): String? =
        doc.selectFirst("meta[property=og:description], meta[name=description]")?.attr("content")?.trim()?.takeIf { it.length > 30 }

    override suspend fun detail(item: MediaItem): Detail {
        val html = Http.get(item.ref)
        val doc = Jsoup.parse(html, item.ref)
        val genres = doc.select("a[href*=/movies_cat/], a[href*=/tv_shows_cat/]").map { it.text().trim() }
            .filter { it.isNotBlank() }.distinct().take(4)
        val poster = doc.selectFirst("meta[property=og:image]")?.attr("content")
        val it2 = item.copy(backdrop = poster ?: item.backdrop)
        if (item.kind == Kind.SERIES) {
            val eps = doc.select("a[href*=/episodes/]").map { it.absUrl("href") }
                .filter { Regex("""/episodes/[^/]+/?$""").containsMatchIn(it) }.distinct()
            val episodes = eps.mapIndexed { i, u ->
                val nm = Urls.name(u)
                val n = Names.episodeNumber(nm) ?: (i + 1)
                Episode(
                    nm.replace('-', ' ').replaceFirstChar { it.uppercase() }.take(48),
                    Playable("${item.title} · E$n", "", resolveRef = u, sourceId = id), number = n,
                )
            }
            return Detail(it2, desc(doc), genres, seasons = if (episodes.isEmpty()) emptyList() else listOf(Season("Episodes", episodes)))
        }
        val versions = media(html).map { u ->
            val n = Urls.name(u).let { if (it == "index.m3u8") Urls.name(Urls.parent(u)) else it }
            val label = listOfNotNull(
                Names.quality(n),
                listOf("Hindi", "English", "Bangla", "Tamil", "Telugu", "Dual").firstOrNull { n.contains(it, true) },
            ).joinToString(" · ").ifBlank { null }
            Playable(item.title, u, label = label, sourceId = id)
        }
        return Detail(it2, desc(doc), genres, versions = versions)
    }

    override suspend fun resolve(p: Playable): Playable {
        val ref = p.resolveRef ?: return p
        val url = media(Http.get(ref)).firstOrNull() ?: throw IllegalStateException("No video on this episode page")
        return p.copy(url = url, resolveRef = null)
    }
}
