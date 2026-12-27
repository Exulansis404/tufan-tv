package live.tufan.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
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
import live.tufan.app.model.MediaItem
import live.tufan.app.ui.Dest
import live.tufan.app.ui.Nav
import live.tufan.app.ui.PhoneTopBar
import live.tufan.app.ui.components.Chip
import live.tufan.app.ui.components.Loading
import live.tufan.app.ui.components.Message
import live.tufan.app.ui.components.PosterCard
import live.tufan.app.ui.components.screenPad
import live.tufan.app.ui.theme.LocalIsTv
import live.tufan.app.ui.theme.Tc

/** Movies / Series tab: category shortcuts + one row per category. */
@Composable
fun SectionScreen(series: Boolean) {
    val feeds = if (series) Catalog.seriesFeeds else Catalog.movieFeeds
    val genNow = Nav.generation.value
    LaunchedEffect(series, genNow) { Feeds.preload(feeds.map { it.key }) }
    val tv = LocalIsTv.current
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 40.dp)) {
        item { PhoneTopBar(if (series) "Series" else "Movies") }
        item { live.tufan.app.ui.OfflineNotice() }
        if (tv) item {
            Text(
                if (series) "Series" else "Movies", style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.padding(start = screenPad(), top = 28.dp, bottom = 4.dp),
            )
        }
        item {
            LazyRow(
                contentPadding = PaddingValues(horizontal = screenPad(), vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(feeds, key = { it.key }) { f -> Chip(f.title, false) { Nav.push(Dest.Grid(f.key)) } }
            }
        }
        // Browse by genre: big colour tiles, each opening a page of that genre's titles on the servers
        item(key = "genres") {
            Column(Modifier.padding(vertical = 6.dp)) {
                live.tufan.app.ui.components.SectionTitle("Browse by genre")
                live.tufan.app.ui.components.TvRow(
                    firstKey = "genres", id = "genres",
                    contentPadding = PaddingValues(horizontal = screenPad(), vertical = if (tv) 14.dp else 8.dp),
                    spacing = if (tv) 16.dp else 12.dp,
                ) {
                    items(live.tufan.app.data.Genres.all, key = { it.name }) { g -> GenreTile(g) { Nav.push(Dest.Genre(g.name, series)) } }
                }
            }
        }
        feeds.forEachIndexed { i, f -> item(key = f.key) { FeedRow(f.key, entry = i == 0) } }
    }
}

@Composable
private fun GenreTile(g: live.tufan.app.data.GenreDef, onClick: () -> Unit) {
    val tv = LocalIsTv.current
    live.tufan.app.ui.components.FocusCard(
        onClick, Modifier.width(if (tv) 210.dp else 160.dp).height(if (tv) 118.dp else 90.dp),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp), focusKey = "g/" + g.name,
    ) { _ ->
        androidx.compose.foundation.layout.Box(
            Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(g.from, g.to))),
        ) {
            androidx.compose.foundation.layout.Box(
                Modifier.align(androidx.compose.ui.Alignment.BottomEnd).offset(x = 18.dp, y = 26.dp).size(110.dp)
                    .background(androidx.compose.ui.graphics.Color.White.copy(alpha = 0.10f), androidx.compose.foundation.shape.CircleShape),
            )
            Text(g.name, color = androidx.compose.ui.graphics.Color.White, fontSize = if (tv) 20.sp else 16.sp,
                fontWeight = androidx.compose.ui.text.font.FontWeight.ExtraBold,
                modifier = Modifier.align(androidx.compose.ui.Alignment.BottomStart).padding(start = 16.dp, bottom = 14.dp))
        }
    }
}

/** A genre's titles that are on the servers, from TMDB's lists (Popular / Newest / Top rated, or one language). */
@Composable
fun GenreScreen(name: String, series: Boolean) {
    val ctx = LocalContext.current
    val tv = LocalIsTv.current
    val g = remember(name) { live.tufan.app.data.Genres.byName(name) } ?: run { Message("Not found"); return }
    val kind = if (series) live.tufan.app.model.Kind.SERIES else live.tufan.app.model.Kind.MOVIE
    var filter by remember(name, series) { mutableStateOf("Popular") }
    var items by remember(name, series, filter) { mutableStateOf<List<MediaItem>>(emptyList()) }
    var page by remember(name, series, filter) { mutableStateOf(0) }
    var loading by remember(name, series, filter) { mutableStateOf(false) }
    var done by remember(name, series, filter) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val state = rememberLazyGridState()
    fun more() {
        if (loading || done) return
        loading = true
        scope.launch {
            // keep going through TMDB's pages until something new turns up (up to 4 pages at a time)
            var added = 0; var tries = 0
            while (added == 0 && tries < 4 && page < 25) {
                page++; tries++
                val got = runCatching { Catalog.genrePage(g, kind, filter, page) }.getOrDefault(emptyList())
                val fresh = got.filter { n -> items.none { it.key == n.key } }
                if (fresh.isNotEmpty()) { items = items + fresh; added += fresh.size }
            }
            if (added == 0) done = true
            loading = false
        }
    }
    LaunchedEffect(name, series, filter) { more() }
    val nearEnd by remember { derivedStateOf { (state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= state.layoutInfo.totalItemsCount - 8 } }
    LaunchedEffect(nearEnd, items.size) { if (nearEnd && items.isNotEmpty()) more() }
    // fill the first screen
    LaunchedEffect(items.size, loading) { if (!loading && !done && items.size in 1..17) more() }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(if (tv) 140.dp else 108.dp),
        state = state,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = screenPad(), vertical = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(if (tv) 20.dp else 12.dp),
        verticalArrangement = Arrangement.spacedBy(if (tv) 22.dp else 16.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }, key = "head") {
            Column {
                PhoneTopBar(name)
                if (tv) Row(verticalAlignment = androidx.compose.ui.Alignment.Bottom, modifier = Modifier.padding(top = 12.dp, bottom = 8.dp)) {
                    Text(name, style = MaterialTheme.typography.headlineMedium)
                    Text("   ${if (series) "Series" else "Movies"} on your servers", color = Tc.muted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 4.dp))
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 6.dp)) {
                    items(live.tufan.app.data.Genres.filters) { f -> Chip(f, f == filter) { filter = f } }
                }
            }
        }
        itemsIndexed(items.distinctBy { it.key }, key = { _, m -> m.key }) { i, it2 ->
            PosterCard(it2, onClick = { Nav.open(ctx, it2) }, width = androidx.compose.ui.unit.Dp.Unspecified, modifier = Modifier.fillMaxWidth(), entry = i == 0)
        }
        if (loading) item(span = { GridItemSpan(maxLineSpan) }, key = "loading") {
            Column {
                Loading()
                if (items.isEmpty()) Text("Looking for ${name.lowercase()} titles on every server…", color = Tc.muted, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(start = 4.dp))
            }
        }
        if (!loading && items.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }, key = "none") {
            Message(if (live.tufan.app.data.Store.tmdbKey.value.isBlank()) "Genres need movie information (TMDB), which is off in Settings." else "Nothing in this genre was found on the servers right now.")
        }
    }
}

