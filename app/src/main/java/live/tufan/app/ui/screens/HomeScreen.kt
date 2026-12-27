@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
package live.tufan.app.ui.screens

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.foundation.relocation.bringIntoViewResponder
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import live.tufan.app.data.Catalog
import live.tufan.app.data.HomeCache
import androidx.compose.ui.focus.onFocusChanged
import live.tufan.app.data.Channel
import live.tufan.app.data.Store
import live.tufan.app.model.MediaItem
import live.tufan.app.model.Row as ContentRow
import live.tufan.app.ui.Dest
import live.tufan.app.ui.Nav
import live.tufan.app.ui.PhoneTopBar
import live.tufan.app.ui.Tab
import live.tufan.app.ui.components.ChannelCard
import live.tufan.app.ui.components.ContinueCard
import live.tufan.app.ui.components.ItemRow
import live.tufan.app.ui.components.PillButton
import live.tufan.app.ui.components.Poster
import live.tufan.app.ui.components.SectionTitle
import live.tufan.app.ui.components.SkeletonRow
import live.tufan.app.ui.components.TvRow
import live.tufan.app.ui.components.EndTile
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.LiveTv
import live.tufan.app.ui.components.tvEntry
import live.tufan.app.ui.components.screenPad
import live.tufan.app.ui.theme.LocalIsTv
import live.tufan.app.ui.theme.Tc

/** Keeps loaded feeds alive between screens so going back is instant. */
private val homeFeeds = listOf("m_latest", "s_latest", "m_hindi", "m_english", "m_south", "m_dubbed", "s_hindi", "m_bangla", "m_anim", "s_anime", "m_foreign")

object Feeds {
    private val pagers = HashMap<String, Catalog.Pager>()

    /** Drops everything loaded so the next screens fetch fresh lists. */
    fun clear() {
        pagers.clear(); extras = null; channels = null
        Catalog.clearCaches()
        Nav.generation.value++
    }
    fun pager(key: String): Catalog.Pager? {
        Catalog.feedDef(key) ?: return null
        return pagers.getOrPut(key) { Catalog.Pager(Catalog.feedDef(key)!!) }
    }

    /** Loads the first page of rows in the background (a few at a time) so they're ready before you scroll to them. */
    private val preloading = HashSet<String>()
    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main)
    fun preload(keys: List<String>) {
        val gen = Nav.generation.value
        val todo = keys.filter { preloading.add("$gen/$it") }
        if (todo.isEmpty()) return
        scope.launch {
            kotlinx.coroutines.delay(800)
            todo.chunked(3).forEach { chunk ->
                if (Nav.generation.value != gen) return@launch
                chunk.map { k -> async { runCatching { pager(k)?.loadMore(onlyIfEmpty = true) } } }.awaitAll()
            }
        }
    }

    var extras: List<ContentRow>? = null
    var channels: List<Channel>? = null
}

@Composable
fun FeedRow(key: String, titleOverride: String? = null, entry: Boolean = false) {
    val ctx = LocalContext.current
    val gen = Nav.generation.value
    val pager = remember(key, gen) { Feeds.pager(key) } ?: return
    // what the row shows: the fresh list, or (until it arrives) the same row from the last visit
    var items by remember(key, gen) { mutableStateOf(pager.items.toList()) }
    var fresh by remember(key, gen) { mutableStateOf<List<MediaItem>?>(pager.items.toList().ifEmpty { null }) }
    var loading by remember(key, gen) { mutableStateOf(items.isEmpty()) }
    var rowFocused by remember { mutableStateOf(false) }
    val online = Catalog.onlineCount > 0 && !Catalog.allOffline
    LaunchedEffect(key, gen, online) {
        // the saved row appears as soon as a server answers (so we know we're on the right network)
        if (online && items.isEmpty()) {
            val cached = HomeCache.get(key)
            if (cached.isNotEmpty()) { items = cached; live.tufan.app.ui.Startup.contentReady.value = true }
        }
    }
    LaunchedEffect(key, gen) {
        val got = runCatching { pager.loadMore(onlyIfEmpty = true) }.getOrDefault(emptyList())
        loading = false
        if (got.isNotEmpty()) {
            fresh = got
            HomeCache.put(key, got)
            live.tufan.app.ui.Startup.contentReady.value = true
        }
    }
    // swap in the fresh list only while you're not on this row, so nothing moves under the highlight
    LaunchedEffect(fresh, rowFocused) { fresh?.let { if (!rowFocused && it !== items) items = it } }
    val title = titleOverride ?: pager.def.title
    if (items.isEmpty() && loading && !Catalog.allOffline) SkeletonRow(title)
    else Box(Modifier.onFocusChanged { rowFocused = it.hasFocus }) {
        ItemRow(title, items.take(30), onItem = { Nav.open(ctx, it) }, onMore = { Nav.push(Dest.Grid(key)) }, entry = entry)
    }
}

