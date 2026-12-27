package live.tufan.app.ui

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.graphics.Brush
import kotlinx.coroutines.launch
import live.tufan.app.data.Catalog
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import live.tufan.app.R
import live.tufan.app.ui.screens.DetailScreen
import live.tufan.app.ui.screens.FolderScreen
import live.tufan.app.ui.screens.GridScreen
import live.tufan.app.ui.screens.HomeScreen
import live.tufan.app.ui.screens.LibraryScreen
import live.tufan.app.ui.screens.LiveScreen
import live.tufan.app.ui.screens.MyListScreen
import live.tufan.app.ui.screens.SearchScreen
import live.tufan.app.ui.screens.SectionScreen
import live.tufan.app.ui.screens.SettingsScreen
import live.tufan.app.ui.theme.LocalIsTv
import live.tufan.app.ui.components.tvEntry
import live.tufan.app.ui.components.trackedFocus
import live.tufan.app.ui.theme.Tc
import live.tufan.app.ui.theme.TufanTheme

class MainActivity : ComponentActivity() {
    override fun onDestroy() {
        live.tufan.app.ui.components.PreviewPlayer.release()
        super.onDestroy()
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleResume(intent)
    }

    /** The "resume" extra (from the TV home screen): play that title from where it was left. */
    private fun handleResume(i: android.content.Intent?) {
        val key = i?.getStringExtra("resume") ?: return
        i.removeExtra("resume")
        val h = live.tufan.app.data.Store.history.firstOrNull { it.item.key == key }
        if (h != null) Nav.resume(this, h)
        else live.tufan.app.data.Store.watchLogList().firstOrNull { it.item.key == key }?.let { Nav.open(this, it.item) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val tv = intent?.getBooleanExtra("forceTv", false) == true || isTv(this)
        intent?.getStringExtra("tab")?.let { t -> Tab.entries.firstOrNull { it.name == t }?.let { Nav.selectTab(it) } }
        if (intent?.getBooleanExtra("selftest", false) == true) {
            Thread { live.tufan.app.util.Diag.selfTest() }.start()
        }
        if (intent?.getBooleanExtra("demoChannels", false) == true || intent?.getBooleanExtra("demo", false) == true) Startup.demo = true
        if (intent?.getBooleanExtra("demoChannels", false) == true) {
            // test-only: fill Live TV with the bundled logos so tiles can be checked without the ISP servers
            val keys = runCatching { assets.list("logos")?.map { it.removeSuffix(".png") } }.getOrNull().orEmpty()
            live.tufan.app.ui.screens.Feeds.channels = keys.mapIndexed { i, k ->
                live.tufan.app.data.Channel(k.replaceFirstChar { it.uppercase() }, null,
                    live.tufan.app.sources.ChannelGroups.order[i % 6], emptyList())
            }.map { c -> c.copy(name = c.name) }
        }
        if (intent?.getBooleanExtra("demoHistory", false) == true) {
            // test-only: a few titles in Continue watching, to test removing them with the remote
            Startup.demo = true
            live.tufan.app.data.Store.clearHistory()
            listOf("Alpha", "Bravo", "Charlie", "Delta").reversed().forEach { n ->
                live.tufan.app.data.Store.saveProgress(
                    live.tufan.app.model.MediaItem("demo", n, "Demo $n", live.tufan.app.model.Kind.MOVIE), 600_000, 3_600_000, null, null,
                )
            }
        }
        val crash = live.tufan.app.util.Diag.takeCrash()
        // Opened from Continue watching on the Google TV home screen: resume that title
        if (savedInstanceState == null) handleResume(intent)
        WhatsNew.check(this)
        // Optionally jump straight back into the last live channel on TV.
        if (savedInstanceState == null && intent?.getStringExtra("tab") == null && intent?.getStringExtra("resume") == null && tv &&
            live.tufan.app.data.Store.startWithLastChannel.value && crash == null
        ) {
            val last = live.tufan.app.data.Store.lastChannel
            if (last != null) Catalog.scope.launch {
                val all = runCatching { Catalog.channels() }.getOrDefault(emptyList())
                val ch = all.firstOrNull { it.key == last }
                if (ch != null) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                    Nav.selectTab(Tab.Live)
                    Nav.playChannel(this@MainActivity, ch, all)
                }
            }
        }
        setContent {
            TufanTheme {
                CompositionLocalProvider(LocalIsTv provides tv) {
                    Root()
                    if (crash != null) CrashReport(crash)
                }
            }
        }
    }

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        val k = event.keyCode
        if (k == android.view.KeyEvent.KEYCODE_SEARCH || k == android.view.KeyEvent.KEYCODE_VOICE_ASSIST) {
            if (event.action == android.view.KeyEvent.ACTION_UP) { Nav.selectTab(Tab.Search); Nav.voiceRequest.value++ }
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    companion object {
        fun isTv(ctx: Context): Boolean {
            val ui = ctx.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
            return ui?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
                ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) ||
                !ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
        }
    }
}

