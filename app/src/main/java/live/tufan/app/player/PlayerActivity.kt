package live.tufan.app.player

import kotlinx.coroutines.async
import live.tufan.app.data.Meta
import live.tufan.app.util.AudioLang
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.border
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.focusable
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import coil.compose.AsyncImage
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import live.tufan.app.data.Catalog
import live.tufan.app.data.CastDevice
import live.tufan.app.data.CastLink
import live.tufan.app.data.Channel
import live.tufan.app.data.Store
import live.tufan.app.data.ServerHealth
import live.tufan.app.ui.screens.serverName
import live.tufan.app.util.Names
import live.tufan.app.model.Kind
import live.tufan.app.model.MediaItem
import live.tufan.app.model.Playable
import live.tufan.app.net.Http
import live.tufan.app.util.ServerStatus
import live.tufan.app.net.Urls
import live.tufan.app.ui.MainActivity
import live.tufan.app.ui.components.ChannelLogo
import live.tufan.app.ui.theme.LocalIsTv
import live.tufan.app.ui.theme.Tc
import live.tufan.app.ui.theme.TufanTheme
import java.util.Locale

/** What to play: a queue of playables (episodes / versions) or a list of live channels. */
data class PlayRequest(
    val item: MediaItem?,
    val queue: List<Playable>,
    val index: Int = 0,
    val labels: List<String>? = null,
    val channels: List<Channel>? = null,
    val channelIndex: Int = 0,
    /** Movies: every server for the title, best first (queue[0] is servers[0]). Used to fall back automatically. */
    val servers: List<ServerOpt> = emptyList(),
    /** Series: the same show on other servers, to find the same episode there if this one won't play. */
    val seriesAlts: List<MediaItem> = emptyList(),
    /** Series: (season, episode) numbers for each queue entry. */
    val episodeNums: List<Pair<Int?, Int?>>? = null,
    /** Start over: ignore the saved position and play from the beginning. */
    val fromStart: Boolean = false,
)

/** One server offering a title: either a ready stream, or another site's page to open first. */
data class ServerOpt(val name: String, val playable: Playable?, val alt: MediaItem?)

enum class Panel { NONE, AUDIO, SUBS, SUBSEARCH, SERVERS, SPEED, FIT, CHANNELS, EPISODES, SLEEP, CAST }

class PlayerActivity : ComponentActivity(), EngineListener {

    companion object {
        private var pending: PlayRequest? = null
        fun start(ctx: Context, req: PlayRequest, newTask: Boolean = false) {
            pending = req
            val i = Intent(ctx, PlayerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            if (newTask) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(i)
        }
    }

    private lateinit var req: PlayRequest
    private lateinit var container: FrameLayout
    private var engine: PlayerEngine? = null
    private var tv = false

    // UI state
    private val title = mutableStateOf("")
    private val subtitle = mutableStateOf<String?>(null)
    private val playing = mutableStateOf(false)
    private val buffering = mutableStateOf(true)
    private val pos = mutableStateOf(0L)
    private val dur = mutableStateOf(0L)
    private val controls = mutableStateOf(true)
    private val panel = mutableStateOf(Panel.NONE)
    private val error = mutableStateOf<String?>(null)
    private val toast = mutableStateOf<String?>(null)
    private val engineName = mutableStateOf("")
    private val live = mutableStateOf(false)
    private val fit = mutableStateOf(Fit.FIT)
    /** Audio boost (louder, clearer dialogue), remembered per title; on Live TV it lasts for this session. */
    /** How the playing server is doing right now (speed, smooth / slow / lagging). */
    private val liveStatus = mutableStateOf<ServerStatus.Status?>(null)
    private val stallTimes = ArrayDeque<Long>()
    private var wasBuffering = false
    /** How quickly the other servers answer (ms, -1 = no answer), measured when the Servers panel opens. */
    private val answerMs = androidx.compose.runtime.mutableStateMapOf<String, Long>()
    private val boost = mutableStateOf(false)
    private val night = mutableStateOf(Store.nightMode)
    /** Which sound switch is highlighted, for the hint in the middle of the control row. */
    private val soundHint = mutableStateOf<String?>(null)
    private val speed = mutableStateOf(1f)
    private val queueIndex = mutableStateOf(0)
    private val channelIndex = mutableStateOf(0)
    private val channelLogo = mutableStateOf<String?>(null)
    private val seekPreview = mutableStateOf<Long?>(null)
    private val sleepLabel = mutableStateOf<String?>(null)
    private val digits = mutableStateOf("")
    private val introDismissed = mutableStateOf(false)
    private val nextDismissed = mutableStateOf(false)
    private var sleepJob: Job? = null
    private var sleepAtEnd = false
    private var digitJob: Job? = null
    private var prefsApplied = false

    private var current: Playable? = null

    // server fallback
    private var serverIdx = 0
    private var altIdx = 0                      // next entry of req.seriesAlts to try for this episode
    private val serverLabel = mutableStateOf<String?>(null)
    private var startedOk = false               // the current stream has actually played
    private var stallSince = 0L
    private var switchJob: Job? = null
    private var lastStartMs = 0L
    private var softWarned = false

    // online subtitles
    private val subResults = mutableStateOf<List<OnlineSubs.Result>?>(null)
    private val subStatus = mutableStateOf<String?>(null)
    private var extSub: java.io.File? = null
    private var extLang = ""
    private val subOffset = mutableStateOf(0L)
    private var pendingSubSelect = false
    private var usingVlc = false
    private var triedVlcForThis = false
    private var streamIndex = 0
    private var hideJob: Job? = null
    private var loadJob: Job? = null
    private var seekJob: Job? = null
    private var lastInteraction = 0L
    private val playFocus = FocusRequester()
    private val seekFocus = FocusRequester()

    private fun stepFor(repeat: Int): Long = when {
        repeat < 4 -> 10_000L
        repeat < 12 -> 30_000L
        else -> 60_000L
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val r = pending
        if (r == null) { finish(); return }
        req = r
        boost.value = r.item?.let { Store.titlePrefs(it).boost } ?: false
        tv = MainActivity.isTv(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemUi()
        container = FrameLayout(this).apply { setBackgroundColor(android.graphics.Color.BLACK) }
        usingVlc = Store.engine.value == "vlc"
        setContent {
            TufanTheme {
                androidx.compose.runtime.CompositionLocalProvider(LocalIsTv provides tv) { PlayerUi() }
            }
        }
        if (req.channels != null) {
            channelIndex.value = req.channelIndex
            playChannel(req.channelIndex)
        } else {
            queueIndex.value = req.index
            playQueue(req.index, resume = !req.fromStart)
        }
        startTicker()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val r = pending ?: return
        saveProgress()
        req = r
        r.item?.let { Store.titlePrefs(it).boost }?.let { b -> if (b != boost.value) { boost.value = b; engine?.setBoost(b) } }
        if (req.channels != null) { channelIndex.value = req.channelIndex; playChannel(req.channelIndex) }
        else { queueIndex.value = req.index; playQueue(req.index, resume = !req.fromStart) }
    }

    private fun hideSystemUi() {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN)
    }

    // ------------------------------------------------------------ engines

    private fun newEngine(vlc: Boolean): PlayerEngine {
        engine?.release()
        val e: PlayerEngine = if (vlc) VlcEngine(this) else ExoEngine(this, boost.value || night.value)
        e.setBoost(boost.value)
        if (night.value) e.setNight(true)
        e.listener = this
        e.attach(container)
        e.setFit(fit.value)
        engine = e
        engineName.value = e.name
        usingVlc = vlc
        return e
    }

    private fun startPlayable(p: Playable, startMs: Long) {
        error.value = null
        buffering.value = true
        current = p
        lastStartMs = startMs
        stallSince = 0L
        live.value = p.live
        val e = if (engine == null || (engine is VlcEngine) != usingVlc) newEngine(usingVlc) else engine!!
        e.load(p, startMs)
        if (speed.value != 1f && !p.live) e.setSpeed(speed.value)
        showControls()
    }

    /** Resolve (tokens, episode pages) then play. */
    private fun resolveAndPlay(p: Playable, startMs: Long, onFail: (String) -> Unit) {
        loadJob?.cancel()
        buffering.value = true
        error.value = null
        loadJob = lifecycleScope.launch {
            try {
                val cached = prefetched[p.resolveRef ?: p.url]?.takeIf { android.os.SystemClock.uptimeMillis() - it.first < 60_000 }?.second
                val resolved = cached?.copy(title = p.title, live = p.live || cached.live) ?: Catalog.resolve(p)
                if (resolved.url.isBlank()) throw IllegalStateException("No stream found")
                val ready = if (!resolved.live && req.channels == null) withSavedSub(resolved, p) else resolved
                triedVlcForThis = false
                usingVlc = Store.engine.value == "vlc" || (usingVlc && Store.engine.value != "exo" && current?.url == ready.url)
                startPlayable(ready, startMs)
            } catch (e: Exception) {
                onFail(e.message ?: "Couldn't load the stream")
            }
        }
    }

    private fun playQueue(i: Int, resume: Boolean) {
        val p = req.queue.getOrNull(i) ?: return
        queueIndex.value = i
        title.value = req.item?.title ?: p.title
        subtitle.value = req.labels?.getOrNull(i) ?: if (req.queue.size > 1) p.title.substringAfter(" · ", "") .ifBlank { null } else p.label
        channelLogo.value = null
        introDismissed.value = false; nextDismissed.value = false; prefsApplied = false; lookUpOrigLang()
        startedOk = false; stallSince = 0L; altIdx = 0; softWarned = false
        extSub = null; extLang = ""; subOffset.value = 0L; subResults.value = null; subStatus.value = null
        serverIdx = 0
        triedServers.clear(); lookedForMore = false; moreCopies.clear(); moreAlts.clear()
        serverLabel.value = p.sourceId?.let { serverName(it, p.url) } ?: req.servers.getOrNull(serverIdx)?.name
        // the server isn't reachable from this network (e.g. Circle while on SAM's): go straight to the next one
        if (req.channels == null && unreachable(p.sourceId, p.url) && hasMoreServers()) {
            val start0 = if (resume) Store.resumePosition(p.progressKey).let { if (it > 30_000) it else 0L } else 0L
            lastStartMs = start0
            failover("${serverLabel.value ?: "This server"} can't be reached from this network", hard = true)
            return
        }
        val start = if (resume) Store.resumePosition(p.progressKey).let { if (it > 30_000) it else 0L } else 0L
        if (start > 0) flash("Resuming from ${fmt(start)}")
        resolveAndPlay(p, start) { msg -> failover(msg, hard = true) }
    }

    private fun playChannel(i: Int) {
        val list = req.channels ?: return
        if (list.isEmpty()) return
        val idx = ((i % list.size) + list.size) % list.size
        channelIndex.value = idx
        streamIndex = 0
        val ch = list[idx]
        val was = req.channels?.let { Store.lastChannel }
        if (was != null && was != ch.key) prevChannelKey = was
        Store.lastChannel = ch.key
        Store.addRecentChannel(ch.key)
        title.value = ch.name
        subtitle.value = "${ch.group} · Live"
        channelLogo.value = ch.logo
        playChannelStream(ch)
        prefetchNeighbours(idx)
    }

    /** Resolved streams of the channels above/below the current one, so zapping starts instantly. */
    private val prefetched = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Playable>>()
    private var prefetchJob: Job? = null

    private fun prefetchNeighbours(idx: Int) {
        val list = req.channels ?: return
        if (list.size < 2) return
        prefetchJob?.cancel()
        prefetchJob = lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            delay(1200) // let the current channel get going first
            for (d in listOf(1, -1, 2)) {
                val ch = list[((idx + d) % list.size + list.size) % list.size]
                val p = Catalog.channelPlayables(ch).firstOrNull() ?: continue
                val key = p.resolveRef ?: p.url
                val now = android.os.SystemClock.uptimeMillis()
                if (prefetched[key]?.let { now - it.first < 45_000 } == true) continue
                val r = kotlinx.coroutines.withTimeoutOrNull(6000) { runCatching { Catalog.resolve(p) }.getOrNull() } ?: continue
                if (r.url.isBlank()) continue
                prefetched[key] = now to r
                // touch the playlist so the server has it warm
                if (r.url.contains(".m3u8", ignoreCase = true)) runCatching {
                    Http.quick.newCall(
                        okhttp3.Request.Builder().url(Urls.safe(r.url)).build()
                    ).execute().close()
                }
            }
        }
    }

