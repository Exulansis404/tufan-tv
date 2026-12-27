package live.tufan.app.ui.components

import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.fillMaxSize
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
import live.tufan.app.util.Urls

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
@OptIn(UnstableApi::class)
@Composable
fun BrowsePreview(item: MediaItem?, modifier: Modifier = Modifier, playable: Playable? = null, waitMs: Long = 2000) {
    if (!LocalIsTv.current || !Store.previews.value || item == null) return
    val ctx = LocalContext.current
    var active by remember { mutableStateOf(true) }
    var player by remember { mutableStateOf<ExoPlayer?>(null) }
    var visible by remember(item.key) { mutableStateOf(false) }
    fun free() { runCatching { player?.stop(); player?.clearMediaItems() } }
    val owner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            // ON_PAUSE comes before the real player opens: give the video chip back right away
            if (e == androidx.lifecycle.Lifecycle.Event.ON_PAUSE) { active = false; visible = false; free() }
            if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) active = true
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs); runCatching { player?.release() }; player = null }
    }
    val alpha by animateFloatAsState(if (visible) 1f else 0f, tween(700), label = "preview")
    if (player != null) AndroidView(
        factory = { c -> TextureView(c).also { tv -> runCatching { player?.setVideoTextureView(tv) } } },
        modifier = modifier.fillMaxSize().graphicsLayer { this.alpha = alpha },
    )
    LaunchedEffect(item.key, playable?.url, active) {
        visible = false
        free()
        if (!active) return@LaunchedEffect
        delay(waitMs)
        val s = withTimeoutOrNull(5000) { runCatching { playable?.takeIf { easy(it) }?.let { Catalog.resolve(it) } ?: previewStream(item) }.getOrNull() }
            ?: return@LaunchedEffect
        if (!s.url.startsWith("http")) return@LaunchedEffect
        val p = player ?: runCatching { newPlayer(ctx) }.getOrNull()?.also { player = it } ?: return@LaunchedEffect
        delay(50) // let the picture surface attach
        var failed = false
        val l = object : Player.Listener { override fun onPlayerError(error: PlaybackException) { failed = true } }
        p.addListener(l)
        try {
            val start = if (item.kind == Kind.SERIES) 90_000L else 420_000L
            p.setMediaItem(ExoItem.fromUri(Urls.safe(s.url)), start)
            p.prepare()
            p.playWhenReady = true
            // show it only once real frames are playing (never a black box while it loads)
            val ok = withTimeoutOrNull(8000) { while (!(p.isPlaying && p.playbackState == Player.STATE_READY) && !failed) delay(150); !failed } ?: false
            if (!ok) { free(); return@LaunchedEffect }
            visible = true
            delay(30_000)
            visible = false
            delay(800)
            free()
        } finally {
            p.removeListener(l)
        }
    }
}

/** A player only for previews: no audio, at most 1080p, a small cushion. */
@OptIn(UnstableApi::class)
private fun newPlayer(ctx: android.content.Context): ExoPlayer {
    val ds = OkHttpDataSource.Factory(Http.media).setUserAgent(Http.UA)
    return ExoPlayer.Builder(ctx, DefaultRenderersFactory(ctx).setEnableDecoderFallback(true))
        .setMediaSourceFactory(DefaultMediaSourceFactory(androidx.media3.datasource.DefaultDataSource.Factory(ctx, ds)))
        .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(4_000, 10_000, 1_000, 2_000).build())
        .build().apply {
            volume = 0f
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true)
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
