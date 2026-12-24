package live.tufan.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import live.tufan.app.data.Catalog
import live.tufan.app.data.Channel
import live.tufan.app.sources.ChannelGroups
import live.tufan.app.ui.Nav
import live.tufan.app.ui.PhoneTopBar
import live.tufan.app.ui.components.ChannelCard
import live.tufan.app.ui.components.Chip
import live.tufan.app.ui.components.Loading
import live.tufan.app.ui.components.Message
import live.tufan.app.ui.components.screenPad
import live.tufan.app.ui.theme.LocalIsTv
import live.tufan.app.ui.theme.Tc

@Composable
fun LiveScreen() {
    val ctx = LocalContext.current
    val tv = LocalIsTv.current
    val scope = rememberCoroutineScope()
    var channels by remember { mutableStateOf(Feeds.channels ?: emptyList()) }
    var loading by remember { mutableStateOf(channels.isEmpty()) }
    // Recent (your last 8 channels) opens first when there are any
    var group by remember { mutableStateOf(if (live.tufan.app.data.Store.recentChannelList().isNotEmpty()) RECENT else "All") }
    fun load(force: Boolean) {
        loading = true
        scope.launch {
            channels = runCatching { Catalog.channels(force) }.getOrDefault(emptyList())
            Feeds.channels = channels
            if (channels.isNotEmpty()) live.tufan.app.ui.Startup.contentReady.value = true
            loading = false
        }
    }
    LaunchedEffect(Unit) { if (channels.isEmpty()) load(false) }
    val favKeys = live.tufan.app.data.Store.favChannels.toList()
    val favs = favKeys.mapNotNull { k -> channels.firstOrNull { it.key == k } }
    val recentTimes = live.tufan.app.data.Store.recentChannels.toList().ifEmpty { live.tufan.app.data.Store.recentChannelList() }
    val recent = recentTimes.mapNotNull { (k, _) -> channels.firstOrNull { it.key == k } }
    val groups = (if (recent.isNotEmpty()) listOf(RECENT) else emptyList()) +
        (if (favs.isNotEmpty()) listOf("★ Favourites") else emptyList()) + listOf("All") +
        ChannelGroups.order.filter { g -> channels.any { it.group == g } }
    val shown: List<Channel> = when (group) {
        RECENT -> recent
        "All" -> channels
        "★ Favourites" -> favs
        else -> channels.filter { it.group == group }
    }
    val numbers = remember(channels) { channels.withIndex().associate { (i, c) -> c.key to i + 1 } }
    if (tv) {
        // type a channel number on the remote (1, 2, 3...) to go straight to it
        var typed by remember { mutableStateOf("") }
        var typeJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
        Box(
            Modifier.fillMaxSize().onPreviewKeyEvent { ev ->
                val n = ev.nativeKeyEvent
                if (n.keyCode !in android.view.KeyEvent.KEYCODE_0..android.view.KeyEvent.KEYCODE_9) return@onPreviewKeyEvent false
                if (n.action != android.view.KeyEvent.ACTION_DOWN || n.repeatCount > 0) return@onPreviewKeyEvent true
                if (channels.isEmpty()) return@onPreviewKeyEvent true
                typed = (typed + (n.keyCode - android.view.KeyEvent.KEYCODE_0)).takeLast(3).trimStart('0')
                typeJob?.cancel()
                typeJob = scope.launch {
                    kotlinx.coroutines.delay(1500)
                    val num = typed.toIntOrNull() ?: 0
                    typed = ""
                    channels.getOrNull(num - 1)?.let { Nav.playChannel(ctx, it, channels) }
                        ?: android.widget.Toast.makeText(ctx, "No channel $num", android.widget.Toast.LENGTH_SHORT).show()
                }
                true
            }
        ) {
            LiveGuideTv(channels, loading, groups, group, { group = it }, shown, numbers, { load(true) })
            if (typed.isNotEmpty()) {
                val ch = channels.getOrNull((typed.toIntOrNull() ?: 0) - 1)
                Column(
                    Modifier.align(Alignment.TopEnd).padding(top = 24.dp, end = 28.dp)
                        .background(Color.Black.copy(alpha = 0.8f), androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
                        .padding(horizontal = 22.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.End,
                ) {
                    Text(typed, color = Color.White, fontSize = 40.sp, fontWeight = FontWeight.ExtraBold)
                    Text(ch?.name ?: "—", color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp, maxLines = 1)
                }
            }
        }
        return
    }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(if (tv) 140.dp else 104.dp),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = screenPad(), end = screenPad(), bottom = 40.dp),
        horizontalArrangement = Arrangement.spacedBy(if (tv) 20.dp else 12.dp),
        verticalArrangement = Arrangement.spacedBy(if (tv) 20.dp else 14.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column {
                PhoneTopBar("Live TV")
                if (tv) Text("Live TV", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(top = 28.dp))
                Text(
                    if (channels.isEmpty()) "" else if (tv) "${channels.size} channels · ▲ ▼ switch channel while watching · type a number to jump · long-press OK to add a favourite"
                    else "${channels.size} channels · long-press a channel to add it to favourites",
                    color = Tc.muted, style = MaterialTheme.typography.bodyMedium,
                )
                LazyRow(
                    Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(groups) { g -> Chip(g, g == group) { group = g } }
                    item { Chip("↻ Refresh", false) { load(true) } }
                }
            }
        }
        itemsIndexed(shown.distinctBy { it.key + it.group }, key = { _, c -> c.key + c.group }) { i, ch ->
            ChannelCard(ch, { Nav.playChannel(ctx, ch, shown) }, Modifier.fillMaxWidth(), number = numbers[ch.key], focusKey = "ch/" + group + "/" + ch.key, entry = i == 0)
        }
        if (loading) item(span = { GridItemSpan(maxLineSpan) }) { Loading() }
        if (!loading && channels.isEmpty() && Catalog.allOffline) item(span = { GridItemSpan(maxLineSpan) }) { live.tufan.app.ui.OfflineNotice() }
        else if (!loading && channels.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            Message("No live channels are reachable right now. Make sure you're connected to your ISP's network, then tap Refresh.")
        }
    }
}

