package live.tufan.app.ui.components

import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem as ExoItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import live.tufan.app.data.Catalog
import live.tufan.app.data.ServerHealth
import live.tufan.app.data.Store
import live.tufan.app.model.Kind
import live.tufan.app.model.MediaItem
import live.tufan.app.model.Playable
import live.tufan.app.net.Http
import live.tufan.app.net.Urls
import live.tufan.app.ui.theme.LocalIsTv
import live.tufan.app.util.DeviceCaps
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/*
 * Previews while browsing (TV), made to start as quickly as these servers allow:
 * - the card opens at once with the title's picture; the video fades in over it when ready,
 * - the video file for the highlighted poster (and its neighbours) is looked up the moment the highlight
 *   lands, so that work is already done,
 * - one player stays ready instead of a new one each time,
 * - it starts 3 minutes in (a shorter jump through the file than before),
 * - what was just previewed is kept on disk (up to 200 MB), so going back to it starts at once.
 * It stays small and separate from the real player: at most 1080p, never 4K/HEVC, sound decoded here
 * (never handed to a soundbar as Dolby), and the video chip is given back the moment the app is paused.
 */

/** Where the highlighted poster is (TV), for the Netflix-style preview card. */
object CardPreview {
    val target = mutableStateOf<Pair<MediaItem, androidx.compose.ui.geometry.Rect>?>(null)
    fun focus(item: MediaItem, bounds: androidx.compose.ui.geometry.Rect) { target.value = item to bounds }
    fun blur(item: MediaItem) { if (target.value?.first?.key == item.key) target.value = null }
}

/** The row a poster sits in, so the posters either side of the highlight can be looked up ahead of time. */
val LocalPreviewRow = compositionLocalOf<List<MediaItem>?> { null }

/** Video files found for previews, looked up ahead of time (kept 15 minutes). */
object PreviewStreams {
    private val found = ConcurrentHashMap<String, Pair<Long, Playable?>>()
    private val pending = ConcurrentHashMap<String, Deferred<Playable?>>()

    fun prefetch(item: MediaItem) {
        if (!Store.previews.value) return
        val k = item.key
        if (found[k]?.let { System.currentTimeMillis() - it.first < 15 * 60_000 } == true || pending.containsKey(k)) return
        pending[k] = Catalog.scope.async {
            val p = withTimeoutOrNull(8000) { runCatching { lookup(item) }.getOrNull() }
            found[k] = System.currentTimeMillis() to p
            pending.remove(k)
            p
        }
    }

    @Volatile private var soon: kotlinx.coroutines.Job? = null
    /** Look these up once the highlight has paused for a moment (not for every poster scrolled past). */
    fun prefetchSoon(items: List<MediaItem>) {
        soon?.cancel()
        soon = Catalog.scope.launch { delay(300); runCatching { items.forEach { prefetch(it) } } }
    }

    suspend fun get(item: MediaItem): Playable? {
        found[item.key]?.let { (t, p) -> if (System.currentTimeMillis() - t < 15 * 60_000) return p }
        prefetch(item)
        return pending[item.key]?.await() ?: found[item.key]?.second
    }

    /** An easy version from a working server (the first episode, for a series). */
    private suspend fun lookup(item: MediaItem): Playable? {
        if (ServerHealth.isDead(item.sourceId)) return null
        val d = Catalog.detail(item)
        val p = d.versions.firstOrNull { easy(it) && !ServerHealth.isDead(it.url) }
            ?: d.seasons.firstOrNull()?.episodes?.firstOrNull()?.playable?.takeIf { easy(it) }
            ?: return null
        return runCatching { Catalog.resolve(p) }.getOrNull()?.takeIf { it.url.startsWith("http") && easy(it) }
    }
}

/** The one preview player, kept ready while browsing (rebuilt only if the sound setting changes). */
@OptIn(UnstableApi::class)
object PreviewPlayer {
    private var player: ExoPlayer? = null
    private var withSound = false
    private var cache: SimpleCache? = null

    fun get(ctx: android.content.Context): ExoPlayer? {
        val sound = Store.previewSound.value
        player?.let { if (withSound == sound) return it; runCatching { it.release() }; player = null }
        withSound = sound
        return runCatching { build(ctx.applicationContext, sound) }.getOrNull()?.also { player = it }
    }

    /** Stop and let go of the video chip (the player itself stays, ready for the next preview). */
    fun stop() { runCatching { player?.volume = 0f; player?.stop(); player?.clearMediaItems() } }

