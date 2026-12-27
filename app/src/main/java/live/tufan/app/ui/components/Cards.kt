package live.tufan.app.ui.components

import androidx.compose.ui.draw.drawWithContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Star
import live.tufan.app.data.Store
import live.tufan.app.ui.Nav
import live.tufan.app.ui.FocusMemory
import live.tufan.app.ui.LocalScreenKey
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import live.tufan.app.util.Names
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import live.tufan.app.data.Channel
import live.tufan.app.data.HistoryEntry
import live.tufan.app.data.Meta
import live.tufan.app.model.Kind
import live.tufan.app.model.MediaItem
import live.tufan.app.ui.theme.LocalIsTv
import live.tufan.app.ui.theme.Tc
import kotlin.math.abs

/** Base for every focusable tile: scales up and gets an accent ring when focused on TV. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun FocusCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(10.dp),
    onFocus: ((Boolean) -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    focusKey: String? = null,
    content: @Composable BoxScope.(focused: Boolean) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val tv = LocalIsTv.current
    // read only in the draw phase (graphicsLayer) so the animation never recomposes the card
    val scale = animateFloatAsState(if (focused) (if (tv) 1.1f else 1.05f) else 1f, androidx.compose.animation.core.tween(150), label = "scale")
    val screen = LocalScreenKey.current
    val req = remember { FocusRequester() }
    val row = LocalRowFocus.current
    if (tv && row != null && focusKey != null) DisposableEffect(row, focusKey) {
        row.live[focusKey] = req
        onDispose { if (row.live[focusKey] === req) row.live.remove(focusKey) }
    }
    if (tv) DisposableEffect(screen, focusKey) {
        val id = "$screen|$focusKey"
        if (focusKey != null) FocusMemory.live[id] = req
        onDispose {
            if (FocusMemory.live[id] === req) FocusMemory.live.remove(id)
            if (FocusMemory.current === req) FocusMemory.current = null
        }
    }
    LaunchedEffect(focused) {
        onFocus?.invoke(focused)
        if (focused && tv) {
            FocusMemory.current = req
            if (focusKey != null) { FocusMemory.last[screen] = focusKey; row?.last = focusKey }
        }
    }
    val pressAt = remember { LongArray(1) }
    val longDone = remember { BooleanArray(1) }
    Box(
        modifier
            .graphicsLayer { scaleX = scale.value; scaleY = scale.value }
            .clip(shape)
            .border(if (focused) 3.dp else 0.dp, if (focused) Color.White else Color.Transparent, shape)
            .onPreviewKeyEvent { ev ->
                if (onLongClick == null) return@onPreviewKeyEvent false
                val code = ev.nativeKeyEvent.keyCode
                // Remote "Menu" / "Options" key opens the same actions as a long-press.
                if (code == android.view.KeyEvent.KEYCODE_MENU || ev.key == Key.Menu) {
                    if (ev.type == KeyEventType.KeyUp) onLongClick()
                    return@onPreviewKeyEvent true
                }
                val ok = code == android.view.KeyEvent.KEYCODE_DPAD_CENTER || code == android.view.KeyEvent.KEYCODE_ENTER ||
                    code == android.view.KeyEvent.KEYCODE_NUMPAD_ENTER
                if (!ok) return@onPreviewKeyEvent false
                // Detect "hold OK" ourselves: remotes report long presses in different ways.
                val now = android.os.SystemClock.uptimeMillis()
                when (ev.type) {
                    KeyEventType.KeyDown -> {
                        val n = ev.nativeKeyEvent
                        if (n.repeatCount == 0 && !n.isLongPress) { pressAt[0] = now; longDone[0] = false }
                        else if (!longDone[0] && (n.isLongPress || n.repeatCount >= 2 || now - pressAt[0] > 600)) {
                            longDone[0] = true; onLongClick()
                        }
                        true
                    }
                    KeyEventType.KeyUp -> {
                        when {
                            longDone[0] -> longDone[0] = false
                            pressAt[0] > 0 && now - pressAt[0] > 600 -> onLongClick()
                            else -> onClick()
                        }
                        pressAt[0] = 0
                        true
                    }
                    else -> false
                }
            }
            .trackedFocus(req)
            .combinedClickable(interactionSource = interaction, indication = null, onLongClick = onLongClick, onClick = onClick)
    ) { content(focused) }
}

/** Marks the element that should get focus first when a screen opens on TV (Play button, first tile...). */
@Composable
fun Modifier.tvEntry(enabled: Boolean = true): Modifier {
    if (!LocalIsTv.current || !enabled) return this
    DisposableEffect(Unit) { FocusMemory.entryAttached++; onDispose { FocusMemory.entryAttached-- } }
    return this.trackedFocus(FocusMemory.entry)
}