    private fun playChannelStream(ch: Channel) {
        val streams = Catalog.channelPlayables(ch)
        val p = streams.getOrNull(streamIndex)
        if (p == null) {
            error.value = "${ch.name} isn't broadcasting right now"
            buffering.value = false
            return
        }
        resolveAndPlay(p.copy(live = true), 0) { _ -> nextStreamOrFail(ch) }
    }

    private fun nextStreamOrFail(ch: Channel) {
        streamIndex++
        if (streamIndex < ch.streams.size) {
            flash("Trying another source…")
            playChannelStream(ch)
        } else {
            error.value = "${ch.name} isn't broadcasting right now"
            buffering.value = false
        }
    }

    // ------------------------------------------------------------ listener

    override fun onState() {
        val e = engine ?: return
        playing.value = e.isPlaying
        buffering.value = e.isBuffering
        dur.value = e.duration
        if (e.isPlaying) error.value = null
        if (e.isPlaying && !e.isBuffering && !startedOk) {
            startedOk = true; stallSince = 0L
            ServerHealth.markAlive(current?.url)
        }
        if (e.isPlaying && !fpsMatched) matchFrameRate(e.frameRate)
        // how fast this server really delivered, for Settings > Servers
        if (e.isPlaying && pos.value > 15_000) current?.sourceId?.let { sid -> (e as? ExoEngine)?.speedBps()?.takeIf { it > 0 }?.let { Store.recordSpeed(serverName(sid, current?.url), it) } }
        if (pendingSubSelect) {
            val tracks = e.subtitleTracks()
            val t = tracks.firstOrNull { it.label.contains("os_") } ?: tracks.lastOrNull()
            if (t != null) { pendingSubSelect = false; e.selectSubtitle(t.id) }
        }
        if (!prefsApplied) applyTitlePrefs(e)
    }

    // the film's original language (from the film information), looked up when the title starts
    @Volatile private var origLang: String? = null
    @Volatile private var origLangFor: String? = null
    @Volatile private var origLangAsked = 0L
    private fun lookUpOrigLang() {
        val item = req.item ?: return
        if (origLangFor == item.key) return
        origLangFor = item.key; origLang = null; origLangAsked = System.currentTimeMillis()
        Catalog.scope.launch {
            val l = runCatching { Meta.lookup(item.title, item.year, item.kind, full = true)?.lang }.getOrNull()
            if (origLangFor == item.key) { origLang = l; origLangAsked = 0L }
        }
    }

    /**
     * Re-applies the audio/subtitle language chosen earlier for this title (e.g. Hindi for a series).
     * With no choice of your own: Hindi films start in Hindi, Bangla films in Bangla, all others in English if the file has it.
     */
    private fun applyTitlePrefs(e: PlayerEngine) {
        val item = req.item ?: run { prefsApplied = true; return }
        if (req.channels != null) { prefsApplied = true; return }
        val tp = Store.titlePrefs(item)
        val audio = e.audioTracks()
        if (audio.isEmpty()) return            // tracks not known yet; try again on the next state change
        // give the film information a moment (it's usually already known from the title page)
        if (tp.audio == null && origLangAsked > 0 && System.currentTimeMillis() - origLangAsked < 1500) return
        prefsApplied = true
        if (tp.audio != null) {
            audio.firstOrNull { it.label.contains(tp.audio, true) }?.takeIf { !it.selected }?.let { e.selectAudio(it.id) }
        } else if (audio.size > 1) {
            val want = AudioLang.want(item, origLang)
            val cur = audio.firstOrNull { it.selected }
            if (cur == null || !AudioLang.matches(cur.label, want)) audio.firstOrNull { AudioLang.matches(it.label, want) }?.let { e.selectAudio(it.id) }
        }
        run {
        if (tp.subtitlesOff) e.selectSubtitle(null)
        else tp.subtitle?.let { want -> e.subtitleTracks().firstOrNull { it.label.contains(want, true) }?.let { e.selectSubtitle(it.id) } }
        }
    }

    private fun langOf(label: String): String = label.substringBefore(" · ").substringAfter("[").substringBefore("]").trim()

    override fun onEnded() {
        if (req.channels != null) return
        saveProgress(finished = true)
        if (sleepAtEnd) { finish(); return }
        if (queueIndex.value + 1 < req.queue.size) {
            flash("Next: ${req.labels?.getOrNull(queueIndex.value + 1) ?: "episode ${queueIndex.value + 2}"}")
            playQueue(queueIndex.value + 1, resume = false)
        } else finish()
    }

    override fun onError(message: String, codecProblem: Boolean) {
        val p = current ?: return
        val auto = Store.engine.value == "auto"
        // a codec the built-in player can't handle: VLC first. Anything else (dead/slow server): next server first.
        if (!usingVlc && auto && !triedVlcForThis && codecProblem) {
            // Let VLC have a go: it decodes almost everything in software.
            triedVlcForThis = true
            val at = engine?.position ?: 0L
            flash("Switching to VLC engine…")
            usingVlc = true
            newEngine(true)
            startPlayable(p, at)
            return
        }
        val chs = req.channels
        if (chs != null) {
            nextStreamOrFail(chs[channelIndex.value])
            return
        }
        failover(message, hard = true)
    }

    // ------------------------------------------------------------ server fallback

    private fun currentName(): String = serverLabel.value ?: "This server"

    private fun episodeNums(): Pair<Int?, Int?>? = req.episodeNums?.getOrNull(queueIndex.value)

    // servers already tried for this film (by index in req.servers), and copies found while playing
    private val triedServers = HashSet<Int>()
    private var lookedForMore = false
    private val moreCopies = ArrayDeque<Pair<String, Playable>>()
    private val moreAlts = ArrayDeque<MediaItem>()

    private fun isMovie() = req.episodeNums == null && req.channels == null && req.item?.kind == Kind.MOVIE