    fun release() { runCatching { player?.release() }; player = null }

    /** The player if one exists (never builds one). */
    fun current(): ExoPlayer? = player

    private fun cache(ctx: android.content.Context): SimpleCache? {
        cache?.let { return it }
        return runCatching {
            SimpleCache(File(ctx.cacheDir, "previews"), LeastRecentlyUsedCacheEvictor(200L * 1024 * 1024), StandaloneDatabaseProvider(ctx))
        }.getOrNull()?.also { cache = it }
    }

    private fun build(ctx: android.content.Context, sound: Boolean): ExoPlayer {
        val net = androidx.media3.datasource.DefaultDataSource.Factory(ctx, OkHttpDataSource.Factory(Http.media).setUserAgent(Http.UA))
        val source = cache(ctx)?.let { c ->
            CacheDataSource.Factory().setCache(c).setUpstreamDataSourceFactory(net).setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        } ?: net
        val renderers = object : DefaultRenderersFactory(ctx) {
            override fun buildAudioSink(context: android.content.Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): androidx.media3.exoplayer.audio.AudioSink {
                @Suppress("DEPRECATION")
                return androidx.media3.exoplayer.audio.DefaultAudioSink.Builder(context)
                    .setAudioCapabilities(androidx.media3.exoplayer.audio.AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES)
                    .build()
            }
        }.setEnableDecoderFallback(true)
        return ExoPlayer.Builder(ctx, renderers)
            .setMediaSourceFactory(DefaultMediaSourceFactory(source))
            // start playing as soon as half a second is in hand
            .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(3_000, 10_000, 500, 1_500).build())
            .build().apply {
                volume = 0f
                trackSelectionParameters = trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, !sound)
                    .setMaxAudioChannelCount(2)
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    .setMaxVideoSize(1920, 1080)
                    .build()
            }
    }
}

/**
 * The preview video, at its true shape (never stretched or cut): plays [item] after [waitMs], tells
 * [onShown] when real frames are on screen, and keeps playing (looping) until the highlight moves.
 */