/** Grey placeholder row shown while a list is still loading, so the page doesn't jump around. */
@Composable
fun SkeletonRow(title: String?, wide: Boolean = false) {
    val tv = LocalIsTv.current
    val t = androidx.compose.animation.core.rememberInfiniteTransition(label = "sk")
    val a by t.animateFloat(
        0.05f, 0.11f,
        androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(900), androidx.compose.animation.core.RepeatMode.Reverse),
        label = "a",
    )
    Column(Modifier.padding(vertical = if (tv) 4.dp else 8.dp)) {
        if (title != null) SectionTitle(title) else Spacer(Modifier.height(8.dp))
        Row(Modifier.padding(horizontal = screenPad(), vertical = if (tv) 14.dp else 8.dp), horizontalArrangement = Arrangement.spacedBy(if (tv) 18.dp else 12.dp)) {
            repeat(8) {
                Column(Modifier.width(if (wide) (if (tv) 150.dp else 112.dp) else posterWidth())) {
                    Box(
                        Modifier.fillMaxWidth().aspectRatio(if (wide) 1f else 2f / 3f)
                            .clip(RoundedCornerShape(if (wide) 20.dp else 10.dp)).background(Color.White.copy(alpha = a))
                    )
                    // same text lines as a real card so nothing jumps when the row fills in
                    Spacer(Modifier.height(6.dp))
                    Text("\u00A0", style = MaterialTheme.typography.titleSmall, modifier = Modifier.fillMaxWidth(0.8f).clip(RoundedCornerShape(4.dp)).background(Color.White.copy(alpha = a * 0.7f)))
                    Text("\u00A0", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 2.dp).fillMaxWidth(0.5f).clip(RoundedCornerShape(4.dp)).background(Color.White.copy(alpha = a * 0.5f)))
                }
            }
        }
    }
}

private val placeholderColors = listOf(
    Color(0xFF3A1C2B), Color(0xFF1C2A3A), Color(0xFF2B2A1C), Color(0xFF1C3A2E), Color(0xFF2E1C3A), Color(0xFF3A2A1C)
)