@Composable
fun HomeScreen() {
    val ctx = LocalContext.current
    val gen = Nav.generation.value
    var extras by remember(gen) { mutableStateOf(Feeds.extras ?: emptyList()) }
    var channels by remember(gen) { mutableStateOf(Feeds.channels ?: emptyList()) }
    var channelsLoading by remember(gen) { mutableStateOf(Feeds.channels == null) }
    LaunchedEffect(gen) { Feeds.preload(homeFeeds) }
    var hero by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    var newItems by remember(gen) { mutableStateOf<List<MediaItem>>(emptyList()) }
    LaunchedEffect(gen) {
        // titles that showed up on a server in the last week
        kotlinx.coroutines.delay(6000)
        val pool = listOf("m_latest", "s_latest", "m_hindi", "m_english", "s_hindi").mapNotNull { Feeds.pager(it) }.flatMap { it.items }
        newItems = pool.filter { Store.isNew(it.kind.name + ":" + live.tufan.app.util.Names.titleKey(it.title)) }.distinctBy { it.key }.take(30)
        Store.flushSeen()
    }
    LaunchedEffect(gen) {
        if (Feeds.extras == null) {
            extras = runCatching { Catalog.homeExtras() }.getOrDefault(emptyList())
            Feeds.extras = extras
            if (extras.isNotEmpty()) live.tufan.app.ui.Startup.contentReady.value = true
        }
    }
    LaunchedEffect(gen) {
        if (Feeds.channels == null) {
            channelsLoading = true
            channels = runCatching { Catalog.channels() }.getOrDefault(emptyList())
            Feeds.channels = channels
            channelsLoading = false
            if (channels.isNotEmpty()) live.tufan.app.ui.Startup.contentReady.value = true
        }
    }
    var heroDone by remember { mutableStateOf(false) }
    val online = Catalog.onlineCount > 0 && !Catalog.allOffline
    LaunchedEffect(online) {
        // the featured titles from the last visit, until today's arrive
        if (online && hero.isEmpty()) HomeCache.get("__hero").takeIf { it.isNotEmpty() }?.let { hero = it; heroDone = true }
    }
    LaunchedEffect(extras) {
        val fromExtras = extras.flatMap { it.items }.distinctBy { it.key }.take(8)
        val got = fromExtras.ifEmpty {
            Feeds.pager("m_latest")?.let { p -> runCatching { p.loadMore(onlyIfEmpty = true) }.getOrDefault(emptyList()).take(8) } ?: emptyList()
        }
        if (got.isNotEmpty() || hero.isEmpty()) hero = got
        if (fromExtras.isNotEmpty()) HomeCache.put("__hero", fromExtras)
        heroDone = true
    }
    LaunchedEffect(Store.history.size) { Nav.checkNewEpisodes() }

    val isTv = LocalIsTv.current
    Box(Modifier.fillMaxSize()) {
    if (isTv) HomeBackdropView()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 40.dp)) {
        item(key = "top") { PhoneTopBar(onRefresh = { Feeds.clear() }) }
        item(key = "offline") { live.tufan.app.ui.OfflineNotice() }
        item(key = "hero") { if (isTv) HeroTv(hero, loading = !heroDone && !Catalog.allOffline) else Hero(hero, loading = !heroDone && !Catalog.allOffline) }
        if (Store.history.isNotEmpty()) {
            item(key = "continue") {
                Column(Modifier.padding(vertical = 8.dp)) {
                    SectionTitle("Continue watching")
                    val hist = Store.history.take(15)
                    TvRow(
                        firstKey = hist.firstOrNull()?.let { "cw/" + it.item.key },
                        contentPadding = PaddingValues(horizontal = screenPad(), vertical = if (isTv) 14.dp else 8.dp),
                        spacing = if (isTv) 18.dp else 14.dp,
                        id = "continue",
                    ) {
                        itemsIndexed(hist.distinctBy { it.item.key }, key = { _, h -> h.item.key }) { i, h -> ContinueCard(h, entry = i == 0) { Nav.resume(ctx, h) } }
                    }
                }
            }
        }
        // My List, right under Continue watching
        if (Store.favorites.isNotEmpty()) item(key = "mylist") {
            ItemRow("My List", Store.favorites.take(20), onItem = { Nav.open(ctx, it) }, onMore = { Nav.selectTab(Tab.MyList) }, id = "mylist")
        }
        // Your shows: when the next episode of each series you watch comes out
        item(key = "yourshows") { YourShowsRow() }
        if (channels.isNotEmpty()) {
            item(key = "live") {
                Column(Modifier.padding(vertical = 8.dp)) {
                    SectionTitle("Live now", action = if (isTv) null else "All channels", onAction = { Nav.selectTab(Tab.Live) })
                    val favs = Store.favChannels.mapNotNull { k -> channels.firstOrNull { it.key == k } }
                    val ordered = (favs + channels).distinctBy { it.key }
                    TvRow(
                        firstKey = ordered.firstOrNull()?.let { "live/" + it.key },
                        contentPadding = PaddingValues(horizontal = screenPad(), vertical = if (isTv) 14.dp else 8.dp),
                        spacing = if (isTv) 18.dp else 14.dp,
                    ) {
                        items(ordered.distinctBy { it.key }.take(24), key = { it.key }) { ch -> ChannelCard(ch, { Nav.playChannel(ctx, ch, ordered) }, focusKey = "live/" + ch.key) }
                        if (isTv) item(key = "__all") { EndTile("All channels", Icons.Filled.LiveTv, { Nav.selectTab(Tab.Live) }, focusKey = "live/__all") }
                    }
                }
            }
        } else if (channelsLoading && !Catalog.allOffline) item(key = "liveSk") { SkeletonRow("Live now", wide = true) }
        // Rows whose content arrives late ("New this week", server picks) go below the main rows,
        // so nothing gets pushed around while you're looking at the top of the page.
        homeFeeds
            .forEach { k -> item(key = k) { FeedRow(k, entry = k == "m_latest" && Store.history.isEmpty() && hero.isEmpty()) } }
        if (newItems.size >= 3) item(key = "new") { ItemRow("New this week", newItems, onItem = { Nav.open(ctx, it) }) }
        extras.distinctBy { it.title }.forEach { r -> item(key = "x" + r.title) { ItemRow(r.title, r.items, onItem = { Nav.open(ctx, it) }) } }
    }
    }
}