    private fun hasMoreServers(): Boolean =
        req.servers.indices.any { it != serverIdx && it !in triedServers } || (episodeNums() != null && altIdx < req.seriesAlts.size) ||
            (isMovie() && (!lookedForMore || moreCopies.isNotEmpty() || moreAlts.isNotEmpty()))

    /** Can't be reached from this network (checked at start-up), or failed in the last half hour. */
    private fun unreachable(sourceId: String?, url: String?): Boolean =
        Catalog.offline(sourceId, url) || ServerHealth.isDead(url) || ServerHealth.isDead(sourceId)

    /**
     * The next server to try for what's playing: (name, stream), or null when there's none left.
     * Servers that can be reached from this network go first. For a film, when the list runs out, the other servers
     * and the file library (SAM FTP / DhakaFlix) are searched for more copies right then.
     */
    private suspend fun nextCandidate(): Pair<String, Playable>? {
        triedServers += serverIdx
        while (true) {
            val left = req.servers.indices.filter { it !in triedServers }
            if (left.isEmpty()) break
            val pick = left.firstOrNull { i -> val sv = req.servers[i]; !unreachable(sv.playable?.sourceId ?: sv.alt?.sourceId, sv.playable?.url) } ?: left.first()
            triedServers += pick
            serverIdx = pick
            val s = req.servers[pick]
            val p = s.playable ?: s.alt?.let { a ->
                kotlinx.coroutines.withTimeoutOrNull(9000) { runCatching { Catalog.detail(a).versions.firstOrNull() }.getOrNull() }
            }
            if (p != null) return s.name to p
        }
        if (isMovie()) {
            if (!lookedForMore) {
                lookedForMore = true
                val item = req.item!!
                flash("Looking for this film on the other servers…")
                val haveUrls = (req.servers.mapNotNull { it.playable?.url } + listOfNotNull(current?.url, req.queue.getOrNull(queueIndex.value)?.url)).toSet()
                val haveSrc = (req.servers.mapNotNull { it.playable?.sourceId ?: it.alt?.sourceId } + listOfNotNull(item.sourceId)).toSet()
                val (files, alts) = kotlinx.coroutines.coroutineScope {
                    val f = async { kotlinx.coroutines.withTimeoutOrNull(12_000) { runCatching { Catalog.fileCopies(item) }.getOrNull() }.orEmpty() }
                    val a = async { kotlinx.coroutines.withTimeoutOrNull(10_000) { runCatching { Catalog.alternatesFor(item) }.getOrNull() }.orEmpty() }
                    f.await() to a.await()
                }
                files.filter { it.url !in haveUrls }.sortedBy { if (unreachable(it.sourceId, it.url)) 1 else 0 }
                    .forEach { moreCopies += serverName(it.sourceId, it.url) to it }
                alts.filter { it.kind == Kind.MOVIE && it.sourceId !in haveSrc }.sortedBy { if (unreachable(it.sourceId, null)) 1 else 0 }
                    .forEach { moreAlts += it }
            }
            while (moreCopies.isNotEmpty()) return moreCopies.removeFirst()
            while (moreAlts.isNotEmpty()) {
                val a = moreAlts.removeFirst()
                val p = kotlinx.coroutines.withTimeoutOrNull(9000) { runCatching { Catalog.detail(a).versions.firstOrNull() }.getOrNull() } ?: continue
                return serverName(a.sourceId, p.url) to p
            }
        }
        val nums = episodeNums() ?: return null
        while (altIdx < req.seriesAlts.size) {
            val alt = req.seriesAlts[altIdx++]
            val p = findEpisode(alt, nums) ?: continue
            return serverName(alt.sourceId, p.url) to p
        }
        return null
    }

    /** The same season/episode on another server's copy of the show. */
    private suspend fun findEpisode(alt: MediaItem, nums: Pair<Int?, Int?>): Playable? {
        val (sn, en) = nums
        if (en == null) return null
        val d = kotlinx.coroutines.withTimeoutOrNull(9000) { runCatching { Catalog.detail(alt) }.getOrNull() } ?: return null
        val seasons = d.seasons
        val season = when {
            sn != null -> seasons.firstOrNull { Names.seasonNumber(it.name) == sn }
                ?: if (seasons.size == 1 && sn == 1) seasons.first() else null
            else -> seasons.firstOrNull()
        } ?: return null
        val ep = season.episodes.firstOrNull { (it.number ?: Names.episodeNumber(it.title)) == en }
            ?: season.episodes.getOrNull(en - 1)?.takeIf { it.number == null && Names.episodeNumber(it.title) == null }
        return ep?.playable
    }

    /**
     * The stream failed ([hard]) or has been stuck loading: move to the next server, keeping the position.
     * With nothing left to try, a hard failure gets VLC as a last resort, then an error; a stall just keeps waiting.
     */
    private fun failover(message: String, hard: Boolean) {
        if (req.channels != null) return
        if (switchJob?.isActive == true) return
        val at = if (startedOk) engine?.position ?: lastStartMs else lastStartMs
        val failedName = currentName()
        switchJob = lifecycleScope.launch {
            ServerHealth.markDead(current?.url ?: req.servers.getOrNull(serverIdx)?.alt?.sourceId)
            if (hasMoreServers()) flash("$failedName isn't responding, looking for another server…")
            val next = nextCandidate()
            if (next == null) {
                if (!hard) {
                    if (!softWarned) { softWarned = true; flash("This server is slow. Still trying…") }
                    return@launch
                }
                val p = current
                if (p != null && !usingVlc && Store.engine.value == "auto" && !triedVlcForThis) {
                    triedVlcForThis = true
                    flash("Trying the VLC engine…")
                    newEngine(true)
                    startPlayable(p, at)
                    return@launch
                }
                val many = req.servers.size > 1 || req.seriesAlts.isNotEmpty()
                error.value = if (many) "None of the servers for this are responding right now. Try again in a little while." else message
                buffering.value = false
                return@launch
            }
            val (name, p) = next
            flash("Trying $name…")
            serverLabel.value = name
            startedOk = false; stallSince = 0L; softWarned = false; triedVlcForThis = false
            usingVlc = Store.engine.value == "vlc"
            val queued = req.queue.getOrNull(queueIndex.value)
            resolveAndPlay(p.copy(title = queued?.title ?: p.title), at) { m -> failover(m, hard = true) }
        }
    }

    /** User picked a server in the player's Servers list. */
    private fun switchServer(index: Int) {
        val at = engine?.position ?: lastStartMs
        switchJob?.cancel()
        switchJob = lifecycleScope.launch {
            val nums = episodeNums()
            val (name, p) = if (nums != null) {
                val alt = req.seriesAlts.getOrNull(index) ?: return@launch
                flash("Loading ${serverName(alt.sourceId, alt.ref)}…")
                val ep = findEpisode(alt, nums) ?: run { flash("This episode isn't on that server"); return@launch }
                serverName(alt.sourceId, ep.url) to ep
            } else {
                val s = req.servers.getOrNull(index) ?: return@launch
                serverIdx = index
                flash("Loading ${s.name}…")
                val pl = s.playable ?: s.alt?.let { a -> kotlinx.coroutines.withTimeoutOrNull(9000) { runCatching { Catalog.detail(a).versions.firstOrNull() }.getOrNull() } }
                    ?: run { flash("That server didn't answer"); return@launch }
                s.name to pl
            }
            serverLabel.value = name
            startedOk = false; stallSince = 0L; triedVlcForThis = false
            val queued = req.queue.getOrNull(queueIndex.value)
            resolveAndPlay(p.copy(title = queued?.title ?: p.title), at) { m -> failover(m, hard = true) }
        }
    }

    /** Watches for a stream stuck loading: ~10 s before it first plays, ~15 s once it has played. */
    private fun watchdog() {
        if (error.value != null || switchJob?.isActive == true) { stallSince = 0L; return }
        val e = engine
        val busy = loadJob?.isActive == true || (e != null && e.isBuffering)
        if (!busy) { stallSince = 0L; return }
        val now = android.os.SystemClock.uptimeMillis()
        if (stallSince == 0L) { stallSince = now; return }
        val limit = if (startedOk) 15_000L else 10_000L
        if (now - stallSince < limit) return
        stallSince = 0L
        val chs = req.channels
        if (chs != null) {
            val ch = chs.getOrNull(channelIndex.value) ?: return
            if (streamIndex + 1 < ch.streams.size) nextStreamOrFail(ch)
        } else failover("Stuck loading", hard = false)
    }

    // ------------------------------------------------------------ online subtitles

    private fun subKey(): String? = req.queue.getOrNull(queueIndex.value)?.progressKey

    /** Adds the subtitle downloaded earlier for this title/episode, if any. */
    private fun withSavedSub(resolved: Playable, queued: Playable): Playable {
        val saved = OnlineSubs.saved(queued.progressKey) ?: return resolved
        val original = java.io.File(saved.file.parentFile, saved.file.nameWithoutExtension.substringBefore("_t") + ".srt")
        extSub = if (original.exists()) original else saved.file
        extLang = saved.lang; subOffset.value = saved.offsetMs
        pendingSubSelect = true
        return resolved.copy(subtitles = resolved.subtitles.filterNot { it.contains("/subs/os_") } + android.net.Uri.fromFile(saved.file).toString())
    }

