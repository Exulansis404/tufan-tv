package live.tufan.app.data

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import live.tufan.app.model.Kind
import live.tufan.app.net.Http
import live.tufan.app.net.Urls
import live.tufan.app.util.Names
import org.json.JSONObject

data class MetaInfo(
    val poster: String? = null,
    val backdrop: String? = null,
    val overview: String? = null,
    val rating: String? = null,
    val year: String? = null,
    val genres: List<String> = emptyList(),
    val imdbId: String? = null,
) {
    fun toJson() = JSONObject().apply {
        put("p", poster ?: ""); put("b", backdrop ?: ""); put("o", overview ?: "")
        put("r", rating ?: ""); put("y", year ?: ""); put("g", genres.joinToString("|")); put("i", imdbId ?: "")
    }

    companion object {
        fun from(o: JSONObject) = MetaInfo(
            o.optString("p").ifBlank { null }, o.optString("b").ifBlank { null }, o.optString("o").ifBlank { null },
            o.optString("r").ifBlank { null }, o.optString("y").ifBlank { null },
            o.optString("g").split("|").filter { it.isNotBlank() }, o.optString("i").ifBlank { null },
        )
    }
}

/**
 * Poster and information lookup. IMDb's public suggestion endpoint is used for posters
 * (no key needed); TMDB is used for plot, backdrop, rating and genres when the user
 * has entered an API key in Settings.
 */
object Meta {
    private val mem = HashMap<String, MetaInfo?>()
    private val lock = Mutex()
    private val gate = Semaphore(4)
    private val tmdbGenres = mapOf(
        28 to "Action", 12 to "Adventure", 16 to "Animation", 35 to "Comedy", 80 to "Crime", 99 to "Documentary",
        18 to "Drama", 10751 to "Family", 14 to "Fantasy", 36 to "History", 27 to "Horror", 10402 to "Music",
        9648 to "Mystery", 10749 to "Romance", 878 to "Sci-Fi", 53 to "Thriller", 10752 to "War", 37 to "Western",
        10759 to "Action & Adventure", 10765 to "Sci-Fi & Fantasy", 10768 to "War & Politics", 10764 to "Reality",
    )

    private fun key(title: String, year: String?, tmdb: Boolean) = (if (tmdb) "t:" else "i:") + Names.mergeKey(title, year)

    suspend fun lookup(title: String, year: String?, kind: Kind, full: Boolean = false): MetaInfo? {
        val clean = Names.cleanTitle(title)
        if (clean.length < 2) return null
        val useTmdb = full && Store.tmdbKey.value.isNotBlank()
        val k = key(clean, year, useTmdb)
        lock.withLock { if (mem.containsKey(k)) return mem[k] }
        Store.metaCache().getString("meta:$k", null)?.let { s ->
            val m = runCatching { MetaInfo.from(JSONObject(s)) }.getOrNull()
            // older versions also saved "found, but no poster yet": look those up again
            if (m?.poster != null) {
                lock.withLock { mem[k] = m }
                return m
            }
        }
        val result = gate.withPermit {
            runCatching {
                if (useTmdb) {
                    val t = runCatching { tmdb(clean, year, kind) }.getOrNull()
                    when {
                        t == null -> imdb(clean, year)
                        // TMDB knows the title but has no poster yet (common for new releases): ask IMDb for one
                        t.poster == null -> imdb(clean, year)?.let { i -> t.copy(poster = i.poster, imdbId = i.imdbId) } ?: t
                        else -> t
                    }
                } else imdb(clean, year)
            }.getOrNull()
        }
        lock.withLock { mem[k] = result }
        // only results with a poster are kept for good; "nothing yet" is retried next time the app starts
        if (result?.poster != null) Store.metaCache().edit().putString("meta:$k", result.toJson().toString()).apply()
        return result
    }

    /** IMDb id ("tt1234567") for a title, used to find subtitles. */
    suspend fun imdbId(title: String, year: String?): String? {
        val clean = Names.cleanTitle(title)
        if (clean.length < 2) return null
        val k = "imdbid:" + Names.mergeKey(clean, year)
        Store.metaCache().getString(k, null)?.let { return it }
        val id = runCatching { imdb(clean, year)?.imdbId }.getOrNull()?.takeIf { it.startsWith("tt") }
        if (id != null) Store.metaCache().edit().putString(k, id).apply()
        return id
    }

    private fun imdbImg(u: String?): String? {
        if (u.isNullOrBlank()) return null
        return if (u.contains("._V1_")) u.substringBefore("._V1_") + "._V1_QL75_UX380_.jpg" else u
    }