/** Poster with automatic IMDb/TMDB fallback when the source has none. */
@Composable
fun Poster(item: MediaItem, modifier: Modifier = Modifier, wantBackdrop: Boolean = false, banner: Boolean = false) {
    // Wide spots (banner, preview card, episode tiles, title page) get a wide picture. The tall poster is only a
    // last resort there, and then it's shown whole on the right with soft edges instead of being cropped.
    var url by remember(item.key, wantBackdrop) { mutableStateOf(if (wantBackdrop) item.backdrop else item.poster) }
    var tallOnly by remember(item.key, wantBackdrop) { mutableStateOf(false) }
    var failed by remember(item.key, wantBackdrop) { mutableStateOf(false) }
    // the real shape of the loaded picture (width / height), to place it without cropping
    var shape by remember(item.key, wantBackdrop) { mutableStateOf(0f) }
    var sharpFailed by remember(item.key, wantBackdrop) { mutableStateOf(false) }
    LaunchedEffect(item.key, wantBackdrop, failed) {
        if ((url == null || failed) && item.kind in setOf(Kind.MOVIE, Kind.SERIES, Kind.FOLDER, Kind.FILE)) {
            val m = runCatching { Meta.lookup(item.title, item.year, item.kind, full = true) }.getOrNull()
            // no wide picture from the normal lookup: search harder before settling for the poster
            val wide = if (wantBackdrop) m?.backdrop ?: runCatching { Meta.wide(item.title, item.year, item.kind) }.getOrNull() else m?.poster
            if (wide != null && wide != url) { url = wide; failed = false; tallOnly = false }
            else if (wantBackdrop) {
                val tall = item.poster ?: m?.poster
                if (tall != null && tall != url) { url = tall; failed = false; tallOnly = true }
            }
        } else if (url == null && wantBackdrop && item.poster != null) { url = item.poster; tallOnly = true }
    }
    // a "wide" picture that turns out to be a tall poster: look for a real wide one
    var triedWide by remember(item.key, wantBackdrop) { mutableStateOf(false) }
    LaunchedEffect(item.key, wantBackdrop, shape) {
        if (wantBackdrop && shape > 0f && shape < 1.3f && !triedWide) {
            triedWide = true
            runCatching { Meta.wide(item.title, item.year, item.kind) }.getOrNull()?.takeIf { it != url }?.let { url = it; tallOnly = false; shape = 0f; sharpFailed = false }
        }
    }
    val tall = tallOnly || (shape > 0f && shape < 1.3f)
    // big spots ask for the sharp full-size picture, not a thumbnail
    val screenPx = with(androidx.compose.ui.platform.LocalDensity.current) { androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp.roundToPx() }
    val model = url?.let { if (wantBackdrop && !sharpFailed) Pictures.sharp(it, tall, banner, screenPx) else it }
    // whole picture, soft edges: banners always; tiles only when all there is is a tall poster
    val soft = wantBackdrop && (banner || tall)
    Box(modifier.background(if (soft) Color.Transparent else Tc.surface2)) {
        // the title/icon placeholder costs text layout on every card; only draw it when there's no picture
        if (url == null || failed) { if (!wantBackdrop || failed) Placeholder(item) }
        else if (!soft) Box(Modifier.fillMaxSize().background(placeholderColors[abs(item.title.hashCode()) % placeholderColors.size].copy(alpha = 0.35f)))
        if (model != null) {
            AsyncImage(
                model = model, contentDescription = item.title,
                contentScale = if (soft) ContentScale.Fit else ContentScale.Crop,
                alignment = if (!soft) Alignment.Center else if (tall) Alignment.CenterEnd else Alignment.TopEnd,
                modifier = Modifier.fillMaxSize().then(if (soft) Modifier.softEdges(shape, tall) else Modifier),
                onSuccess = { st -> st.painter.intrinsicSize.let { if (it.width > 0f && it.height > 0f) shape = it.width / it.height } },
                // no full-size copy on that server: the normal one
                onError = { if (model != url) sharpFailed = true else failed = true },
            )
        }
    }
}

/** Fades the picture's own left and bottom edges (and top, for a tall poster) into the page. */
private fun Modifier.softEdges(shape: Float, tall: Boolean): Modifier = this
    .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        if (shape <= 0f) return@drawWithContent
        val bw = size.width; val bh = size.height
        val (iw, ih) = if (shape > bw / bh) bw to bw / shape else bh * shape to bh
        val left = bw - iw
        val top = if (tall) (bh - ih) / 2f else 0f
        val dst = androidx.compose.ui.graphics.BlendMode.DstIn
        drawRect(Brush.horizontalGradient(0f to Color.Transparent, 1f to Color.Black, startX = left, endX = left + iw * (if (tall) 0.45f else 0.35f)), blendMode = dst)
        drawRect(Brush.verticalGradient(0f to Color.Black, 1f to Color.Transparent, startY = top + ih * 0.62f, endY = top + ih), blendMode = dst)
        if (tall) drawRect(Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black, startY = top, endY = top + ih * 0.18f), blendMode = dst)
    }

