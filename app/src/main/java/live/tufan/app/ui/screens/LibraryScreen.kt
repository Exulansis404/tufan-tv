package live.tufan.app.ui.screens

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items as lazyItems
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistPlay
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import live.tufan.app.data.Catalog
import live.tufan.app.model.Kind
import live.tufan.app.model.MediaItem
import live.tufan.app.model.Playable
import live.tufan.app.sources.DirEntry
import live.tufan.app.sources.DirIndex
import live.tufan.app.sources.Shelf
import live.tufan.app.ui.Dest
import live.tufan.app.ui.Nav
import live.tufan.app.ui.PhoneTopBar
import live.tufan.app.ui.components.Loading
import live.tufan.app.ui.components.Message
import live.tufan.app.ui.components.PillButton
import live.tufan.app.ui.components.PosterCard
import live.tufan.app.ui.components.screenPad
import live.tufan.app.ui.theme.LocalIsTv
import live.tufan.app.ui.theme.Tc
import live.tufan.app.util.Names
import kotlin.math.abs

private val shelfColors = listOf(
    listOf(Color(0xFF8E1B2B), Color(0xFF2A0F18)), listOf(Color(0xFF1B4B8E), Color(0xFF0F1A2A)),
    listOf(Color(0xFF6B1B8E), Color(0xFF1C0F2A)), listOf(Color(0xFF1B8E5E), Color(0xFF0F2A20)),
    listOf(Color(0xFF8E5A1B), Color(0xFF2A1B0F)), listOf(Color(0xFF1B7A8E), Color(0xFF0F232A)),
)

/** The file servers, organised by what they contain rather than which server they're on. */
@Composable
fun LibraryScreen() {
    val tv = LocalIsTv.current
    val shelves = Catalog.files.collections
    val sections = shelves.groupBy { it.section }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(if (tv) 220.dp else 160.dp),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = screenPad(), end = screenPad(), bottom = 40.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column {
                PhoneTopBar("Library")
                if (tv) Text("Library", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(top = 28.dp))
                Text("Every movie and show on the file servers, organised in one place.", color = Tc.muted, style = MaterialTheme.typography.bodyMedium)
            }
        }
        // Watch history first: everything you've watched, with dates
        item(span = { GridItemSpan(maxLineSpan) }) {
            Text("You", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 14.dp))
        }
        item(key = "__history") {
            ShelfTile(Shelf("__history", "Watch history", "You", emptyList())) { Nav.push(Dest.History) }
        }
        sections.forEach { (title, list) ->
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 14.dp))
            }
            items(list, key = { it.id }) { s -> ShelfTile(s) { Nav.push(Dest.ShelfDest(s)) } }
        }
    }
}

@Composable
private fun ShelfTile(s: Shelf, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val colors = shelfColors[abs(s.id.hashCode()) % shelfColors.size]
    Box(
        Modifier.fillMaxWidth().height(if (LocalIsTv.current) 96.dp else 84.dp).clip(RoundedCornerShape(12.dp))
            .background(Brush.linearGradient(colors))
            .then(if (focused) Modifier.background(Color.White.copy(alpha = 0.18f)) else Modifier)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(14.dp)
    ) {
        Text(s.title, style = MaterialTheme.typography.titleMedium, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.align(Alignment.BottomStart))
        if (focused) Box(Modifier.align(Alignment.TopEnd).size(10.dp).background(Color.White, RoundedCornerShape(50)))
    }
}

