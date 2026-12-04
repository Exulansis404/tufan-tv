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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.focus.focusRequester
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
import live.tufan.app.ui.theme.Tc
import live.tufan.app.ui.theme.TufanTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val tv = intent?.getBooleanExtra("forceTv", false) == true || isTv(this)
        intent?.getStringExtra("tab")?.let { t -> Tab.entries.firstOrNull { it.name == t }?.let { Nav.selectTab(it) } }
        if (intent?.getBooleanExtra("selftest", false) == true) {
            Thread { live.tufan.app.util.Diag.selfTest() }.start()
        }
        if (intent?.getBooleanExtra("demoChannels", false) == true) {
            // test-only: fill Live TV with the bundled logos so tiles can be checked without the ISP servers
            val keys = runCatching { assets.list("logos")?.map { it.removeSuffix(".png") } }.getOrNull().orEmpty()
            live.tufan.app.ui.screens.Feeds.channels = keys.mapIndexed { i, k ->
                live.tufan.app.data.Channel(k.replaceFirstChar { it.uppercase() }, null,
                    live.tufan.app.sources.ChannelGroups.order[i % 6], emptyList())
            }.map { c -> c.copy(name = c.name) }
        }
        val crash = live.tufan.app.util.Diag.takeCrash()
        // Optionally jump straight back into the last live channel on TV.
        if (savedInstanceState == null && intent?.getStringExtra("tab") == null && tv &&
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
        if (event.action == android.view.KeyEvent.ACTION_UP && event.keyCode == android.view.KeyEvent.KEYCODE_SEARCH) {
            Nav.selectTab(Tab.Search); return true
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

@Composable
private fun Root() {
    val tv = LocalIsTv.current
    val tab by Nav.tab
    val holder = rememberSaveableStateHolder()
    BackHandler(enabled = Nav.stack.isNotEmpty() || tab != Tab.Home) {
        if (!Nav.pop()) Nav.selectTab(Tab.Home)
    }
    Box(Modifier.fillMaxSize().background(Tc.bg)) {
        if (tv) {
            Row(Modifier.fillMaxSize()) {
                TvRail(tab)
                Box(Modifier.weight(1f).fillMaxHeight()) { Content(tab, holder) }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxWidth().statusBarsPadding()) { Content(tab, holder) }
                PhoneBar(tab)
            }
        }
        UpdateDialog()
        ActionMenu()
    }
}

@Composable
private fun Content(tab: Tab, holder: androidx.compose.runtime.saveable.SaveableStateHolder) {
    val top = Nav.stack.lastOrNull()
    if (top != null) {
        holder.SaveableStateProvider(top.toString()) {
            when (top) {
                is Dest.Detail -> DetailScreen(top.item)
                is Dest.Grid -> GridScreen(top.feedKey)
                is Dest.Folder -> FolderScreen(top.url, top.title)
                is Dest.ShelfDest -> FolderScreen(null, top.shelf.title, shelf = top.shelf)
            }
        }
        return
    }
    holder.SaveableStateProvider(tab.name) {
        when (tab) {
            Tab.Home -> HomeScreen()
            Tab.Movies -> SectionScreen(series = false)
            Tab.Series -> SectionScreen(series = true)
            Tab.Live -> LiveScreen()
            Tab.Library -> LibraryScreen()
            Tab.Search -> SearchScreen()
            Tab.MyList -> MyListScreen()
            Tab.Settings -> SettingsScreen()
        }
    }
}

@Composable
private fun TvRail(selected: Tab) {
    var expanded by remember { mutableStateOf(false) }
    val width by animateDpAsState(if (expanded) 200.dp else 76.dp, label = "rail")
    Column(
        Modifier.width(width).fillMaxHeight()
            .background(if (expanded) Color(0xF0101016) else Color(0xFF0E0E14))
            .onFocusChanged { expanded = it.hasFocus }
            .padding(vertical = 24.dp, horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.height(56.dp).fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
            Image(
                painterResource(if (expanded) R.drawable.logo_full else R.drawable.logo_mark), "Tufan",
                modifier = Modifier.height(if (expanded) 40.dp else 34.dp).padding(start = 6.dp),
            )
        }
        Spacer(Modifier.height(16.dp))
        Tab.entries.forEach { t ->
            RailItem(t, t == selected, expanded)
            if (t == Tab.Search) Spacer(Modifier.height(10.dp))
            if (t == Tab.Library) Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun RailItem(t: Tab, selected: Boolean, expanded: Boolean) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val bg = when { focused -> Color.White; selected -> Tc.surface2; else -> Color.Transparent }
    val fg = when { focused -> Color.Black; selected -> Color.White; else -> Tc.muted }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(bg)
            .clickable(interactionSource = interaction, indication = null) { Nav.selectTab(t) }
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(tabIcon(t), t.label, tint = if (selected && !focused) Tc.accent else fg, modifier = Modifier.size(22.dp))
        AnimatedVisibility(expanded) {
            Text(t.label, color = fg, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(start = 14.dp), maxLines = 1)
        }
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