/**
 * TV: the picture behind Home. It shows the featured title, and after you rest on a poster for a
 * moment, that poster's backdrop, fading gently. It never moves or resizes anything on the page.
 */
@Composable
private fun HomeBackdropView() {
    val req = live.tufan.app.ui.components.HomeBackdrop.requested.value
    var shown by remember { mutableStateOf(req) }
    LaunchedEffect(req) {
        if (shown == null) { shown = req; return@LaunchedEffect }
        delay(650)
        shown = req
    }
    Box(Modifier.fillMaxWidth().fillMaxHeight(0.72f)) {
        Crossfade(shown, animationSpec = androidx.compose.animation.core.tween(450), label = "backdrop") { it2 ->
            if (it2 != null) Poster(it2, Modifier.fillMaxSize(), wantBackdrop = true)
        }
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Tc.bg, 0.38f to Tc.bg.copy(alpha = 0.82f), 0.75f to Color.Transparent)))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to Tc.bg)))
    }
}

/** TV featured block: words and buttons only; the picture is the page's backdrop. */
@Composable
private fun HeroTv(items: List<MediaItem>, loading: Boolean) {
    val ctx = LocalContext.current
    if (items.isEmpty()) { Spacer(Modifier.height(if (loading) 300.dp else 24.dp)); return }
    var index by remember { mutableStateOf(0) }
    LaunchedEffect(items) { while (true) { delay(9000); index = (index + 1) % items.size } }
    val item = items[index % items.size]
    LaunchedEffect(item.key) { live.tufan.app.ui.components.HomeBackdrop.request(item) }
    var plot by remember(item.key) { mutableStateOf<String?>(null) }
    LaunchedEffect(item.key) {
        plot = runCatching { live.tufan.app.data.Meta.lookup(item.title, item.year, item.kind, full = true)?.overview }.getOrNull()
    }
    // Any button in the banner asks the page to show the WHOLE banner, so the page returns to the very top
    // (otherwise the page glide treats a button like a row and cuts the title and description off).
    var heroSize by remember { mutableStateOf(androidx.compose.ui.geometry.Size.Zero) }
    val showWhole = remember {
        object : androidx.compose.foundation.relocation.BringIntoViewResponder {
            override fun calculateRectForParent(localRect: androidx.compose.ui.geometry.Rect) =
                if (heroSize == androidx.compose.ui.geometry.Size.Zero) localRect
                else androidx.compose.ui.geometry.Rect(androidx.compose.ui.geometry.Offset.Zero, heroSize)
            override suspend fun bringChildIntoView(localRect: () -> androidx.compose.ui.geometry.Rect?) {}
        }
    }
    // The banner's words never appear sliced: as soon as the page scrolls far enough to cut them, they fade away,
    // and fade back when the page returns to the top. The picture behind stays.
    var cut by remember { mutableStateOf(false) }
    val textAlpha by androidx.compose.animation.core.animateFloatAsState(if (cut) 0f else 1f,
        androidx.compose.animation.core.tween(200), label = "heroText")
    Column(Modifier.fillMaxWidth().onSizeChanged { heroSize = androidx.compose.ui.geometry.Size(it.width.toFloat(), it.height.toFloat()) }
        .onGloballyPositioned { cut = it.positionInRoot().y < -2f }
        .graphicsLayer { alpha = textAlpha }
        .bringIntoViewResponder(showWhole)) {
    Column(Modifier.height(300.dp).padding(start = screenPad(), top = 44.dp, end = screenPad()).widthIn(max = 470.dp)) {
        Text("FEATURED", color = Color(0xFF8A8A98), fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp)
        Spacer(Modifier.height(8.dp))
        Text(item.title, color = Color.White, fontSize = 38.sp, lineHeight = 40.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val bits = listOfNotNull(item.year, if (item.kind == live.tufan.app.model.Kind.SERIES) "Series" else "Movie", item.subtitle)
            Text(bits.joinToString("  •  "), color = Color(0xFFD0D0DA), fontSize = 13.sp)
            item.quality?.let { q ->
                Text(q, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.background(Color.White.copy(alpha = 0.14f), RoundedCornerShape(6.dp)).padding(horizontal = 7.dp, vertical = 2.dp))
            }
        }
        // fixed height for the plot, so the buttons never jump when it arrives
        Box(Modifier.padding(top = 10.dp).height(40.dp)) {
            if (plot != null) Text(plot!!, color = Color(0xFFB9B9C6), fontSize = 13.sp, lineHeight = 19.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PillButton("Play", onClick = { Nav.open(ctx, item) }, icon = Icons.Filled.PlayArrow, primary = true, modifier = Modifier.tvEntry(Store.history.isEmpty()))
            PillButton("More info", onClick = { Nav.open(ctx, item) }, icon = Icons.Filled.Info)
            PillButton("Refresh", onClick = { Feeds.clear() }, icon = Icons.Filled.Refresh)
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            items.indices.forEach { i ->
                Box(Modifier.width(if (i == index % items.size) 18.dp else 6.dp).height(4.dp)
                    .background(if (i == index % items.size) Color.White else Color.White.copy(alpha = 0.3f), RoundedCornerShape(2.dp)))
            }
        }
    }
    }
}

@Composable
private fun Hero(items: List<MediaItem>, loading: Boolean = false) {
    val ctx = LocalContext.current
    val tv = LocalIsTv.current
    if (items.isEmpty() && loading) {
        Box(Modifier.fillMaxWidth().height(if (tv) 330.dp else 240.dp).background(Brush.verticalGradient(listOf(Tc.surface, Tc.bg))))
        return
    }
    if (items.isEmpty()) {
        Spacer(Modifier.height(if (tv) 24.dp else 8.dp)); return
    }
    var index by remember { mutableStateOf(0) }
    LaunchedEffect(items) {
        while (true) { delay(8000); index = (index + 1) % items.size }
    }
    val item = items[index % items.size]
    Box(Modifier.fillMaxWidth().height(if (tv) 330.dp else 240.dp)) {
        Crossfade(item, label = "hero") { it2 ->
            Poster(it2, Modifier.fillMaxSize(), wantBackdrop = true)
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Tc.bg.copy(alpha = 0.6f), Tc.bg), startY = 80f)))
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Tc.bg.copy(alpha = 0.92f), Color.Transparent), endX = 1100f)))
        Column(
            Modifier.align(Alignment.BottomStart).padding(start = screenPad(), bottom = 18.dp, end = screenPad()).widthIn(max = 560.dp)
        ) {
            Text("FEATURED", color = Tc.accent, style = MaterialTheme.typography.labelSmall)
            Spacer(Modifier.height(4.dp))
            Text(item.title, style = if (tv) MaterialTheme.typography.displaySmall else MaterialTheme.typography.headlineMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val meta = listOfNotNull(item.year, item.quality, if (item.kind == live.tufan.app.model.Kind.SERIES) "Series" else "Movie").joinToString("  ·  ")
            Text(meta, color = Tc.muted, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton("Watch", onClick = { Nav.open(ctx, item) }, icon = Icons.Filled.PlayArrow, primary = true, modifier = Modifier.tvEntry(Store.history.isEmpty()))
                PillButton("More info", onClick = { Nav.open(ctx, item) }, icon = Icons.Filled.Info)
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                items.indices.forEach { i ->
                    Box(Modifier.width(if (i == index % items.size) 18.dp else 6.dp).height(4.dp)
                        .background(if (i == index % items.size) Color.White else Color.White.copy(alpha = 0.3f), RoundedCornerShape(2.dp)))
                }
            }
        }
    }
}


