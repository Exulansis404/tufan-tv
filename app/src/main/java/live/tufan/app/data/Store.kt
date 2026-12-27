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
    /** Series only: how far through the season (0..1), or -1 when unknown. */
    val seasonProgress: Float = -1f,
    /** Series only: the newest episode there was has been watched. */
    val caughtUp: Boolean = false,
) {
    val progress: Float get() = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
}

/** Small persistent store: favourites, watch history, resume points and settings. */
object Store {
    private lateinit var prefs: SharedPreferences

    val favorites = mutableStateListOf<MediaItem>()
    val history = mutableStateListOf<HistoryEntry>()
    /** Last searches, newest first. */
    val recentSearches = mutableStateListOf<String>()
    val engine = mutableStateOf("auto")          // auto | exo | vlc
    /** Subtitle text size: 0 = normal, 1 = large, 2 = extra large */
    val subtitleSize = mutableStateOf(0)
    /** TV Live guide: play a small, silent preview of the highlighted channel. */
    val livePreview = mutableStateOf(true)
    val tmdbKey = mutableStateOf("")
    val hiddenSources = mutableStateListOf<String>()
    val favChannels = mutableStateListOf<String>()
    val startWithLastChannel = mutableStateOf(false)
    /** Bumped whenever watch progress changes so posters/episode rows refresh. */
    val progressVersion = mutableStateOf(0)
    private val firstSeen = HashMap<String, Long>()
    private var firstSeenBaseline = 0L
    private var firstSeenDirty = 0

