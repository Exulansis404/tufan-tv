package live.tufan.app.sources

import live.tufan.app.model.Detail
import live.tufan.app.model.Episode
import live.tufan.app.model.Kind
import live.tufan.app.model.MediaItem
import live.tufan.app.model.Page
import live.tufan.app.model.Playable
import live.tufan.app.model.Row
import live.tufan.app.model.Season
import live.tufan.app.net.Http
import live.tufan.app.net.Urls
import live.tufan.app.util.Names
import org.json.JSONArray
import org.json.JSONObject

/** Circle FTP — clean JSON API at new.circleftp.net:5000. */
class CircleSource : Source("circle", "Circle") {
    private val api = "http://new.circleftp.net:5000/api"
    private val uploads = "http://new.circleftp.net:5000/uploads/"
    override val probeUrl = "$api/categories"

    private val playableTypes = setOf("singleVideo", "series", "multiVideo")

    private fun img(name: String?): String? =
        if (name.isNullOrBlank() || name == "null") null else uploads + name

    private fun toItem(o: JSONObject): MediaItem? {
        val type = o.optString("type")
        if (type.isNotBlank() && type !in playableTypes) return null
        val title = o.optString("name").ifBlank { Names.cleanTitle(o.optString("title")) }
        val q = o.optString("quality").takeIf { it.isNotBlank() && it != "null" }
        return MediaItem(
            sourceId = id,
            ref = o.optInt("id").toString(),
            title = title,
            kind = if (type == "series") Kind.SERIES else Kind.MOVIE,
            poster = img(o.optString("imageSm").ifBlank { o.optString("image") }),
            backdrop = img(o.optString("image")),
            year = o.optString("year").takeIf { it.length == 4 },
            quality = q?.let { Names.quality(it) ?: it.take(18) },
        )
    }

    private fun items(arr: JSONArray?): List<MediaItem> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(::toItem) }
    }

    /** feedId = category id (e.g. "6") or "latest". */
    override suspend fun feed(feedId: String, page: Int): Page {
        val url = if (feedId == "latest") "$api/posts?page=$page&order=desc&limit=40"
        else "$api/posts?categoryExact=$feedId&page=$page&order=desc&limit=40"
        val o = Http.json(url)
        val pages = o.optJSONObject("pagination")?.optInt("pages") ?: 1
        return Page(items(o.optJSONArray("posts")), page < pages)
    }

    override suspend fun search(query: String): List<MediaItem> {
        val o = Http.json("$api/posts?searchTerm=${Urls.encode(query)}&order=desc&page=1&limit=40")
        return items(o.optJSONArray("posts"))
    }

    override suspend fun homeRows(): List<Row> {
        val o = Http.json("$api/home-page/getHomePagePosts")
        val rows = mutableListOf<Row>()
        val trending = items(o.optJSONArray("mostVisitedPosts"))
        if (trending.isNotEmpty()) rows += Row("Trending now", trending)
        return rows
    }

    override suspend fun detail(item: MediaItem): Detail {
        val o = Http.json("$api/posts/${item.ref}")
        val base = toItem(o) ?: item
        val desc = o.optString("metaData").takeIf { it.isNotBlank() && it != "null" }
        val genres = mutableListOf<String>()
        o.optJSONArray("categories")?.let { a ->
            for (i in 0 until a.length()) a.optJSONObject(i)?.optString("name")?.let { n ->
                if (n.isNotBlank() && !n.startsWith("Featured")) genres += n
            }
        }
        val runtime = o.optString("watchTime").takeIf { it.isNotBlank() && it != "null" }
        val title = base.title
        return when (o.optString("type")) {
            "singleVideo" -> Detail(
                base, desc, genres.take(3), runtime = runtime,
                versions = listOf(Playable(title, o.optString("content"), label = o.optString("quality").ifBlank { null }, sourceId = id)),
            )
            "multiVideo" -> {
                val arr = o.optJSONArray("content") ?: JSONArray()
                val parts = (0 until arr.length()).mapNotNull { i ->
                    val p = arr.optJSONObject(i) ?: return@mapNotNull null
                    Playable(p.optString("title").ifBlank { "Part ${i + 1}" }, p.optString("link"), label = p.optString("title"), sourceId = id)
                }
                Detail(base, desc, genres.take(3), runtime = runtime, versions = parts)
            }
            "series" -> {
                val arr = o.optJSONArray("content") ?: JSONArray()
                val seasons = (0 until arr.length()).mapNotNull { i ->
                    val s = arr.optJSONObject(i) ?: return@mapNotNull null
                    val eps = s.optJSONArray("episodes") ?: JSONArray()
                    val list = (0 until eps.length()).mapNotNull { j ->
                        val e = eps.optJSONObject(j) ?: return@mapNotNull null
                        val link = e.optString("link")
                        if (link.isBlank()) return@mapNotNull null
                        val t = e.optString("title").ifBlank { "Episode ${j + 1}" }
                        val num = Names.episodeNumber(t) ?: Names.episodeNumber(Urls.name(link)) ?: (j + 1)
                        Episode("Episode $num", Playable("$title · E$num", link, sourceId = id), number = num)
                    }
                    Season(s.optString("seasonName").ifBlank { "Season ${i + 1}" }, list)
                }.filter { it.episodes.isNotEmpty() }
                Detail(base.copy(kind = Kind.SERIES), desc, genres.take(3), runtime = runtime, seasons = seasons)
            }
            else -> Detail(base, desc, genres.take(3))
        }
    }
}
