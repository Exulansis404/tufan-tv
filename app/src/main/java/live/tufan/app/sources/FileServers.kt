package live.tufan.app.sources

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import live.tufan.app.model.Kind
import live.tufan.app.model.MediaItem
import live.tufan.app.net.Http
import live.tufan.app.util.Names
import org.json.JSONObject

/**
 * A browsable collection on the file servers. [roots] are mirrors of the same
 * folder; the first one that answers is used.
 */
data class Shelf(
    val id: String,
    val title: String,
    val section: String,
    val roots: List<String>,
    val searchable: Boolean = false,
)

/**
 * The raw file servers (DhakaFlix / SAM FTP, Tufan's own mirror, Discovery CDN,
 * Circle index, Relax Time index) presented as one library of collections.
 */
class FileServerSource : Source("files", "Library") {
    override val probeUrl = "http://172.16.50.7/"

    private val df7 = "http://172.16.50.7/DHAKA-FLIX-7/"
    private val df8 = "http://172.16.50.8/DHAKA-FLIX-8/"
    private val df10 = "http://172.16.50.10/DHAKA-FLIX-10/"
    private val df12 = "http://172.16.50.12/DHAKA-FLIX-12/"
    private val df14 = "http://172.16.50.14/DHAKA-FLIX-14/"

    @Volatile private var circleCollections: List<Shelf> = emptyList()

    val collections: List<Shelf>
        get() = base + circleCollections

    private val base = listOf(
        // Movies (DhakaFlix with the Tufan mirror as a fallback)
        Shelf("en", "English Movies", "Movies", listOf("${df7}English%20Movies/", "http://10.247.249.2/English%20Movies/"), true),
        Shelf("en1080", "English Movies 1080p", "Movies", listOf("${df14}English%20Movies%20%281080p%29/", "http://10.247.249.2/English%20Movies%20%281080p%29/"), true),
        Shelf("imdb", "IMDb Top 250", "Movies", listOf("${df14}IMDb%20Top-250%20Movies/", "http://10.247.249.2/IMDb%20Top-250%20Movies/"), true),
        Shelf("hi", "Hindi Movies", "Movies", listOf("${df14}Hindi%20Movies/", "http://10.247.249.3/Hindi%20Movies/"), true),
        Shelf("south", "South Indian Movies", "Movies", listOf("${df14}SOUTH%20INDIAN%20MOVIES/South%20Movies/", "http://10.247.249.3/South%20Indian%20Movies/"), true),
        Shelf("southdub", "South Hindi Dubbed", "Movies", listOf("${df14}SOUTH%20INDIAN%20MOVIES/Hindi%20Dubbed/"), true),
        Shelf("kolkata", "Kolkata Bangla Movies", "Movies", listOf("${df7}Kolkata%20Bangla%20Movies/"), true),
        Shelf("ray", "Satyajit Ray Films", "Movies", listOf("${df7}Kolkata%20Bangla%20Movies/Satyajit%20Ray%20Films/")),
        Shelf("bd", "Bangladeshi Movies", "Movies", listOf("http://10.247.249.4/BANGLA/BANGLA-%28Bangladesh%29/Bangladeshi%20Movies/")),
        Shelf("anim", "Animation Movies", "Movies", listOf("${df14}Animation%20Movies/", "http://10.247.249.4/Animation%20Movies/"), true),
        Shelf("anim1080", "Animation 1080p", "Movies", listOf("${df14}Animation%20Movies%20%281080p%29/", "http://10.247.249.4/Animation%20Movies%20%281080p%29/"), true),
        Shelf("foreign", "Foreign Language Movies", "Movies", listOf("${df7}Foreign%20Language%20Movies/", "http://10.247.249.2/Foreign%20Language%20Movies/"), true),
        Shelf("3d", "3D Movies", "Movies", listOf("${df7}3D%20Movies/", "http://10.247.249.4/3D%20Movies/"), true),
        // Series & shows
        Shelf("tv", "TV & Web Series", "Series & Shows", listOf("${df12}TV-WEB-Series/", "http://10.247.249.21/"), true),
        Shelf("korean", "Korean Drama & Web Series", "Series & Shows", listOf("${df14}KOREAN%20TV%20%26%20WEB%20Series/", "http://10.247.249.21/KOREAN%20TV%20WEB%20Series/"), true),
        Shelf("anime", "Anime & Cartoon Series", "Series & Shows", listOf("${df10}Anime%20%26%20Cartoon%20TV%20Series/", "http://10.247.249.4/Anime%20%26%20Cartoon%20TV%20Series/"), true),
        Shelf("docu", "Documentary", "Series & Shows", listOf("${df10}Documentary/", "http://10.247.249.22/Documentary/"), true),
        Shelf("wwe", "WWE & AEW Wrestling", "Series & Shows", listOf("${df10}WWE%20%26%20AEW%20Wrestling/", "http://10.247.249.22/WWE%20%26%20AEW%20Wrestling/"), true),
        Shelf("awards", "Awards & TV Shows", "Series & Shows", listOf("${df10}Awards%20%26%20TV%20Shows/", "http://10.247.249.22/Awards%20%26%20TV%20Shows/"), true),
        Shelf("dhindi", "Hindi Web Series", "Series & Shows", listOf("https://cdn2.discoveryftp.net/Hindi%20Web%20Series/")),
        Shelf("dbangla", "Bangla Web Series", "Series & Shows", listOf("https://cdn2.discoveryftp.net/Bangla%20Web%20Series/")),
        Shelf("ddub", "Dubbed TV Series", "Series & Shows", listOf("https://cdn2.discoveryftp.net/Dubbed%20Tv%20Series/")),
        Shelf("dforeign", "Foreign TV Series", "Series & Shows", listOf("https://cdn5.discoveryftp.net/Foreign%20Tv%20Series/")),
        Shelf("dtamil", "Tamil Web Series", "Series & Shows", listOf("https://cdn2.discoveryftp.net/Tamil%20Web%20Series/")),
        // More servers
        Shelf("dmov", "Discovery · Hindi Movies", "More servers", listOf("https://cdn1.discoveryftp.net/Movies/Hindi/")),
        Shelf("dmovbn", "Discovery · Bangla Movies", "More servers", listOf("https://cdn1.discoveryftp.net/Movies/Bangla/")),
        Shelf("dmoven", "Discovery · English Movies", "More servers", listOf("https://cdn4.discoveryftp.net/Movies/English/")),
        Shelf("dmovta", "Discovery · Tamil Movies", "More servers", listOf("https://cdn1.discoveryftp.net/Movies/Tamil/")),
        Shelf("relax", "Relax Time Index", "More servers", listOf("http://10.100.100.10/index/")),
        Shelf("tutorial", "Tutorials", "More servers", listOf("${df10}Tutorial/", "http://10.247.249.22/Tutorial/")),
    )