/** Full listing of a feed with endless scrolling. */
@Composable
fun GridScreen(feedKey: String) {
    val ctx = LocalContext.current
    val pager = remember(feedKey) { Feeds.pager(feedKey) }
    if (pager == null) { Message("Not found"); return }
    var items by remember(feedKey) { mutableStateOf(pager.items.toList()) }
    var loading by remember { mutableStateOf(false) }
    var hasMore by remember { mutableStateOf(true) }
    val scope = rememberCoroutineScope()
    val state = rememberLazyGridState()
    fun more() {
        if (loading || !hasMore) return
        loading = true
        scope.launch {
            val before = items.size
            items = runCatching { pager.loadMore() }.getOrDefault(items)
            hasMore = pager.hasMore && items.size > before
            loading = false
        }
    }
    LaunchedEffect(feedKey) { if (items.isEmpty()) more() }
    var yearFilter by remember(feedKey) { mutableStateOf("Any year") }
    var qualityFilter by remember(feedKey) { mutableStateOf("Any quality") }
    val thisYear = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)
    val yearOptions = listOf("Any year", "$thisYear", "${thisYear - 1}", "${thisYear - 2}", "${thisYear - 5}–${thisYear - 3}", "Older")
    val qualityOptions = listOf("Any quality", "4K", "1080p", "720p")
    fun yearOk(y: String?): Boolean {
        val n = y?.toIntOrNull()
        return when (yearFilter) {
            "Any year" -> true
            "Older" -> n != null && n < thisYear - 5
            else -> if (yearFilter.contains("–")) n != null && n in (thisYear - 5)..(thisYear - 3) else y == yearFilter
        }
    }
    val shown = items.filter { yearOk(it.year) && (qualityFilter == "Any quality" || it.quality == qualityFilter) }
    val nearEnd by remember { derivedStateOf { (state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= state.layoutInfo.totalItemsCount - 12 } }
    LaunchedEffect(nearEnd, items.size) { if (nearEnd && items.isNotEmpty()) more() }
    // a narrow filter may hide most of what's loaded: keep fetching until the screen fills
    LaunchedEffect(shown.size, items.size, loading) { if (!loading && hasMore && items.isNotEmpty() && shown.size < 24) more() }

    val tv = LocalIsTv.current
    LazyVerticalGrid(
        columns = GridCells.Adaptive(if (tv) 140.dp else 108.dp),
        state = state,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = screenPad(), vertical = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(if (tv) 20.dp else 12.dp),
        verticalArrangement = Arrangement.spacedBy(if (tv) 22.dp else 16.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column {
                PhoneTopBar(pager.def.title)
                if (tv) Text(pager.def.title, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(top = 12.dp, bottom = 8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 6.dp)) {
                    items(yearOptions) { y -> Chip(y, y == yearFilter) { yearFilter = y } }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 6.dp)) {
                    items(qualityOptions) { q -> Chip(q, q == qualityFilter) { qualityFilter = q } }
                }
            }
        }
        itemsIndexed(shown.distinctBy { it.key }, key = { _, m -> m.key }) { i, it2 -> PosterCard(it2, onClick = { Nav.open(ctx, it2) }, width = androidx.compose.ui.unit.Dp.Unspecified, modifier = Modifier.fillMaxWidth(), entry = i == 0) }
        if (loading) item(span = { GridItemSpan(maxLineSpan) }) { Loading() }
        if (!loading && items.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { Message("Nothing here right now — the servers for this category may be offline.") }
        if (!loading && items.isNotEmpty() && shown.isEmpty() && !hasMore) item(span = { GridItemSpan(maxLineSpan) }) { Message("No titles match these filters.") }
    }
}

@Composable
fun PosterGrid(items: List<MediaItem>, onItem: (MediaItem) -> Unit) {
    val tv = LocalIsTv.current
    val cols = if (tv) 6 else 3
    Column(Modifier.padding(horizontal = screenPad()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        items.chunked(cols).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(if (tv) 20.dp else 12.dp), modifier = Modifier.fillMaxWidth()) {
                row.forEach { PosterCard(it, onClick = { onItem(it) }, width = androidx.compose.ui.unit.Dp.Unspecified, modifier = Modifier.weight(1f)) }
                repeat(cols - row.size) { androidx.compose.foundation.layout.Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Suppress("unused")
private val keepTc = Tc.bg
