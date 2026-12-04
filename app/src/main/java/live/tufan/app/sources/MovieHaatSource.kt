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
import live.tufan.app.util.Names
import org.json.JSONArray
import org.json.JSONObject

/** MovieHaat — JSON API on moviehaat.net:8989 with IMDb metadata. */
class MovieHaatSource : Source("haat", "MovieHaat") {
    private val api = "https://moviehaat.net:8989/api/"
    private val imgBase = "https://moviehaat.net:8081/"
    override val probeUrl = "${api}moviecategoryfetch"
    private val hdr = mapOf("Origin" to "https://moviehaat.net", "Referer" to "https://moviehaat.net/")

    private suspend fun getJ(path: String): String = Http.get(api + path, hdr)
    private suspend fun postJ(path: String, body: JSONObject): String = Http.postJson(api + path, body.toString(), hdr)

    private fun list(body: String): JSONArray {
        val t = body.trim()
        if (t.startsWith("[")) return JSONArray(t)
        val o = JSONObject(t)
        for (k in listOf("results", "movies", "data", "series", "result")) {
            o.optJSONArray(k)?.let { return it }
        }
        return JSONArray()
    }

    private fun image(o: JSONObject): String? {
        val path = o.optString("image_path")
        val alt = o.optString("images").ifBlank { o.optString("image") }
        return when {
            path.isNotBlank() && path != "null" -> imgBase + path
            alt.isNotBlank() && alt != "null" -> alt
            else -> null
        }
    }

    private fun movie(o: JSONObject): MediaItem? {
        val id = o.optInt("movie_id", -1).takeIf { it >= 0 } ?: return null
        return MediaItem(
            sourceId = this.id, ref = "m:$id",
            title = o.optString("title").ifBlank { o.optString("full_title") },
            kind = Kind.MOVIE,
            poster = image(o),
            year = o.optString("release_year").takeIf { it.length == 4 },
            quality = Names.quality(o.optString("file_name_1")),
        )
    }

    private fun series(o: JSONObject): MediaItem? {
        val id = o.optInt("series_id", -1).takeIf { it >= 0 } ?: return null
        return MediaItem(
            sourceId = this.id, ref = "s:$id", title = o.optString("title"),
            kind = Kind.SERIES, poster = image(o),
            year = o.optString("released").take(4).takeIf { it.length == 4 },
        )
    }

    private fun movies(arr: JSONArray) = (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(::movie) }
    private fun seriesList(arr: JSONArray) = (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(::series) }

    private suspend fun firstNonEmpty(vararg tries: suspend () -> List<MediaItem>): List<MediaItem> {
        for (t in tries) {
            val r = runCatching { t() }.getOrNull()
            if (!r.isNullOrEmpty()) return r
        }
        return emptyList()
    }

    /** feedId: english | indian | bangla | other | series */
    override suspend fun feed(feedId: String, page: Int): Page {
        val pn = JSONObject().put("pageNumber", page)
        val items: List<MediaItem> = when (feedId) {
            "english" -> firstNonEmpty(
                { movies(list(postJ("englishmoivesviewall", pn))) },
                { movies(list(postJ("viewallmovies", JSONObject().put("category", "English").put("subcategory", "Hollywood").put("pageNumber", page)))) },
            )
            "indian" -> firstNonEmpty(
                { movies(list(postJ("indianmoivesviewall", pn))) },
                { movies(list(postJ("viewallmovies", JSONObject().put("category", "Indian").put("subcategory", "Bollywood").put("pageNumber", page)))) },
            )
            "bangla" -> if (page > 1) emptyList() else firstNonEmpty(
                { movies(list(getJ("latesttenbanglamoives"))) },
                { movies(list(postJ("viewallmovies", JSONObject().put("category", "Bangladeshi").put("subcategory", "null").put("pageNumber", page)))) },
            )
            "series" -> firstNonEmpty(
                { seriesList(list(postJ("recentlyaddedseriesall", JSONObject().put("category", "English TV Series").put("subcategory", "null").put("pageNumber", page)))) },
                { if (page == 1) seriesList(list(getJ("toptenlatesttvserieshomepage"))) else emptyList() },
            )
            else -> emptyList()
        }
        return Page(items, items.size >= 8)
    }

    override suspend fun search(query: String): List<MediaItem> =
        movies(list(postJ("searchmovies", JSONObject().put("search", query))))

    override suspend fun homeRows(): List<Row> {
        val top = runCatching { movies(list(getJ("showtoptenmovies"))) }.getOrDefault(emptyList())
        return if (top.isNotEmpty()) listOf(Row("Top 10 this week", top)) else emptyList()
    }

    override suspend fun detail(item: MediaItem): Detail {
        val (kind, rawId) = item.ref.split(":", limit = 2).let { it[0] to it.getOrElse(1) { "" } }
        return if (kind == "s") seriesDetail(item, rawId) else movieDetail(item, rawId)
    }