/** Sharper versions of picture addresses: full-size instead of thumbnails, for the big spots. */
object Pictures {
    private val wpThumb = Regex("""-\d{2,4}x\d{2,4}(\.(?:jpe?g|png|webp))$""", RegexOption.IGNORE_CASE)
    /**
     * Banners: the full-size picture, resized to this screen's width and compressed (WebP) by an image service, so it's
     * crisp and still small (about 100–200 KB). If that service can't be reached, the normal picture is used.
     */
    fun sharp(u: String, tall: Boolean, banner: Boolean, screenPx: Int = 1920): String {
        val full = when {
            "image.tmdb.org/t/p/" in u -> u.replace(Regex("""/t/p/[a-z0-9]+/"""), if (tall) "/t/p/w780/" else "/t/p/original/")
            "media-amazon.com" in u && "._V1_" in u -> u.substringBefore("._V1_") + "._V1_QL90_UX1200_.jpg"
            wpThumb.containsMatchIn(u) -> u.replace(wpThumb, "$1")
            else -> u
        }
        if (!banner) return if ("/t/p/original/" in full) full.replace("/t/p/original/", "/t/p/w1280/") else full
        val w = (if (tall) screenPx / 2 else (screenPx * 0.85f).toInt()).coerceIn(640, 1920)
        val size = if (tall) "h=${(w * 1.5f).toInt()}" else "w=$w"
        return "https://wsrv.nl/?url=" + java.net.URLEncoder.encode(full, "UTF-8") + "&$size&output=webp&q=82&we"
    }
}