    private suspend fun imdb(title: String, year: String?): MetaInfo? {
        val q = title.lowercase().replace(Regex("""[^a-z0-9 ]"""), " ").trim().replace(Regex("""\s+"""), " ")
        if (q.isBlank()) return null
        val first = q.first()
        val o = Http.json("https://v3.sg.media-imdb.com/suggestion/$first/${Urls.encode(q)}.json")
        val d = o.optJSONArray("d") ?: return null
        var best: JSONObject? = null
        var bestScore = -1
        for (i in 0 until d.length()) {
            val c = d.optJSONObject(i) ?: continue
            if (!c.optString("id").startsWith("tt")) continue
            val img = c.optJSONObject("i")?.optString("imageUrl")
            var score = 0
            if (img != null) score += 2
            val cy = c.optInt("y", 0).toString()
            if (year != null && cy == year) score += 5
            if (year != null && kotlin.math.abs((cy.toIntOrNull() ?: 0) - (year.toIntOrNull() ?: 0)) == 1) score += 2
            if (Names.mergeKey(c.optString("l"), null) == Names.mergeKey(title, null)) score += 3
            // no year from the site: of same-named titles, the newest is the likely one (new releases)
            if (year == null && (cy.toIntOrNull() ?: 0) >= java.util.Calendar.getInstance().get(java.util.Calendar.YEAR) - 1) score += 1
            if (score > bestScore) { bestScore = score; best = c }
        }
        val b = best ?: return null
        if (bestScore < 4) return null
        return MetaInfo(
            poster = imdbImg(b.optJSONObject("i")?.optString("imageUrl")),
            year = b.optInt("y", 0).takeIf { it > 1900 }?.toString(),
            imdbId = b.optString("id"),
        )
    }

    private suspend fun tmdb(title: String, year: String?, kind: Kind): MetaInfo? {
        val key = Store.tmdbKey.value
        val type = if (kind == Kind.SERIES) "tv" else "movie"
        val yp = if (year != null) (if (type == "tv") "&first_air_date_year=$year" else "&year=$year") else ""
        val o = Http.json("https://api.themoviedb.org/3/search/$type?api_key=$key&query=${Urls.encode(title)}$yp")
        var r = pickTmdb(o.optJSONArray("results"), title, year)
        if (r == null && year != null) {
            r = pickTmdb(Http.json("https://api.themoviedb.org/3/search/$type?api_key=$key&query=${Urls.encode(title)}")
                .optJSONArray("results"), title, null)
        }
        if (r == null) return null
        val g = r.optJSONArray("genre_ids")
        val genres = (0 until (g?.length() ?: 0)).mapNotNull { tmdbGenres[g!!.optInt(it)] }
        val date = r.optString("release_date").ifBlank { r.optString("first_air_date") }
        return MetaInfo(
            poster = r.optString("poster_path").takeIf { it.startsWith("/") }?.let { "https://image.tmdb.org/t/p/w342$it" },
            backdrop = r.optString("backdrop_path").takeIf { it.startsWith("/") }?.let { "https://image.tmdb.org/t/p/w1280$it" },
            overview = r.optString("overview").ifBlank { null },
            rating = r.optDouble("vote_average", 0.0).takeIf { it > 0 }?.let { String.format(java.util.Locale.US, "%.1f", it) },
            year = date.take(4).takeIf { it.length == 4 },
            genres = genres,
        )
    }

    /** Best of the first few TMDB results: same name, right year, has a poster, most popular. */
    private fun pickTmdb(arr: org.json.JSONArray?, title: String, year: String?): JSONObject? {
        if (arr == null || arr.length() == 0) return null
        val want = Names.mergeKey(title, null)
        var best: JSONObject? = null
        var bestScore = Double.NEGATIVE_INFINITY
        for (i in 0 until minOf(arr.length(), 8)) {
            val c = arr.optJSONObject(i) ?: continue
            val name = c.optString("title").ifBlank { c.optString("name") }
            val cy = c.optString("release_date").ifBlank { c.optString("first_air_date") }.take(4).toIntOrNull()
            var score = 0.0
            if (Names.mergeKey(name, null) == want) score += 6
            if (c.optString("poster_path").startsWith("/")) score += 3
            if (year != null && cy != null) {
                val y = year.toIntOrNull() ?: 0
                if (cy == y) score += 8 else if (kotlin.math.abs(cy - y) == 1) score += 3
            }
            score += kotlin.math.ln(1.0 + c.optDouble("popularity", 0.0)) // tie-break: the well-known one
            score -= i * 0.5                                                // and TMDB's own ranking
            if (score > bestScore) { bestScore = score; best = c }
        }
        return best
    }

