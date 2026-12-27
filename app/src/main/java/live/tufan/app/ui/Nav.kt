package live.tufan.app.ui

import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import live.tufan.app.data.Catalog
import live.tufan.app.data.Channel
import live.tufan.app.data.HistoryEntry
import live.tufan.app.model.Kind
import live.tufan.app.model.MediaItem
import live.tufan.app.model.Playable
import live.tufan.app.player.PlayRequest
import live.tufan.app.player.PlayerActivity
import live.tufan.app.sources.DirIndex
import live.tufan.app.sources.Shelf

enum class Tab(val label: String) { Search("Search"), Home("Home"), Movies("Movies"), Series("Series"), Live("Live TV"), Library("Library"), MyList("My List"), Settings("Settings") }

sealed interface Dest {
    data class Detail(val item: MediaItem) : Dest
    data class Grid(val feedKey: String) : Dest
    data class Folder(val url: String, val title: String) : Dest
    data class ShelfDest(val shelf: Shelf) : Dest
    data object History : Dest
    data class Genre(val name: String, val series: Boolean) : Dest
}

/** A small pop-up list of actions (long-press / Menu key). */
data class MenuSpec(val title: String, val options: List<Pair<String, () -> Unit>>)

/** Simple navigation: a selected tab plus a stack of pushed screens. */
object Nav {
    val menu = mutableStateOf<MenuSpec?>(null)
    /** "Edit" mode for the Continue watching row: selecting a card removes it. */
    val editContinue = mutableStateOf(false)
    /** Bumped by "Refresh" so screens reload from the servers. */
    val generation = mutableStateOf(0)

    fun showMenu(title: String, vararg options: Pair<String, () -> Unit>) {
        menu.value = MenuSpec(title, options.toList())
    }

    val tab = mutableStateOf(Tab.Home)
    val stack = mutableStateListOf<Dest>()

    fun push(d: Dest) { FocusMemory.restoring.value = true; stack.add(d); FocusMemory.wantContent = true }
    fun pop(): Boolean = if (stack.isNotEmpty()) {
        // focus briefly has nowhere to go while the page closes; don't let the side menu pop open meanwhile
        FocusMemory.restoring.value = true
        stack.removeAt(stack.size - 1); FocusMemory.wantContent = true; true
    } else false

    /** Key of the screen on show (used to remember focus per screen). */
    fun screenKey(): String = stack.lastOrNull()?.toString() ?: tab.value.name
    fun selectTab(t: Tab) { stack.clear(); tab.value = t; editContinue.value = false }

    /** Bumped when Search is chosen from the menu: the search box takes the cursor and the keyboard opens. */
    val searchFocus = mutableStateOf(0)
    /** Bumped by the remote's microphone/search button: Search opens listening. */
    val voiceRequest = mutableStateOf(0)

