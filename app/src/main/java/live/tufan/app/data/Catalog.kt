package live.tufan.app.data

import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import live.tufan.app.model.Detail
import live.tufan.app.model.Kind
import live.tufan.app.model.MediaItem
import live.tufan.app.model.Page
import live.tufan.app.model.Playable
import live.tufan.app.model.Row
import live.tufan.app.net.Http
import live.tufan.app.sources.ChannelGroups
import live.tufan.app.sources.CircleSource
import live.tufan.app.sources.DflixSource
import live.tufan.app.sources.FileServerSource
import live.tufan.app.sources.FtpBdSource
import live.tufan.app.sources.LiveListSource
import live.tufan.app.sources.MovieHaatSource
import live.tufan.app.sources.MovieMazicSource
import live.tufan.app.sources.RelaxSource
import live.tufan.app.sources.Source
import live.tufan.app.util.Names

/** A list shown in the app that is stitched together from several sources. */
data class FeedDef(
    val key: String,
    val title: String,
    val kind: Kind,
    val parts: List<Pair<String, String>>,
)

/** One live channel, possibly available from several providers (used as fallbacks). */
data class Channel(
    val name: String,
    val logo: String?,
    val group: String,
    val streams: List<MediaItem>,
) {
    val key: String get() = ChannelGroups.channelKey(name)
}

/** Holds every source and stitches their content into one catalogue. */
object Catalog {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val circle = CircleSource()
    val mazic = MovieMazicSource()
    val haat = MovieHaatSource()
    val dflix = DflixSource()
    val ftpbd = FtpBdSource()
    val relax = RelaxSource()
    val files = FileServerSource()
    private val live1 = LiveListSource("live1", "Live A", "http://172.19.17.28/")
    private val live2 = LiveListSource("live2", "Live B", "http://172.19.17.202:8090/")
    private val live4 = LiveListSource("live4", "Live C", "http://live.cityplex.live/")
    private val live6 = LiveListSource("live6", "Live D", "http://splex.live/")

    val all: List<Source> = listOf(circle, mazic, haat, dflix, ftpbd, relax, files, live1, live2, live4, live6)
    private val byId = all.associateBy { it.id }
    private val vodSources = listOf(circle, mazic, haat, dflix, ftpbd, relax)
    private val liveSources = listOf(live1, live2, mazic, live4, live6)

    fun source(id: String?): Source? = id?.let { byId[it] }

    /** null = not checked yet, true = reachable, false = offline. */
    val status = mutableStateMapOf<String, Boolean>()

    fun init() {
        refreshStatus()
        scope.launch { files.loadCircleIndexes() }
    }

    fun refreshStatus(reset: Boolean = false) {
        // the status map is UI state: only touch it from the main thread
        scope.launch(Dispatchers.Main.immediate) {
            if (reset) status.clear()
            all.forEach { s ->
                scope.launch {
                    val ok = withTimeoutOrNull(6000) { Http.reachable(s.probeUrl) } ?: false
                    kotlinx.coroutines.withContext(Dispatchers.Main) { status[s.id] = ok }
                }
            }
        }
    }

    /** Waits (briefly) until every server has been checked, so offline ones are skipped instead of waited on. */
    suspend fun awaitChecked(maxMs: Long = 6500) {
        withTimeoutOrNull(maxMs) { while (all.any { status[it.id] == null }) kotlinx.coroutines.delay(80) }
    }

    /** Every server has been checked and none of the movie/TV servers answered: we're off the ISP network. */
    val allOffline: Boolean
        get() = (all.all { status[it.id] != null } && all.none { status[it.id] == true }) || nothingCame

    // Some servers answer from anywhere (mobile data, other ISPs) but hand out nothing there.
    // So besides "does it answer", count whether any list actually came back with titles or channels.
    private val loadsDone = androidx.compose.runtime.mutableIntStateOf(0)
    private val loadsWithContent = androidx.compose.runtime.mutableIntStateOf(0)
    private val nothingCame: Boolean get() = loadsDone.intValue >= 4 && loadsWithContent.intValue == 0

