package live.tufan.app.util

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.tvprovider.media.tv.TvContractCompat
import androidx.tvprovider.media.tv.WatchNextProgram
import live.tufan.app.data.Store
import live.tufan.app.model.Kind
import live.tufan.app.ui.MainActivity

/**
 * Puts Tufan's Continue watching on the Google TV / Android TV home screen ("Continue watching" / "Play next"
 * row, next to other apps). Selecting one opens Tufan and resumes it. Titles the person removed from that row
 * stay removed.
 */
object WatchNext {
    private val lock = Any()
    @Volatile private var pending: Thread? = null

    /** Called whenever Continue watching changes; syncs a moment later, off the main thread. */
    fun requestSync(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        if (!ctx.packageManager.hasSystemFeature("android.software.leanback")) return
        val app = ctx.applicationContext
        synchronized(lock) {
            pending?.interrupt()
            pending = Thread {
                try { Thread.sleep(3000) } catch (_: InterruptedException) { return@Thread }
                runCatching { sync(app) }
            }.apply { isDaemon = true; start() }
        }
    }

    private fun sync(ctx: Context) {
        val cr = ctx.contentResolver
        val prefs = ctx.getSharedPreferences("tufan_watchnext", Context.MODE_PRIVATE)
        // titles the person removed from the home-screen row, and when
        val blocked = prefs.getStringSet("blocked", emptySet())!!.mapNotNull { e -> e.substringBeforeLast('|').takeIf { it.isNotEmpty() }?.let { it to (e.substringAfterLast('|').toLongOrNull() ?: 0L) } }.toMap().toMutableMap()
        // what we put there last time: note the ones the person removed, then clear ours
        val old = prefs.getString("ids", "")!!.split(',').mapNotNull { it.toLongOrNull() }
        old.forEach { id ->
            val uri = TvContractCompat.buildWatchNextProgramUri(id)
            runCatching {
                cr.query(uri, null, null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val p = WatchNextProgram.fromCursor(c)
                        if (!p.isBrowsable) p.internalProviderId?.let { blocked[it] = System.currentTimeMillis() }
                    }
                }
            }
            runCatching { cr.delete(uri, null, null) }
        }
        val history = Store.history.toList().take(10)
        // a title removed from the home screen comes back only once it's watched again after that
        history.forEach { h -> blocked[h.item.key]?.let { t -> if (h.time > t) blocked.remove(h.item.key) } }
        blocked.keys.retainAll(history.map { it.item.key }.toSet())
        val ids = mutableListOf<Long>()
        history.filter { it.item.key !in blocked && it.playUrl != null }.forEach { h ->
            val series = h.item.kind == Kind.SERIES
            val next = series && h.duration == 0L
            val art = h.item.backdrop ?: h.item.poster
            val open = Intent(ctx, MainActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                putExtra("resume", h.item.key)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            val b = WatchNextProgram.Builder()
                .setType(if (series) TvContractCompat.WatchNextPrograms.TYPE_TV_EPISODE else TvContractCompat.WatchNextPrograms.TYPE_MOVIE)
                .setWatchNextType(if (next) TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_NEXT else TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE)
                .setLastEngagementTimeUtcMillis(h.time)
                .setTitle(h.item.title)
                .setInternalProviderId(h.item.key)
                .setIntentUri(Uri.parse(open.toUri(Intent.URI_INTENT_SCHEME)))
                .setPosterArtUri(Uri.parse(art ?: "android.resource://${ctx.packageName}/drawable/tv_banner"))
                .setPosterArtAspectRatio(if (art == h.item.poster && art != null) TvContractCompat.PreviewPrograms.ASPECT_RATIO_2_3 else TvContractCompat.PreviewPrograms.ASPECT_RATIO_16_9)
            if (series && h.episodeLabel != null) b.setEpisodeTitle(h.episodeLabel)
            if (h.duration > 0) {
                b.setDurationMillis(h.duration.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
                b.setLastPlaybackPositionMillis(h.position.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
            }
            runCatching { cr.insert(TvContractCompat.WatchNextPrograms.CONTENT_URI, b.build().toContentValues()) }
                .getOrNull()?.let { ids += ContentUris.parseId(it) }
        }
        prefs.edit().putString("ids", ids.joinToString(",")).putStringSet("blocked", blocked.map { (k, t) -> "$k|$t" }.toSet()).apply()
    }
}