/** Browses a folder on a file server: subfolders as posters, videos as a playable list. */
@Composable
fun FolderScreen(url: String?, title: String, shelf: Shelf? = null) {
    val ctx = LocalContext.current
    val tv = LocalIsTv.current
    var entries by remember(url, shelf?.id) { mutableStateOf<List<DirEntry>?>(null) }
    var error by remember(url, shelf?.id) { mutableStateOf<String?>(null) }
    var folderUrl by remember(url, shelf?.id) { mutableStateOf(url) }
    LaunchedEffect(url, shelf?.id) {
        try {
            val u = url ?: shelf?.let { Catalog.files.rootFor(it) }
            if (u == null) { error = "This collection's servers aren't reachable from your connection right now."; return@LaunchedEffect }
            folderUrl = u
            entries = DirIndex.list(u)
        } catch (e: Exception) {
            error = "Couldn't open this folder (${e.message ?: "network error"})."
        }
    }
    val list = entries
    val folders = list?.filter { it.isDir }.orEmpty()
    val videos = list?.filter { !it.isDir && Names.isVideo(it.name) }.orEmpty()
    val folderItem = MediaItem(Catalog.files.id, folderUrl ?: "", Names.cleanTitle(title), Kind.FOLDER, year = Names.year(title))

    LazyVerticalGrid(
        columns = GridCells.Adaptive(if (tv) 140.dp else 108.dp),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = screenPad(), end = screenPad(), bottom = 40.dp),
        horizontalArrangement = Arrangement.spacedBy(if (tv) 20.dp else 12.dp),
        verticalArrangement = Arrangement.spacedBy(if (tv) 22.dp else 16.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(Modifier.padding(top = if (tv) 28.dp else 12.dp)) {
                Text(Names.cleanTitle(title), style = MaterialTheme.typography.headlineMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val sub = listOfNotNull(
                    if (folders.isNotEmpty()) "${folders.size} folders" else null,
                    if (videos.isNotEmpty()) "${videos.size} videos" else null,
                ).joinToString(" · ")
                if (sub.isNotBlank()) Text(sub, color = Tc.muted, style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (videos.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Row(Modifier.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PillButton(if (videos.size == 1) "Play" else "Play all", primary = true, icon = Icons.Filled.PlaylistPlay, onClick = {
                        val subs = list.orEmpty()
                        val eps = DirIndex.episodes(videos, folderItem.title, subs, Catalog.files.id)
                        Nav.playItem(ctx, folderItem, eps.map { it.playable }, 0, eps.map { it.title })
                    })
                }
            }
            items(videos.size, span = { GridItemSpan(maxLineSpan) }) { i ->
                FileRow(videos[i]) {
                    val eps = DirIndex.episodes(videos, folderItem.title, list.orEmpty(), Catalog.files.id)
                    val idx = eps.indexOfFirst { it.playable.url == videos[i].url }.coerceAtLeast(0)
                    Nav.playItem(ctx, folderItem, eps.map { it.playable }, idx, eps.map { it.title })
                }
            }
        }
        if (folders.isNotEmpty()) {
            if (videos.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { Text("Folders", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 12.dp)) }
            items(folders, key = { it.url }) { f ->
                val it2 = MediaItem(Catalog.files.id, f.url, Names.cleanTitle(f.name), Kind.FOLDER, year = Names.year(f.name), quality = Names.quality(f.name))
                PosterCard(it2, onClick = { Nav.push(Dest.Folder(f.url, f.name)) }, width = androidx.compose.ui.unit.Dp.Unspecified, modifier = Modifier.fillMaxWidth())
            }
        }
        if (list == null && error == null) item(span = { GridItemSpan(maxLineSpan) }) { Loading() }
        error?.let { e -> item(span = { GridItemSpan(maxLineSpan) }) { Message(e) } }
        if (list != null && folders.isEmpty() && videos.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { Message("This folder has no videos.") }
    }
}

@Composable
private fun FileRow(e: DirEntry, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
            .background(if (focused) Color.White else Tc.surface)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.PlayArrow, null, tint = if (focused) Tc.accent else Tc.muted)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(e.name, color = if (focused) Color.Black else Color.White, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = listOfNotNull(Names.quality(e.name), Names.humanSize(e.size), Names.ext(e.name).uppercase()).joinToString(" · ")
            Text(sub, color = if (focused) Color.DarkGray else Tc.muted, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Suppress("unused")
private fun unusedIcons() = listOf(Icons.Filled.Folder, Playable("", ""))


/** Watch history: everything watched, newest first, with when. Hold OK to remove one line. */
@Composable
fun HistoryScreen() {
    val tv = LocalIsTv.current
    val ctx = LocalContext.current
    val screen = live.tufan.app.ui.LocalScreenKey.current
    val fm = androidx.compose.ui.platform.LocalFocusManager.current
    val log = live.tufan.app.data.Store.watchLogList()
    androidx.compose.foundation.lazy.LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = screenPad(), end = screenPad(), bottom = 40.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "top") {
            Column {
                PhoneTopBar("Watch history")
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = if (tv) 28.dp else 0.dp, bottom = 8.dp)) {
                    Column(Modifier.weight(1f)) {
                        if (tv) Text("Watch history", style = MaterialTheme.typography.headlineMedium)
                        Text(
                            if (log.isEmpty()) "Nothing yet. Anything you watch for more than a minute shows up here."
                            else "${log.size} titles · hold OK on one to remove it",
                            color = Tc.muted, style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    if (log.isNotEmpty()) live.tufan.app.ui.components.PillButton("Clear history", onClick = {
                        Nav.showMenu("Clear all of your watch history?", "Clear history" to { live.tufan.app.data.Store.clearWatchLog() })
                    }, small = true)
                }
            }
        }
        lazyItems(log.toList(), key = { it.item.key }) { w ->
            live.tufan.app.ui.components.FocusCard(
                { Nav.open(ctx, w.item) }, Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), focusKey = "h/" + w.item.key,
                onLongClick = {
                    Nav.showMenu(w.item.title, "Remove from history" to {
                        Nav.removeKeepingFocus(screen, "h/", live.tufan.app.data.Store.watchLog.map { it.item.key }, w.item.key, fm) {
                            live.tufan.app.data.Store.forgetWatched(w.item.key)
                        }
                    })
                },
            ) { focused ->
                Row(Modifier.fillMaxWidth().background(if (focused) Color.White else Tc.surface).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    live.tufan.app.ui.components.Poster(w.item, Modifier.width(54.dp).height(80.dp).clip(RoundedCornerShape(8.dp)))
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text(w.item.title, style = MaterialTheme.typography.titleMedium, color = if (focused) Color(0xFF0B0B10) else Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(listOfNotNull(w.item.year, if (w.item.kind == Kind.SERIES) "Series" else "Movie", w.label).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall, color = if (focused) Color(0xFF55556A) else Tc.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(whenText(w.time), style = MaterialTheme.typography.bodySmall, color = if (focused) Color(0xFF55556A) else Tc.muted)
                }
            }
        }
    }
}

/** "Today, 9:40 PM", "Yesterday", "Mon, 21 Dec". */
private fun whenText(t: Long): String {
    val now = java.util.Calendar.getInstance()
    val c = java.util.Calendar.getInstance().apply { timeInMillis = t }
    fun sameDay(a: java.util.Calendar, b: java.util.Calendar) = a.get(java.util.Calendar.YEAR) == b.get(java.util.Calendar.YEAR) && a.get(java.util.Calendar.DAY_OF_YEAR) == b.get(java.util.Calendar.DAY_OF_YEAR)
    val y = (now.clone() as java.util.Calendar).apply { add(java.util.Calendar.DAY_OF_YEAR, -1) }
    return when {
        sameDay(c, now) -> "Today, " + java.text.SimpleDateFormat("h:mm a", java.util.Locale.getDefault()).format(java.util.Date(t))
        sameDay(c, y) -> "Yesterday"
        else -> java.text.SimpleDateFormat("EEE, d MMM", java.util.Locale.getDefault()).format(java.util.Date(t))
    }
}