    fun reportLoad(hadContent: Boolean) {
        scope.launch(Dispatchers.Main) {
            loadsDone.intValue++
            if (hadContent) loadsWithContent.intValue++
        }
    }

    /** How many servers have been checked / are online (for the start-up screen). */
    val checkedCount: Int get() = all.count { status[it.id] != null }
    val onlineCount: Int get() = all.count { status[it.id] == true }
    val serverCount: Int get() = all.size

    private fun usable(id: String): Boolean = status[id] != false && !Store.hiddenSources.contains(id)

    /** This server was checked and can't be reached from here (another ISP's network, or down). */
    fun offline(sourceId: String?, url: String? = null): Boolean {
        if (sourceId == null) return false
        // the file library's status is SAM FTP's; its Tufan mirror is checked separately when played
        if (sourceId == files.id && url != null && "172.16.50." !in url) return false
        return status[sourceId] == false
    }

    // ---------------------------------------------------------------- feeds

    val movieFeeds = listOf(
        FeedDef("m_latest", "Latest movies", Kind.MOVIE, listOf("mazic" to "movies", "circle" to "6", "ftpbd" to "movie", "haat" to "english", "dflix" to "recent", "relax" to "movie")),
        FeedDef("m_hindi", "Hindi movies", Kind.MOVIE, listOf("circle" to "2", "haat" to "indian", "relax" to "movie:224")),
        FeedDef("m_english", "Hollywood", Kind.MOVIE, listOf("circle" to "6", "haat" to "english", "relax" to "movie:223")),
        FeedDef("m_dubbed", "Hindi dubbed", Kind.MOVIE, listOf("circle" to "7", "circle" to "3")),
        FeedDef("m_south", "South Indian", Kind.MOVIE, listOf("circle" to "4", "relax" to "movie:225")),
        FeedDef("m_bangla", "Bangla movies", Kind.MOVIE, listOf("relax" to "movie:226", "haat" to "bangla")),
        FeedDef("m_anim", "Animation", Kind.MOVIE, listOf("circle" to "1", "circle" to "20")),
        FeedDef("m_foreign", "World cinema", Kind.MOVIE, listOf("circle" to "8", "relax" to "movie:227")),
        FeedDef("m_action", "Action", Kind.MOVIE, listOf("dflix" to "genre:Action", "relax" to "movie:86")),
        FeedDef("m_thriller", "Thriller", Kind.MOVIE, listOf("dflix" to "genre:Thriller", "relax" to "movie:183")),
        FeedDef("m_comedy", "Comedy", Kind.MOVIE, listOf("dflix" to "genre:Comedy", "relax" to "movie:111")),
        FeedDef("m_horror", "Horror", Kind.MOVIE, listOf("dflix" to "genre:Horror", "relax" to "movie:146")),
        FeedDef("m_romance", "Romance", Kind.MOVIE, listOf("dflix" to "genre:Romance", "relax" to "movie:171")),
        FeedDef("m_docu", "Documentary", Kind.MOVIE, listOf("circle" to "85", "relax" to "movie:121")),
    )

    val seriesFeeds = listOf(
        FeedDef("s_latest", "New episodes & series", Kind.SERIES, listOf("mazic" to "series", "circle" to "9", "ftpbd" to "tv", "haat" to "series", "relax" to "tv")),
        FeedDef("s_english", "English series", Kind.SERIES, listOf("circle" to "9", "haat" to "series")),
        FeedDef("s_hindi", "Hindi web series", Kind.SERIES, listOf("dflix" to "series:Hindi", "circle" to "5")),
        FeedDef("s_dubbed", "Dubbed series", Kind.SERIES, listOf("circle" to "22", "dflix" to "series:Dubbed")),
        FeedDef("s_bangla", "Bangla series", Kind.SERIES, listOf("dflix" to "series:Bangla")),
        FeedDef("s_anime", "Anime & animation", Kind.SERIES, listOf("circle" to "21", "dflix" to "series:Animation")),
        FeedDef("s_south", "South series", Kind.SERIES, listOf("dflix" to "series:South")),
        FeedDef("s_foreign", "World series", Kind.SERIES, listOf("dflix" to "series:Foreign")),
        FeedDef("s_indiantv", "Indian TV shows", Kind.SERIES, listOf("circle" to "238")),
    )