    private fun searchSubs() {
        val item = req.item
        subResults.value = null
        subStatus.value = "Searching…"
        panel.value = Panel.SUBSEARCH
        lifecycleScope.launch {
            try {
                val nums = episodeNums()
                val series = nums != null || item?.kind == Kind.SERIES
                val list = OnlineSubs.search(item?.title ?: title.value, item?.year, series, nums?.first ?: 1, nums?.second)
                subResults.value = list
                subStatus.value = if (list.isEmpty()) "No subtitles found for this one" else null
            } catch (e: Exception) {
                subStatus.value = "Couldn't reach the subtitle service"
            }
        }
    }

    private fun useOnlineSub(r: OnlineSubs.Result) {
        flash("Downloading ${r.langName} subtitles…")
        lifecycleScope.launch {
            try {
                val f = OnlineSubs.download(this@PlayerActivity, r)
                extSub = f; extLang = r.langName; subOffset.value = 0L
                subKey()?.let { OnlineSubs.save(it, f, 0L, r.langName) }
                req.item?.let { Store.updateTitlePrefs(it) { tp -> tp.copy(subtitlesOff = false, subtitle = null) } }
                reloadWithSub(f)
                flash("${r.langName} subtitles on")
            } catch (e: Exception) {
                flash(e.message ?: "Couldn't download the subtitle")
            }
        }
    }

    private fun nudgeSub(deltaMs: Long) {
        val src = extSub ?: return
        val off = subOffset.value + deltaMs
        subOffset.value = off
        lifecycleScope.launch {
            val f = OnlineSubs.shifted(src, off)
            subKey()?.let { OnlineSubs.save(it, f, off, extLang) }
            reloadWithSub(f)
            flash("Subtitles " + when {
                off == 0L -> "back to original timing"
                off > 0 -> "${off / 1000.0} s later"
                else -> "${-off / 1000.0} s earlier"
            })
        }
    }

    private fun reloadWithSub(f: java.io.File) {
        val cur = current ?: return
        val at = engine?.position ?: 0L
        val p = cur.copy(subtitles = cur.subtitles.filterNot { it.contains("/subs/os_") } + android.net.Uri.fromFile(f).toString())
        pendingSubSelect = true
        startPlayable(p, at)
    }

    // ------------------------------------------------------------ helpers

    private fun currentLabel(): String? =
        if (req.episodeNums != null) null else req.servers.getOrNull(serverIdx)?.name ?: current?.label

    private fun updateLiveStatus(e: PlayerEngine) {
        val now = System.currentTimeMillis()
        val buf = e.isBuffering
        if (buf && !wasBuffering && startedOk) stallTimes.addLast(now)
        wasBuffering = buf
        while (stallTimes.isNotEmpty() && now - stallTimes.first() > 120_000) stallTimes.removeFirst()
        val bps = (e as? ExoEngine)?.speedBps() ?: 0L
        liveStatus.value = if (!startedOk && !buf) null
            else ServerStatus.live(bps, buf && startedOk, stallTimes.size, currentLabel(), e.videoHeight)
    }

