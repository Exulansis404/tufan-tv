package live.tufan.app.ui.components

import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem as ExoItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import live.tufan.app.data.Catalog
import live.tufan.app.data.ServerHealth
import live.tufan.app.data.Store
import live.tufan.app.model.Kind
import live.tufan.app.model.MediaItem
import live.tufan.app.model.Playable
import live.tufan.app.net.Http
import live.tufan.app.ui.theme.LocalIsTv
import live.tufan.app.util.DeviceCaps
import live.tufan.app.net.Urls

/**
 * Netflix-style preview while browsing (TV only). When the highlight has rested on a title for 2 seconds,
 * the picture behind turns into the movie itself, from a few minutes in. After 30 seconds it fades back.
 *
 * It's deliberately small and separate from the real player, so it can't get in the TV's way:
 * - no sound at all (the sound system and any soundbar are never touched),
 * - never more than 1080p, and only versions that are easy to decode (no 4K, no HEVC),
 * - drawn on an ordinary layer that fades properly,
 * - the video chip is given back the moment the app is paused (before the real player opens),
 * - any trouble at all and the still picture simply stays.
 */
/** Where the highlighted poster is (TV), for the Netflix-style preview card. */
object CardPreview {
    val target = mutableStateOf<Pair<MediaItem, androidx.compose.ui.geometry.Rect>?>(null)
    fun focus(item: MediaItem, bounds: androidx.compose.ui.geometry.Rect) { target.value = item to bounds }
    fun blur(item: MediaItem) { if (target.value?.first?.key == item.key) target.value = null }
}

/**
 * The silent preview video, shown at its true shape (never stretched or cut): plays [item] once the
 * highlight has rested for [waitMs], calls [onShown] when real frames are on screen, stops after 30 s.
 * The video chip is given back the moment the app is paused (before the real player opens).
 */
@OptIn(UnstableApi::class)
@Composable
private fun PreviewVideo(item: MediaItem, playable: Playable?, waitMs: Long, modifier: Modifier, onShown: (Boolean) -> Unit) {
    val ctx = LocalContext.current
    var active by remember { mutableStateOf(true) }
    var player by remember(Store.previewSound.value) { mutableStateOf<ExoPlayer?>(null) }
    var aspect by remember(item.key) { mutableStateOf(16f / 9f) }
    fun free() { runCatching { player?.stop(); player?.clearMediaItems() } }
    val owner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_PAUSE) { active = false; onShown(false); free() }
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) active = true
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs); runCatching { player?.release() }; player = null }
    }
    androidx.compose.foundation.layout.Box(modifier, contentAlignment = androidx.compose.ui.Alignment.Center) {
        if (player != null) AndroidView(
            factory = { c -> TextureView(c).also { tv -> runCatching { player?.setVideoTextureView(tv) } } },
            modifier = Modifier.fillMaxSize().aspectRatio(aspect, matchHeightConstraintsFirst = aspect < 16f / 9f),
        )
    }
    LaunchedEffect(item.key, playable?.url, active) {
        onShown(false)
        free()
        if (!active) return@LaunchedEffect
        delay(waitMs)
        val s = withTimeoutOrNull(5000) { runCatching { playable?.takeIf { easy(it) }?.let { Catalog.resolve(it) } ?: previewStream(item) }.getOrNull() }
            ?: return@LaunchedEffect
        if (!s.url.startsWith("http")) return@LaunchedEffect
        val p = player ?: runCatching { newPlayer(ctx, Store.previewSound.value) }.getOrNull()?.also { player = it } ?: return@LaunchedEffect
        delay(50)
        var failed = false
        val start = if (item.kind == Kind.SERIES) 90_000L else 420_000L
        val l = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) { failed = true }
            // keep going while the highlight stays: at the end, start again from the preview point
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) runCatching { p.seekTo(if (p.duration > start + 60_000) start else 0L); p.play() }
            }
            override fun onVideoSizeChanged(v: androidx.media3.common.VideoSize) {
                if (v.width > 0 && v.height > 0) aspect = v.width * v.pixelWidthHeightRatio / v.height
            }
        }
        p.addListener(l)
        try {
            p.volume = 0f
            p.setMediaItem(ExoItem.fromUri(Urls.safe(s.url)), start)
            p.prepare()
            p.playWhenReady = true
            val ok = withTimeoutOrNull(8000) { while (!(p.isPlaying && p.playbackState == Player.STATE_READY) && !failed) delay(150); !failed } ?: false
            if (!ok) { free(); return@LaunchedEffect }
            onShown(true)
            // sound fades in gently once the picture is up (a little quieter than normal playback)
            if (Store.previewSound.value) {
                delay(600)
                for (i in 1..20) { p.volume = 0.7f * i / 20f; delay(50) }
            }
            // plays (and loops) for as long as the highlight stays here
            kotlinx.coroutines.awaitCancellation()
        } finally {
            runCatching { p.volume = 0f }
            p.removeListener(l)
        }
    }
}

/** Title page: the movie plays silently in the picture behind the title, at its true shape. */
@Composable
fun BrowsePreview(item: MediaItem?, modifier: Modifier = Modifier, playable: Playable? = null, waitMs: Long = 2500) {
    if (!LocalIsTv.current || !Store.previews.value || item == null) return
    var shown by remember(item.key) { mutableStateOf(false) }
    val alpha by animateFloatAsState(if (shown) 1f else 0f, tween(700), label = "preview")
    PreviewVideo(item, playable, waitMs, modifier.graphicsLayer { this.alpha = alpha }) { shown = it }
}

