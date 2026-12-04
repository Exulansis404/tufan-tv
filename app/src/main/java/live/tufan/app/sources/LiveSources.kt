package live.tufan.app.sources

import live.tufan.app.model.Kind
import live.tufan.app.model.MediaItem
import live.tufan.app.net.Http
import live.tufan.app.net.Urls
import org.jsoup.Jsoup

/**
 * Live TV pages that keep their channel list in JavaScript (Live TV 1/2/5):
 *   SPORTS: [ {name: "T SPORTS", url: 'http://.../tsportshd.m3u8', logo: "images/TSports.jpg"}, ...]
 * Also works as a generic scanner for unknown live pages (cityplex / splex): any .m3u8 link
 * found on the page becomes a channel.
 */
class LiveListSource(id: String, name: String, private val pageUrl: String) : Source(id, name) {
    override val probeUrl = pageUrl

    override suspend fun channels(): List<MediaItem> = parse(Http.get(pageUrl))

    internal fun parse(html: String): List<MediaItem> {
        val out = LinkedHashMap<String, MediaItem>()
        var group: String? = null
        val groupRx = Regex("""^\s*([A-Za-z][A-Za-z &_-]{1,24})\s*:\s*\[""")
        val chRx = Regex("""\{\s*name\s*:\s*["']([^"']+)["']\s*,\s*url\s*:\s*["']([^"']+)["']\s*(?:,\s*logo\s*:\s*["']([^"']*)["'])?""")
        for (line in html.lines()) {
            val t = line.trim()
            if (t.startsWith("//")) continue
            groupRx.find(t)?.let { group = it.groupValues[1].trim() }
            chRx.findAll(t).forEach { m ->
                val name = m.groupValues[1].trim()
                val url = m.groupValues[2].trim()
                if (url.isBlank() || out.containsKey(url)) return@forEach
                val logo = m.groupValues.getOrNull(3)?.takeIf { it.isNotBlank() }?.let { Urls.resolve(pageUrl, it) }
                out[url] = MediaItem(
                    sourceId = id, ref = Urls.resolve(pageUrl, url), title = prettify(name),
                    kind = Kind.CHANNEL, poster = logo, group = ChannelGroups.normalize(group, name),
                )
            }
        }
        if (out.isEmpty()) {
            // Generic fallback: anchors / sources pointing at HLS playlists.
            val doc = Jsoup.parse(html, pageUrl)
            doc.select("a[href*=.m3u8], source[src*=.m3u8], [data-url*=.m3u8], [data-src*=.m3u8]").forEach { e ->
                val u = listOf("href", "src", "data-url", "data-src").map { e.absUrl(it) }.firstOrNull { it.isNotBlank() } ?: return@forEach
                val name = e.attr("title").ifBlank { e.text() }.ifBlank { Urls.name(Urls.parent(u)).ifBlank { Urls.name(u) } }
                out.putIfAbsent(u, MediaItem(id, u, prettify(name), Kind.CHANNEL, poster = e.selectFirst("img")?.absUrl("src"), group = ChannelGroups.normalize(null, name)))
            }
            Regex("""https?://[^"'\s<>]+\.m3u8[^"'\s<>]*""").findAll(html).forEach { m ->
                val u = m.value
                val name = Urls.name(u).substringBefore(".m3u8").let { if (it == "index" || it == "playlist") Urls.name(Urls.parent(u)) else it }
                out.putIfAbsent(u, MediaItem(id, u, prettify(name), Kind.CHANNEL, group = ChannelGroups.normalize(null, name)))
            }
        }
        return out.values.toList()
    }

    private fun prettify(n: String): String {
        val s = n.trim().replace('_', ' ')
        if (s.any { it.isLowerCase() }) return s
        // "STAR SPORTS 2" -> "Star Sports 2", keep short acronyms
        return s.split(' ').joinToString(" ") { w ->
            if (w.length <= 3 && w.all { it.isLetter() } && w !in setOf("THE", "AND")) w
            else w.lowercase().replaceFirstChar { it.uppercase() }
        }
    }
}