private fun tabIcon(t: Tab): ImageVector = when (t) {
    Tab.Search -> Icons.Filled.Search
    Tab.Home -> Icons.Filled.Home
    Tab.Movies -> Icons.Filled.Movie
    Tab.Series -> Icons.Filled.Tv
    Tab.Live -> Icons.Filled.LiveTv
    Tab.Library -> Icons.Filled.Storage
    Tab.MyList -> Icons.Filled.Bookmark
    Tab.Settings -> Icons.Filled.Settings
}

/** Start-up state: the splash stays until the first content arrives (or the servers turn out to be offline). */
object Startup {
    val contentReady = mutableStateOf(false)
    /** The startup screen has faded out (the What's new screen waits for this). */
    val splashGone = mutableStateOf(false)
    val startedAt = android.os.SystemClock.uptimeMillis()
    /** test-only: skip the off-network notice so layouts can be checked on an emulator */
    var demo = false
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private val PivotSpec = object : androidx.compose.foundation.gestures.BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        // keep the focused item about 12% in from the leading edge; never cut off a large item
        val pivot = containerSize * 0.12f
        val target = if (size > containerSize - pivot) 0f else pivot
        return offset - target
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun Root() {
    val tv = LocalIsTv.current
    val tab by Nav.tab
    val holder = rememberSaveableStateHolder()
    val ctx = LocalContext.current
    val lastBack = remember { longArrayOf(0L) }
    BackHandler(enabled = Nav.menu.value == null) {
        when {
            Nav.pop() -> {}
            tab != Tab.Home -> Nav.selectTab(Tab.Home)
            android.os.SystemClock.uptimeMillis() - lastBack[0] < 2200 -> (ctx as? android.app.Activity)?.finish()
            else -> {
                lastBack[0] = android.os.SystemClock.uptimeMillis()
                android.widget.Toast.makeText(ctx, "Press Back again to exit", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }
    val screen = Nav.screenKey()
    // Put focus on the right tile when a screen opens from the content (TV).
    androidx.compose.runtime.LaunchedEffect(screen) {
        if (!tv || !FocusMemory.wantContent) { FocusMemory.restoring.value = false; return@LaunchedEffect }
        FocusMemory.wantContent = false
        try { placeFocus(screen) } finally { FocusMemory.restoring.value = false }
    }
    val lastMove = remember { longArrayOf(0L) }
    val rootFocus = remember { booleanArrayOf(false) }
    val focusScope = androidx.compose.runtime.rememberCoroutineScope()
    Box(
        Modifier.fillMaxSize().background(Tc.bg)
            .onFocusChanged { st ->
                rootFocus[0] = st.hasFocus
                // Safety net (TV): if the focused tile disappears (a list reloads under it), Android would
                // otherwise drop focus and the next key press lands in the side menu. Put it back in the page.
                if (tv && !st.hasFocus) focusScope.launch {
                    kotlinx.coroutines.delay(120)
                    if (rootFocus[0] || Nav.menu.value != null) return@launch
                    val s2 = Nav.screenKey()
                    val t = FocusMemory.usable(FocusMemory.current) ?: FocusMemory.target(s2)
                    if (t != null) runCatching { t.requestFocus() }
                }
            }
            // When a highlighted element disappears (a pop-up closes, a card is removed, a list reloads), Android
            // asks for a new highlight. Without this the top-left element wins, which is the side menu's Home.
            .focusProperties {
                enter = {
                    if (!tv) androidx.compose.ui.focus.FocusRequester.Default
                    else FocusMemory.usable(FocusMemory.current) ?: FocusMemory.target(Nav.screenKey()) ?: androidx.compose.ui.focus.FocusRequester.Default
                }
            }
            .focusGroup()
            .onPreviewKeyEvent { ev ->
                // Holding a direction on the remote fires ~20 repeats a second; pace them so lists
                // glide at a steady speed instead of stuttering through half-finished animations.
                if (!tv || ev.nativeKeyEvent.action != android.view.KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                val n = ev.nativeKeyEvent
                val dir = n.keyCode == android.view.KeyEvent.KEYCODE_DPAD_LEFT || n.keyCode == android.view.KeyEvent.KEYCODE_DPAD_RIGHT ||
                    n.keyCode == android.view.KeyEvent.KEYCODE_DPAD_UP || n.keyCode == android.view.KeyEvent.KEYCODE_DPAD_DOWN
                if (!dir) return@onPreviewKeyEvent false
                val now = android.os.SystemClock.uptimeMillis()
                if (n.repeatCount > 0 && now - lastMove[0] < 100) return@onPreviewKeyEvent true
                lastMove[0] = now
                false
            }
    ) {
        if (tv) {
            CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides live.tufan.app.ui.components.PageGlide) {
                Box(
                    Modifier.fillMaxSize().padding(start = RailCollapsed)
                        .focusProperties {
                            enter = { FocusMemory.usable(FocusMemory.current) ?: FocusMemory.target(screen) ?: androidx.compose.ui.focus.FocusRequester.Default }
                        }
                        .focusGroup()
                        .onFocusChanged { FocusMemory.contentHasFocus = it.hasFocus }
                ) { Content(tab, holder, screen) }
            }
            TvRail(tab)
        } else {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxWidth().statusBarsPadding()) { Content(tab, holder, screen) }
                PhoneBar(tab)
            }
        }
        StartupSplash()
        WhatsNewOverlay(Startup.splashGone.value)
        UpdateDialog()
        // Netflix-style preview card over the highlighted poster (not on title pages: they have their own)
        if (Nav.stack.lastOrNull() !is Dest.Detail && Nav.menu.value == null && FocusMemory.contentHasFocus) live.tufan.app.ui.components.CardPreviewOverlay()
        ActionMenu()
    }
}

/** Puts focus on the remembered tile of [screen] (or its first element), waiting for it to load. */
private suspend fun placeFocus(screen: String) {

    val hasMemory = FocusMemory.last[screen] != null
    var settled = 0
    for (i in 0 until 250) {
        kotlinx.coroutines.delay(if (i == 0) 16 else 100)
        val remembered = FocusMemory.usable(FocusMemory.last[screen]?.let { FocusMemory.live["$screen|$it"] })
        val t = remembered ?: if (!hasMemory || i > 8) FocusMemory.usable(FocusMemory.entry) else null
        if (t != null) {
            val r = runCatching { t.requestFocus() }
            // a request can be dropped if the target isn't laid out yet: check it really landed
            kotlinx.coroutines.delay(80)
            if (i % 10 == 0 || FocusMemory.contentHasFocus) android.util.Log.d("TufanFocus", "try $i on $screen entry=${t === FocusMemory.entry} ok=${r.isSuccess} ${r.exceptionOrNull()?.message ?: ""} landed=${FocusMemory.contentHasFocus}")
            if (FocusMemory.contentHasFocus) return
        }
        // once content is in (or the servers turned out to be offline), give the screen a few seconds, then use the menu
        if (Startup.contentReady.value || Catalog.allOffline) settled++
        if (settled > 40) break
    }
    android.util.Log.d("TufanFocus", "fallback to menu on $screen")
    FocusMemory.usable(FocusMemory.rail)?.let { r -> runCatching { r.requestFocus() } }
}

private val RailCollapsed = 76.dp

@Composable
private fun Content(tab: Tab, holder: androidx.compose.runtime.saveable.SaveableStateHolder, screen: String) {
    CompositionLocalProvider(LocalScreenKey provides screen) {
        val top = Nav.stack.lastOrNull()
        if (top != null) {
            holder.SaveableStateProvider(top.toString()) {
                when (top) {
                    is Dest.Detail -> DetailScreen(top.item)
                    is Dest.Grid -> GridScreen(top.feedKey)
                    is Dest.Folder -> FolderScreen(top.url, top.title)
                    is Dest.ShelfDest -> FolderScreen(null, top.shelf.title, shelf = top.shelf)
                    is Dest.History -> live.tufan.app.ui.screens.HistoryScreen()
                    is Dest.Genre -> live.tufan.app.ui.screens.GenreScreen(top.name, top.series)
                }
            }
            return@CompositionLocalProvider
        }
        holder.SaveableStateProvider(tab.name) {
            when (tab) {
                Tab.Home -> HomeScreen()
                Tab.Movies -> SectionScreen(series = false)
                Tab.Series -> SectionScreen(series = true)
                Tab.Live -> LiveScreen()
                Tab.Library -> LibraryScreen()
                Tab.Search -> if (LocalIsTv.current) live.tufan.app.ui.screens.TvSearchScreen() else SearchScreen()
                Tab.MyList -> MyListScreen()
                Tab.Settings -> SettingsScreen()
            }
        }
    }
}

/** Side menu on TV. It slides open *over* the content (the content never moves). */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun TvRail(selected: Tab) {
    var railFocused by remember { mutableStateOf(false) }
    val expanded = railFocused && !FocusMemory.restoring.value
    val width by animateDpAsState(if (expanded) 236.dp else RailCollapsed, androidx.compose.animation.core.tween(200, easing = androidx.compose.animation.core.FastOutSlowInEasing), label = "rail")
    val scrim by androidx.compose.animation.core.animateFloatAsState(if (expanded) 1f else 0f, androidx.compose.animation.core.tween(200), label = "scrim")
    val liveOn = !live.tufan.app.ui.screens.Feeds.channels.isNullOrEmpty()
    Box(if (scrim > 0f) Modifier.fillMaxSize() else Modifier.fillMaxHeight()) {
        // the page dims behind the open menu; it never moves
        if (scrim > 0f) Box(Modifier.fillMaxSize().background(Color(0xFF050508).copy(alpha = 0.62f * scrim)))
        Column(
            Modifier.width(width).fillMaxHeight()
                .background(if (expanded) Color(0xFF0F0F15) else Color(0xFF0C0C11))
                .onFocusChanged { railFocused = it.hasFocus }
                .focusProperties { enter = { FocusMemory.usable(FocusMemory.rail) ?: androidx.compose.ui.focus.FocusRequester.Default } }
                .focusGroup()
                .padding(top = 24.dp, bottom = 20.dp, start = 12.dp, end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Box(Modifier.height(48.dp).fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                Image(
                    painterResource(if (expanded) R.drawable.logo_full else R.drawable.logo_mark), "Tufan",
                    modifier = Modifier.height(if (expanded) 36.dp else 30.dp).padding(start = 8.dp),
                )
            }
            Spacer(Modifier.height(14.dp))
            Tab.entries.forEach { t ->
                RailItem(t, t == selected, expanded, live = t == Tab.Live && liveOn)
                if (t == Tab.Library) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun RailItem(t: Tab, selected: Boolean, expanded: Boolean, live: Boolean) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val fg = when { focused -> Color(0xFF0B0B10); selected -> Color.White; else -> Color(0xFF7A7A88) }
    val lift = androidx.compose.animation.core.animateFloatAsState(if (focused) 1.04f else 1f, androidx.compose.animation.core.tween(150), label = "lift")
    Box(Modifier.fillMaxWidth()) {
        // the page you're on: a small red bar at the edge
        if (selected) Box(Modifier.align(Alignment.CenterStart).offset(x = (-12).dp).width(4.dp).height(20.dp).background(Tc.accent, RoundedCornerShape(2.dp)))
        Row(
            Modifier.fillMaxWidth().height(44.dp)
                .graphicsLayer { scaleX = lift.value; scaleY = lift.value }
                .clip(RoundedCornerShape(13.dp)).background(if (focused) Color.White else Color.Transparent)
                .then(if (selected) Modifier.trackedFocus(FocusMemory.rail) else Modifier)
                .onFocusChanged { if (it.isFocused && Startup.demo) android.util.Log.d("TufanFocus", "side menu got focus: ${t.name}", Throwable("how")) }
                .clickable(interactionSource = interaction, indication = null) {
                    Nav.selectTab(t)
                    if (t == Tab.Search) Nav.searchFocus.value++
                }
                .padding(horizontal = 15.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box {
                Icon(tabIcon(t), t.label, tint = fg, modifier = Modifier.size(22.dp))
                if (live && !expanded) Box(Modifier.align(Alignment.TopEnd).offset(x = 3.dp, y = (-2).dp).size(7.dp).background(Tc.accent, CircleShape))
            }
            if (expanded) {
                Text(t.label, color = fg, fontSize = 15.sp, fontWeight = if (focused || selected) FontWeight.Bold else FontWeight.Medium,
                    modifier = Modifier.padding(start = 16.dp), maxLines = 1)
                if (live) {
                    Spacer(Modifier.weight(1f))
                    Text("LIVE", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp,
                        modifier = Modifier.background(Tc.accent, RoundedCornerShape(5.dp)).padding(horizontal = 6.dp, vertical = 2.dp))
                }
            }
        }
    }
}

/** Logo + progress while the servers are contacted, so the app never looks frozen. */
@Composable
private fun StartupSplash() {
    var visible by remember { mutableStateOf(!Startup.contentReady.value) }
    val ready = Startup.contentReady.value
    val checked = Catalog.checkedCount
    val online = Catalog.onlineCount
    val total = Catalog.serverCount
    androidx.compose.runtime.LaunchedEffect(Unit) {
        // never hold the user for more than ~12 s
        kotlinx.coroutines.delay(12_000); visible = false
    }
    val tabNow = Nav.tab.value
    val offline = Catalog.allOffline
    androidx.compose.runtime.LaunchedEffect(ready, checked, online, tabNow, offline) {
        val contentTab = tabNow in setOf(Tab.Home, Tab.Movies, Tab.Series, Tab.Live) && Nav.stack.isEmpty()
        if (ready || Catalog.allOffline || Startup.demo || (checked == total && !contentTab)) {
            kotlinx.coroutines.delay(if (ready) 250 else 0); visible = false
            kotlinx.coroutines.delay(400); Startup.splashGone.value = true
        }
    }
    androidx.compose.animation.AnimatedVisibility(
        visible, enter = androidx.compose.animation.fadeIn(), exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(350)),
    ) {
        Box(
            Modifier.fillMaxSize().background(Tc.bg)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
            contentAlignment = Alignment.Center,
        ) {
            val festive = remember { isNewYearSeason() }
            if (festive) NewYearSparkles()
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.widthIn(max = 360.dp).padding(24.dp)) {
                Image(painterResource(R.drawable.logo_full), "Tufan", modifier = Modifier.height(64.dp))
                if (festive) {
                    Spacer(Modifier.height(22.dp))
                    Text("Happy New Year ${newYearNumber()}", color = NewYearGold, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
                    Spacer(Modifier.height(6.dp))
                    Text("Thanks for watching with Tufan", color = Tc.muted, style = MaterialTheme.typography.bodyMedium)
                }
                Spacer(Modifier.height(28.dp))
                val progress = if (checked < total) checked.toFloat() / total * 0.6f else 0.6f + 0.4f * (if (ready) 1f else 0.5f)
                val anim by androidx.compose.animation.core.animateFloatAsState(progress, label = "p")
                androidx.compose.material3.LinearProgressIndicator(
                    progress = { anim }, color = Tc.accent, trackColor = Color.White.copy(alpha = 0.12f),
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    if (checked < total) "Connecting to servers…  $checked of $total" else "Loading titles from $online servers…",
                    color = Tc.muted, style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

/** Shown on content screens when none of the servers answer (not on the ISP network). */
@Composable
fun OfflineNotice() {
    if (!Catalog.allOffline || Startup.demo) return
    var busy by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(Catalog.checkedCount) { if (Catalog.checkedCount == Catalog.serverCount) busy = false }
    Column(
        Modifier.padding(horizontal = live.tufan.app.ui.components.screenPad(), vertical = 16.dp).fillMaxWidth()
            .background(Tc.surface, RoundedCornerShape(16.dp)).padding(22.dp)
    ) {
        Text("Can't reach the Tufan servers", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(6.dp))
        Text(
            "Tufan only works on your internet provider's network. Check that this device is connected to your home Wi-Fi " +
                "or cable (not mobile data or a VPN), then try again.",
            color = Tc.muted, style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(14.dp))
        live.tufan.app.ui.components.PillButton(
            if (busy) "Checking…" else "Try again",
            onClick = { busy = true; live.tufan.app.ui.screens.Feeds.clear() },
            icon = Icons.Filled.Refresh, primary = true,
            modifier = Modifier.tvEntry(),
        )
    }
}

@Composable
private fun PhoneBar(selected: Tab) {
    val tabs = listOf(Tab.Home, Tab.Movies, Tab.Series, Tab.Live, Tab.Library)
    Row(
        Modifier.fillMaxWidth().background(Color(0xFF0E0E14)).navigationBarsPadding().height(62.dp),
        horizontalArrangement = Arrangement.SpaceAround, verticalAlignment = Alignment.CenterVertically,
    ) {
        tabs.forEach { t ->
            val sel = t == selected
            Column(
                Modifier.weight(1f).clickable { Nav.selectTab(t) }.padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(tabIcon(t), t.label, tint = if (sel) Tc.accent else Tc.muted, modifier = Modifier.size(24.dp))
                Text(t.label, color = if (sel) Color.White else Tc.muted, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

/** Top bar for phone screens: logo + search + my list + settings. */
@Composable
fun PhoneTopBar(title: String? = null, onRefresh: (() -> Unit)? = null) {
    if (LocalIsTv.current) return
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (title == null) Image(painterResource(R.drawable.logo_full), "Tufan", modifier = Modifier.height(30.dp))
        else Text(title, style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.weight(1f))
        if (onRefresh != null) {
            Icon(Icons.Filled.Refresh, "Refresh", tint = Color.White, modifier = Modifier.clip(RoundedCornerShape(50)).clickable { onRefresh() }.padding(10.dp).size(24.dp))
        }
        listOf(Tab.Search to Icons.Filled.Search, Tab.MyList to Icons.Filled.Bookmark, Tab.Settings to Icons.Filled.Settings).forEach { (t, ic) ->
            Icon(ic, t.label, tint = Color.White, modifier = Modifier.clip(RoundedCornerShape(50)).clickable { Nav.selectTab(t) }.padding(10.dp).size(24.dp))
        }
    }
}

@Composable
fun rememberCtx(): Context = LocalContext.current

/** Shows what went wrong the last time the app crashed, so it can be reported. */
@Composable
private fun CrashReport(text: String) {
    var open by remember { mutableStateOf(true) }
    if (!open) return
    BackHandler { open = false }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.8f)), contentAlignment = Alignment.Center) {
        Column(
            Modifier.padding(24.dp).fillMaxWidth(0.9f).background(Tc.surface, RoundedCornerShape(16.dp)).padding(20.dp)
        ) {
            Text("Tufan closed unexpectedly last time", style = MaterialTheme.typography.titleLarge)
            Text("Please take a photo of this and send it so it can be fixed.", color = Tc.muted, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(10.dp))
            androidx.compose.foundation.lazy.LazyColumn(Modifier.height(260.dp).fillMaxWidth().background(Color.Black, RoundedCornerShape(8.dp)).padding(10.dp)) {
                item { Text(text.lines().take(40).joinToString("\n"), color = Color(0xFFFFB4B4), style = MaterialTheme.typography.bodySmall) }
            }
            Spacer(Modifier.height(12.dp))
            live.tufan.app.ui.components.PillButton("Close", onClick = { open = false }, primary = true)
        }
    }
}

/** Pop-up list for long-press / Menu-key actions. */
@Composable
private fun ActionMenu() {
    val spec = Nav.menu.value ?: return
    BackHandler { Nav.menu.value = null }
    val first = remember(spec) { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(spec) { kotlinx.coroutines.delay(100); runCatching { first.requestFocus() } }
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.65f)).clickable { Nav.menu.value = null },
        contentAlignment = Alignment.Center,
    ) {
        // The OK press that opened this menu may still be held: ignore OK until it is pressed again.
        val armed = remember(spec) { booleanArrayOf(false) }
        Column(
            Modifier.padding(24.dp).widthIn(max = 420.dp).fillMaxWidth().background(Tc.surface, RoundedCornerShape(16.dp)).padding(vertical = 14.dp)
                .onPreviewKeyEvent { ev ->
                    val n = ev.nativeKeyEvent
                    val ok = n.keyCode == android.view.KeyEvent.KEYCODE_DPAD_CENTER || n.keyCode == android.view.KeyEvent.KEYCODE_ENTER ||
                        n.keyCode == android.view.KeyEvent.KEYCODE_NUMPAD_ENTER
                    if (!ok) return@onPreviewKeyEvent false
                    if (n.action == android.view.KeyEvent.ACTION_DOWN && n.repeatCount == 0 && !n.isLongPress) armed[0] = true
                    !armed[0]
                }
        ) {
            Text(spec.title, style = MaterialTheme.typography.titleMedium, color = Tc.muted, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp), maxLines = 1)
            (spec.options + ("Cancel" to {})).forEachIndexed { i, (label, action) ->
                val interaction = remember { MutableInteractionSource() }
                val focused by interaction.collectIsFocusedAsState()
                Text(
                    label, color = if (focused) Color.Black else Color.White, style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.then(if (i == 0) Modifier.focusRequester(first) else Modifier)
                        .padding(horizontal = 8.dp).fillMaxWidth().clip(RoundedCornerShape(10.dp))
                        .background(if (focused) Color.White else Color.Transparent)
                        .clickable(interactionSource = interaction, indication = null) { Nav.menu.value = null; action() }
                        .padding(horizontal = 14.dp, vertical = 13.dp),
                )
            }
        }
    }
}