@Composable
private fun BoxScope.Placeholder(item: MediaItem) {
    val c = placeholderColors[abs(item.title.hashCode()) % placeholderColors.size]
    Box(
        Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(c, Tc.surface))),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(10.dp)) {
            Icon(
                when (item.kind) { Kind.FOLDER -> Icons.Filled.Folder; Kind.CHANNEL -> Icons.Filled.Tv; else -> Icons.Filled.Movie },
                null, tint = Color.White.copy(alpha = 0.35f), modifier = Modifier.size(28.dp),
            )
            Spacer(Modifier.height(6.dp))
            Text(
                item.title, color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelMedium,
                textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun posterWidth(): Dp = if (LocalIsTv.current) 138.dp else 112.dp

@Composable
fun PosterCard(item: MediaItem, onClick: () -> Unit, modifier: Modifier = Modifier, width: Dp = posterWidth(), onFocus: ((Boolean) -> Unit)? = null, focusKey: String? = item.key, entry: Boolean = false) {
    val screen = LocalScreenKey.current
    val onHome = screen == "Home"
    val fm = androidx.compose.ui.platform.LocalFocusManager.current
    val row = LocalPreviewRow.current
    val tvNow = LocalIsTv.current
    // where this poster is on screen, for the Netflix-style preview card
    var bounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    Column(modifier.width(width)) {
        FocusCard(onClick, Modifier.tvEntry(entry).fillMaxWidth().aspectRatio(2f / 3f)
            .onGloballyPositioned { c ->
                val r = c.boundsInRoot(); bounds = r
                if (CardPreview.target.value?.first?.key == item.key && CardPreview.target.value?.second != r) CardPreview.focus(item, r)
            }, onFocus = { f ->
            onFocus?.invoke(f)
            if (f && onHome) HomeBackdrop.request(item)
            if (f) bounds?.let { CardPreview.focus(item, it) } else CardPreview.blur(item)
            // look up the video files for this poster and the ones either side, ready for their previews
            if (f && tvNow) {
                val i = row?.indexOfFirst { it.key == item.key } ?: -1
                PreviewStreams.prefetchSoon(listOfNotNull(item, row?.getOrNull(i + 1), row?.getOrNull(i - 1)))
            }
        }, focusKey = focusKey, onLongClick = {
            // hold OK on any poster: add it to My List, or take it off
            if (Store.isFavorite(item)) Nav.showMenu(item.title, "Remove from My List" to {
                val inMyListRow = focusKey?.startsWith("My List/") == true
                if (inMyListRow) Nav.removeKeepingFocus(screen, "My List/", Store.favorites.map { it.key }, item.key, fm) { Store.toggleFavorite(item) }
                else Store.toggleFavorite(item)
            })
            else Nav.showMenu(item.title, "Add to My List" to { Store.toggleFavorite(item) })
        }) { _ ->
            Poster(item, Modifier.fillMaxSize())
            val badge = item.quality ?: if (item.kind == Kind.SERIES) "SERIES" else null
            if (badge != null) {
                Text(
                    badge, style = MaterialTheme.typography.labelSmall, color = Color.White,
                    modifier = Modifier.align(Alignment.TopStart).padding(6.dp)
                        .background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                    maxLines = 1,
                )
            }
            val tick = Store.progressVersion.value
            val progress = remember(item.key, tick, Store.history.size) { if (item.kind == Kind.MOVIE || item.kind == Kind.SERIES) Store.itemProgress(item) else 0f }
            val isNew = remember(item.key) { Store.isNew(item.kind.name + ":" + Names.titleKey(item.title)) }
            if (progress >= 1f) {
                Icon(
                    Icons.Filled.CheckCircle, "Watched", tint = Tc.green,
                    modifier = Modifier.align(Alignment.TopEnd).padding(5.dp).size(20.dp).background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(50)),
                )
            } else if (progress > 0f) {
                LinearProgressIndicator(
                    progress = { progress }, color = Tc.accent, trackColor = Color.Black.copy(alpha = 0.5f),
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp),
                )
            } else if (isNew) {
                Text(
                    "NEW", style = MaterialTheme.typography.labelSmall, color = Color.White,
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).background(Tc.accent, RoundedCornerShape(4.dp)).padding(horizontal = 5.dp, vertical = 2.dp),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(item.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Tc.text)
        val sub = listOfNotNull(item.year, item.subtitle).joinToString(" · ")
        if (sub.isNotBlank()) Text(sub, style = MaterialTheme.typography.bodySmall, color = Tc.muted, maxLines = 1)
    }
}

/** Wide card for "Continue watching". */
@Composable
fun ContinueCard(h: HistoryEntry, entry: Boolean = false, onClick: () -> Unit) {
    val w = if (LocalIsTv.current) 260.dp else 220.dp
    val editing = Nav.editContinue.value
    val fm = androidx.compose.ui.platform.LocalFocusManager.current
    val screen = LocalScreenKey.current
    val series = h.item.kind == Kind.SERIES
    val fresh = Store.newEpisode[h.item.key] == true
    val remove = { markWatched: Boolean -> Nav.removeContinue(h, screen, fm, markWatched && !series) }
    Column(Modifier.width(w)) {
        FocusCard({ if (editing) remove(false) else onClick() }, Modifier.tvEntry(entry).fillMaxWidth().aspectRatio(16f / 9f), focusKey = "cw/" + h.item.key, onLongClick = {
            if (series) Nav.showMenu(h.item.title, "Remove from Continue watching" to { remove(false) })
            else Nav.showMenu(
                h.item.title,
                "Remove from Continue watching" to { remove(false) },
                "Mark as watched" to { remove(true) },
            )
        }) { _ ->
            Poster(h.item, Modifier.fillMaxSize(), wantBackdrop = true)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f)))))
            if (editing) {
                Row(
                    Modifier.align(Alignment.Center).background(Tc.accent, RoundedCornerShape(50)).padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.Close, null, tint = Color.White, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Remove", color = Color.White, style = MaterialTheme.typography.labelLarge)
                }
            } else Icon(Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.align(Alignment.Center).size(40.dp)
                .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(50)).padding(6.dp))
            if (fresh && !editing) Text(
                "NEW EPISODE", style = MaterialTheme.typography.labelSmall, color = Color.White,
                modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).background(Tc.accent, RoundedCornerShape(4.dp)).padding(horizontal = 5.dp, vertical = 2.dp),
            )
            // a series' line shows the season; "up next" cards (nothing watched yet) have none
            val line = if (series && h.seasonProgress >= 0f) h.seasonProgress else h.progress
            if (line > 0f) LinearProgressIndicator(
                progress = { line }, color = Tc.accent, trackColor = Color.White.copy(alpha = 0.25f),
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp),
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(h.item.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val sub = when {
            fresh -> "New episode out"
            h.caughtUp -> "You're up to date" + (h.episodeLabel?.let { " · $it" } ?: "")
            series && h.duration == 0L && h.episodeLabel != null -> "Next: " + h.episodeLabel
            else -> h.episodeLabel
        }
        sub?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = if (fresh) Tc.accent else Tc.muted, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

private val groupColors = mapOf(
    "Sports" to Color(0xFF1E9E5A), "Bangla" to Color(0xFFE2232E), "News" to Color(0xFF2F7BEA),
    "Hindi" to Color(0xFFF08A24), "Movies" to Color(0xFF9B51E0), "English" to Color(0xFF20A4B8),
    "Kids" to Color(0xFFF2C12E), "Music" to Color(0xFFE0479E), "Religious" to Color(0xFF3BB273),
)

fun groupColor(group: String?): Color = groupColors[group] ?: Color(0xFF6B7080)

/** Logos bundled with the app (assets/logos/<channelKey>.png), cleaned up to one square format. */
object LogoBook {
    private var keys: Set<String>? = null
    fun uri(ctx: android.content.Context, key: String): String? {
        val k = keys ?: runCatching { ctx.assets.list("logos")?.map { it.removeSuffix(".png") }?.toSet() }.getOrNull().orEmpty().also { keys = it }
        return if (key in k) "file:///android_asset/logos/$key.png" else null
    }
}

/** Channel logo: bundled artwork first, then the server's logo, then an initials badge. */
@Composable
fun ChannelLogo(ch: Channel, modifier: Modifier = Modifier, focused: Boolean = false) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val bundled = remember(ch.key) { LogoBook.uri(ctx, ch.key) }
    var failed by remember(ch.key) { mutableStateOf(bundled == null && ch.logo == null) }
    val accent = groupColor(ch.group)
    Box(modifier, contentAlignment = Alignment.Center) {
        if (!failed) {
            AsyncImage(
                bundled ?: ch.logo, ch.name, contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
                    .then(if (bundled == null) Modifier.clip(RoundedCornerShape(10.dp)) else Modifier),
                onError = { failed = true },
            )
        } else {
            val initials = ch.name.split(' ', '-').filter { it.isNotBlank() }.take(2)
                .joinToString("") { w -> if (w.all { it.isDigit() }) w else w.take(1) }.uppercase()
            Box(
                Modifier.fillMaxSize(0.8f).clip(RoundedCornerShape(16.dp))
                    .background(Brush.linearGradient(listOf(accent, accent.copy(alpha = 0.5f)))),
                contentAlignment = Alignment.Center,
            ) {
                Text(initials, color = Color.White, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black)
            }
        }
    }
}

