package live.tufan.app.model

import org.json.JSONArray
import org.json.JSONObject

enum class Kind { MOVIE, SERIES, CHANNEL, FOLDER, FILE }

/**
 * One thing the user can see in a list: a movie, a series, a live channel,
 * a folder or a file on a file server. [ref] is the source-specific pointer
 * used to fetch details or a stream.
 */
data class MediaItem(
    val sourceId: String,
    val ref: String,
    val title: String,
    val kind: Kind,
    val poster: String? = null,
    val backdrop: String? = null,
    val year: String? = null,
    val quality: String? = null,
    val subtitle: String? = null,
    val group: String? = null,
) {
    val key: String get() = "$sourceId|$ref"

    fun toJson(): JSONObject = JSONObject().apply {
        put("s", sourceId); put("r", ref); put("t", title); put("k", kind.name)
        poster?.let { put("p", it) }; backdrop?.let { put("b", it) }
        year?.let { put("y", it) }; quality?.let { put("q", it) }
        subtitle?.let { put("st", it) }; group?.let { put("g", it) }
    }

    companion object {
        fun fromJson(o: JSONObject) = MediaItem(
            sourceId = o.getString("s"),
            ref = o.getString("r"),
            title = o.optString("t"),
            kind = runCatching { Kind.valueOf(o.optString("k")) }.getOrDefault(Kind.MOVIE),
            poster = o.optString("p").ifBlank { null },
            backdrop = o.optString("b").ifBlank { null },
            year = o.optString("y").ifBlank { null },
            quality = o.optString("q").ifBlank { null },
            subtitle = o.optString("st").ifBlank { null },
            group = o.optString("g").ifBlank { null },
        )
    }
}

/** Something that can be handed to the player. */
data class Playable(
    val title: String,
    val url: String,
    val live: Boolean = false,
    val headers: Map<String, String> = emptyMap(),
    val subtitles: List<String> = emptyList(),
    val label: String? = null,
    /** If set, the URL must be resolved by the source right before playing (e.g. tokens). */
    val resolveRef: String? = null,
    val sourceId: String? = null,
) {
    /** Stable key for progress tracking (the page for episodes that resolve later). */
    val progressKey: String get() = resolveRef ?: url

    fun toJson(): JSONObject = JSONObject().apply {
        put("t", title); put("u", url); put("l", live)
        put("s", JSONArray(subtitles)); label?.let { put("lb", it) }
        resolveRef?.let { put("r", it) }; sourceId?.let { put("src", it) }
    }

    companion object {
        fun fromJson(o: JSONObject) = Playable(
            title = o.optString("t"), url = o.optString("u"), live = o.optBoolean("l"),
            subtitles = o.optJSONArray("s")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList(),
            label = o.optString("lb").ifBlank { null }, resolveRef = o.optString("r").ifBlank { null },
            sourceId = o.optString("src").ifBlank { null },
        )
    }
}

data class Episode(
    val title: String,
    val playable: Playable,
    val thumb: String? = null,
    val number: Int? = null,
)

data class Season(val name: String, val episodes: List<Episode>)

data class Detail(
    val item: MediaItem,
    val description: String? = null,
    val genres: List<String> = emptyList(),
    val rating: String? = null,
    val runtime: String? = null,
    val cast: String? = null,
    /** Movie versions (qualities / dubs / parts). */
    val versions: List<Playable> = emptyList(),
    val seasons: List<Season> = emptyList(),
)

data class Row(
    val title: String,
    val items: List<MediaItem>,
    /** Key for "see all"; null if the row has no full listing. */
    val feedKey: String? = null,
    val wide: Boolean = false,
)

data class Page(val items: List<MediaItem>, val hasMore: Boolean)

fun List<MediaItem>.toJsonArray(): JSONArray = JSONArray().also { a -> forEach { a.put(it.toJson()) } }
