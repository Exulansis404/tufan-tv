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
import org.jsoup.Jsoup
import org.jsoup.nodes.Document

/** Discovery FTP's "DFLIX" catalogue (movies.discoveryftp.net) backed by its CDN servers. */
class DflixSource : Source("dflix", "Discovery") {
    private val base = "https://movies.discoveryftp.net"
    override val probeUrl = "$base/m"

    internal fun cards(html: String): List<MediaItem> {
        val doc = Jsoup.parse(html, base)
        val out = LinkedHashMap<String, MediaItem>()
        for (a in doc.select("a[href*=/m/view/], a[href*=/s/view/]")) {
            val href = a.absUrl("href")
            if (out.containsKey(href)) continue
            val card = a.closest("div.card") ?: a.closest("div.col-xl-4") ?: a.parent() ?: continue
            val img = card.selectFirst("img") ?: continue
            val title = card.selectFirst("h3, .ftitle")?.text()?.trim().orEmpty()
            if (title.isBlank()) continue
            val badge = card.selectFirst(".movie_details_span_end")?.text()?.trim()
            val yearTxt = card.selectFirst(".movie_details_span")?.text()?.trim()
            val clean = title.replace(Regex("""\s*\(\(?(\d{4})\)?\)\s*$"""), "").trim()
            out[href] = MediaItem(
                sourceId = id, ref = href, title = clean,
                kind = if (href.contains("/s/view/")) Kind.SERIES else Kind.MOVIE,
                poster = img.attr("src").ifBlank { null }?.let { Urls.safe(Urls.resolve(base, it)) },
                year = Names.year(yearTxt ?: title),
                quality = badge?.let { Names.quality(it) ?: it.take(14) },
            )
        }
        return out.values.toList()
    }

    /**
     * feedId: "recent" (movies), "genre:Action", "series:Hindi" (series category).
     */
    override suspend fun feed(feedId: String, page: Int): Page {
        val url = when {
            feedId == "recent" -> "$base/m/recent/$page"
            feedId.startsWith("genre:") -> "$base/m/genre/${feedId.removePrefix("genre:")}" + if (page > 1) "/$page" else ""
            feedId.startsWith("series:") -> "$base/s/category/${feedId.removePrefix("series:")}" + if (page > 1) "/$page" else ""
            else -> return Page(emptyList(), false)
        }
        val items = cards(Http.get(url))
        return Page(items, items.size >= 8)
    }

    override suspend fun search(query: String): List<MediaItem> {
        val q = Urls.encode(query)
        val m = runCatching { cards(Http.get("$base/m/find/$q")) }.getOrDefault(emptyList())
        val s = runCatching { cards(Http.get("$base/s/find/$q")) }.getOrDefault(emptyList())
        return m + s
    }

    private fun description(doc: Document): String? {
        doc.selectFirst("meta[name=description], meta[property=og:description]")?.attr("content")?.trim()
            ?.takeIf { it.length > 40 && !it.contains("Less is more") }?.let { return it }
        return doc.select("p").map { it.text().trim() }.filter { it.length > 80 }.maxByOrNull { it.length }
    }

    override suspend fun detail(item: MediaItem): Detail {
        val html = Http.get(item.ref)
        val doc = Jsoup.parse(html, item.ref)
        val desc = description(doc)
        val genres = doc.select("a[href*=/genre/]").map { it.text().trim() }.filter { it.isNotBlank() }.distinct()
            .filter { g -> g.length < 20 }.take(4).takeIf { it.size < 10 } ?: emptyList()
        val videos = doc.select("a[href]").map { it.absUrl("href") }
            .filter { it.contains("discoveryftp.net") && Names.isVideo(it) }.distinct()
        val folders = doc.select("a[href]").map { it.absUrl("href") }
            .filter { it.contains("cdn") && it.contains("discoveryftp.net") && !Names.isVideo(it) && Urls.name(it).isNotBlank() }
            .distinct()

        if (item.kind == Kind.SERIES) {
            var seasons: List<Season> = emptyList()
            if (videos.isNotEmpty()) {
                val bySeason = videos.groupBy { Names.seasonNumber(Urls.parent(it)) ?: Names.seasonNumber(Urls.name(it)) ?: 1 }
                seasons = bySeason.toSortedMap().map { (s, list) ->
                    Season("Season $s", list.mapIndexed { i, u ->
                        val n = Names.episodeNumber(Urls.name(u)) ?: (i + 1)
                        Episode("Episode $n", Playable("${item.title} · S${s}E$n", u, sourceId = id), number = n)
                    }.sortedBy { it.number })
                }
            }
            if (seasons.isEmpty() && folders.isNotEmpty()) {
                val f = folders.first().let { if (it.endsWith("/")) it else "$it/" }
                seasons = runCatching { DirIndex.seasonsFrom(f, item.title, id) }.getOrDefault(emptyList())
            }
            return Detail(item, desc, genres, seasons = seasons)
        }
        var versions = videos.map { u ->
            Playable(item.title, u, label = Names.quality(Urls.name(u)) ?: Urls.name(u).take(40), sourceId = id)
        }
        if (versions.isEmpty() && folders.isNotEmpty()) {
            versions = runCatching {
                val f = folders.first().let { if (it.endsWith("/")) it else "$it/" }
                DirIndex.list(f).filter { !it.isDir && Names.isVideo(it.name) }
                    .map { Playable(item.title, it.url, label = Names.quality(it.name) ?: Names.humanSize(it.size), sourceId = id) }
            }.getOrDefault(emptyList())
        }
        return Detail(item, desc, genres, versions = versions)
    }
}
