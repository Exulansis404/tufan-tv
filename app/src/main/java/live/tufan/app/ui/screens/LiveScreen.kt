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
    var group by remember { mutableStateOf("All") }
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
    val groups = (if (favs.isNotEmpty()) listOf("★ Favourites") else emptyList()) + listOf("All") +
        ChannelGroups.order.filter { g -> channels.any { it.group == g } }
    val shown: List<Channel> = when (group) {
        "All" -> channels
        "★ Favourites" -> favs
        else -> channels.filter { it.group == group }
    }
    val numbers = remember(channels) { channels.withIndex().associate { (i, c) -> c.key to i + 1 } }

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
        itemsIndexed(shown, key = { _, c -> c.key + c.group }) { i, ch ->
            ChannelCard(ch, { Nav.playChannel(ctx, ch, shown) }, Modifier.fillMaxWidth(), number = numbers[ch.key], focusKey = "ch/" + group + "/" + ch.key, entry = i == 0)
        }
        if (loading) item(span = { GridItemSpan(maxLineSpan) }) { Loading() }
        if (!loading && channels.isEmpty() && Catalog.allOffline) item(span = { GridItemSpan(maxLineSpan) }) { live.tufan.app.ui.OfflineNotice() }
        else if (!loading && channels.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            Message("No live channels are reachable right now. Make sure you're connected to your ISP's network, then tap Refresh.")
        }
    }
}