    /** Well-known titles starting with what's typed (IMDb's own suggestions), for search-as-you-type. */
    suspend fun suggestTitles(typed: String): List<String> {
        val q = typed.lowercase().replace(Regex("""[^a-z0-9 ]"""), " ").trim().replace(Regex("""\s+"""), " ")
        if (q.isEmpty()) return emptyList()
        return runCatching {
            val d = Http.json("https://v3.sg.media-imdb.com/suggestion/${q.first()}/${Urls.encode(q)}.json").optJSONArray("d")
                ?: return emptyList()
            (0 until d.length()).mapNotNull { i ->
                val c = d.optJSONObject(i) ?: return@mapNotNull null
                val kind = c.optString("qid")
                if (kind !in setOf("movie", "tvSeries", "tvMiniSeries", "tvMovie")) return@mapNotNull null
                c.optString("l").takeIf { it.isNotBlank() }
            }
        }.getOrDefault(emptyList())
    }

    /** A film or show an actor appears in (from TMDB). */
    data class Credit(val title: String, val year: String?, val kind: Kind)

    /**
     * If [typed] is an actor's name, their best-known films and shows (most popular first).
     * Null when it doesn't look like a person, so a title search never turns into an actor search by accident.
     */
    suspend fun actorCredits(typed: String): Pair<String, List<Credit>>? {
        val key = Store.tmdbKey.value
        val q = typed.trim()
        if (key.isBlank() || q.length < 4) return null
        return runCatching {
            val res = Http.json("https://api.themoviedb.org/3/search/person?api_key=$key&query=${Urls.encode(q)}").optJSONArray("results") ?: return null
            val p = (0 until res.length()).mapNotNull { res.optJSONObject(it) }
                .firstOrNull { it.optString("known_for_department") == "Acting" } ?: return null
            val name = p.optString("name")
            // every word typed must start a word of the name ("shakib" -> Shakib Khan; "khan" alone -> no)
            fun words(x: String) = x.lowercase().split(Regex("""[^\p{L}0-9]+""")).filter { it.isNotEmpty() }
            val nw = words(name); val qw = words(q)
            if (qw.isEmpty() || !qw.all { w -> nw.any { it.startsWith(w) } } || qw.size < minOf(2, nw.size) && qw.first().length < 5) return null
            if (p.optDouble("popularity", 0.0) < 1.0) return null
            val cast = Http.json("https://api.themoviedb.org/3/person/${p.optInt("id")}/combined_credits?api_key=$key").optJSONArray("cast") ?: return null
            val skipTv = setOf(10763, 10764, 10767) // news, reality, talk shows
            val credits = (0 until cast.length()).mapNotNull { cast.optJSONObject(it) }
                .filter { c ->
                    val g = c.optJSONArray("genre_ids")
                    val tv = c.optString("media_type") == "tv"
                    !(tv && g != null && (0 until g.length()).any { g.optInt(it) in skipTv })
                }
                .sortedByDescending { it.optDouble("popularity", 0.0) }
                .mapNotNull { c ->
                    val tv = c.optString("media_type") == "tv"
                    val t = (if (tv) c.optString("name") else c.optString("title")).ifBlank { return@mapNotNull null }
                    val y = (if (tv) c.optString("first_air_date") else c.optString("release_date")).take(4).takeIf { it.length == 4 }
                    Credit(t, y, if (tv) Kind.SERIES else Kind.MOVIE)
                }
                .distinctBy { Names.titleKey(it.title) }
                .take(16)
            if (credits.isEmpty()) null else name to credits
        }.getOrNull()
    }

    /** Titles like this one, from TMDB's recommendations (or "similar" when there are none). */
    suspend fun similar(title: String, year: String?, kind: Kind): List<Credit> {
        val key = Store.tmdbKey.value
        if (key.isBlank()) return emptyList()
        return runCatching {
            val type = if (kind == Kind.SERIES) "tv" else "movie"
            val clean = Names.tidyTitle(title)
            val yp = if (year != null) (if (type == "tv") "&first_air_date_year=$year" else "&year=$year") else ""
            val found = pickTmdb(Http.json("https://api.themoviedb.org/3/search/$type?api_key=$key&query=${Urls.encode(clean)}$yp").optJSONArray("results"), clean, year)
                ?: return emptyList()
            val id = found.optInt("id")
            suspend fun list(what: String) = Http.json("https://api.themoviedb.org/3/$type/$id/$what?api_key=$key").optJSONArray("results")
            val arr = list("recommendations")?.takeIf { it.length() > 0 } ?: list("similar") ?: return emptyList()
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.mapNotNull { c ->
                val t = (if (type == "tv") c.optString("name") else c.optString("title")).ifBlank { return@mapNotNull null }
                val y = (if (type == "tv") c.optString("first_air_date") else c.optString("release_date")).take(4).takeIf { it.length == 4 }
                Credit(t, y, kind)
            }.distinctBy { Names.titleKey(it.title) }.take(16)
        }.getOrDefault(emptyList())
    }
}