/**
 * Netflix-style: after the highlight rests on a poster for 2 seconds, a wide video card grows out of it,
 * floating over its neighbours (nothing underneath moves). Any arrow puts it away; OK opens the title.
 */
@Composable
fun CardPreviewOverlay() {
    if (!LocalIsTv.current || !Store.previews.value) return
    val t = CardPreview.target.value ?: return
    val (item, b) = t
    val density = androidx.compose.ui.platform.LocalDensity.current
    var shown by remember(item.key) { mutableStateOf(false) }
    val grow by animateFloatAsState(if (shown) 1f else 0f, tween(220), label = "grow")
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
        val screenW = constraints.maxWidth.toFloat(); val screenH = constraints.maxHeight.toFloat()
        with(density) {
            val margin = 24.dp.toPx()
            val infoH = 84.dp.toPx()
            val left = margin + 76.dp.toPx() // never over the side menu
            // as wide as ~2.7 posters, but always small enough to fit the screen
            val maxW = minOf(520.dp.toPx(), screenW - left - margin, (screenH - 2 * margin - infoH) * 16f / 9f)
            if (maxW < 160.dp.toPx()) return@BoxWithConstraints
            val w = (b.width * 2.7f).coerceAtLeast(300.dp.toPx()).coerceAtMost(maxW)
            val videoH = w * 9f / 16f
            val h = videoH + infoH
            fun fit(v: Float, lo: Float, hi: Float) = if (hi < lo) lo else v.coerceIn(lo, hi)
            val x = fit(b.center.x - w / 2, left, screenW - w - margin)
            val y = fit(b.center.y - h / 2, margin, screenH - h - margin)
            androidx.compose.foundation.layout.Column(
                Modifier
                    .offset { androidx.compose.ui.unit.IntOffset(x.toInt(), y.toInt()) }
                    .size(w.toDp(), h.toDp())
                    .graphicsLayer {
                        alpha = grow
                        val s = 0.82f + 0.18f * grow
                        scaleX = s; scaleY = s
                        shadowElevation = 24.dp.toPx() * grow
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp)
                        clip = true
                    }
                    .androidx_border(),
            ) {
                PreviewVideo(item, null, 2000, Modifier.fillMaxWidth().height(videoH.toDp()).background(androidx.compose.ui.graphics.Color.Black)) { shown = it }
                androidx.compose.foundation.layout.Column(
                    Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xFF141419)).padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    androidx.compose.material3.Text(item.title, color = androidx.compose.ui.graphics.Color.White, fontSize = 18.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.ExtraBold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    androidx.compose.material3.Text(
                        listOfNotNull(item.year, if (item.kind == Kind.SERIES) "Series" else "Movie", item.quality).joinToString(" · "),
                        color = androidx.compose.ui.graphics.Color(0xFFA3A3B0), fontSize = 13.sp, maxLines = 1,
                    )
                    androidx.compose.material3.Text("OK to open · any arrow to keep browsing", color = androidx.compose.ui.graphics.Color(0xFF8A8A98), fontSize = 12.sp, maxLines = 1)
                }
            }
        }
    }
}

private fun Modifier.androidx_border(): Modifier =
    this.then(Modifier.border(3.dp, androidx.compose.ui.graphics.Color.White, androidx.compose.foundation.shape.RoundedCornerShape(14.dp)))

/**
 * A player only for previews: at most 1080p, a small cushion. With sound, the sound is decoded here and
 * played as ordinary stereo: it's never handed to the TV or soundbar as Dolby (that's what could lock
 * some TVs up). Without sound there's no audio at all.
 */
@OptIn(UnstableApi::class)
private fun newPlayer(ctx: android.content.Context, sound: Boolean): ExoPlayer {
    val ds = OkHttpDataSource.Factory(Http.media).setUserAgent(Http.UA)
    val renderers = object : DefaultRenderersFactory(ctx) {
        override fun buildAudioSink(context: android.content.Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): androidx.media3.exoplayer.audio.AudioSink {
            @Suppress("DEPRECATION")
            return androidx.media3.exoplayer.audio.DefaultAudioSink.Builder(context)
                .setAudioCapabilities(androidx.media3.exoplayer.audio.AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES)
                .build()
        }
    }.setEnableDecoderFallback(true)
    return ExoPlayer.Builder(ctx, renderers)
        .setMediaSourceFactory(DefaultMediaSourceFactory(androidx.media3.datasource.DefaultDataSource.Factory(ctx, ds)))
        .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(4_000, 10_000, 1_000, 2_000).build())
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

/** Light enough for a background preview: not 4K, not HEVC (those are heavy for many TVs). */
private fun easy(p: Playable): Boolean {
    val l = (p.label ?: "") + " " + p.url
    if (Regex("""2160|\b4k\b|uhd|x265|hevc|h\.?265|10[ -]?bit""", RegexOption.IGNORE_CASE).containsMatchIn(l)) return false
    return DeviceCaps.canPlay(l)
}

/** The stream to preview: an easy version from a working server (the first episode, for a series). */
private suspend fun previewStream(item: MediaItem): Playable? {
    if (ServerHealth.isDead(item.sourceId)) return null
    val d = Catalog.detail(item)
    val p = d.versions.firstOrNull { easy(it) && !ServerHealth.isDead(it.url) }
        ?: d.seasons.firstOrNull()?.episodes?.firstOrNull()?.playable?.takeIf { easy(it) }
        ?: return null
    return runCatching { Catalog.resolve(p) }.getOrNull()?.takeIf { it.url.startsWith("http") && easy(it) }
}