/** Series you watch (Continue watching and My List), with when their next episode comes out (TMDB). */
@Composable
private fun YourShowsRow() {
    val ctx = LocalContext.current
    val tv = live.tufan.app.ui.theme.LocalIsTv.current
    val shows = (Store.history.map { it.item } + Store.favorites)
        .filter { it.kind == live.tufan.app.model.Kind.SERIES }.distinctBy { live.tufan.app.util.Names.mergeKey(it.title, null) }.take(10)
    val schedules = remember { androidx.compose.runtime.mutableStateMapOf<String, live.tufan.app.data.Meta.Schedule>() }
    LaunchedEffect(shows.map { it.key }) {
        delay(1500) // after the rows above have loaded
        shows.forEach { s ->
            if (s.key !in schedules) runCatching { live.tufan.app.data.Meta.schedule(s.title, s.year) }.getOrNull()?.let { schedules[s.key] = it }
        }
    }
    val known = shows.filter { it.key in schedules }
    if (known.isEmpty()) return
    Column(Modifier.padding(vertical = 8.dp)) {
        live.tufan.app.ui.components.SectionTitle("Your shows", note = "When the next episode comes out")
        live.tufan.app.ui.components.TvRow(
            firstKey = "yourshows", id = "yourshows",
            contentPadding = PaddingValues(horizontal = screenPad(), vertical = if (tv) 14.dp else 8.dp),
            spacing = if (tv) 18.dp else 14.dp,
        ) {
            items(known, key = { it.key }) { show ->
                val h = Store.history.firstOrNull { it.item.key == show.key }
                ShowCard(show, h, schedules[show.key]!!) { if (h != null) Nav.resume(ctx, h) else Nav.open(ctx, show) }
            }
        }
    }
}

