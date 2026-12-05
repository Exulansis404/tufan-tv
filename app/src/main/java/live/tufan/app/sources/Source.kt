package live.tufan.app.sources

import live.tufan.app.model.Detail
import live.tufan.app.model.MediaItem
import live.tufan.app.model.Page
import live.tufan.app.model.Playable
import live.tufan.app.model.Row

/**
 * A content provider. Every website behind Tufan is wrapped by one Source so the
 * rest of the app never needs to know where something came from.
 */
abstract class Source(val id: String, val name: String) {
    /** URL used to check whether the source is reachable from the current network. */
    abstract val probeUrl: String

    /** A paged list identified by a source-specific feed id (see Catalog for the mapping). */
    open suspend fun feed(feedId: String, page: Int): Page = Page(emptyList(), false)

    open suspend fun search(query: String): List<MediaItem> = emptyList()

    open suspend fun detail(item: MediaItem): Detail = Detail(item)

    /** Turns a Playable whose URL needs refreshing (tokens etc.) into a playable URL. */
    open suspend fun resolve(p: Playable): Playable = p

    /** Live channels offered by this source. */
    open suspend fun channels(): List<MediaItem> = emptyList()

    /** Direct playable for a channel or file item. */
    open fun playableFor(item: MediaItem): Playable =
        Playable(item.title, item.ref, live = item.kind == live.tufan.app.model.Kind.CHANNEL, sourceId = id)

    /** Extra rows for the home screen (trending, featured...). */
    open suspend fun homeRows(): List<Row> = emptyList()
}

/** Canonical channel groups so channels from different providers line up. */
object ChannelGroups {
    val order = listOf("Sports", "Bangla", "News", "Hindi", "Movies", "English", "Kids", "Music", "Religious", "Other")

    fun normalize(raw: String?, name: String): String {
        val r = (raw ?: "").lowercase()
        val n = name.lowercase()
        return when {
            r.contains("sport") || listOf("sport", "ten ", "ten1", "ten 1", "cricket", "willow", "bein", "ptv sports", "t sports", "tsports", "eurosport", "a sports", "asports").any { n.contains(it) } -> "Sports"
            r.contains("news") || listOf("news", "somoy", "jamuna", "ekattor", "independent", "channel 24", "dbc", "al jazeera", "aljazeera", "bbc world", "cnn").any { n.contains(it) } -> "News"
            r.contains("kid") || r.contains("cartoon") || listOf("cartoon", "pogo", "kids", "nick", "disney", "hungama", "duronto").any { n.contains(it) } -> "Kids"
            r.contains("music") || listOf("9xm", "music", "sangeet", "mtv", "b4u music").any { n.contains(it) } -> "Music"
            listOf("makkah", "madinah", "peace tv", "quran", "islam").any { n.contains(it) } -> "Religious"
            r.contains("bangla") || listOf("btv", "ntv", "rtv", "atn", "channel i", "channeli", "banglavision", "boishakhi", "maasranga", "deepto", "desh tv", "deshtv", "gazi", "nagorik", "satv", "channel 9", "bangla tv", "jalsha", "zee bangla", "colors bangla", "sony aath", "aakash", "etv").any { n.contains(it) } -> "Bangla"
            r.contains("movie") || listOf("movies", "cinema", "max", "pix", "gold", "and picture", "&pictures", "hbo").any { n.contains(it) } -> "Movies"
            r.contains("hindi") || r.contains("indian") || listOf("star plus", "sony", "colors", "zee", "&tv", "sab").any { n.contains(it) } -> "Hindi"
            r.contains("english") || r.contains("entertain") || listOf("discovery", "nat geo", "national geographic", "animal planet", "tlc", "history", "travel").any { n.contains(it) } -> "English"
            r.contains("bangla") -> "Bangla"
            else -> "Other"
        }
    }

    /** Normalized channel name used to merge the same channel from different providers. */
    fun channelKey(name: String): String {
        val k = name.lowercase()
            .replace(Regex("""\b(hd|sd|live|tv|channel)\b"""), "")
            .replace(Regex("""[^a-z0-9]"""), "")
        return KEY_ALIASES[k] ?: k
    }

    /** Same channel written differently by different servers ("Channel I" / "ChannelI"). */
    private val KEY_ALIASES = mapOf("channeli" to "i")
}