    fun feedDef(key: String): FeedDef? = (movieFeeds + seriesFeeds).firstOrNull { it.key == key }

    /** Merges paged lists from several sources, newest-first, without duplicates. */
    class Pager(val def: FeedDef) {
        private class Part(val sourceId: String, val feedId: String, var page: Int = 1, var done: Boolean = false)

        private val parts = def.parts.map { Part(it.first, it.second) }
        private val seen = Deduper()
        private val mutex = Mutex()
        val items = java.util.concurrent.CopyOnWriteArrayList<MediaItem>()
        val hasMore: Boolean get() = parts.any { !it.done && Catalog.usable(it.sourceId) }

        /** Loads the next page. With [onlyIfEmpty], returns what's there if a page is already loaded. */
        // all parsing and merging happens off the main thread, so the screen never freezes while a list loads
        suspend fun loadMore(onlyIfEmpty: Boolean = false): List<MediaItem> =
            kotlinx.coroutines.withContext(Dispatchers.Default) { loadMoreImpl(onlyIfEmpty) }

        private suspend fun loadMoreImpl(onlyIfEmpty: Boolean): List<MediaItem> {
          Catalog.awaitChecked()
          mutex.withLock {
            if (onlyIfEmpty && items.isNotEmpty()) return items.toList()
            val active = parts.filter { !it.done && Catalog.usable(it.sourceId) }
            if (active.isEmpty()) return items.toList()
            val results: List<List<MediaItem>> = coroutineScope {
                active.map { p ->
                    async {
                        val src = Catalog.source(p.sourceId) ?: return@async emptyList<MediaItem>()
                        val page: Page? = withTimeoutOrNull(12000) { runCatching { src.feed(p.feedId, p.page) }.getOrNull() }
                        if (page == null) { p.done = true; emptyList() } else {
                            p.page++
                            if (!page.hasMore || page.items.isEmpty()) p.done = true
                            page.items
                        }
                    }
                }.awaitAll()
            }
            // interleave round-robin so no single site dominates
            val maxLen = results.maxOfOrNull { it.size } ?: 0
            for (i in 0 until maxLen) for (r in results) {
                val it2 = normalize(r.getOrNull(i) ?: continue)
                // a site's "TV series" section sometimes lists movies (and vice versa): keep each row to its own type
                if (def.kind == Kind.SERIES && it2.kind == Kind.MOVIE) continue
                if (def.kind == Kind.MOVIE && it2.kind == Kind.SERIES) continue
                remember(it2)
                if (seen.add(it2)) {
                    Store.seen(it2.kind.name + ":" + Names.titleKey(it2.title))
                    items += it2
                }
            }
            Catalog.reportLoad(items.isNotEmpty())
            return items.toList()
          }
        }
    }

    // ------------------------------------------------- merged duplicates

    private val alternates = HashMap<String, LinkedHashMap<String, MediaItem>>()

    /** Cleans a catalogue item: tidy title, quality/year/dub moved into their own fields. */
    fun normalize(item: MediaItem): MediaItem {
        if (item.kind != Kind.MOVIE && item.kind != Kind.SERIES) return item
        return item.copy(
            title = Names.tidyTitle(item.title),
            quality = item.quality ?: Names.quality(item.title),
            year = item.year ?: Names.year(item.title.replace(Regex("""(?i)\b(19|20)\d{2}p\b"""), "")),
            subtitle = item.subtitle ?: Names.dubTag(item.title),
        )
    }

    private fun yearsMatch(a: String?, b: String?): Boolean {
        if (a == null || b == null) return true
        val x = a.toIntOrNull() ?: return true
        val y = b.toIntOrNull() ?: return true
        return kotlin.math.abs(x - y) <= 1
    }