/** Square "glass" channel tile: logo on a semi-transparent panel, number + favourite star. */
@Composable
fun ChannelCard(ch: Channel, onClick: () -> Unit, modifier: Modifier = Modifier, number: Int? = null, focusKey: String? = "ch/" + ch.key, entry: Boolean = false, onFocus: ((Boolean) -> Unit)? = null, sub: String? = null) {
    val w = if (LocalIsTv.current) 150.dp else 112.dp
    val accent = groupColor(ch.group)
    val fav = Store.favChannels.contains(ch.key)
    Column(modifier.width(w)) {
        FocusCard(onClick, Modifier.tvEntry(entry).fillMaxWidth().aspectRatio(1f), shape = RoundedCornerShape(20.dp), focusKey = focusKey, onFocus = onFocus, onLongClick = {
            Nav.showMenu(
                ch.name,
                (if (fav) "Remove from favourite channels" else "Add to favourite channels") to { Store.toggleFavChannel(ch.key) },
            )
        }) { focused ->
            Box(
                Modifier.fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            if (focused) listOf(Color.White.copy(alpha = 0.22f), accent.copy(alpha = 0.28f))
                            else listOf(Color.White.copy(alpha = 0.09f), Color.White.copy(alpha = 0.04f))
                        )
                    )
                    .border(1.dp, Color.White.copy(alpha = if (focused) 0f else 0.10f), RoundedCornerShape(20.dp)),
                contentAlignment = Alignment.Center,
            ) {
                ChannelLogo(ch, Modifier.fillMaxSize(0.78f), focused)
                Box(Modifier.align(Alignment.TopStart).padding(9.dp).size(7.dp).background(Tc.accent, RoundedCornerShape(50)))
                if (fav) Icon(Icons.Filled.Star, "Favourite", tint = Tc.gold, modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(16.dp))
                if (number != null) Text(
                    "$number", style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.75f),
                    modifier = Modifier.align(Alignment.BottomStart).padding(7.dp)
                        .background(Color.Black.copy(alpha = 0.35f), RoundedCornerShape(6.dp)).padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(ch.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(6.dp).background(accent, RoundedCornerShape(50)))
            Spacer(Modifier.width(5.dp))
            Text(sub ?: ch.group, style = MaterialTheme.typography.bodySmall, color = Tc.muted, maxLines = 1)
        }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, action: String? = null, onAction: (() -> Unit)? = null, note: String? = null) {
    Row(modifier.fillMaxWidth().padding(horizontal = screenPad(), vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.titleLarge, color = Tc.text)
        if (note != null) Text("   $note", style = MaterialTheme.typography.bodySmall, color = Tc.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.weight(1f))
        if (action != null && onAction != null) {
            PillButton(action, onClick = onAction, small = true)
        }
    }
}