@OptIn(UnstableApi::class)
@Composable
private fun PreviewVideo(item: MediaItem, playable: Playable?, waitMs: Long, modifier: Modifier, want: String? = null, onLangs: ((List<String>) -> Unit)? = null, strict: Boolean = false, onShown: (Boolean) -> Unit) {
    val ctx = LocalContext.current
    val wantNow by androidx.compose.runtime.rememberUpdatedState(want)
    val langsTo by androidx.compose.runtime.rememberUpdatedState(onLangs)
    var active by remember { mutableStateOf(true) }
    var aspect by remember(item.key) { mutableStateOf(16f / 9f) }
    var view by remember { mutableStateOf<TextureView?>(null) }
    val owner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            // ON_PAUSE comes before the real player opens: give the video chip back right away
            if (e == androidx.lifecycle.Lifecycle.Event.ON_PAUSE) { active = false; onShown(false); PreviewPlayer.stop() }
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) active = true
        }
        owner.lifecycle.addObserver(obs)
        onDispose {
            owner.lifecycle.removeObserver(obs)
            PreviewPlayer.stop()
            view?.let { v -> runCatching { PreviewPlayer.current()?.clearVideoTextureView(v) } }
        }
    }
    // the whole frame at its true shape, centred: a film wider than the space gets bars above and below,
    // a taller one gets bars at the sides
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val boxAspect = if (maxHeight.value > 0f) maxWidth.value / maxHeight.value else 16f / 9f
        val m = if (aspect >= boxAspect) Modifier.fillMaxWidth().aspectRatio(aspect) else Modifier.fillMaxHeight().aspectRatio(aspect)
        AndroidView(factory = { c -> TextureView(c).also { view = it } }, modifier = m)
    }
    LaunchedEffect(item.key, playable?.url, active, view) {
        onShown(false)
        PreviewPlayer.stop()
        val tv = view ?: return@LaunchedEffect
        if (!active) return@LaunchedEffect
        delay(waitMs)
        val s = withTimeoutOrNull(6000) {
            runCatching {
                // an episode tile plays that very episode (or nothing), never another one
                if (strict) playable?.takeIf { easy(it, allowHevc = true) }?.let { Catalog.resolve(it) }
                else playable?.takeIf { easy(it) }?.let { Catalog.resolve(it) } ?: PreviewStreams.get(item)
            }.getOrNull()
        } ?: return@LaunchedEffect
        if (!s.url.startsWith("http")) return@LaunchedEffect
        val p = PreviewPlayer.get(ctx) ?: return@LaunchedEffect
        runCatching { p.setVideoTextureView(tv) }
        var failed = false
        // a few minutes in, past the opening titles (often dark or just names)
        val start = if (item.kind == Kind.SERIES) 90_000L else 420_000L
        val l = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) { failed = true }
            override fun onVideoSizeChanged(v: androidx.media3.common.VideoSize) {
                if (v.width > 0 && v.height > 0) aspect = v.width * v.pixelWidthHeightRatio / v.height
            }
            // keep going while the highlight stays: at the end, start again from the preview point
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) runCatching { p.seekTo(if (p.duration > start + 60_000) start else 0L); p.play() }
            }
        }
        p.addListener(l)
        try {
            p.volume = 0f
            // no language chosen for the last preview carries over
            runCatching { p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_AUDIO).build() }
            langsTo?.invoke(live.tufan.app.util.AudioInfo.known(s, s.label))
            p.setMediaItem(ExoItem.fromUri(Urls.safe(s.url)), start)
            p.prepare()
            p.playWhenReady = true
            val ok = withTimeoutOrNull(10_000) { while (!(p.isPlaying && p.playbackState == Player.STATE_READY) && !failed) delay(100); !failed } ?: false
            if (!ok) { PreviewPlayer.stop(); return@LaunchedEffect }
            // the file's real audio languages; and the preview speaks the film's own language (English for international films)
            runCatching {
                val groups = p.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
                val names = live.tufan.app.util.AudioInfo.fromFormats(groups.flatMap { g -> (0 until g.length).map { g.getTrackFormat(it) } })
                if (names.isNotEmpty()) { live.tufan.app.util.AudioInfo.remember(s.url, names); langsTo?.invoke(names) }
                val w = wantNow
                if (w != null && groups.size > 1) {
                    val wn = live.tufan.app.util.AudioLang.name(w)
                    val g = groups.firstOrNull { g -> live.tufan.app.util.AudioInfo.nameOf(g.getTrackFormat(0)) == wn }
                    if (g != null && !g.isSelected) p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                        .setOverrideForType(androidx.media3.common.TrackSelectionOverride(g.mediaTrackGroup, 0)).build()
                }
            }
            onShown(true)
            // sound fades in gently once the picture is up (a little quieter than normal playback)
            if (Store.previewSound.value) {
                delay(500)
                for (i in 1..20) { p.volume = 0.7f * i / 20f; delay(50) }
            }
            kotlinx.coroutines.awaitCancellation()
        } finally {
            runCatching { p.volume = 0f }
            p.removeListener(l)
        }
    }
}

/** Title page: the movie plays in the picture behind the title, at its true shape. */
@Composable
fun BrowsePreview(item: MediaItem?, modifier: Modifier = Modifier, playable: Playable? = null, waitMs: Long = 1200) {
    if (!LocalIsTv.current || !Store.previews.value || item == null) return
    var shown by remember(item.key) { mutableStateOf(false) }
    val alpha by animateFloatAsState(if (shown) 1f else 0f, tween(600), label = "preview")
    PreviewVideo(item, playable, waitMs, modifier.graphicsLayer { this.alpha = alpha }.background(Color.Black)) { shown = it }
}

/** The episode's own preview inside its tile, a moment after the highlight lands on it. */
@Composable
fun EpisodePreview(show: MediaItem, playable: Playable, modifier: Modifier = Modifier, want: String? = null,
                   onLangs: (List<String>) -> Unit = {}, onShown: (Boolean) -> Unit = {}) {
    if (!LocalIsTv.current || !Store.previews.value) return
    var shown by remember(playable.url) { mutableStateOf(false) }
    val alpha by animateFloatAsState(if (shown) 1f else 0f, tween(450), label = "epPreview")
    PreviewVideo(show, playable, 700, modifier.graphicsLayer { this.alpha = alpha }.background(Color.Black), want = want, onLangs = onLangs, strict = true) {
        shown = it; onShown(it)
    }
}

/**
 * Netflix-style: 0.7 seconds after the highlight lands on a poster, a wide card grows out of it with the
 * title's picture, floating over its neighbours (nothing underneath moves); the video fades in over the
 * picture as soon as it's ready. Any arrow puts it away; OK opens the title.
 */