    /** Detects the same title arriving from different sites (remakes with distant years stay separate). */
    class Deduper {
        private val years = HashMap<String, MutableList<String?>>()
        fun add(item: MediaItem): Boolean {
            val k = item.kind.name + ":" + Names.titleKey(item.title)
            val ys = years.getOrPut(k) { mutableListOf() }
            val dup = ys.any { Catalog.yearsMatch(it, item.year) }
            ys += item.year
            return !dup
        }
    }

    /**
     * Titles and channels the app already knows that match what's typed: names starting with it
     * first, then names with a word starting with it.
     */
    fun suggest(typed: String, limit: Int = 8): List<String> {
        val q = typed.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        val names = LinkedHashSet<String>()
        synchronized(alternates) { alternates.values.forEach { m -> m.values.firstOrNull()?.let { names += it.title } } }
        channelCache?.second?.forEach { names += it.name }
        Store.history.forEach { names += it.item.title }
        Store.favorites.forEach { names += it.title }
        fun rank(n: String): Int {
            val l = n.lowercase()
            return when {
                l.startsWith(q) -> 0
                l.split(' ', '-', ':', '.').any { it.startsWith(q) } -> 1
                else -> 9
            }
        }
        return names.asSequence().map { it to rank(it) }.filter { it.second < 9 }
            .sortedWith(compareBy({ it.second }, { it.first.length }))
            .map { it.first }.distinctBy { it.lowercase() }.take(limit).toList()
    }

    fun remember(item: MediaItem) {
        if (item.kind != Kind.MOVIE && item.kind != Kind.SERIES) return
        val k = item.kind.name + ":" + Names.titleKey(item.title)
        synchronized(alternates) { alternates.getOrPut(k) { LinkedHashMap() }.putIfAbsent(item.key, item) }
    }

    /** Same title on other servers: from what has been seen plus a quick search. */
    suspend fun alternatesFor(item: MediaItem): List<MediaItem> = kotlinx.coroutines.withContext(Dispatchers.Default) {
        val key = item.kind.name + ":" + Names.titleKey(item.title)
        val keyNoYear = Names.titleKey(item.title)
        val found = LinkedHashMap<String, MediaItem>()
        synchronized(alternates) { alternates[key]?.values?.filter { yearsMatch(it.year, item.year) }?.forEach { found[it.key] = it } }
        val others = vodSources.filter { it.id != item.sourceId && usable(it.id) }
        others.map { s ->
            async { withTimeoutOrNull(6000) { runCatching { s.search(Names.tidyTitle(item.title)) }.getOrNull() } ?: emptyList() }
        }.awaitAll().flatten().map(::normalize).forEach { r ->
            if (r.kind != item.kind) return@forEach
            val sameTitle = Names.titleKey(r.title) == keyNoYear
            if (sameTitle && yearsMatch(r.year, item.year)) { found.putIfAbsent(r.key, r); remember(r) }
        }
        found.values.filter { it.key != item.key }
    }

    /**
     * Copies of a film in the file library (SAM FTP / DhakaFlix and its mirror): matched by title and year.
     * A folder gives its biggest video file. These count as servers like any other, so a film that's on
     * SAM FTP plays from there when the others can't be reached (e.g. on SAM's own network).
     */
    suspend fun fileCopies(item: MediaItem): List<Playable> = kotlinx.coroutines.withContext(Dispatchers.Default) {
        if (item.kind != Kind.MOVIE || !usable(files.id)) return@withContext emptyList()
        val want = Names.titleKey(item.title)
        val hits = withTimeoutOrNull(9000) { runCatching { files.search(Names.tidyTitle(item.title)) }.getOrNull() } ?: return@withContext emptyList()
        hits.filter { Names.titleKey(it.title) == want && yearsMatch(it.year, item.year) }.take(4).map { h ->
            async {
                if (h.kind == Kind.FILE) Playable(listOfNotNull(h.quality, h.subtitle).joinToString(" · ").ifBlank { "Play" }, h.ref, sourceId = files.id)
                else withTimeoutOrNull(6000) {
                    runCatching {
                        DirIndexRef.biggestVideo(h.ref)?.let { e ->
                            Playable(listOfNotNull(Names.quality(e.name), e.size?.let { Names.humanSize(it) }).joinToString(" · ").ifBlank { "Play" }, e.url, sourceId = files.id)
                        }
                    }.getOrNull()
                }
            }
        }.awaitAll().filterNotNull().distinctBy { it.url }
    }