/**
 * TV Live guide: categories on the left, a preview of the highlighted channel at the top,
 * channel tiles below.
 */
@Composable
private fun LiveGuideTv(
    channels: List<Channel>, loading: Boolean, groups: List<String>, group: String, onGroup: (String) -> Unit,
    shown: List<Channel>, numbers: Map<String, Int>, onRefresh: () -> Unit,
) {
    val ctx = LocalContext.current
    var focused by remember { mutableStateOf<Channel?>(null) }
    val current = focused ?: shown.firstOrNull()
    Row(Modifier.fillMaxSize()) {
        Column(Modifier.width(190.dp).fillMaxHeight().padding(start = 18.dp, top = 26.dp, end = 10.dp)) {
            Text("Live TV", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(start = 12.dp, bottom = 14.dp))
            androidx.compose.foundation.lazy.LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                items(groups) { g -> CategoryItem(g.removePrefix("★ "), g == group, icon = if (g == RECENT) Icons.Filled.History else null) { onGroup(g) } }
                item { Spacer(Modifier.height(10.dp)); CategoryItem("↻  Refresh", false, muted = true) { onRefresh() } }
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight().padding(top = 24.dp, end = 28.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                LivePreview(current, Modifier.weight(0.46f).aspectRatio(16f / 9f))
                Spacer(Modifier.width(20.dp))
                Column(Modifier.weight(0.54f).padding(bottom = 4.dp)) {
                    if (current != null) {
                        Text(current.name, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(listOfNotNull(current.group, numbers[current.key]?.let { "Channel $it" }).joinToString(" · "),
                            color = Color(0xFFC9C9D3), fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
                    }
                    Text("OK to watch · hold OK to add to favourites · ▲▼ switch channel while watching",
                        color = Color(0xFF8A8A98), fontSize = 11.sp, modifier = Modifier.padding(top = 10.dp))
                }
            }
            Spacer(Modifier.height(16.dp))
            when {
                loading && channels.isEmpty() -> Loading()
                channels.isEmpty() && Catalog.allOffline -> live.tufan.app.ui.OfflineNotice()
                channels.isEmpty() -> Message("No live channels are reachable right now. Make sure you're connected to your ISP's network, then choose Refresh.")
                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(112.dp),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 8.dp, bottom = 40.dp, start = 4.dp, end = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    itemsIndexed(shown.distinctBy { it.key + it.group }, key = { _, c -> c.key + c.group }) { i, ch ->
                        ChannelCard(ch, { Nav.playChannel(ctx, ch, shown) }, Modifier.fillMaxWidth(), number = numbers[ch.key],
                            focusKey = "ch/" + group + "/" + ch.key, entry = i == 0, onFocus = { f -> if (f) focused = ch },
                            sub = if (group == RECENT) live.tufan.app.data.Store.recentChannels.firstOrNull { it.first == ch.key }?.second?.let(::agoText) else null)
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryItem(text: String, selected: Boolean, muted: Boolean = false, icon: androidx.compose.ui.graphics.vector.ImageVector? = null, onClick: () -> Unit) {
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    // highlighting a category for a moment shows it, no OK needed
    LaunchedEffect(focused) { if (focused && !selected && !muted) { kotlinx.coroutines.delay(350); onClick() } }
    val color = when { focused -> Color(0xFF0B0B10); selected -> Color.White; muted -> Color(0xFF6F6F7E); else -> Color(0xFF9A9AA8) }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(when { focused -> Color.White; selected -> Color.White.copy(alpha = 0.1f); else -> Color.Transparent })
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { Icon(icon, null, tint = color, modifier = Modifier.size(17.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 15.sp, fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Medium, color = color)
    }
}

private const val RECENT = "Recent"

/** "Just now", "12 min ago", "3 h ago", "Yesterday", "4 days ago". */
private fun agoText(t: Long): String {
    val m = (System.currentTimeMillis() - t) / 60_000
    return when {
        m < 2 -> "Just now"
        m < 60 -> "$m min ago"
        m < 24 * 60 -> "${m / 60} h ago"
        m < 48 * 60 -> "Yesterday"
        else -> "${m / (24 * 60)} days ago"
    }
}

/**
 * A small, silent preview of the highlighted channel. It starts only after you rest on a channel
 * for a second, stops when you leave the page or open the player, and can be turned off in Settings.
 */
@Composable
private fun LivePreview(ch: Channel?, modifier: Modifier) {
    val ctx = LocalContext.current
    Box(modifier.clip(RoundedCornerShape(16.dp)).background(Color(0xFF14141C)), contentAlignment = Alignment.Center) {
        if (ch == null) return@Box
        live.tufan.app.ui.components.ChannelLogo(ch, Modifier.size(84.dp))
        if (!live.tufan.app.data.Store.livePreview.value) return@Box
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
        if (!running) return@Box
        var stream by remember(ch.key) { mutableStateOf<live.tufan.app.model.Playable?>(null) }
        LaunchedEffect(ch.key) {
            stream = null
            kotlinx.coroutines.delay(1000)
            stream = runCatching { Catalog.channelPlayables(ch).firstOrNull()?.let { Catalog.resolve(it) } }.getOrNull()
        }
        val engine = remember { live.tufan.app.player.ExoEngine(ctx).also { it.setMuted(true) } }
        DisposableEffect(Unit) { onDispose { engine.release() } }
        val s = stream
        if (s != null) {
            androidx.compose.ui.viewinterop.AndroidView(
                factory = { c -> android.widget.FrameLayout(c).also { engine.attach(it) } },
                modifier = Modifier.fillMaxSize(),
            )
            LaunchedEffect(s.url) { runCatching { engine.load(s, 0); engine.play() } }
            Text("● LIVE", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.TopStart).padding(10.dp).background(Tc.accent, RoundedCornerShape(5.dp)).padding(horizontal = 6.dp, vertical = 2.dp))
        }
    }
}
