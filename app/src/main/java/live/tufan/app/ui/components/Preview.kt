package live.tufan.app.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import live.tufan.app.data.Catalog
import live.tufan.app.data.ServerHealth
import live.tufan.app.data.Store
import live.tufan.app.model.Kind
import live.tufan.app.model.MediaItem
import live.tufan.app.model.Playable
import live.tufan.app.player.ExoEngine
import live.tufan.app.player.Fit
import live.tufan.app.ui.theme.LocalIsTv
import live.tufan.app.util.DeviceCaps

/**
 * Netflix-style preview while browsing (TV only). When the highlight has rested on a title for 2 seconds,
 * the picture behind turns into the movie itself, without sound, from a few minutes in (past the logos and
 * credits). After 30 seconds it fades back to the still picture. Moving on stops it at once.
 * Only from servers that work; if nothing starts within a few seconds the still picture simply stays.
 */
@Composable
fun BrowsePreview(item: MediaItem?, modifier: Modifier = Modifier, playable: Playable? = null, waitMs: Long = 2000) {
    if (!LocalIsTv.current || !Store.previews.value || item == null) return
    val ctx = LocalContext.current
    // stop when the app goes to the background or the player opens
    var running by remember { mutableStateOf(true) }
    val owner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e ->
            if (e == androidx.lifecycle.Lifecycle.Event.ON_STOP) running = false
            if (e == androidx.lifecycle.Lifecycle.Event.ON_START) running = true
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    if (!running) return
    var stream by remember(item.key) { mutableStateOf<Playable?>(null) }
    var visible by remember(item.key) { mutableStateOf(false) }
    var engine by remember { mutableStateOf<ExoEngine?>(null) }
    DisposableEffect(Unit) { onDispose { engine?.release(); engine = null } }
    LaunchedEffect(item.key, playable?.url) {
        visible = false
        engine?.pause()
        delay(waitMs)
        stream = withTimeoutOrNull(5000) { runCatching { playable?.let { Catalog.resolve(it) } ?: previewStream(item) }.getOrNull() }
    }
    val s = stream ?: return
    val alpha by animateFloatAsState(if (visible) 1f else 0f, tween(700), label = "preview")
    Box(modifier.alpha(alpha)) {
        AndroidView(
            factory = { c ->
                android.widget.FrameLayout(c).also { frame ->
                    val e = engine ?: ExoEngine(ctx, light = true).also { it.setMuted(true); engine = it }
                    e.attach(frame)
                    e.setFit(Fit.ZOOM)
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
    LaunchedEffect(s.url) {
        val e = engine ?: return@LaunchedEffect
        val start = if (item.kind == Kind.SERIES) 90_000L else 420_000L
        runCatching { e.load(s, start); e.play() }
        // fade in only once real frames are playing (no black box while it loads)
        val ok = withTimeoutOrNull(8000) { while (!(e.isPlaying && !e.isBuffering)) delay(150); true } ?: false
        if (!ok) { e.pause(); return@LaunchedEffect }
        visible = true
        delay(30_000)
        visible = false
        delay(800)
        e.pause()
    }
}

/** The stream to preview: the first version this TV can play from a working server (first episode for a series). */
private suspend fun previewStream(item: MediaItem): Playable? {
    if (ServerHealth.isDead(item.sourceId)) return null
    val d = Catalog.detail(item)
    val p = d.versions.firstOrNull { DeviceCaps.canPlay((it.label ?: "") + " " + it.url) && !ServerHealth.isDead(it.url) }
        ?: d.seasons.firstOrNull()?.episodes?.firstOrNull()?.playable
        ?: return null
    return runCatching { Catalog.resolve(p) }.getOrNull()?.takeIf { it.url.startsWith("http") }
}