    // ------------------------------------------------------------- home

    suspend fun homeExtras(): List<Row> = kotlinx.coroutines.withContext(Dispatchers.Default) {
        awaitChecked()
        listOf(circle, haat).filter { usable(it.id) }.map { s ->
            async { withTimeoutOrNull(12000) { runCatching { s.homeRows() }.getOrNull() } ?: emptyList() }
        }.awaitAll().flatten().map { r -> r.copy(items = r.items.map(::normalize).onEach(::remember)) }
    }

    // ------------------------------------------------------------ search

    data class SearchResult(
        val titles: List<MediaItem>, val files: List<MediaItem>, val channels: List<Channel>,
        /** set when nothing matched the spelling typed, and these are the results for a close title instead */
        val didYouMean: String? = null,
    )

    suspend fun search(query: String): SearchResult = kotlinx.coroutines.withContext(Dispatchers.Default) {
        val q = query.trim()
        val first = searchCore(q)
        if (first.titles.size >= 2 || q.length < 3) return@withContext first
        // Few or no matches: the title may be spelled another way ("Toofan" / "Tufan"). IMDb's suggestions
        // forgive spelling, so try the closest titles it knows and keep the first that is on the servers.
        val alts = runCatching { Meta.suggestTitles(q) }.getOrDefault(emptyList())
            .map { it.trim() }.filter { Names.titleKey(it) != Names.titleKey(q) }.distinctBy { Names.titleKey(it) }.take(3)
        for (alt in alts) {
            val r = runCatching { searchCore(alt, extras = false) }.getOrNull() ?: continue
            val hits = r.titles.filter { Names.titleKey(it.title).contains(Names.titleKey(alt).take(6)) }
            if (hits.isNotEmpty()) {
                return@withContext first.copy(titles = (hits + first.titles).distinctBy { it.key }, didYouMean = alt)
            }
        }
        first
    }

    /** "Movies with Shakib Khan": an actor's films and shows that are on the servers (null if [query] isn't an actor). */
    suspend fun actorSearch(query: String): Pair<String, List<MediaItem>>? = kotlinx.coroutines.withContext(Dispatchers.Default) {
        val (name, credits) = Meta.actorCredits(query) ?: return@withContext null
        val found = onServers(credits)
        if (found.isEmpty()) null else name to found
    }

    /** "More like this": TMDB's suggestions for [item] that are actually on the servers. */
    suspend fun moreLike(item: MediaItem): List<MediaItem> = kotlinx.coroutines.withContext(Dispatchers.Default) {
        val credits = Meta.similar(item.title, item.year, item.kind)
        onServers(credits).filter { Names.titleKey(it.title) != Names.titleKey(item.title) }
    }

    /** A genre page: TMDB's titles in the genre that are on the servers, one TMDB page (20) at a time. */
    private val genreCache = java.util.concurrent.ConcurrentHashMap<String, List<MediaItem>>()
    suspend fun genrePage(g: GenreDef, kind: Kind, filter: String, page: Int): List<MediaItem> = kotlinx.coroutines.withContext(Dispatchers.Default) {
        val ck = "${g.name}|$kind|$filter|$page"
        genreCache[ck]?.let { return@withContext it }
        val found = onServers(Meta.discover(g, kind, filter, page))
        genreCache[ck] = found
        found
    }