@Composable
fun CardPreviewOverlay() {
    if (!LocalIsTv.current || !Store.previews.value) return
    val t = CardPreview.target.value ?: return
    val (item, b) = t
    val density = androidx.compose.ui.platform.LocalDensity.current
    var open by remember(item.key) { mutableStateOf(false) }
    var playing by remember(item.key) { mutableStateOf(false) }
    LaunchedEffect(item.key) { delay(700); open = true }
    val grow by animateFloatAsState(if (open) 1f else 0f, tween(200), label = "grow")
    val video by animateFloatAsState(if (playing) 1f else 0f, tween(450), label = "video")
    var langs by remember(item.key) { mutableStateOf<List<String>>(emptyList()) }
    var want by remember(item.key) { mutableStateOf(live.tufan.app.util.AudioLang.want(item, null)) }
    LaunchedEffect(item.key) {
        val l = runCatching { live.tufan.app.data.Meta.lookup(item.title, item.year, item.kind, full = true)?.lang }.getOrNull()
        want = live.tufan.app.util.AudioLang.want(item, l)
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val screenW = constraints.maxWidth.toFloat(); val screenH = constraints.maxHeight.toFloat()
        with(density) {
            val margin = 24.dp.toPx()
            val infoH = 84.dp.toPx()
            val left = margin + 76.dp.toPx() // never over the side menu
            val maxW = minOf(520.dp.toPx(), screenW - left - margin, (screenH - 2 * margin - infoH) * 16f / 9f)
            if (maxW < 160.dp.toPx()) return@BoxWithConstraints
            val w = (b.width * 2.7f).coerceAtLeast(300.dp.toPx()).coerceAtMost(maxW)
            val videoH = w * 9f / 16f
            val h = videoH + infoH
            fun fit(v: Float, lo: Float, hi: Float) = if (hi < lo) lo else v.coerceIn(lo, hi)
            val x = fit(b.center.x - w / 2, left, screenW - w - margin)
            val y = fit(b.center.y - h / 2, margin, screenH - h - margin)
            Column(
                Modifier
                    .offset { IntOffset(x.toInt(), y.toInt()) }
                    .size(w.toDp(), h.toDp())
                    .graphicsLayer {
                        alpha = grow
                        val s = 0.82f + 0.18f * grow
                        scaleX = s; scaleY = s
                        shadowElevation = 24.dp.toPx() * grow
                        shape = RoundedCornerShape(14.dp)
                        clip = true
                    }
                    .border(3.dp, Color.White, RoundedCornerShape(14.dp)),
            ) {
                Box(Modifier.fillMaxWidth().height(videoH.toDp()).background(Color.Black)) {
                    // the title's picture straight away; it fades out as the video (on black) fades in
                    Poster(item, Modifier.fillMaxSize().graphicsLayer { alpha = 1f - video }, wantBackdrop = true)
                    // loading starts after a third of a second (not while scrolling fast), the card shows at 0.7 s
                    PreviewVideo(item, null, 350, Modifier.fillMaxSize().graphicsLayer { alpha = video }, want = want, onLangs = { langs = it }) { playing = it }
                }
                Column(Modifier.fillMaxSize().background(Color(0xFF141419)).padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Text(item.title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        listOfNotNull(item.year, if (item.kind == Kind.SERIES) "Series" else "Movie", item.quality).joinToString(" · "),
                        color = Color(0xFFA3A3B0), fontSize = 13.sp, maxLines = 1,
                    )
                    // the audio languages (the one in bold plays first); until they're known, the hint
                    Box(Modifier.padding(top = 3.dp)) {
                        if (langs.isNotEmpty()) live.tufan.app.ui.screens.AudioLine(live.tufan.app.util.AudioInfo.ordered(langs, want))
                        else Text("OK to open · any arrow to keep browsing", color = Color(0xFF8A8A98), fontSize = 12.sp, maxLines = 1)
                    }
                }
            }
        }
    }
}

/** Light enough for a background preview: not 4K, not HEVC (those are heavy for many TVs). */
private fun easy(p: Playable, allowHevc: Boolean = false): Boolean {
    val l = (p.label ?: "") + " " + p.url
    if (Regex("""2160|\b4k\b|uhd|10[ -]?bit""", RegexOption.IGNORE_CASE).containsMatchIn(l)) return false
    // 1080p HEVC (common for series) only where the TV decodes it in hardware
    if (Regex("""x265|hevc|h\.?265""", RegexOption.IGNORE_CASE).containsMatchIn(l) && !(allowHevc && DeviceCaps.hevc)) return false
    return DeviceCaps.canPlay(l)
}