    fun init(ctx: Context) {
        prefs = ctx.getSharedPreferences("tufan", Context.MODE_PRIVATE)
        engine.value = prefs.getString("engine", "auto") ?: "auto"
        subtitleSize.value = prefs.getInt("subSize", 0)
        livePreview.value = prefs.getBoolean("livePreview", true)
        // previews while browsing: on, except on low-memory TVs where they could make browsing stutter
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        val lowEnd = am.isLowRamDevice || am.memoryClass < 192
        previews.value = prefs.getBoolean("previews", !lowEnd)
        previewSound.value = prefs.getBoolean("previewSound", true)
        recentSearches.clear()
        prefs.getString("recentSearches", null)?.split('\n')?.filter { it.isNotBlank() }?.let { recentSearches.addAll(it) }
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
                    o.optDouble("sp", -1.0).toFloat(), o.optBoolean("c"),
                )
            }
        }
        runCatching {
            val a = JSONArray(prefs.getString("favch", "[]"))
            for (i in 0 until a.length()) favChannels += a.getString(i)
        }
        startWithLastChannel.value = prefs.getBoolean("startLast2", false)
        runCatching {
            val o = JSONObject(prefs.getString("seen", "{}") ?: "{}")
            o.keys().forEach { k -> firstSeen[k] = o.optLong(k) }
        }
        firstSeenBaseline = prefs.getLong("seenBase", 0L).let {
            if (it == 0L) System.currentTimeMillis().also { now -> prefs.edit().putLong("seenBase", now).apply() } else it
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

    fun saveProgress(
        item: MediaItem, position: Long, duration: Long, episodeLabel: String?, playUrl: String?,
        seasonProgress: Float = -1f, caughtUp: Boolean = false,
    ) {
        val idx = history.indexOfFirst { it.item.key == item.key }
        if (idx >= 0) history.removeAt(idx)
        newEpisode.remove(item.key)
        history.add(0, HistoryEntry(item, position, duration, episodeLabel, playUrl, System.currentTimeMillis(), seasonProgress, caughtUp))
        // Watch history: anything watched for more than a minute (or finished)
        if (position >= 60_000 || (position == 0L && duration == 0L) || caughtUp) {
            val last = watchLogList().firstOrNull()
            if (last == null || last.item.key != item.key || System.currentTimeMillis() - last.time > 60_000 || last.label != episodeLabel)
                logWatched(item, if (position == 0L && duration == 0L) null else episodeLabel)
        }
        while (history.size > 60) history.removeAt(history.size - 1)
        persistHistory()
    }

    fun removeHistory(item: MediaItem) {
        newEpisode.remove(item.key)
        history.removeAll { it.item.key == item.key }
        persistHistory()
    }

    fun clearHistory() {
        history.clear(); persistHistory()
    }

    private fun persistHistory() {
        runCatching { live.tufan.app.util.WatchNext.requestSync(live.tufan.app.App.instance) }
        val a = JSONArray()
        history.forEach { h ->
            a.put(JSONObject().apply {
                put("i", h.item.toJson()); put("p", h.position); put("d", h.duration)
                put("e", h.episodeLabel ?: ""); put("u", h.playUrl ?: ""); put("t", h.time)
                put("sp", h.seasonProgress.toDouble()); put("c", h.caughtUp)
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

    fun addRecentSearch(q: String) {
        val t = q.trim()
        if (t.length < 2) return
        recentSearches.removeAll { it.equals(t, ignoreCase = true) }
        recentSearches.add(0, t)
        while (recentSearches.size > 8) recentSearches.removeAt(recentSearches.size - 1)
        prefs.edit().putString("recentSearches", recentSearches.joinToString("\n")).apply()
    }

    fun clearRecentSearches() {
        recentSearches.clear()
        prefs.edit().remove("recentSearches").apply()
    }

    fun setLivePreview(v: Boolean) {
        livePreview.value = v; prefs.edit().putBoolean("livePreview", v).apply()
    }

    fun setSubtitleSize(v: Int) {
        subtitleSize.value = v; prefs.edit().putInt("subSize", v).apply()
    }

    fun setTmdbKey(v: String) {
        tmdbKey.value = v.trim(); prefs.edit().putString("tmdb", v.trim()).apply()
    }

    fun toggleSource(id: String) {
        if (hiddenSources.contains(id)) hiddenSources.remove(id) else hiddenSources.add(id)
        prefs.edit().putString("hidden", JSONArray(hiddenSources.toList()).toString()).apply()
    }

    fun metaCache(): SharedPreferences = prefs

    // ------------------------------------------------------------ watch progress

    private fun h(url: String) = url.hashCode().toString()

    fun durationOf(url: String): Long = prefs.getLong("dur:" + h(url), 0L)

    fun isWatched(url: String): Boolean = prefs.getBoolean("w:" + h(url), false)

    /** 0..1 progress for one stream URL (episode or movie), 1 when watched. */
    fun progressOf(url: String): Float {
        if (isWatched(url)) return 1f
        val d = durationOf(url); val p = resumePosition(url)
        return if (d > 0 && p > 0) (p.toFloat() / d).coerceIn(0f, 1f) else 0f
    }

    fun recordPosition(url: String, pos: Long, dur: Long, finished: Boolean) {
        val e = prefs.edit()
        if (dur > 0) e.putLong("dur:" + h(url), dur)
        if (finished) { e.putBoolean("w:" + h(url), true); e.putLong("pos:" + h(url), 0) }
        else e.putLong("pos:" + h(url), pos)
        e.apply()
        progressVersion.value++
    }

    /**
     * Progress shown on a poster. Movies: from Continue watching, or 1 (the green check) once finished.
     * Series never get the check: their line shows how far through the season you are.
     */
    fun itemProgress(item: MediaItem): Float {
        val series = item.kind == live.tufan.app.model.Kind.SERIES
        history.firstOrNull { it.item.key == item.key }?.let { h ->
            if (!series) return h.progress
            val p = if (h.caughtUp) 1f else if (h.seasonProgress >= 0f) h.seasonProgress else h.progress
            return p.coerceIn(0.02f, 0.999f)
        }
        if (series) return 0f
        return if (prefs.getBoolean("wi:" + item.key.hashCode(), false)) 1f else 0f
    }

    /** Tick or untick one episode (long-press on an episode). */
    fun setWatched(url: String, watched: Boolean) {
        val e = prefs.edit()
        if (watched) e.putBoolean("w:" + h(url), true) else e.remove("w:" + h(url))
        e.putLong("pos:" + h(url), 0)
        e.apply()
        progressVersion.value++
    }

    /** Caught-up series in Continue watching whose site has added the next episode since. */
    val newEpisode = androidx.compose.runtime.mutableStateMapOf<String, Boolean>()

    fun markItemWatched(item: MediaItem) {
        prefs.edit().putBoolean("wi:" + item.key.hashCode(), true).apply()
        progressVersion.value++
        logWatched(item, null)
    }

    /** One line of Watch history: the title, what you watched of it (an episode), and when. */
    data class Watched(val item: MediaItem, val label: String?, val time: Long)

    /** Everything you've watched, newest first (one line per title, up to 300). */
    val watchLog = androidx.compose.runtime.mutableStateListOf<Watched>()
    private var watchLogLoaded = false
    fun watchLogList(): List<Watched> {
        if (!watchLogLoaded) {
            watchLogLoaded = true
            runCatching {
                val a = org.json.JSONArray(prefs.getString("watchLog", "[]"))
                for (i in 0 until a.length()) a.optJSONObject(i)?.let { o ->
                    watchLog += Watched(MediaItem.fromJson(o.getJSONObject("i")), o.optString("l").ifBlank { null }, o.optLong("t"))
                }
            }
        }
        return watchLog
    }
    fun logWatched(item: MediaItem, label: String?) {
        watchLogList()
        val old = watchLog.firstOrNull { it.item.key == item.key }
        watchLog.removeAll { it.item.key == item.key }
        watchLog.add(0, Watched(item, label ?: old?.label, System.currentTimeMillis()))
        while (watchLog.size > 300) watchLog.removeAt(watchLog.lastIndex)
        saveWatchLog()
    }
    fun forgetWatched(key: String) { watchLogList(); watchLog.removeAll { it.item.key == key }; saveWatchLog() }
    fun clearWatchLog() { watchLogList(); watchLog.clear(); saveWatchLog() }
    private fun saveWatchLog() {
        val a = org.json.JSONArray()
        watchLog.forEach { w -> a.put(org.json.JSONObject().put("i", w.item.toJson()).put("l", w.label ?: "").put("t", w.time)) }
        prefs.edit().putString("watchLog", a.toString()).apply()
    }

    // ------------------------------------------------------------ per-title preferences

    /** Remembered audio/subtitle language and server for a title (series keep them across episodes). */
    data class TitlePrefs(val audio: String? = null, val subtitle: String? = null, val subtitlesOff: Boolean = false, val source: String? = null, val boost: Boolean = false)

    private fun prefKey(item: MediaItem) = "tp:" + live.tufan.app.util.Names.titleKey(item.title)

    fun titlePrefs(item: MediaItem): TitlePrefs {
        val o = runCatching { JSONObject(prefs.getString(prefKey(item), "{}") ?: "{}") }.getOrNull() ?: return TitlePrefs()
        return TitlePrefs(o.optString("a").ifBlank { null }, o.optString("s").ifBlank { null }, o.optBoolean("off"), o.optString("src").ifBlank { null }, o.optBoolean("b"))
    }

    fun updateTitlePrefs(item: MediaItem, f: (TitlePrefs) -> TitlePrefs) {
        val n = f(titlePrefs(item))
        prefs.edit().putString(prefKey(item), JSONObject().apply {
            put("a", n.audio ?: ""); put("s", n.subtitle ?: ""); put("off", n.subtitlesOff); put("src", n.source ?: ""); put("b", n.boost)
        }.toString()).apply()
    }

    // ------------------------------------------------------------ live TV

    fun isFavChannel(key: String) = favChannels.contains(key)

    fun toggleFavChannel(key: String) {
        if (favChannels.contains(key)) favChannels.remove(key) else favChannels.add(0, key)
        prefs.edit().putString("favch", JSONArray(favChannels.toList()).toString()).apply()
    }

    /** The last 8 channels watched, newest first: channel key to when (ms). */
    val recentChannels = androidx.compose.runtime.mutableStateListOf<Pair<String, Long>>()
    private fun loadRecentChannels() {
        recentChannels.clear()
        runCatching {
            val a = org.json.JSONArray(prefs.getString("recentch", "[]"))
            for (i in 0 until a.length()) a.optJSONObject(i)?.let { o -> recentChannels += o.optString("k") to o.optLong("t") }
        }
    }
    fun addRecentChannel(key: String) {
        if (recentChannels.isEmpty() && prefs.contains("recentch")) loadRecentChannels()
        recentChannels.removeAll { it.first == key }
        recentChannels.add(0, key to System.currentTimeMillis())
        while (recentChannels.size > 8) recentChannels.removeAt(recentChannels.lastIndex)
        val a = org.json.JSONArray()
        recentChannels.forEach { (k, t) -> a.put(org.json.JSONObject().put("k", k).put("t", t)) }
        prefs.edit().putString("recentch", a.toString()).apply()
    }
    fun recentChannelList(): List<Pair<String, Long>> {
        if (recentChannels.isEmpty() && prefs.contains("recentch")) loadRecentChannels()
        return recentChannels.toList()
    }

    /** Night mode in the player: stays on until it's switched off. */
    /** The last real streaming speed seen from each server (by name), for Settings > Servers. */
    fun recordSpeed(server: String, bitsPerSecond: Long) {
        val o = runCatching { org.json.JSONObject(prefs.getString("speeds", "{}")) }.getOrDefault(org.json.JSONObject())
        o.put(server, org.json.JSONObject().put("bps", bitsPerSecond).put("t", System.currentTimeMillis()))
        prefs.edit().putString("speeds", o.toString()).apply()
    }
    /** Server name to (bits per second, when). */
    fun speeds(): Map<String, Pair<Long, Long>> = runCatching {
        val o = org.json.JSONObject(prefs.getString("speeds", "{}"))
        o.keys().asSequence().associateWith { k -> o.getJSONObject(k).let { it.optLong("bps") to it.optLong("t") } }
    }.getOrDefault(emptyMap())

    /** Switch the TV to the movie's frame rate while it plays (smoother pans). */
    var matchFrameRate: Boolean
        get() = prefs.getBoolean("matchFps", true)
        set(v) { prefs.edit().putBoolean("matchFps", v).apply() }

    var nightMode: Boolean
        get() = prefs.getBoolean("nightMode", false)
        set(v) { prefs.edit().putBoolean("nightMode", v).apply() }

    /** Netflix-style previews while browsing (TV). */
    val previews = androidx.compose.runtime.mutableStateOf(true)
    fun setPreviews(on: Boolean) { previews.value = on; prefs.edit().putBoolean("previews", on).apply() }
    /** Previews play with sound (fades in, a little quieter than normal). */
    val previewSound = androidx.compose.runtime.mutableStateOf(true)
    fun setPreviewSound(on: Boolean) { previewSound.value = on; prefs.edit().putBoolean("previewSound", on).apply() }

    var lastChannel: String?
        get() = prefs.getString("lastch", null)
        set(v) { prefs.edit().putString("lastch", v).apply() }

    fun setStartWithLastChannel(v: Boolean) {
        startWithLastChannel.value = v; prefs.edit().putBoolean("startLast2", v).apply()
    }

    // ------------------------------------------------------------ "new this week"

    /** Records when a title was first seen; returns that time. */
    fun seen(key: String): Long = synchronized(firstSeen) {
        firstSeen[key] ?: System.currentTimeMillis().also {
            firstSeen[key] = it
            if (++firstSeenDirty >= 25) flushSeen()
        }
    }

    /** True if the title appeared on a server in the last 7 days (after the app's first day). */
    fun isNew(key: String): Boolean {
        val t = synchronized(firstSeen) { firstSeen[key] } ?: return false
        return t > firstSeenBaseline + 12 * 3600_000L && System.currentTimeMillis() - t < 7 * 24 * 3600_000L
    }

    fun flushSeen() = synchronized(firstSeen) {
        firstSeenDirty = 0
        if (firstSeen.size > 6000) {
            firstSeen.entries.sortedBy { it.value }.take(firstSeen.size - 5000).forEach { firstSeen.remove(it.key) }
        }
        val o = JSONObject(); firstSeen.forEach { (k, v) -> o.put(k, v) }
        prefs.edit().putString("seen", o.toString()).apply()
    }
}