@Composable
fun screenPad(): Dp = if (LocalIsTv.current) 40.dp else 16.dp

@Composable
fun ItemRow(title: String, items: List<MediaItem>, onItem: (MediaItem) -> Unit, onMore: (() -> Unit)? = null, entry: Boolean = false, id: String? = null, note: String? = null) {
    if (items.isEmpty()) return
    val tv = LocalIsTv.current
    Column(Modifier.padding(vertical = if (tv) 4.dp else 8.dp)) {
        // on TV "See all" is a tile at the end of the row, so up/down never lands on a stray button
        SectionTitle(title, action = if (onMore != null && !tv) "See all" else null, onAction = onMore, note = note)
        TvRow(
            firstKey = title + "/" + items.first().key,
            contentPadding = PaddingValues(horizontal = screenPad(), vertical = if (tv) 14.dp else 8.dp),
            spacing = if (tv) 18.dp else 12.dp,
            id = id,
        ) {
            itemsIndexed(items.distinctBy { it.key }, key = { _, m -> m.key }) { i, m ->
                androidx.compose.runtime.CompositionLocalProvider(LocalPreviewRow provides items) {
                    PosterCard(m, onClick = { onItem(m) }, focusKey = title + "/" + m.key, entry = entry && i == 0)
                }
            }
            if (tv && onMore != null) item(key = "__more") { EndTile("See all", Icons.AutoMirrored.Filled.ArrowForward, onMore, poster = true, focusKey = "$title/__more") }
        }
    }
}