    /** "The Avengers Collection": every film in order, with the server copy when there is one. */
    suspend fun collection(item: MediaItem): Pair<String, List<Pair<Meta.Credit, MediaItem?>>>? = kotlinx.coroutines.withContext(Dispatchers.Default) {
        if (item.kind != Kind.MOVIE) return@withContext null
        val (name, parts) = Meta.collection(item.title, item.year) ?: return@withContext null
        val found = onServers(parts)
        val matched = parts.map { c ->
            c to (if (Names.titleKey(c.title) == Names.titleKey(item.title) && yearsMatch(item.year, c.year)) item
                  else found.firstOrNull { Names.titleKey(it.title) == Names.titleKey(c.title) && yearsMatch(it.year, c.year) })
        }
        // worth showing only when at least one other film is on the servers
        if (matched.count { it.second != null } < 2) null else name to matched
    }

    /** Looks each title up on the servers (4 at a time) and keeps the ones found, in the same order. */
    private suspend fun onServers(credits: List<Meta.Credit>): List<MediaItem> = kotlinx.coroutines.coroutineScope {
        val gate = kotlinx.coroutines.sync.Semaphore(4)
        credits.map { c ->
            async {
                gate.withPermit {
                    val r = withTimeoutOrNull(15_000) { runCatching { searchCore(c.title, extras = false) }.getOrNull() } ?: return@withPermit null
                    r.titles.firstOrNull { it.kind == c.kind && Names.titleKey(it.title) == Names.titleKey(c.title) && yearsMatch(it.year, c.year) }
                }
            }
        }.awaitAll().filterNotNull().distinctBy { it.key }
    }

    private suspend fun searchCore(q: String, extras: Boolean = true): SearchResult = kotlinx.coroutines.coroutineScope {
        awaitChecked()
        val chJob = async { if (extras) runCatching { channels() }.getOrDefault(emptyList()) else emptyList() }
        val jobs = vodSources.filter { usable(it.id) }.map { s ->
            async { withTimeoutOrNull(12000) { runCatching { s.search(q) }.getOrNull() } ?: emptyList() }
        }
        val fileJob = async { if (extras && usable(files.id)) withTimeoutOrNull(12000) { runCatching { files.search(q) }.getOrNull() } ?: emptyList() else emptyList() }
        val lists = jobs.awaitAll()
        val merged = LinkedHashMap<String, MediaItem>()
        val byTitle = HashMap<String, MutableList<String>>()   // title key -> merged keys, so merging stays fast with big lists
        val maxLen = minOf(lists.maxOfOrNull { it.size } ?: 0, 80)
        for (i in 0 until maxLen) for (l in lists) {
            val it2 = normalize(l.getOrNull(i) ?: continue)
            remember(it2)
            val tk = it2.kind.name + ":" + Names.titleKey(it2.title)
            val existingKey = byTitle[tk]?.firstOrNull { k -> yearsMatch(merged[k]?.year, it2.year) }
            if (existingKey == null) {
                val nk = tk + "#" + (it2.year ?: "")
                if (nk !in merged) byTitle.getOrPut(tk) { ArrayList() } += nk
                merged[nk] = it2
            }
            else {
                val ex = merged[existingKey]!!
                if (ex.poster == null && it2.poster != null) merged[existingKey] = it2.copy(year = it2.year ?: ex.year)
            }
        }
        val ql = q.lowercase()
        val ranked = merged.values.sortedWith(compareBy<MediaItem>(
            { if (it.title.lowercase() == ql) 0 else if (it.title.lowercase().startsWith(ql)) 1 else if (it.title.lowercase().contains(ql)) 2 else 3 },
            { -(it.year?.toIntOrNull() ?: 0) },
        ))
        val chs = chJob.await().filter { it.name.lowercase().contains(ql) }
        SearchResult(ranked, fileJob.await(), chs)
    }

    // ------------------------------------------------------------- live

    private var channelCache: Pair<Long, List<Channel>>? = null
    private val chLock = Mutex()

    suspend fun channels(force: Boolean = false): List<Channel> =
        kotlinx.coroutines.withContext(Dispatchers.Default) { channelsImpl(force) }