    /** DhakaFlix roots that support h5ai search. */
    private val searchRoots = listOf(df7, df14, df12, df10)

    /** Adds Circle's own file indexes (fetched from its API). */
    suspend fun loadCircleIndexes() {
        if (circleCollections.isNotEmpty()) return
        val found = mutableListOf<Shelf>()
        runCatching {
            val o = JSONObject(Http.get("http://new.circleftp.net:5000/api/index-links"))
            val groups = o.optJSONArray("indexLinks") ?: return
            for (i in 0 until groups.length()) {
                val g = groups.optJSONObject(i) ?: continue
                val children = g.optJSONArray("children") ?: continue
                for (j in 0 until children.length()) {
                    val c = children.optJSONObject(j) ?: continue
                    val link = c.optString("link")
                    val name = c.optString("name").trim()
                    if (link.isBlank() || name.isBlank()) continue
                    if (listOf("game", "software", "apps", "ebook", "comic").any { name.contains(it, true) }) continue
                    found += Shelf("c$i-$j", "Circle · $name", "More servers", listOf(link))
                }
            }
        }
        circleCollections = found.distinctBy { it.id }
    }

    /** Picks the first reachable root of a collection. */
    suspend fun rootFor(c: Shelf): String? {
        for (r in c.roots) {
            val ok = withTimeoutOrNull(5000) { runCatching { DirIndex.list(r) }.isSuccess } ?: false
            if (ok) return r
        }
        return null
    }

    fun entryToItem(e: DirEntry): MediaItem = MediaItem(
        sourceId = id, ref = e.url,
        title = if (e.isDir) e.name else Names.cleanTitle(e.name),
        kind = if (e.isDir) Kind.FOLDER else Kind.FILE,
        year = Names.year(e.name),
        quality = Names.quality(e.name),
        subtitle = if (e.isDir) null else Names.humanSize(e.size),
    )

    override suspend fun search(query: String): List<MediaItem> = coroutineScope {
        val results = searchRoots.map { root ->
            async { withTimeoutOrNull(9000) { runCatching { DirIndex.h5aiSearch(root, query) }.getOrNull() } ?: emptyList() }
        }.awaitAll().flatten()
        // Prefer folders that directly match (movie folders), then loose video files.
        val folders = results.filter { it.isDir }
        val files = results.filter { !it.isDir && Names.isVideo(it.name) }
            .filter { f -> folders.none { f.url.startsWith(it.url) } }
        (folders.take(40) + files.take(30)).map { e ->
            val it2 = entryToItem(e)
            if (e.isDir) it2.copy(title = Names.cleanTitle(e.name), kind = Kind.FOLDER) else it2
        }
    }
}