    private suspend fun movieDetail(item: MediaItem, id: String): Detail {
        val arr = list(getJ("getmoviebyid/$id"))
        val o = arr.optJSONObject(0) ?: return Detail(item)
        val versions = mutableListOf<Playable>()
        for (k in listOf("video_path", "video_path_2", "video_path2", "video_path_1")) {
            val v = o.optString(k)
            if (v.isNotBlank() && v != "null" && versions.none { it.url == v }) {
                versions += Playable(item.title, v, label = Names.quality(v) ?: o.optString("video_size_1").ifBlank { null }, sourceId = this.id)
            }
        }
        val base = (movie(o) ?: item).copy(poster = item.poster ?: image(o))
        return Detail(
            item = base,
            description = o.optString("plot").ifBlank { null },
            genres = o.optString("genres").split(",").map { it.trim() }.filter { it.isNotBlank() },
            rating = o.optString("imdb_rating").takeIf { it.isNotBlank() && it != "null" && it != "0" },
            runtime = o.optString("runtime_str").ifBlank { null },
            cast = o.optString("stars").ifBlank { null },
            versions = versions,
        )
    }

    private fun epPlayable(show: String, sid: String, season: Int, o: JSONObject, idx: Int): Episode {
        val num = o.optInt("episodeNumber", idx + 1)
        val direct = listOf("video_file_1", "video_path", "video_file").map { o.optString(it) }
            .firstOrNull { it.isNotBlank() && it != "null" }
        val p = if (direct != null) Playable("$show · S${season}E$num", direct, sourceId = id)
        else Playable("$show · S${season}E$num", "", resolveRef = "ep:$sid:$season:$num", sourceId = id)
        val t = o.optString("title").ifBlank { "Episode $num" }
        return Episode(t, p, thumb = o.optString("image").ifBlank { null }, number = num)
    }

    private suspend fun seriesDetail(item: MediaItem, sid: String): Detail {
        val body = JSONObject(postJ("seriesepisodes", JSONObject().put("series_id", sid.toIntOrNull() ?: sid)))
        val info = body.optJSONArray("results")?.optJSONObject(0)
        val seasonNums = mutableListOf<Int>()
        body.optJSONArray("seasons")?.let { a ->
            for (i in 0 until a.length()) {
                val v = a.opt(i)
                val n = when (v) {
                    is JSONObject -> v.optInt("seasonNumber", -1).takeIf { it > 0 }
                        ?: Names.seasonNumber(v.optString("title")) ?: Names.seasonNumber(v.optString("season"))
                    is Number -> v.toInt()
                    else -> Regex("""\d+""").find(v.toString())?.value?.toIntOrNull()
                }
                if (n != null && n !in seasonNums) seasonNums += n
            }
        }
        if (seasonNums.isEmpty()) seasonNums += 1
        val seasons = mutableListOf<Season>()
        for (s in seasonNums.sorted()) {
            val eps = runCatching {
                val arr = list(postJ("seasonwiseepisodes", JSONObject().put("series_id", sid.toIntOrNull() ?: sid).put("seasonNumber", s)))
                (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { epPlayable(item.title, sid, s, it, i) } }
            }.getOrDefault(emptyList())
            if (eps.isNotEmpty()) seasons += Season("Season $s", eps.sortedBy { it.number ?: 0 })
        }
        // fall back to the episode list returned with the series
        if (seasons.isEmpty()) {
            body.optJSONArray("episode")?.let { a ->
                val eps = (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { epPlayable(item.title, sid, it.optInt("seasonNumber", 1), it, i) } }
                if (eps.isNotEmpty()) seasons += Season("Season 1", eps)
            }
        }
        return Detail(
            item = item,
            description = info?.optString("plot")?.ifBlank { null },
            rating = info?.optString("imDbRating")?.takeIf { it.isNotBlank() && it != "null" },
            seasons = seasons,
        )
    }

    override suspend fun resolve(p: Playable): Playable {
        val ref = p.resolveRef ?: return p
        val parts = ref.split(":")
        if (parts.size < 4) return p
        val body = postJ(
            "seriesepisode",
            JSONObject().put("series_id", parts[1].toIntOrNull() ?: parts[1])
                .put("seasonNumber", parts[2].toInt()).put("episodeNumber", parts[3].toInt()),
        )
        val o = list(body).optJSONObject(0) ?: throw IllegalStateException("Episode not found")
        val url = listOf("video_file_1", "video_path", "video_file").map { o.optString(it) }
            .firstOrNull { it.isNotBlank() && it != "null" } ?: throw IllegalStateException("Episode has no video")
        return p.copy(url = url, resolveRef = null)
    }
}