    /** Opens whatever the user picked from a list. */
    fun open(ctx: Context, item: MediaItem) {
        when (item.kind) {
            Kind.MOVIE, Kind.SERIES -> push(Dest.Detail(item))
            Kind.FOLDER -> push(Dest.Folder(item.ref, item.title))
            Kind.FILE -> playFile(ctx, item)
            Kind.CHANNEL -> Catalog.scope.launch {
                val chs = runCatching { Catalog.channels() }.getOrDefault(emptyList())
                val ch = chs.firstOrNull { c -> c.streams.any { it.key == item.key } }
                val direct = runCatching { Catalog.source(item.sourceId)?.playableFor(item) }.getOrNull()
                withContext(Dispatchers.Main) {
                    when {
                        ch != null -> playChannel(ctx, ch, chs)
                        direct != null -> playItem(ctx, item, listOf(direct))
                        else -> Toast.makeText(ctx, "This channel isn't available right now", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    /** One-shot: the next playItem starts from the beginning (Start over on a movie, which may pick a server first). */
    @Volatile var nextFromStart = false

    fun playItem(
        ctx: Context, item: MediaItem, queue: List<Playable>, index: Int = 0, episodeLabels: List<String>? = null,
        servers: List<live.tufan.app.player.ServerOpt> = emptyList(),
        seriesAlts: List<MediaItem> = emptyList(),
        episodeNums: List<Pair<Int?, Int?>>? = null,
        fromStart: Boolean = false,
    ) {
        if (queue.isEmpty()) { Toast.makeText(ctx, "Nothing to play here", Toast.LENGTH_SHORT).show(); return }
        val target = live.tufan.app.data.CastLink.target.value
        if (target != null) {
            live.tufan.app.data.CastLink.target.value = null
            Catalog.scope.launch {
                live.tufan.app.data.CastLink.sendVod(target, item, queue, index, episodeLabels)
                withContext(Dispatchers.Main) { Toast.makeText(ctx, live.tufan.app.data.CastLink.status.value ?: "", Toast.LENGTH_SHORT).show() }
            }
            return
        }
        PlayerActivity.start(ctx, PlayRequest(
            item = item, queue = queue, index = index, labels = episodeLabels,
            servers = servers, seriesAlts = seriesAlts, episodeNums = episodeNums, fromStart = fromStart || nextFromStart.also { nextFromStart = false },
        ))
    }

    fun playChannel(ctx: Context, ch: Channel, all: List<Channel>) {
        val target = live.tufan.app.data.CastLink.target.value
        if (target != null) {
            live.tufan.app.data.CastLink.target.value = null
            Catalog.scope.launch {
                live.tufan.app.data.CastLink.sendChannel(target, ch.key)
                withContext(Dispatchers.Main) { Toast.makeText(ctx, live.tufan.app.data.CastLink.status.value ?: "", Toast.LENGTH_SHORT).show() }
            }
            return
        }
        val list = all
        PlayerActivity.start(ctx, PlayRequest(item = null, queue = emptyList(), channels = list, channelIndex = list.indexOf(ch).coerceAtLeast(0)))
    }

    fun playFile(ctx: Context, item: MediaItem) {
        Catalog.scope.launch {
            val subs = DirIndex.siblingSubtitles(item.ref)
            val p = Playable(item.title, item.ref, subtitles = subs, sourceId = item.sourceId)
            withContext(Dispatchers.Main) { playItem(ctx, item, listOf(p)) }
        }
    }

    fun resume(ctx: Context, h: HistoryEntry, nothingNew: (() -> Unit)? = null) {
        val url = h.playUrl
        if (url == null || !url.startsWith("http")) { open(ctx, h.item); return }
        val single = { playItem(ctx, h.item, listOf(Playable(h.episodeLabel ?: h.item.title, url, sourceId = h.item.sourceId)), episodeLabels = listOfNotNull(h.episodeLabel)) }
        if (h.item.kind != live.tufan.app.model.Kind.SERIES) { single(); return }
        // A series: load its season so the player knows what comes next (Next episode, Up next).
        resumeScope.launch {
            val d = kotlinx.coroutines.withTimeoutOrNull(4000) { runCatching { live.tufan.app.data.Catalog.detail(h.item) }.getOrNull() }
            val at = d?.let { findEpisode(it, url) }
            // caught up: play the episode that came out since, or open the title page if there's none yet
            val target = if (h.caughtUp) at?.let { nextEpisode(d, it) } else at
            if (target == null || d == null) {
                if (h.caughtUp) (nothingNew ?: { open(ctx, h.item) })() else single()
                return@launch
            }
            val (si, ei) = target
            val season = d.seasons[si]
            val sn = live.tufan.app.util.Names.seasonNumber(season.name) ?: (si + 1)
            playItem(
                ctx, h.item, season.episodes.map { it.playable }, ei, season.episodes.map { "${season.name} · ${it.title}" },
                episodeNums = season.episodes.mapIndexed { i, e -> sn to (e.number ?: live.tufan.app.util.Names.episodeNumber(e.title) ?: (i + 1)) },
            )
        }
    }

    /** Season and episode index of the episode with this stream URL. */
    fun findEpisode(d: live.tufan.app.model.Detail, url: String): Pair<Int, Int>? {
        d.seasons.forEachIndexed { si, season ->
            val ei = season.episodes.indexOfFirst { it.playable.url == url }
            if (ei >= 0) return si to ei
        }
        return null
    }

    /** The episode after [at]: the next one in its season, or the first of the next season. */
    fun nextEpisode(d: live.tufan.app.model.Detail, at: Pair<Int, Int>): Pair<Int, Int>? {
        val (si, ei) = at
        if (ei + 1 < d.seasons[si].episodes.size) return si to ei + 1
        if (si + 1 < d.seasons.size && d.seasons[si + 1].episodes.isNotEmpty()) return si + 1 to 0
        return null
    }

    /**
     * Removes a title from Continue watching without losing the highlight (TV). The highlight is moved to the
     * neighbouring card (or the row below) first, the card is removed a frame later, and the highlight is checked
     * again afterwards. The side menu stays shut the whole time.
     */
    fun removeContinue(h: HistoryEntry, screen: String, fm: androidx.compose.ui.focus.FocusManager, markWatched: Boolean) {
        val store = live.tufan.app.data.Store
        fun req(key: String) = FocusMemory.usable(FocusMemory.live["$screen|cw/$key"])
        val list = store.history.take(15)
        val i = list.indexOfFirst { it.item.key == h.item.key }
        val nbKey = (list.getOrNull(i + 1) ?: list.getOrNull(i - 1))?.item?.key
        if (FocusMemory.live.isEmpty()) { // phone: nothing to look after
            store.removeHistory(h.item); if (markWatched) store.markItemWatched(h.item); return
        }
        FocusMemory.restoring.value = true
        // move the highlight now, while the pop-up menu is still there, so it never has nowhere to go
        nbKey?.let { req(it) }?.let { runCatching { it.requestFocus() }; FocusMemory.last[screen] = "cw/$nbKey" }
        resumeScope.launch {
            try {
                kotlinx.coroutines.android.awaitFrame() // let the pop-up menu close first
                val nb = nbKey?.let { req(it) }
                if (nb != null) {
                    runCatching { nb.requestFocus() }
                    FocusMemory.last[screen] = "cw/$nbKey"
                } else {
                    // the only card in the row: go to the row below
                    req(h.item.key)?.let { me -> runCatching { me.requestFocus() } }
                    kotlinx.coroutines.android.awaitFrame()
                    runCatching { fm.moveFocus(androidx.compose.ui.focus.FocusDirection.Down) }
                }
                android.util.Log.d("TufanFocus", "remove cw: neighbour=${nbKey != null} found=${nb != null} content=${FocusMemory.contentHasFocus}")
                kotlinx.coroutines.android.awaitFrame()
                store.removeHistory(h.item)
                if (markWatched) store.markItemWatched(h.item)
                // make sure it stayed in the page
                repeat(8) { n ->
                    kotlinx.coroutines.delay(60)
                    if (!FocusMemory.contentHasFocus && menu.value == null) {
                        val t = nbKey?.let { req(it) } ?: FocusMemory.target(screen)
                        android.util.Log.d("TufanFocus", "remove cw: focus left the page, try $n back=${t != null}")
                        t?.let { runCatching { it.requestFocus() } }
                    }
                }
            } finally {
                FocusMemory.restoring.value = false
            }
        }
    }

    /**
     * Removes a card from a row (My List) without losing the highlight: the neighbour gets it first,
     * then the card goes a frame later. Same idea as [removeContinue].
     */
    fun removeKeepingFocus(screen: String, prefix: String, keys: List<String>, key: String, fm: androidx.compose.ui.focus.FocusManager, remove: () -> Unit) {
        fun req(k: String) = FocusMemory.usable(FocusMemory.live["$screen|$prefix$k"])
        if (FocusMemory.live.isEmpty()) { remove(); return }
        val i = keys.indexOf(key)
        val nb = (keys.getOrNull(i + 1) ?: keys.getOrNull(i - 1))
        FocusMemory.restoring.value = true
        nb?.let { req(it) }?.let { runCatching { it.requestFocus() }; FocusMemory.last[screen] = "$prefix$nb" }
        resumeScope.launch {
            try {
                kotlinx.coroutines.android.awaitFrame()
                if (nb == null) {
                    req(key)?.let { runCatching { it.requestFocus() } }
                    kotlinx.coroutines.android.awaitFrame()
                    runCatching { fm.moveFocus(androidx.compose.ui.focus.FocusDirection.Down) }
                }
                kotlinx.coroutines.android.awaitFrame()
                remove()
                repeat(8) {
                    kotlinx.coroutines.delay(60)
                    if (!FocusMemory.contentHasFocus && menu.value == null) (nb?.let { req(it) } ?: FocusMemory.target(screen))?.let { runCatching { it.requestFocus() } }
                }
            } finally { FocusMemory.restoring.value = false }
        }
    }

    /** Looks (once per app start) whether caught-up series in Continue watching have a new episode out. */
    private val checkedNew = HashSet<String>()
    fun checkNewEpisodes() {
        val todo = live.tufan.app.data.Store.history.take(15).filter { it.caughtUp && it.playUrl != null && checkedNew.add(it.item.key) }
        if (todo.isEmpty()) return
        resumeScope.launch {
            kotlinx.coroutines.delay(3000) // after Home has loaded
            for (h in todo) {
                val d = kotlinx.coroutines.withTimeoutOrNull(10_000) { runCatching { live.tufan.app.data.Catalog.detail(h.item) }.getOrNull() } ?: continue
                val at = findEpisode(d, h.playUrl!!) ?: continue
                if (nextEpisode(d, at) != null) live.tufan.app.data.Store.newEpisode[h.item.key] = true
            }
        }
    }
    private val resumeScope = kotlinx.coroutines.MainScope()
}

/** Key of the screen a composable belongs to (see [FocusMemory]). */
val LocalScreenKey = androidx.compose.runtime.staticCompositionLocalOf { "" }

/**
 * Remembers which tile had focus on each screen (TV), so coming back to a screen,
 * or moving from the side menu into the content, lands on the same tile instead of a random one.
 */
object FocusMemory {
    /** screen key -> focus key of the tile last focused there */
    val last = HashMap<String, String>()
    /** live requesters of composed tiles: "screen|key" -> requester */
    val live = HashMap<String, androidx.compose.ui.focus.FocusRequester>()
    /** the requester of the tile focused most recently (still on screen), for rail -> content */
    var current: androidx.compose.ui.focus.FocusRequester? = null
    /** the "first thing to focus" on the current screen (Play button, first tile...) */
    val entry = androidx.compose.ui.focus.FocusRequester()
    /** the selected item of the TV side menu */
    val rail = androidx.compose.ui.focus.FocusRequester()
    var entryAttached = 0
    /** set when a screen opened from the content (push / back / app start) should take focus */
    var wantContent = true
    /** true while focus is being put back after opening/closing a page (the side menu must not open then) */
    val restoring = androidx.compose.runtime.mutableStateOf(false)
    /** true while focus is somewhere inside the content area (not the side menu) */
    var contentHasFocus = false

    /**
     * How many on-screen nodes each requester is attached to. Asking Compose to move focus to a requester
     * that isn't attached to anything crashes the app, so every target is checked against this first.
     */
    private val attached = java.util.IdentityHashMap<androidx.compose.ui.focus.FocusRequester, Int>()
    fun markAttached(r: androidx.compose.ui.focus.FocusRequester, on: Boolean) {
        val n = (attached[r] ?: 0) + if (on) 1 else -1
        if (n <= 0) attached.remove(r) else attached[r] = n
    }
    fun usable(r: androidx.compose.ui.focus.FocusRequester?): androidx.compose.ui.focus.FocusRequester? =
        if (r != null && (attached[r] ?: 0) > 0) r else null

    fun target(screen: String): androidx.compose.ui.focus.FocusRequester? {
        last[screen]?.let { k -> usable(live["$screen|$k"])?.let { return it } }
        return usable(entry)
    }
}