    /** Measure how quickly each other server answers (for the Servers panel). */
    private fun pingServers() {
        val urls = if (req.episodeNums != null) req.seriesAlts.map { it.ref } else req.servers.map { it.playable?.url ?: it.alt?.ref ?: "" }
        urls.filter { it.startsWith("http") && it !in answerMs }.forEach { u ->
            lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                val t0 = System.nanoTime()
                val ok = kotlinx.coroutines.withTimeoutOrNull(5000) { Http.reachable(u) } ?: false
                val ms = (System.nanoTime() - t0) / 1_000_000
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { answerMs[u] = if (ok) ms else -1L }
            }
        }
    }

    /** The best other server to offer when this one lags: the fastest one seen recently, else the next working one. */
    private fun betterServer(): Pair<Int, String>? {
        val names: List<Pair<String, String>> = if (req.episodeNums != null) req.seriesAlts.map { serverName(it.sourceId, it.ref) to it.ref }
            else req.servers.map { it.name.substringBefore(" ·") to (it.playable?.url ?: it.alt?.ref ?: "") }
        val cur = serverLabel.value?.substringBefore(" ·")
        val curSpeed = ServerStatus.mbs((engine as? ExoEngine)?.speedBps() ?: 0L)
        val options = names.mapIndexedNotNull { i, (n, u) ->
            if (n == cur || (req.episodeNums == null && i == serverIdx) || ServerHealth.isDead(u) || answerMs[u] == -1L) null else Triple(i, n, ServerStatus.known(n))
        }
        val best = options.filter { it.third != null && it.third!! > curSpeed * 1.5 }.maxByOrNull { it.third!! } ?: options.firstOrNull() ?: return null
        return best.first to (best.second + (best.third?.let { " · " + ServerStatus.speedText(it) } ?: ""))
    }

    private fun startTicker() {
        lifecycleScope.launch {
            var n = 0
            while (isActive) {
                delay(500)
                watchdog()
                val e = engine ?: continue
                if (seekPreview.value == null) pos.value = e.position
                dur.value = e.duration
                playing.value = e.isPlaying
                buffering.value = e.isBuffering && error.value == null
                if (n % 2 == 0) updateLiveStatus(e)
                if (++n % 20 == 0) saveProgress()
            }
        }
    }

    private fun saveProgress(finished: Boolean = false) {
        val e = engine ?: return
        val p = current ?: return
        if (p.live || req.channels != null) return
        val d = e.duration
        val ps = e.position
        if (d <= 0 || ps <= 0) return
        val done = finished || ps > d - 90_000
        val key = req.queue.getOrNull(queueIndex.value)?.progressKey ?: p.url
        Store.recordPosition(key, ps, d, done)
        if (key != p.url) Store.recordPosition(p.url, ps, d, done)
        req.item?.let { item ->
            val qi = queueIndex.value
            val size = req.queue.size
            val hasNext = qi + 1 < size
            val series = item.kind == Kind.SERIES
            // how far through the season, only when the whole season is in the queue
            val season = { frac: Float -> if (series && size > 1) ((qi + frac) / size).coerceIn(0f, 1f) else -1f }
            when {
                !done -> Store.saveProgress(item, ps, d, req.labels?.getOrNull(qi), p.url, season(ps.toFloat() / d))
                // finished an episode: Continue watching moves on to the next one, from the start
                hasNext -> Store.saveProgress(item, 0, 0, req.labels?.getOrNull(qi + 1), req.queue[qi + 1].url, season(1f))
                // the newest episode of a series: stay in Continue watching until the next one comes out
                series -> Store.saveProgress(item, d, d, req.labels?.getOrNull(qi), p.url, 1f, caughtUp = true)
                else -> { Store.removeHistory(item); Store.markItemWatched(item) }
            }
        }
    }

    private fun setSleep(minutes: Int?, atEnd: Boolean = false) {
        sleepJob?.cancel(); sleepAtEnd = atEnd
        sleepLabel.value = when { atEnd -> "Sleep at end"; minutes == null -> null; else -> "Sleep in ${minutes}m" }
        if (minutes != null) sleepJob = lifecycleScope.launch {
            var left = minutes
            while (left > 0) { delay(60_000); left--; sleepLabel.value = "Sleep in ${left}m" }
            saveProgress(); finish()
        }
        flash(sleepLabel.value ?: "Sleep timer off")
    }

    /** Remote number keys: type a channel number, it switches after a short pause. */
    /** The channel before this one, for 0 = flip back (like a cable remote). */
    private var prevChannelKey: String? = null

    private fun flipBack() {
        val key = prevChannelKey ?: run { flash("No previous channel yet"); return }
        lifecycleScope.launch {
            var list = req.channels.orEmpty()
            var i = list.indexOfFirst { it.key == key }
            if (i < 0) {
                list = runCatching { Catalog.channels() }.getOrDefault(emptyList())
                i = list.indexOfFirst { it.key == key }
                if (i >= 0) req = req.copy(channels = list, channelIndex = i)
            }
            if (i >= 0) { flash("Back to ${list[i].name}"); playChannel(i) } else flash("That channel isn't available right now")
        }
    }

    private fun typeDigit(d: Int) {
        // 0 on its own flips back to the previous channel; inside a number it's just a digit (10, 20, 105...)
        if (d == 0 && digits.value.isEmpty()) { flipBack(); return }
        digits.value = (digits.value + d).takeLast(3)
        digitJob?.cancel()
        digitJob = lifecycleScope.launch {
            delay(1500)
            val n = digits.value.toIntOrNull() ?: 0
            digits.value = ""
            val all = runCatching { Catalog.channels() }.getOrDefault(emptyList())
            if (n in 1..all.size) {
                req = req.copy(channels = all, channelIndex = n - 1)
                playChannel(n - 1)
            } else flash("No channel $n")
        }
    }

    private fun toggleFavChannel() {
        val ch = req.channels?.getOrNull(channelIndex.value) ?: return
        Store.toggleFavChannel(ch.key)
        flash(if (Store.isFavChannel(ch.key)) "★ Added ${ch.name} to favourites" else "Removed ${ch.name} from favourites")
    }

    private fun castTo(d: CastDevice) {
        lifecycleScope.launch {
            val ok = if (req.channels != null) {
                val ch = req.channels!![channelIndex.value]
                CastLink.sendChannel(d, ch.key)
            } else CastLink.sendVod(d, req.item, req.queue, queueIndex.value, req.labels)
            flash(CastLink.status.value ?: "")
            if (ok) { saveProgress(); engine?.pause() }
        }
    }

    fun showControls() {
        controls.value = true
        lastInteraction = System.currentTimeMillis()
        hideJob?.cancel()
        hideJob = lifecycleScope.launch {
            while (isActive) {
                delay(1000)
                val idle = System.currentTimeMillis() - lastInteraction
                if (idle > 4500 && playing.value && panel.value == Panel.NONE && error.value == null) {
                    controls.value = false; break
                }
            }
        }
    }

    private fun flash(msg: String) {
        toast.value = msg
        lifecycleScope.launch { delay(2500); if (toast.value == msg) toast.value = null }
    }

    fun togglePlay() {
        val e = engine ?: return
        if (e.isPlaying) e.pause() else e.play()
        showControls()
    }

    fun seekBy(delta: Long) {
        val e = engine ?: return
        if (live.value) return
        val base = seekPreview.value ?: e.position
        val target = (base + delta).coerceIn(0, maxOf(0, e.duration - 2000))
        seekPreview.value = target
        pos.value = target
        showControls()
        seekJob?.cancel()
        seekJob = lifecycleScope.launch {
            delay(700)
            e.seekTo(target)
            delay(300)
            seekPreview.value = null
        }
    }

    fun retry() {
        val chs = req.channels
        if (chs != null) { playChannel(channelIndex.value); return }
        val p = req.queue.getOrNull(queueIndex.value) ?: return
        resolveAndPlay(p, engine?.position ?: 0) { msg -> error.value = msg }
    }

    private fun toggleNight() {
        val on = !night.value
        night.value = on
        Store.nightMode = on
        val e = engine
        if (on && e is ExoEngine && e.mayPassThrough()) {
            val p = current; val at = e.position
            if (p != null) { newEngine(false); startPlayable(p, at) }
        } else if (e != null && !e.setNight(on) && on) { flash("Night mode needs the main player · switch in Settings > Player engine"); return }
        flash(if (on) "Night mode on · softer loud scenes, clear speech" else "Night mode off")
    }

    private fun toggleBoost() {
        val on = !boost.value
        boost.value = on
        req.item?.let { item -> Store.updateTitlePrefs(item) { it.copy(boost = on) } }
        val e = engine
        if (on && e is ExoEngine && e.mayPassThrough()) {
            // Dolby/DTS may be going straight to the soundbar, where the boost can't reach it:
            // restart this spot with the sound decoded here (a second of loading)
            val p = current
            val at = e.position
            if (p != null) { newEngine(false); startPlayable(p, at) }
        } else e?.setBoost(on)
        flash(if (on) "Audio boost on · clearer dialogue" + (if (req.item != null) ", remembered for this title" else "") else "Audio boost off")
    }

    fun switchEngine() {
        val p = current ?: return
        val at = engine?.position ?: 0
        usingVlc = !usingVlc
        triedVlcForThis = true
        newEngine(usingVlc)
        startPlayable(p, at)
        flash("Now using ${engine?.name} engine")
    }

    // ------------------------------------------------------------ keys

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN) return super.dispatchKeyEvent(event)
        lastInteraction = System.currentTimeMillis()
        val isLive = req.channels != null
        when (event.keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_SPACE -> { togglePlay(); return true }
            KeyEvent.KEYCODE_MEDIA_PLAY -> { engine?.play(); showControls(); return true }
            KeyEvent.KEYCODE_MEDIA_PAUSE -> { engine?.pause(); showControls(); return true }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { seekBy(30_000); return true }
            KeyEvent.KEYCODE_MEDIA_REWIND -> { seekBy(-30_000); return true }
            KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_PAGE_UP -> { if (isLive) { playChannel(channelIndex.value - 1); return true } }
            KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_PAGE_DOWN -> { if (isLive) { playChannel(channelIndex.value + 1); return true } }
            KeyEvent.KEYCODE_MEDIA_NEXT -> { if (isLive) playChannel(channelIndex.value + 1) else playQueue(queueIndex.value + 1, false); return true }
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> { if (isLive) playChannel(channelIndex.value - 1) else playQueue((queueIndex.value - 1).coerceAtLeast(0), false); return true }
            KeyEvent.KEYCODE_BACK -> {
                when {
                    panel.value != Panel.NONE -> { panel.value = Panel.NONE; showControls(); return true }
                    !controls.value && nextVisible() -> { nextDismissed.value = true; return true }
                    controls.value && playing.value && error.value == null -> { controls.value = false; return true }
                }
            }
        }
        if (isLive && event.keyCode in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9) {
            typeDigit(event.keyCode - KeyEvent.KEYCODE_0); return true
        }
        if (isLive && (event.keyCode == KeyEvent.KEYCODE_PROG_YELLOW || event.keyCode == KeyEvent.KEYCODE_BOOKMARK)) {
            toggleFavChannel(); return true
        }
        // With the controls hidden the D-pad drives playback directly.
        if (!controls.value && panel.value == Panel.NONE) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                    when {
                        nextVisible() -> { saveProgress(finished = true); playQueue(queueIndex.value + 1, false) }
                        else -> togglePlay()
                    }
                    return true
                }
                KeyEvent.KEYCODE_DPAD_LEFT -> { if (!isLive) seekBy(-stepFor(event.repeatCount)) else showControls(); return true }
                KeyEvent.KEYCODE_DPAD_RIGHT -> { if (!isLive) seekBy(stepFor(event.repeatCount)) else showControls(); return true }
                KeyEvent.KEYCODE_DPAD_UP -> { if (isLive) playChannel(channelIndex.value - 1) else showControls(); return true }
                KeyEvent.KEYCODE_DPAD_DOWN -> { if (isLive) playChannel(channelIndex.value + 1) else showControls(); return true }
                KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_INFO -> { showControls(); return true }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onPause() {
        super.onPause()
        saveProgress()
        if (!isInPictureInPictureModeCompat()) engine?.pause()
    }

    private fun isInPictureInPictureModeCompat(): Boolean =
        android.os.Build.VERSION.SDK_INT >= 24 && isInPictureInPictureMode

    override fun onResume() {
        super.onResume()
        hideSystemUi()
    }

    /** The TV's own display mode before we changed it for a movie's frame rate. */
    private var fpsMatched = false

    /**
     * Switch the TV to a refresh rate that is a whole multiple of the movie's frame rate (24 fps on 24 or 48 Hz,
     * 25 on 50 Hz...), so slow pans don't judder. Same resolution only; the TV may blank for a second.
     */
    private fun matchFrameRate(fps: Float) {
        if (fpsMatched || !tv || !Store.matchFrameRate || fps < 20f || android.os.Build.VERSION.SDK_INT < 23) return
        val display = window.decorView.display ?: return
        val cur = display.mode
        fun fits(rate: Float): Boolean { val k = rate / fps; return k >= 0.99f && kotlin.math.abs(k - kotlin.math.round(k)) < 0.004f }
        if (fits(cur.refreshRate)) { fpsMatched = true; return }
        val best = display.supportedModes
            .filter { it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight && fits(it.refreshRate) }
            .minByOrNull { it.refreshRate } ?: run { fpsMatched = true; return }
        fpsMatched = true
        window.attributes = window.attributes.also { it.preferredDisplayModeId = best.modeId }
    }

    private fun restoreDisplayMode() {
        if (android.os.Build.VERSION.SDK_INT >= 23 && window.attributes.preferredDisplayModeId != 0)
            window.attributes = window.attributes.also { it.preferredDisplayModeId = 0 }
    }

    override fun onDestroy() {
        restoreDisplayMode()
        saveProgress()
        engine?.release()
        engine = null
        super.onDestroy()
    }

    // ------------------------------------------------------------ UI

    @Composable
    private fun PlayerUi() {
        val showing by controls
        val pnl by panel
        val err by error
        Box(
            Modifier.fillMaxSize().background(Color.Black)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                    if (controls.value) controls.value = false else showControls()
                }
        ) {
            AndroidView(factory = { container }, modifier = Modifier.fillMaxSize())

            if (buffering.value && err == null) {
                Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = Tc.accent, strokeWidth = 3.dp, modifier = Modifier.size(54.dp))
                    // after a couple of seconds, show how fast the server is sending, so it's clear where a stall comes from
                    var secs by remember { mutableStateOf(0) }
                    LaunchedEffect(Unit) { while (true) { delay(1000); secs++ } }
                    val bps = (engine as? ExoEngine)?.speedBps() ?: 0L
                    if (secs >= 2 && bps > 0 && startedOk) {
                        val mbs = bps / 8.0 / 1_000_000
                        val slow = mbs < ServerStatus.needMBs(currentLabel(), engine?.videoHeight ?: 0)
                        val better = if (secs >= 4 && slow) remember(secs >= 4) { betterServer() } else null
                        Row(
                            Modifier.padding(top = 14.dp).background(Color.Black.copy(alpha = 0.8f), RoundedCornerShape(50)).padding(start = 18.dp, end = if (better != null) 8.dp else 18.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val c = if (slow) ServerStatus.Amber else ServerStatus.Green
                            Box(Modifier.size(8.dp).background(c, RoundedCornerShape(50)))
                            Spacer(Modifier.width(10.dp))
                            Text(
                                (serverLabel.value?.substringBefore(" ·") ?: "The server") + (if (slow) " is slow right now" else " is loading") + " (" + String.format(java.util.Locale.US, "%.1f MB/s", mbs) + ")",
                                color = Color.White, style = MaterialTheme.typography.bodyMedium,
                            )
                            if (better != null) {
                                Spacer(Modifier.width(14.dp))
                                val fr = remember { FocusRequester() }
                                val inter = remember { MutableInteractionSource() }
                                val f by inter.collectIsFocusedAsState()
                                LaunchedEffect(Unit) { delay(150); runCatching { fr.requestFocus() } }
                                Text(
                                    "Switch to ${better.second}",
                                    color = Color(0xFF0B0B10), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold,
                                    modifier = Modifier.focusRequester(fr).clip(RoundedCornerShape(50))
                                        .background(if (f) Color.White else Color.White.copy(alpha = 0.85f))
                                        .clickable(interactionSource = inter, indication = null) { switchServer(better.first) }
                                        .padding(horizontal = 16.dp, vertical = 8.dp),
                                )
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(showing || err != null, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.fillMaxSize()) {
                Controls()
            }

            if (err != null) ErrorBox(err!!, Modifier.align(Alignment.Center))

            toast.value?.let { t ->
                Text(
                    t, color = Color.White, style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 28.dp)
                        .background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(50)).padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            seekPreview.value?.let { s ->
                if (!showing) Text(
                    fmt(s) + " / " + fmt(dur.value), color = Color.White, style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.align(Alignment.Center).background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(12.dp)).padding(16.dp),
                )
            }
            if (digits.value.isNotEmpty()) {
                Text(
                    digits.value, color = Color.White, style = MaterialTheme.typography.displaySmall,
                    modifier = Modifier.align(Alignment.TopEnd).padding(28.dp)
                        .background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(12.dp)).padding(horizontal = 20.dp, vertical = 10.dp),
                )
            }
            EpisodeHelpers(Modifier.align(Alignment.BottomEnd))
            if (pnl != Panel.NONE) SidePanel(pnl, Modifier.align(Alignment.CenterEnd))
        }
    }

    @Composable
    private fun Controls() {
        LaunchedEffect(Unit) {
            delay(80)
            runCatching { if (tv && !live.value) seekFocus.requestFocus() else playFocus.requestFocus() }
        }
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.75f), Color.Transparent, Color.Transparent, Color.Black.copy(alpha = 0.85f)))))
            // top bar
            Row(Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 22.dp), verticalAlignment = Alignment.CenterVertically) {
                if (!tv) CtlButton(Icons.Filled.ArrowBack, "Back") { finish() }
                req.channels?.getOrNull(channelIndex.value)?.let { ch ->
                    ChannelLogo(ch, Modifier.padding(end = 14.dp).size(58.dp))
                }
                Column(Modifier.weight(1f).padding(start = 8.dp)) {
                    Text(title.value, style = MaterialTheme.typography.headlineSmall, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    subtitle.value?.let { Text(it, color = Tc.muted, style = MaterialTheme.typography.bodyMedium, maxLines = 1) }
                }
                if (live.value) Text("● LIVE", color = Tc.accent, style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.width(14.dp))
                Text(listOfNotNull(serverLabel.value.takeIf { req.channels == null }, engineName.value).joinToString(" · "),
                    color = Tc.faint, style = MaterialTheme.typography.labelSmall)
                // how the server is doing right now: dot + speed + smooth / slow / lagging
                liveStatus.value?.let { st ->
                    Spacer(Modifier.width(10.dp))
                    Box(Modifier.size(8.dp).background(st.color, RoundedCornerShape(50)))
                    Spacer(Modifier.width(6.dp))
                    Text(st.line, color = st.color, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.width(22.dp))
                Clock()
            }
            // bottom
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 28.dp, vertical = 20.dp)) {
                if (!live.value && tv) {
                    TvSeekBar()
                } else if (!live.value) {
                    val d = dur.value.coerceAtLeast(1)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(fmt(pos.value), color = Color.White, style = MaterialTheme.typography.labelLarge)
                        Slider(
                            value = (pos.value.toFloat() / d).coerceIn(0f, 1f),
                            onValueChange = { f -> seekPreview.value = (f * d).toLong(); pos.value = (f * d).toLong(); lastInteraction = System.currentTimeMillis() },
                            onValueChangeFinished = { seekPreview.value?.let { engine?.seekTo(it) }; seekPreview.value = null },
                            colors = SliderDefaults.colors(thumbColor = Tc.accent, activeTrackColor = Tc.accent, inactiveTrackColor = Color.White.copy(alpha = 0.25f)),
                            modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                        )
                        Text(fmt(dur.value), color = Color.White, style = MaterialTheme.typography.labelLarge)
                        EndsAt()
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val isLive = req.channels != null
                    if (isLive) CtlButton(Icons.Filled.SkipPrevious, "Prev channel") { playChannel(channelIndex.value - 1) }
                    else CtlButton(Icons.Filled.Replay10, "Back 10s") { seekBy(-10_000) }
                    CtlButton(if (playing.value) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (playing.value) "Pause" else "Play", big = true, focus = playFocus) { togglePlay() }
                    if (isLive) CtlButton(Icons.Filled.SkipNext, "Next channel") { playChannel(channelIndex.value + 1) }
                    else CtlButton(Icons.Filled.Forward10, "Forward 10s") { seekBy(10_000) }
                    if (!isLive && queueIndex.value + 1 < req.queue.size) {
                        Spacer(Modifier.width(6.dp))
                        NextPill { saveProgress(finished = true); playQueue(queueIndex.value + 1, false) }
                    }
                    // what Audio boost does, shown in the empty middle of the row while it's highlighted
                    Box(Modifier.weight(1f).padding(end = 20.dp), contentAlignment = Alignment.CenterEnd) {
                        val hint = soundHint.value
                        if (hint != null && tv) Text(
                            androidx.compose.ui.text.buildAnnotatedString {
                                pushStyle(androidx.compose.ui.text.SpanStyle(color = Color.White, fontWeight = FontWeight.Bold)); append(hint.substringBefore("|")); pop()
                                append(" · " + hint.substringAfter("|"))
                            },
                            color = Tc.muted, style = MaterialTheme.typography.bodyMedium, maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 18.dp),
                        )
                    }
                    if (isLive) CtlButton(Icons.Filled.List, "Channels") { panel.value = Panel.CHANNELS }
                    else if (req.queue.size > 1) CtlButton(Icons.Filled.List, "Episodes") { panel.value = Panel.EPISODES }
                    if (!isLive && (req.servers.size > 1 || (req.episodeNums != null && req.seriesAlts.isNotEmpty())))
                        CtlButton(Icons.Filled.Dns, "Servers") { panel.value = Panel.SERVERS }
                    CtlButton(Icons.Filled.Audiotrack, "Audio") { panel.value = Panel.AUDIO }
                    SoundSwitch("Audio boost", "makes quiet movies louder and dialogue clearer", boost.value) { toggleBoost() }
                    SoundSwitch("Night mode", "softer loud scenes, speech stays clear", night.value) { toggleNight() }
                    CtlButton(Icons.Filled.Subtitles, "Subtitles") { panel.value = Panel.SUBS }
                    if (!isLive) CtlButton(Icons.Filled.Speed, "Speed") { panel.value = Panel.SPEED }
                    CtlButton(Icons.Filled.AspectRatio, "Picture") { panel.value = Panel.FIT }
                    CtlButton(Icons.Filled.Bedtime, sleepLabel.value ?: "Sleep timer") { panel.value = Panel.SLEEP }
                    if (isLive) {
                        val ch = req.channels?.getOrNull(channelIndex.value)
                        val fav = ch != null && Store.favChannels.contains(ch.key)
                        CtlButton(if (fav) Icons.Filled.Star else Icons.Filled.StarBorder, if (fav) "Favourite" else "Add to favourites") { toggleFavChannel() }
                    }
                    if (!tv) CtlButton(Icons.Filled.Cast, "Play on TV") { CastLink.discover(); panel.value = Panel.CAST }
                    CtlButton(Icons.Filled.Settings, "Engine") { switchEngine() }
                }
            }
        }
    }

    /** The time of day, top right; follows the phone/TV's 12- or 24-hour setting. */
    @Composable
    private fun Clock() {
        var now by remember { mutableStateOf(System.currentTimeMillis()) }
        LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(10_000) } }
        val text = remember(now / 60_000) { android.text.format.DateFormat.getTimeFormat(this@PlayerActivity).format(java.util.Date(now)) }
        Text(text, color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    }

    /** "Ends at 11:31 PM": when the video will finish at the current speed. */
    @Composable
    private fun EndsAt() {
        val d = dur.value
        if (d <= 0L || live.value) return
        val left = ((d - pos.value).coerceAtLeast(0) / speed.value.coerceAtLeast(0.25f)).toLong()
        val end = System.currentTimeMillis() + left
        val text = remember(end / 60_000) { android.text.format.DateFormat.getTimeFormat(this@PlayerActivity).format(java.util.Date(end)) }
        Spacer(Modifier.width(14.dp))
        Box(Modifier.width(1.dp).height(14.dp).background(Color.White.copy(alpha = 0.25f)))
        Spacer(Modifier.width(14.dp))
        Text("Ends at ", color = Tc.muted, style = MaterialTheme.typography.labelLarge)
        Text(text, color = Color.White, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
    }

    /** Focusable progress bar for remotes: ◀ ▶ seek (hold to go faster), OK = play/pause. */
    @Composable
    private fun TvSeekBar() {
        val interaction = remember { MutableInteractionSource() }
        val focused by interaction.collectIsFocusedAsState()
        val d = dur.value.coerceAtLeast(1)
        val frac = (pos.value.toFloat() / d).coerceIn(0f, 1f)
        Column(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(fmt(pos.value), color = Color.White, style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.weight(1f))
                if (focused) Text("◀ ▶ to seek · hold to go faster", color = Tc.muted, style = MaterialTheme.typography.labelSmall)
                Spacer(Modifier.weight(1f))
                Text("-" + fmt((dur.value - pos.value).coerceAtLeast(0)), color = Color.White, style = MaterialTheme.typography.labelLarge)
                EndsAt()
            }
            Spacer(Modifier.height(8.dp))
            Box(
                Modifier.fillMaxWidth().height(if (focused) 26.dp else 18.dp)
                    .focusRequester(seekFocus)
                    .onKeyEvent { ev ->
                        if (ev.type != KeyEventType.KeyDown) return@onKeyEvent false
                        val rep = ev.nativeKeyEvent.repeatCount
                        when (ev.key) {
                            Key.DirectionLeft -> { seekBy(-stepFor(rep)); true }
                            Key.DirectionRight -> { seekBy(stepFor(rep)); true }
                            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> { togglePlay(); true }
                            else -> false
                        }
                    }
                    .focusable(interactionSource = interaction),
                contentAlignment = Alignment.CenterStart,
            ) {
                Box(Modifier.fillMaxWidth().height(if (focused) 6.dp else 4.dp).clip(RoundedCornerShape(3.dp)).background(Color.White.copy(alpha = 0.25f)))
                Box(Modifier.fillMaxWidth(frac).height(if (focused) 6.dp else 4.dp).clip(RoundedCornerShape(3.dp)).background(Tc.accent))
                Box(
                    Modifier.fillMaxWidth(frac).height(if (focused) 26.dp else 18.dp),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    Box(Modifier.size(if (focused) 22.dp else 12.dp).clip(RoundedCornerShape(50)).background(if (focused) Color.White else Tc.accent))
                }
            }
        }
    }

    @Composable
    private fun CtlButton(icon: ImageVector, label: String, big: Boolean = false, focus: FocusRequester? = null, onClick: () -> Unit) {
        val interaction = remember { MutableInteractionSource() }
        val focused by interaction.collectIsFocusedAsState()
        LaunchedEffect(focused) { if (focused) lastInteraction = System.currentTimeMillis() }
        val lift = animateFloatAsState(if (focused) 1.08f else 1f, tween(150), label = "lift")
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
                    .graphicsLayer { scaleX = lift.value; scaleY = lift.value }
                    .clip(RoundedCornerShape(50))
                    .background(if (focused) Color.White else if (big) Color.White.copy(alpha = 0.16f) else Color.Transparent)
                    .clickable(interactionSource = interaction, indication = null) { lastInteraction = System.currentTimeMillis(); onClick() }
                    .padding(if (big) 14.dp else 10.dp),
            ) {
                Icon(icon, label, tint = if (focused) Color.Black else Color.White, modifier = Modifier.size(if (big) 34.dp else 24.dp))
            }
            // a fixed-height label slot, so the row never shifts when a label appears
            Box(Modifier.height(18.dp).padding(top = 4.dp)) {
                if (focused && tv) Text(label, color = Color.White, style = MaterialTheme.typography.labelSmall)
            }
        }
    }

    /** Audio boost / Night mode: a round button like the others, with a small on/off switch inside. */
    @Composable
    private fun SoundSwitch(name: String, what: String, on: Boolean, onToggle: () -> Unit) {
        val interaction = remember { MutableInteractionSource() }
        val focused by interaction.collectIsFocusedAsState()
        LaunchedEffect(focused) {
            if (focused) { soundHint.value = "$name|$what"; lastInteraction = System.currentTimeMillis() }
            else if (soundHint.value?.startsWith("$name|") == true) soundHint.value = null
        }
        val lift = animateFloatAsState(if (focused) 1.08f else 1f, tween(150), label = "lift")
        val knob by androidx.compose.animation.core.animateDpAsState(if (on) 12.dp else 2.dp, tween(160), label = "knob")
        val track = if (on) Tc.accent else if (focused) Color.Black.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.35f)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.graphicsLayer { scaleX = lift.value; scaleY = lift.value }
                    .clip(RoundedCornerShape(50))
                    .background(if (focused) Color.White else Color.Transparent)
                    .clickable(interactionSource = interaction, indication = null) { lastInteraction = System.currentTimeMillis(); onToggle() }
                    .padding(10.dp)
                    .size(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(24.dp, 14.dp).clip(RoundedCornerShape(7.dp)).background(track)) {
                    Box(Modifier.padding(start = knob, top = 2.dp).size(10.dp).clip(RoundedCornerShape(5.dp)).background(Color.White))
                }
            }
            Box(Modifier.height(18.dp).padding(top = 4.dp)) {
                if (focused && tv) Text(name, color = Color.White, style = MaterialTheme.typography.labelSmall)
            }
        }
    }

    /** The end of an episode (credits): the last 4% of it, at least the last 40 seconds. */
    private fun nextVisible(): Boolean {
        if (live.value || req.channels != null || queueIndex.value + 1 >= req.queue.size || nextDismissed.value) return false
        val d = dur.value
        if (d <= 300_000) return false
        val window = maxOf(40_000L, d * 4 / 100)
        return (d - pos.value) in 1..window
    }

    /** "⏭ Next episode" in the controls, with what comes next written beside it. */
    @Composable
    private fun NextPill(onClick: () -> Unit) {
        val interaction = remember { MutableInteractionSource() }
        val focused by interaction.collectIsFocusedAsState()
        LaunchedEffect(focused) { if (focused) lastInteraction = System.currentTimeMillis() }
        val lift = animateFloatAsState(if (focused) 1.05f else 1f, tween(150), label = "lift")
        Column {
            Row(
                Modifier.graphicsLayer { scaleX = lift.value; scaleY = lift.value }
                    .clip(RoundedCornerShape(50)).background(if (focused) Color.White else Color.White.copy(alpha = 0.14f))
                    .clickable(interactionSource = interaction, indication = null) { lastInteraction = System.currentTimeMillis(); onClick() }
                    .padding(start = 14.dp, end = 18.dp, top = 11.dp, bottom = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.SkipNext, null, tint = if (focused) Color.Black else Color.White, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(8.dp))
                Text("Next episode", color = if (focused) Color.Black else Color.White, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            }
            Box(Modifier.height(18.dp).padding(top = 4.dp, start = 4.dp)) {
                req.labels?.getOrNull(queueIndex.value + 1)?.let { Text("Up next: $it", color = Tc.muted, style = MaterialTheme.typography.labelSmall, maxLines = 1) }
            }
        }
    }

    /** "Up next" near the end of an episode. */
    @Composable
    private fun EpisodeHelpers(modifier: Modifier) {
        if (live.value || req.channels != null || error.value != null) return
        if (req.queue.size <= 1) return
        val show = nextVisible()
        // counts down from 10 once the card appears, then starts the next episode by itself
        var left by remember(queueIndex.value) { mutableStateOf(10) }
        LaunchedEffect(show, queueIndex.value) {
            if (!show) { left = 10; return@LaunchedEffect }
            left = 10
            while (left > 0) { delay(1000); if (!nextVisible()) return@LaunchedEffect; left-- }
            if (nextVisible()) { saveProgress(finished = true); playQueue(queueIndex.value + 1, false) }
        }
        androidx.compose.animation.AnimatedVisibility(
            show, modifier = modifier.padding(end = 32.dp, bottom = if (controls.value) 170.dp else 36.dp),
            enter = androidx.compose.animation.slideInHorizontally { it / 3 } + androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.fadeOut(),
        ) {
            val label = req.labels?.getOrNull(queueIndex.value + 1) ?: "Episode ${queueIndex.value + 2}"
            Column(
                Modifier.width(330.dp).clip(RoundedCornerShape(20.dp)).background(Color(0xF2101016))
                    .border(1.dp, Color.White.copy(alpha = 0.1f), RoundedCornerShape(20.dp)).padding(18.dp)
            ) {
                Text("UP NEXT", color = Tc.muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                Text(label, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp))
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    // "Play now" fills up as the seconds pass
                    Box(
                        Modifier.clip(RoundedCornerShape(50)).background(Color.White)
                            .clickable { saveProgress(finished = true); playQueue(queueIndex.value + 1, false) }
                    ) {
                        Box(Modifier.matchParentSize().fillMaxWidth().background(Color.Transparent)) {
                            Box(Modifier.fillMaxHeight().fillMaxWidth((10 - left) / 10f).background(Tc.accent.copy(alpha = 0.25f)))
                        }
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.PlayArrow, null, tint = Color.Black, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Play now · $left", color = Color.Black, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        }
                    }
                    TextBtn("Watch credits") { nextDismissed.value = true }
                }
                Text(if (tv && !controls.value) "OK to play now · Back to watch the credits" else "Starts by itself in $left s",
                    color = Tc.faint, fontSize = 11.sp, modifier = Modifier.padding(top = 10.dp))
            }
        }
    }

    @Composable
    private fun ErrorBox(msg: String, modifier: Modifier) {
        Column(
            modifier.background(Color.Black.copy(alpha = 0.8f), RoundedCornerShape(16.dp)).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Can't play this", style = MaterialTheme.typography.titleLarge, color = Color.White)
            Spacer(Modifier.height(6.dp))
            Text(msg, color = Tc.muted, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TextBtn("Retry") { retry() }
                TextBtn(if (usingVlc) "Try built-in player" else "Try VLC engine") { switchEngine() }
                if (req.channels != null) TextBtn("Next channel") { playChannel(channelIndex.value + 1) }
                TextBtn("Close") { finish() }
            }
        }
    }

    @Composable
    private fun TextBtn(label: String, onClick: () -> Unit) {
        val interaction = remember { MutableInteractionSource() }
        val focused by interaction.collectIsFocusedAsState()
        Text(
            label, color = if (focused) Color.Black else Color.White, style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.clip(RoundedCornerShape(50)).background(if (focused) Color.White else Tc.surface3)
                .clickable(interactionSource = interaction, indication = null, onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 9.dp),
        )
    }

    @Composable
    private fun SidePanel(p: Panel, modifier: Modifier) {
        data class Opt(val label: String, val selected: Boolean, val keepOpen: Boolean = false, val sub: String? = null, val dot: Color? = null, val action: () -> Unit)
        val e = engine
        val (heading, opts) = when (p) {
            Panel.AUDIO -> "Audio" to (e?.audioTracks().orEmpty().map { t -> Opt(t.label, t.selected) {
                e?.selectAudio(t.id)
                req.item?.let { Store.updateTitlePrefs(it) { tp -> tp.copy(audio = langOf(t.label)) } }
            } })
            Panel.SUBS -> "Subtitles" to (listOf(Opt("Off", e?.subtitleTracks()?.none { it.selected } ?: true) {
                e?.selectSubtitle(null)
                req.item?.let { Store.updateTitlePrefs(it) { tp -> tp.copy(subtitlesOff = true, subtitle = null) } }
            }) + e?.subtitleTracks().orEmpty().map { t ->
                val online = t.label.contains("os_")
                Opt(if (online) "$extLang (downloaded)" else t.label, t.selected) {
                    e?.selectSubtitle(t.id)
                    if (!online) req.item?.let { Store.updateTitlePrefs(it) { tp -> tp.copy(subtitlesOff = false, subtitle = langOf(t.label)) } }
                }
            } + (if (req.channels == null) listOf(Opt("🔍  Search online…", false, keepOpen = true) { searchSubs() }) else emptyList()) +
                (if (extSub != null) listOf(
                    Opt("⏪  Show subtitles earlier (−0.5 s)", false, keepOpen = true) { nudgeSub(-500) },
                    Opt("⏩  Show subtitles later (+0.5 s)", false, keepOpen = true) { nudgeSub(500) },
                ) else emptyList()))
            Panel.SUBSEARCH -> "Online subtitles" to (subStatus.value?.let { st -> listOf(Opt(st, false, keepOpen = true) {}) }
                ?: subResults.value.orEmpty().map { r -> Opt(r.display, false) { useOnlineSub(r) } })
            Panel.SERVERS -> {
                LaunchedEffect(Unit) { pingServers() }
                val ls = liveStatus.value
                fun other(name: String, label: String?, url: String?): Pair<String, Color> {
                    val st = ServerStatus.forServer(name, label, url?.let { answerMs[it] }, url?.let { ServerHealth.isDead(it) } ?: false)
                    val cam = if (ServerStatus.isCinema((label ?: "") + " " + (url ?: ""))) " · cinema recording" else ""
                    return (st.line + cam) to st.color
                }
                "Servers" to (if (req.episodeNums != null)
                    listOf(Opt("${serverLabel.value ?: "Current server"} · playing", true, sub = ls?.line, dot = ls?.color) {}) +
                        req.seriesAlts.mapIndexed { i, a -> val (s, c) = other(serverName(a.sourceId, a.ref), null, a.ref); Opt(serverName(a.sourceId, a.ref), false, sub = s, dot = c) { switchServer(i) } }
                else req.servers.mapIndexed { i, sv ->
                    val u = sv.playable?.url ?: sv.alt?.ref
                    if (i == serverIdx) Opt(sv.name + " · playing", true, sub = ls?.line, dot = ls?.color) {}
                    else { val (s, c) = other(sv.name.substringBefore(" ·"), sv.name, u); Opt(sv.name, false, sub = s, dot = c) { switchServer(i) } }
                })
            }
            Panel.SPEED -> "Speed" to listOf(0.75f, 1f, 1.25f, 1.5f, 2f).map { s -> Opt(if (s == 1f) "Normal" else "${s}x", speed.value == s) { speed.value = s; e?.setSpeed(s) } }
            Panel.FIT -> "Picture" to Fit.entries.map { f -> Opt(f.label, fit.value == f) { fit.value = f; e?.setFit(f) } }
            Panel.CHANNELS -> "Channels" to (req.channels.orEmpty().mapIndexed { i, c -> Opt(c.name, i == channelIndex.value) { playChannel(i) } })
            Panel.EPISODES -> "Episodes" to req.queue.mapIndexed { i, q -> Opt(req.labels?.getOrNull(i) ?: q.title, i == queueIndex.value) { saveProgress(); playQueue(i, true) } }
            Panel.SLEEP -> "Sleep timer" to listOf(
                Opt("Off", sleepLabel.value == null) { setSleep(null) },
                Opt("15 minutes", false) { setSleep(15) },
                Opt("30 minutes", false) { setSleep(30) },
                Opt("60 minutes", false) { setSleep(60) },
                Opt("90 minutes", false) { setSleep(90) },
                Opt("End of this episode / movie", sleepAtEnd) { setSleep(null, atEnd = true) },
            )
            Panel.CAST -> "Play on another screen" to CastLink.devices.map { d -> Opt(d.name, false) { castTo(d) } }
            Panel.NONE -> "" to emptyList()
        }
        val first = remember(p) { FocusRequester() }
        val state = rememberLazyListState(initialFirstVisibleItemIndex = opts.indexOfFirst { it.selected }.coerceAtLeast(0))
        LaunchedEffect(p, opts.firstOrNull()?.label) { delay(100); runCatching { first.requestFocus() } }
        Column(
            modifier.padding(16.dp).fillMaxHeight().width(if (tv) 340.dp else 300.dp)
                .clip(RoundedCornerShape(22.dp)).background(Color(0xF0101016))
                .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(22.dp))
                .padding(vertical = 22.dp)
        ) {
            Text(heading, style = MaterialTheme.typography.titleLarge, color = Color.White, modifier = Modifier.padding(horizontal = 22.dp, vertical = 8.dp))
            if (opts.isEmpty()) Text("None available for this video", color = Tc.muted, modifier = Modifier.padding(22.dp))
            LazyColumn(state = state, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                itemsIndexed(opts) { i, o ->
                    val interaction = remember { MutableInteractionSource() }
                    val focused by interaction.collectIsFocusedAsState()
                    val focusMod = if (o.selected || (i == 0 && opts.none { it.selected })) Modifier.focusRequester(first) else Modifier
                    Row(
                        focusMod.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                            .background(if (focused) Color.White else Color.Transparent)
                            .clickable(interactionSource = interaction, indication = null) {
                                val before = panel.value
                                o.action()
                                // "keep open" rows (search, timing) leave the panel up; a row that opened another panel wins
                                if (!o.keepOpen && panel.value == before) panel.value = Panel.NONE
                                showControls()
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(8.dp).background(o.dot ?: if (o.selected) Tc.accent else Color.Transparent, RoundedCornerShape(50)))
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(o.label, color = if (focused) Color.Black else Color.White, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            o.sub?.let { Text(it, color = if (focused) Color.DarkGray else (o.dot ?: Tc.muted), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, maxLines = 1) }
                        }
                    }
                }
            }
        }
    }

    private fun fmt(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, sec) else String.format(Locale.US, "%02d:%02d", m, sec)
    }
}