/** "See all" / "All channels" / "Edit" tile at the end of a TV row. */
@Composable
fun EndTile(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit, poster: Boolean = false, wide: Boolean = false, focusKey: String? = null) {
    val tv = LocalIsTv.current
    val w = when { poster -> posterWidth(); wide -> if (tv) 260.dp else 220.dp; else -> if (tv) 150.dp else 112.dp }
    Column(Modifier.width(w)) {
        FocusCard(onClick, Modifier.fillMaxWidth().aspectRatio(if (poster) 2f / 3f else if (wide) 16f / 9f else 1f), shape = RoundedCornerShape(if (poster) 10.dp else 20.dp), focusKey = focusKey) { f ->
            Column(
                Modifier.fillMaxSize().background(if (f) Color.White else Tc.surface2),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                Icon(icon, null, tint = if (f) Color.Black else Tc.text, modifier = Modifier.size(30.dp))
                Spacer(Modifier.height(8.dp))
                Text(label, color = if (f) Color.Black else Tc.text, style = MaterialTheme.typography.titleSmall)
            }
        }
    }
}

/** Rounded button that highlights when focused. */
@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    icon: ImageVector? = null,
    primary: Boolean = false,
    small: Boolean = false,
    modifier: Modifier = Modifier,
    /** a thin line inside the button showing how far you got (Resume) */
    progress: Float? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val bg = when {
        focused -> Color.White
        primary -> Tc.accent
        else -> Color.White.copy(alpha = 0.13f)
    }
    val lineTrack = if (focused) Color.Black.copy(alpha = 0.15f) else Color.White.copy(alpha = 0.3f)
    val lineFill = if (focused || !primary) Tc.accent else Color.White
    val fg = if (focused) Color.Black else Color.White
    val lift = animateFloatAsState(if (focused) 1.05f else 1f, androidx.compose.animation.core.tween(150), label = "lift")
    Row(
        modifier
            .graphicsLayer { scaleX = lift.value; scaleY = lift.value }
            .clip(RoundedCornerShape(50))
            .background(bg)
            .then(if (progress == null) Modifier else Modifier.drawBehind {
                val inset = 18.dp.toPx(); val h = 3.dp.toPx(); val y = size.height - 6.dp.toPx() - h
                val w = size.width - inset * 2
                drawRoundRect(lineTrack, androidx.compose.ui.geometry.Offset(inset, y), androidx.compose.ui.geometry.Size(w, h), androidx.compose.ui.geometry.CornerRadius(h / 2))
                drawRoundRect(lineFill, androidx.compose.ui.geometry.Offset(inset, y), androidx.compose.ui.geometry.Size(w * progress.coerceIn(0.02f, 1f), h), androidx.compose.ui.geometry.CornerRadius(h / 2))
            })
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = if (small) 12.dp else 20.dp, vertical = if (small) 6.dp else 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = fg, modifier = Modifier.size(if (small) 16.dp else 20.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, color = fg, style = if (small) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val bg = when { focused -> Color.White; selected -> Tc.accent; else -> Tc.surface2 }
    Text(
        text,
        color = if (focused) Color.Black else Color.White,
        style = MaterialTheme.typography.labelLarge,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(bg)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
    )
}

@Composable
fun Loading(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
        androidx.compose.material3.CircularProgressIndicator(color = Tc.accent, strokeWidth = 3.dp, modifier = Modifier.size(36.dp))
    }
}

@Composable
fun Message(text: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
        Text(text, color = Tc.muted, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
    }
}

/** The big picture behind Home on TV: the featured title, or the title you've stopped on. */
object HomeBackdrop {
    val requested = androidx.compose.runtime.mutableStateOf<MediaItem?>(null)
    /** The poster the highlight is on right now (previews play only for this, never for the rotating banner). */
    val focused = androidx.compose.runtime.mutableStateOf<MediaItem?>(null)
    fun request(item: MediaItem) { requested.value = item }
}