    private suspend fun channelsImpl(force: Boolean): List<Channel> {
      chLock.withLock {
        channelCache?.let { (t, v) -> if (!force && System.currentTimeMillis() - t < 15 * 60_000 && v.isNotEmpty()) return v }
        awaitChecked()
        val lists = coroutineScope {
            liveSources.filter { usable(it.id) }.map { s ->
                async { withTimeoutOrNull(15000) { runCatching { s.channels() }.getOrNull() } ?: emptyList() }
            }.awaitAll()
        }
        val merged = LinkedHashMap<String, MutableList<MediaItem>>()
        lists.flatten().forEach { c -> merged.getOrPut(ChannelGroups.channelKey(c.title).ifBlank { c.title }) { mutableListOf() } += c }
        val out = merged.values.map { streams ->
            val first = streams.first()
            Channel(
                name = streams.maxByOrNull { s -> if (s.title.any { it.isLowerCase() }) 1 else 0 }?.title ?: first.title,
                logo = streams.firstNotNullOfOrNull { it.poster },
                group = streams.firstOrNull { it.group != "Other" }?.group ?: first.group ?: "Other",
                streams = streams,
            )
        }.sortedWith(compareBy({ ChannelGroups.order.indexOf(it.group).let { i -> if (i < 0) 99 else i } }, { it.name.lowercase() }))
        if (out.isNotEmpty()) channelCache = System.currentTimeMillis() to out
        reportLoad(out.isNotEmpty())
        return out
      }
    }

    /** Forget everything cached so lists are fetched fresh from the servers. */
    fun clearCaches() {
        scope.launch(Dispatchers.Main) { loadsDone.intValue = 0; loadsWithContent.intValue = 0 }
        channelCache = null
        live.tufan.app.sources.DirIndex.clearCache()
        refreshStatus(reset = true)
    }

    fun channelPlayables(ch: Channel): List<Playable> = ch.streams.mapNotNull { s ->
        source(s.sourceId)?.playableFor(s)?.copy(title = ch.name)
    }

    // ------------------------------------------------------- details

    suspend fun detail(item: MediaItem): Detail = kotlinx.coroutines.withContext(Dispatchers.Default) {
        val s = source(item.sourceId) ?: return@withContext Detail(item)
        s.detail(item)
    }

    suspend fun resolve(p: Playable): Playable {
        if (p.resolveRef == null) return p
        val s = source(p.sourceId) ?: return p
        return s.resolve(p)
    }
}

/**
 * Servers that recently failed to play. They're tried last for the next half hour, so a dead
 * server isn't picked first again and again.
 */
object ServerHealth {
    private val deadUntil = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private fun key(urlOrSource: String) =
        if (urlOrSource.startsWith("http")) live.tufan.app.net.Urls.origin(urlOrSource) else "src:$urlOrSource"

    fun markDead(urlOrSource: String?) {
        if (urlOrSource.isNullOrBlank()) return
        deadUntil[key(urlOrSource)] = System.currentTimeMillis() + 30 * 60_000
    }
    fun markAlive(urlOrSource: String?) { if (!urlOrSource.isNullOrBlank()) deadUntil.remove(key(urlOrSource)) }
    fun isDead(urlOrSource: String?): Boolean {
        if (urlOrSource.isNullOrBlank()) return false
        val t = deadUntil[key(urlOrSource)] ?: return false
        if (t < System.currentTimeMillis()) { deadUntil.remove(key(urlOrSource)); return false }
        return true
    }
}


/** Small helper so Catalog doesn't depend on the directory reader's details. */
internal object DirIndexRef {
    suspend fun biggestVideo(folder: String) = live.tufan.app.sources.DirIndex.list(folder)
        .filter { !it.isDir && live.tufan.app.util.Names.isVideo(it.name) && !it.name.contains("sample", true) && !it.name.contains("trailer", true) }
        .maxByOrNull { it.size ?: 0L }
}
