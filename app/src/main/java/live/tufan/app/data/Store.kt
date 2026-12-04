package live.tufan.app.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import live.tufan.app.model.MediaItem
import org.json.JSONArray
import org.json.JSONObject

/** Something the user watched, with where they stopped. */
data class HistoryEntry(
    val item: MediaItem,
    val position: Long,
    val duration: Long,
    val episodeLabel: String?,
    val playUrl: String?,
    val time: Long,
) {
    val progress: Float get() = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
}

/** Small persistent store: favourites, watch history, resume points and settings. */
object Store {
    private lateinit var prefs: SharedPreferences

    val favorites = mutableStateListOf<MediaItem>()
    val history = mutableStateListOf<HistoryEntry>()
    val engine = mutableStateOf("auto")          // auto | exo | vlc
    val tmdbKey = mutableStateOf("")
    val hiddenSources = mutableStateListOf<String>()

    fun init(ctx: Context) {
        prefs = ctx.getSharedPreferences("tufan", Context.MODE_PRIVATE)
        engine.value = prefs.getString("engine", "auto") ?: "auto"
        tmdbKey.value = (prefs.getString("tmdb", "") ?: "").ifBlank { live.tufan.app.BuildConfig.TMDB_KEY }
        runCatching {
            val a = JSONArray(prefs.getString("fav", "[]"))
            for (i in 0 until a.length()) favorites += MediaItem.fromJson(a.getJSONObject(i))
        }
        runCatching {
            val a = JSONArray(prefs.getString("hist", "[]"))
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                history += HistoryEntry(
                    MediaItem.fromJson(o.getJSONObject("i")), o.optLong("p"), o.optLong("d"),
                    o.optString("e").ifBlank { null }, o.optString("u").ifBlank { null }, o.optLong("t"),
                )
            }
        }
        runCatching {
            val a = JSONArray(prefs.getString("hidden", "[]"))
            for (i in 0 until a.length()) hiddenSources += a.getString(i)
        }
    }

    fun isFavorite(item: MediaItem) = favorites.any { it.key == item.key }

    fun toggleFavorite(item: MediaItem) {
        val idx = favorites.indexOfFirst { it.key == item.key }
        if (idx >= 0) favorites.removeAt(idx) else favorites.add(0, item)
        prefs.edit().putString("fav", JSONArray().also { a -> favorites.forEach { a.put(it.toJson()) } }.toString()).apply()
    }

    fun saveProgress(item: MediaItem, position: Long, duration: Long, episodeLabel: String?, playUrl: String?) {
        val idx = history.indexOfFirst { it.item.key == item.key }
        if (idx >= 0) history.removeAt(idx)
        history.add(0, HistoryEntry(item, position, duration, episodeLabel, playUrl, System.currentTimeMillis()))
        while (history.size > 60) history.removeAt(history.size - 1)
        persistHistory()
    }

    fun removeHistory(item: MediaItem) {
        history.removeAll { it.item.key == item.key }
        persistHistory()
    }

    fun clearHistory() {
        history.clear(); persistHistory()
    }

    private fun persistHistory() {
        val a = JSONArray()
        history.forEach { h ->
            a.put(JSONObject().apply {
                put("i", h.item.toJson()); put("p", h.position); put("d", h.duration)
                put("e", h.episodeLabel ?: ""); put("u", h.playUrl ?: ""); put("t", h.time)
            })
        }
        prefs.edit().putString("hist", a.toString()).apply()
    }

    /** Resume points keyed by stream URL (covers individual episodes). */
    fun resumePosition(url: String): Long = prefs.getLong("pos:" + url.hashCode(), 0L)

    fun setResumePosition(url: String, pos: Long) {
        prefs.edit().putLong("pos:" + url.hashCode(), pos).apply()
    }

    fun setEngine(v: String) {
        engine.value = v; prefs.edit().putString("engine", v).apply()
    }

    fun setTmdbKey(v: String) {
        tmdbKey.value = v.trim(); prefs.edit().putString("tmdb", v.trim()).apply()
    }

    fun toggleSource(id: String) {
        if (hiddenSources.contains(id)) hiddenSources.remove(id) else hiddenSources.add(id)
        prefs.edit().putString("hidden", JSONArray(hiddenSources.toList()).toString()).apply()
    }

    fun metaCache(): SharedPreferences = prefs
}