@Composable
private fun ShowCard(show: MediaItem, h: live.tufan.app.data.HistoryEntry?, s: live.tufan.app.data.Meta.Schedule, onClick: () -> Unit) {
    val tv = live.tufan.app.ui.theme.LocalIsTv.current
    val fresh = Store.newEpisode[show.key] == true
    val w = if (tv) 250.dp else 220.dp
    val line = when {
        fresh -> "A new episode is on the servers"
        h?.caughtUp == true -> "You're up to date"
        h?.episodeLabel != null -> (if (h.duration == 0L) "Next: " else "Watching: ") + h.episodeLabel
        else -> "In My List"
    }
    val whenText = when {
        fresh && s.lastDate != null -> "Came out " + dayText(s.lastDate, past = true)
        s.nextDate != null -> "Airs " + dayText(s.nextDate, past = false) + (if (s.nextSeason != null && s.nextEpisode != null) " · S${s.nextSeason} · E${s.nextEpisode}" else "")
        s.ended -> "Series finished"
        else -> "No date announced yet"
    }
    Column(Modifier.width(w)) {
        live.tufan.app.ui.components.FocusCard(onClick, Modifier.fillMaxWidth().aspectRatio(16f / 9f), focusKey = "show/" + show.key) { _ ->
            Box(Modifier.fillMaxSize()) {
                Poster(show, Modifier.fillMaxSize(), wantBackdrop = true)
                if (fresh) Text(
                    "NEW EPISODE", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).background(Tc.accent, RoundedCornerShape(5.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(show.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(line, style = MaterialTheme.typography.bodySmall, color = if (fresh) Tc.accent else Tc.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(whenText, style = MaterialTheme.typography.bodySmall, color = Color(0xFFC9C9D3), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** "today", "tomorrow", "Friday", "Friday, 3 Jan" (or "yesterday", "Tuesday" for the past). */
private fun dayText(iso: String, past: Boolean): String {
    val d = runCatching { java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).parse(iso) }.getOrNull() ?: return iso
    val today = java.util.Calendar.getInstance().apply { set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0) }
    val days = kotlin.math.round((d.time - today.timeInMillis) / 86_400_000.0).toInt()
    val weekday = java.text.SimpleDateFormat("EEEE", java.util.Locale.getDefault()).format(d)
    val full = java.text.SimpleDateFormat("EEEE, d MMM", java.util.Locale.getDefault()).format(d)
    return when {
        days == 0 -> "today"
        days == 1 -> "tomorrow"
        days == -1 -> "yesterday"
        !past && days in 2..6 -> weekday
        past && days in -6..-2 -> weekday
        else -> full
    }
}
