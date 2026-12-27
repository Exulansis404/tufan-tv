package live.tufan.app.ui.screens

import androidx.compose.ui.unit.sp
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import live.tufan.app.BuildConfig
import live.tufan.app.data.Catalog
import live.tufan.app.data.Store
import live.tufan.app.model.Kind
import live.tufan.app.model.MediaItem
import live.tufan.app.data.Meta
import live.tufan.app.ui.Nav
import live.tufan.app.ui.PhoneTopBar
import live.tufan.app.ui.components.ChannelCard
import live.tufan.app.ui.components.Chip
import live.tufan.app.ui.components.ContinueCard
import live.tufan.app.ui.components.ItemRow
import live.tufan.app.ui.components.Loading
import live.tufan.app.ui.components.Message
import live.tufan.app.ui.components.PillButton
import live.tufan.app.ui.components.SectionTitle
import live.tufan.app.ui.components.screenPad
import live.tufan.app.ui.theme.LocalIsTv
import live.tufan.app.ui.theme.Tc

// ---------------------------------------------------------------- Search

private var lastQuery = ""
private var lastResult: Catalog.SearchResult? = null
private var handledSearchFocus = 0
private var handledVoice = 0

@Composable
fun SearchScreen() {
    val ctx = LocalContext.current
    val tv = LocalIsTv.current
    val scope = rememberCoroutineScope()
    val kb = LocalSoftwareKeyboardController.current
    var query by rememberSaveable { mutableStateOf(lastQuery) }
    var result by remember { mutableStateOf(lastResult) }
    var actor by remember { mutableStateOf<Pair<String, List<MediaItem>>?>(null) }
    var loading by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    val focus = remember { FocusRequester() }

    fun run(q: String, debounce: Boolean) {
        job?.cancel()
        actor = null
        if (q.isBlank()) { result = null; loading = false; return }
        job = scope.launch {
            if (debounce) delay(650)
            if (q.trim().length >= 4) launch { actor = runCatching { Catalog.actorSearch(q) }.getOrNull() }
            loading = true
            val r = runCatching { Catalog.search(q) }.getOrNull()
            result = r; lastResult = r; lastQuery = q
            loading = false
        }
    }
    LaunchedEffect(Unit) { if (!tv && result == null) runCatching { focus.requestFocus() } }

    // Suggestions as you type: titles the app already has first, then well-known titles from IMDb.
    var suggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    var picked by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(query) {
        val q = query.trim()
        if (q.isEmpty() || q == picked) { suggestions = emptyList(); return@LaunchedEffect }
        delay(180)
        val local = Catalog.suggest(q, 8)
        suggestions = local
        val web = Meta.suggestTitles(q)
        suggestions = (local + web).distinctBy { it.lowercase() }.filterNot { it.equals(q, true) }.take(10)
    }
    fun pick(s: String) {
        picked = s; query = s; suggestions = emptyList()
        kb?.hide()
        Store.addRecentSearch(s)
        run(s, debounce = false)
    }
    fun openResult(m: MediaItem) { Store.addRecentSearch(query); Nav.open(ctx, m) }

    // Voice search (remote / phone microphone)
    val voiceIntent = remember {
        android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, "Say a movie, series or channel")
    }
    val canVoice = remember { voiceIntent.resolveActivity(ctx.packageManager) != null }
    val voice = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { r ->
        val text = r.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!text.isNullOrBlank()) pick(text)
    }
    // Search chosen from the TV menu: straight to typing.  Remote mic button: straight to listening.
    LaunchedEffect(Nav.searchFocus.value) {
        val v = Nav.searchFocus.value
        if (tv && v > handledSearchFocus) {
            handledSearchFocus = v
            delay(150)
            runCatching { focus.requestFocus() }
            kb?.show()
        }
    }
    LaunchedEffect(Nav.voiceRequest.value) {
        val v = Nav.voiceRequest.value
        if (v > handledVoice) {
            handledVoice = v
            if (canVoice) { delay(150); runCatching { voice.launch(voiceIntent) } }
            else { delay(150); runCatching { focus.requestFocus() }; kb?.show() }
        }
    }
    val micIcon: (@Composable () -> Unit)? = if (canVoice) {
        {
            Icon(
                Icons.Filled.Mic, "Voice search", tint = Color.White,
                modifier = Modifier.clip(RoundedCornerShape(50)).clickable { runCatching { voice.launch(voiceIntent) } }.padding(8.dp),
            )
        }
    } else null

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 40.dp)) {
        item { PhoneTopBar("Search") }
        item {
            Column(Modifier.padding(horizontal = screenPad(), vertical = if (tv) 28.dp else 8.dp)) {
                if (tv) Text("Search everything", style = MaterialTheme.typography.headlineMedium)
                if (tv && canVoice) {
                    Spacer(Modifier.height(10.dp))
                    PillButton("Voice search", onClick = { runCatching { voice.launch(voiceIntent) } }, icon = Icons.Filled.Mic, primary = true)
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it; if (it != picked) picked = null; run(it, debounce = true) },
                    modifier = Modifier.fillMaxWidth().widthIn(max = 720.dp).focusRequester(focus),
                    placeholder = { Text("Movies, series, channels…", color = Tc.muted) },
                    leadingIcon = { Icon(Icons.Filled.Search, null, tint = Tc.muted) },
                    trailingIcon = micIcon,
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { kb?.hide(); picked = query; suggestions = emptyList(); Store.addRecentSearch(query); run(query, debounce = false) }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Tc.accent, unfocusedBorderColor = Tc.surface3,
                        focusedContainerColor = Tc.surface, unfocusedContainerColor = Tc.surface,
                        cursorColor = Tc.accent,
                    ),
                )
            }
        }
        if (suggestions.isNotEmpty()) item(key = "sugg") {
            Column(Modifier.padding(bottom = 6.dp)) {
                Text("Suggestions", color = Tc.muted, style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = screenPad()))
                LazyRow(
                    contentPadding = PaddingValues(horizontal = screenPad(), vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) { items(suggestions.distinct(), key = { it }) { sg -> Chip(sg, false) { pick(sg) } } }
            }
        }
        if (query.isBlank() && Store.recentSearches.isNotEmpty()) item(key = "recent") {
            Column(Modifier.padding(bottom = 6.dp)) {
                Text("Recent searches", color = Tc.muted, style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(horizontal = screenPad()))
                LazyRow(
                    contentPadding = PaddingValues(horizontal = screenPad(), vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(Store.recentSearches.toList().distinct(), key = { "r/$it" }) { rq -> Chip("🕘  $rq", false) { pick(rq) } }
                    item(key = "clear") { Chip("✕  Clear", false) { Store.clearRecentSearches() } }
                }
            }
        }
        if (loading) item { Loading() }
        val r = result
        if (r != null && !loading) {
            if (r.titles.isEmpty() && r.files.isEmpty() && r.channels.isEmpty() && actor == null) item { Message("No results for “$query”.") }
            if (r.channels.isNotEmpty()) item {
                Column {
                    SectionTitle("Channels")
                    LazyRow(contentPadding = PaddingValues(horizontal = screenPad(), vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        items(r.channels.distinctBy { it.key }, key = { it.key }) { ch -> ChannelCard(ch, { Nav.playChannel(ctx, ch, r.channels) }) }
                    }
                }
            }
            r.didYouMean?.let { alt ->
                item { Text("Showing results for “$alt”", color = Tc.muted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = screenPad(), vertical = 4.dp)) }
            }
            actor?.let { (name, list) -> item { ItemRow("Movies & shows with $name", list, onItem = { openResult(it) }) } }
            val movies = r.titles.filter { it.kind == Kind.MOVIE }
            val series = r.titles.filter { it.kind == Kind.SERIES }
            if (movies.isNotEmpty()) item { ItemRow("Movies", movies, onItem = { openResult(it) }) }
            if (series.isNotEmpty()) item { ItemRow("Series", series, onItem = { openResult(it) }) }
            if (r.files.isNotEmpty()) {
                item { SectionTitle("In the library") }
                items(r.files.distinctBy { it.key }, key = { it.key }) { f -> FileResult(f) { openResult(f) } }
            }
        }
        if (r == null && !loading && Store.recentSearches.isEmpty() && suggestions.isEmpty()) item {
            Column(Modifier.padding(horizontal = screenPad(), vertical = 12.dp)) {
                Text("Try", color = Tc.muted, style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(8.dp))
                Row(Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Avatar", "Pushpa", "Money Heist", "T Sports", "Jawan").forEach { s -> Chip(s, false) { pick(s) } }
                }
            }
        }
    }
}

@Composable
private fun FileResult(item: MediaItem, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Row(
        Modifier.padding(horizontal = screenPad(), vertical = 4.dp).fillMaxWidth().widthIn(max = 900.dp)
            .clip(RoundedCornerShape(10.dp)).background(if (focused) Color.White else Tc.surface)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (item.kind == Kind.FOLDER) Icons.Filled.Folder else Icons.Filled.PlayArrow, null, tint = if (focused) Tc.accent else Tc.muted)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(item.title, color = if (focused) Color.Black else Color.White, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = listOfNotNull(item.year, item.quality, item.subtitle, if (item.kind == Kind.FOLDER) "Folder" else "Video").joinToString(" · ")
            Text(sub, color = if (focused) Color.DarkGray else Tc.muted, style = MaterialTheme.typography.bodySmall)
        }
    }
}

// ---------------------------------------------------------------- My List

@Composable
fun MyListScreen() {
    val ctx = LocalContext.current
    val tv = LocalIsTv.current
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 40.dp)) {
        item { PhoneTopBar("My List") }
        if (tv) item { Text("My List", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(start = screenPad(), top = 28.dp)) }
        if (Store.history.isNotEmpty()) item {
            Column(Modifier.padding(vertical = 8.dp)) {
                SectionTitle(
                    "Continue watching",
                    action = if (Nav.editContinue.value) "Done" else "Edit",
                    onAction = { Nav.editContinue.value = !Nav.editContinue.value },
                )
                if (Nav.editContinue.value) Row(Modifier.padding(horizontal = screenPad()), verticalAlignment = Alignment.CenterVertically) {
                    Text("Select a title to remove it", color = Tc.muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    PillButton("Clear all", onClick = { Store.clearHistory(); Nav.editContinue.value = false }, small = true)
                }
                LazyRow(contentPadding = PaddingValues(horizontal = screenPad(), vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    items(Store.history.toList().distinctBy { it.item.key }, key = { it.item.key }) { h -> ContinueCard(h) { Nav.resume(ctx, h) } }
                }
            }
        }
        if (Store.favorites.isNotEmpty()) item {
            Column {
                SectionTitle("Saved")
                PosterGrid(Store.favorites.toList()) { Nav.open(ctx, it) }
            }
        }
        if (Store.history.isEmpty() && Store.favorites.isEmpty()) item {
            Message("Nothing here yet. Press “My List” on any title to save it, and what you watch shows up here so you can continue later.")
        }
    }
}

// ---------------------------------------------------------------- Settings

@Composable
fun SettingsScreen() {
    val tv = LocalIsTv.current
    var editingKey by remember { mutableStateOf(false) }
    // Servers: how quickly each one answers right now, measured when Settings opens (and on Check again)
    var pingRound by remember { mutableStateOf(0) }
    val pings = remember { androidx.compose.runtime.mutableStateMapOf<String, Long>() }
    val speeds = remember(pingRound) { Store.speeds() }
    LaunchedEffect(pingRound) {
        pings.clear()
        serverRows.forEach { r ->
            launch(kotlinx.coroutines.Dispatchers.IO) {
                val url = r.probe ?: Catalog.source(r.sourceId)?.probeUrl ?: return@launch
                val t0 = System.nanoTime()
                val ok = kotlinx.coroutines.withTimeoutOrNull(6000) { live.tufan.app.net.Http.reachable(url) } ?: false
                val ms = (System.nanoTime() - t0) / 1_000_000
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { pings[r.name] = if (ok) ms else -1L }
            }
        }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = screenPad(), end = screenPad(), bottom = 40.dp)) {
        item { PhoneTopBar("Settings") }
        if (tv) item { Text("Settings", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(top = 28.dp, bottom = 8.dp)) }

        item { Header("Video player") }
        item {
            Column {
                Text("Auto uses the fast built-in player and switches to the VLC engine by itself when a file needs it (DTS/AC3 audio, unusual formats).",
                    color = Tc.muted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.widthIn(max = 720.dp))
                Spacer(Modifier.height(10.dp))
                Row(Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("auto" to "Auto (recommended)", "exo" to "Built-in only", "vlc" to "VLC always").forEach { (v, label) ->
                        Chip(label, Store.engine.value == v) { Store.setEngine(v) }
                    }
                }
                Spacer(Modifier.height(16.dp))
                Text("Subtitle size", style = MaterialTheme.typography.titleMedium)
                Text("Large sizes add a dark band behind the text so it's easy to read from the sofa.",
                    color = Tc.muted, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(10.dp))
                Row(Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0 to "Normal", 1 to "Large", 2 to "Extra large").forEach { (v, label) ->
                        Chip(label, Store.subtitleSize.value == v) { Store.setSubtitleSize(v) }
                    }
                }
            }
        }

        if (tv) item {
            SettingRow(
                title = "Previews while browsing",
                sub = if (Store.previews.value) "On: rest on a poster for 2 seconds and it plays in a card, for as long as you stay on it" else "Off",
                dot = if (Store.previews.value) Tc.green else Tc.faint,
                action = if (Store.previews.value) "Turn off" else "Turn on",
            ) { Store.setPreviews(!Store.previews.value) }
        }
        if (tv && Store.previews.value) item {
            SettingRow(
                title = "Preview sound",
                sub = if (Store.previewSound.value) "On: previews play with sound, fading in gently" else "Off: previews are silent",
                dot = if (Store.previewSound.value) Tc.green else Tc.faint,
                action = if (Store.previewSound.value) "Turn off" else "Turn on",
            ) { Store.setPreviewSound(!Store.previewSound.value) }
        }
        if (tv) item {
            var fps by remember { mutableStateOf(Store.matchFrameRate) }
            SettingRow(
                title = "Match frame rate",
                sub = if (fps) "On: the TV switches to each movie's frame rate for smoother motion (the screen may go black for a second)" else "Off",
                dot = if (fps) Tc.green else Tc.faint,
                action = if (fps) "Turn off" else "Turn on",
            ) { fps = !fps; Store.matchFrameRate = fps }
        }
        if (tv) item {
            val ctx2 = androidx.compose.ui.platform.LocalContext.current
            SettingRow(
                title = "Tufan screensaver",
                sub = "Pictures of titles on your servers while the TV is idle. Pick \"Tufan\" in your TV's screensaver settings",
                dot = Tc.faint,
                action = "Open",
            ) {
                val ok = runCatching { ctx2.startActivity(android.content.Intent(android.provider.Settings.ACTION_DREAM_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
                if (!ok) runCatching { ctx2.startActivity(android.content.Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
        }
        item { Header("Live TV") }
        item {
            SettingRow(
                title = "Open the last channel when Tufan starts",
                sub = if (Store.startWithLastChannel.value) "On" else "Off",
                dot = if (Store.startWithLastChannel.value) Tc.green else Tc.faint,
                action = if (Store.startWithLastChannel.value) "Turn off" else "Turn on",
            ) { Store.setStartWithLastChannel(!Store.startWithLastChannel.value) }
        }
        if (tv) item {
            SettingRow(
                title = "Live preview in the Live TV guide",
                sub = if (Store.livePreview.value) "On: the highlighted channel plays silently after a second" else "Off",
                dot = if (Store.livePreview.value) Tc.green else Tc.faint,
                action = if (Store.livePreview.value) "Turn off" else "Turn on",
            ) { Store.setLivePreview(!Store.livePreview.value) }
        }

        item { Header("Servers") }
        item {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "How each server is doing on your connection. Speeds come from what you last watched on it. Hide a server to leave it out everywhere.",
                        color = Tc.muted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f),
                    )
                    PillButton("Check again", onClick = { Catalog.refreshStatus(reset = true); pingRound++ }, small = true)
                }
                Spacer(Modifier.height(8.dp))
            }
        }
        items(serverRows, key = { it.name }) { r ->
            val ok = Catalog.status[r.sourceId]
            val ms = pings[r.name]
            val sp = speeds[r.name]?.takeIf { System.currentTimeMillis() - it.second < 7L * 24 * 3600_000 }
            val mbs = sp?.first?.let { it / 8.0 / 1_000_000 }
            val recentSlow = sp != null && mbs!! < 1.0 && System.currentTimeMillis() - sp.second < 3600_000
            val hidden = Store.hiddenSources.contains(r.sourceId)
            val state = when {
                ok == false || ms == -1L -> "Not answering"
                ok == null && ms == null -> "Checking…"
                recentSlow || (ms != null && ms > 600) -> "Slow right now"
                else -> "Fast"
            }
            val speedText = when {
                mbs != null -> "%.1f MB/s".format(mbs)
                ms != null && ms >= 0 -> "answers in $ms ms"
                else -> null
            }
            SettingRow(
                title = r.name,
                sub = listOfNotNull(r.what, state, speedText).joinToString(" · ") + (if (state == "Slow right now") " · may buffer" else "") + if (hidden) " · hidden" else "",
                dot = when (state) { "Fast" -> Tc.green; "Slow right now" -> Color(0xFFF2C66D); "Checking…" -> Tc.faint; else -> Tc.accent },
                action = if (hidden) "Show" else "Hide",
            ) { Store.toggleSource(r.sourceId) }
        }

        item { Header("Movie information (TMDB)") }
        item {
            Column {
                Text("Posters, plots and ratings come from TMDB and IMDb. A key is already built in; press Edit to use your own.",
                    color = Tc.muted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.widthIn(max = 720.dp))
                Spacer(Modifier.height(10.dp))
                // the key is shown hidden, in a box that can't be typed into; only Edit can change it
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val k = Store.tmdbKey.value
                    val builtIn = k == live.tufan.app.BuildConfig.TMDB_KEY
                    Column(Modifier.widthIn(min = 280.dp, max = 460.dp).background(Tc.surface, RoundedCornerShape(12.dp)).padding(horizontal = 16.dp, vertical = 10.dp)) {
                        Text(if (k.isBlank()) "No key" else "•".repeat(minOf(20, (k.length - 4).coerceAtLeast(4))) + k.takeLast(4),
                            color = Color.White, fontSize = 16.sp, letterSpacing = 1.sp, maxLines = 1)
                        Text(if (k.isBlank()) "Movie information is off" else if (builtIn) "Built-in key" else "Your own key",
                            color = Tc.muted, style = MaterialTheme.typography.bodySmall)
                    }
                    Spacer(Modifier.width(12.dp))
                    PillButton("Edit", onClick = { editingKey = true }, small = true)
                }
                // the pop-up lives with the row that opened it
                if (editingKey) KeyDialog { editingKey = false }
            }
        }

        item { Header("Updates") }
        item { UpdateRow() }

        item { Header("About") }
        item {
            Column {
                Text("Tufan ${BuildConfig.VERSION_NAME} · One app for every Tufan server. Works only on your ISP's network.",
                    color = Tc.muted, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(12.dp))
            }
        }
        item {
            val ctx = androidx.compose.ui.platform.LocalContext.current
            // a focusable row, so it can be reached (and scrolled to) with the remote
            SettingRow("Developed by a user: Rashed", "Contact: rashed@musician.org", Tc.accent, "Email") {
                val mail = android.content.Intent(android.content.Intent.ACTION_SENDTO, android.net.Uri.parse("mailto:rashed@musician.org"))
                    .putExtra(android.content.Intent.EXTRA_SUBJECT, "Tufan ${BuildConfig.VERSION_NAME}")
                runCatching { ctx.startActivity(mail) }.onFailure {
                    android.widget.Toast.makeText(ctx, "Contact: rashed@musician.org", android.widget.Toast.LENGTH_LONG).show()
                }
            }
        }
    }
}

@Composable
private fun Header(t: String) {
    Text(t, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 26.dp, bottom = 8.dp))
}

@Composable
private fun SettingRow(title: String, sub: String, dot: Color, action: String, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Row(
        Modifier.padding(vertical = 3.dp).fillMaxWidth().widthIn(max = 720.dp).clip(RoundedCornerShape(10.dp))
            .background(if (focused) Color.White else Tc.surface)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(10.dp).background(dot, RoundedCornerShape(50)))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = if (focused) Color.Black else Color.White, style = MaterialTheme.typography.titleSmall)
            Text(sub, color = if (focused) Color.DarkGray else Tc.muted, style = MaterialTheme.typography.bodySmall)
        }
        Text(action, color = if (focused) Tc.accent else Tc.muted, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun UpdateRow() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var msg by remember { mutableStateOf<String?>(null) }
    Column {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        PillButton("Check for updates", onClick = {
            msg = "Checking…"
            scope.launch {
                val u = live.tufan.app.data.Updater.check(force = true)
                msg = live.tufan.app.data.Updater.lastError.value
                    ?: if (u == null) "You're on the latest version (${BuildConfig.VERSION_NAME})." else "Version ${u.versionName} is available."
            }
        }, small = true)
        live.tufan.app.data.Updater.available.value?.let { u ->
            PillButton("Install ${u.versionName}", onClick = { scope.launch { live.tufan.app.data.Updater.downloadAndInstall(ctx, u) } }, primary = true, small = true)
        }
    }
    (live.tufan.app.data.Updater.status.value ?: msg)?.let { Text(it, color = Tc.muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp)) }
    live.tufan.app.data.Updater.progress.value?.let { p ->
        androidx.compose.material3.LinearProgressIndicator(progress = { p }, color = Tc.accent, trackColor = Tc.surface3, modifier = Modifier.padding(top = 8.dp).widthIn(max = 420.dp).fillMaxWidth())
    }}
}


/** A server as people know it. The file library is two machines (SAM FTP and Tufan FTP), each checked on its own. */
private class ServerRow(val name: String, val what: String, val sourceId: String, val probe: String? = null)

private val serverRows = listOf(
    ServerRow("Circle FTP", "Movies & series", "circle"),
    ServerRow("Movie Mazic", "Movies & Live TV", "mazic"),
    ServerRow("MovieHaat", "Movies", "haat"),
    ServerRow("Discovery FTP", "Movies & series", "dflix"),
    ServerRow("FTP BD", "Movies & series", "ftpbd"),
    ServerRow("Relax Time", "Movies & series", "relax"),
    ServerRow("SAM FTP", "File library", "files", "http://172.16.50.7/"),
    ServerRow("Tufan FTP", "File library", "files", "http://10.247.249.2/"),
    ServerRow("Live TV · A", "Live channels", "live1"),
    ServerRow("Live TV · B", "Live channels", "live2"),
    ServerRow("Live TV · C", "Live channels", "live4"),
    ServerRow("Live TV · D", "Live channels", "live6"),
)


/** Paste a new TMDB key: it's checked with TMDB before it's saved. */
@Composable
private fun KeyDialog(onClose: () -> Unit) {
    var text by remember { mutableStateOf("") }
    var note by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(150); runCatching { focus.requestFocus() } }
    fun save(k: String) {
        val v = k.trim()
        if (v.isBlank()) { note = "Paste a key first"; return }
        checking = true; note = "Checking the key with TMDB…"
        scope.launch {
            val ok = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { live.tufan.app.net.Http.json("https://api.themoviedb.org/3/configuration?api_key=" + live.tufan.app.net.Urls.encode(v)).has("images") }.getOrDefault(false)
            }
            checking = false
            if (ok) { Store.setTmdbKey(v); onClose() } else note = "TMDB didn't accept this key. Check it and try again."
        }
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        Column(Modifier.widthIn(max = 520.dp).fillMaxWidth().background(Tc.surface, RoundedCornerShape(18.dp)).padding(24.dp)) {
            Text("TMDB key", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(6.dp))
            Text("Paste your key and press Save. It's checked before it's used.", color = Tc.muted, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(14.dp))
            OutlinedTextField(
                value = text, onValueChange = { text = it; note = null }, singleLine = true,
                placeholder = { Text("Paste the key here", color = Tc.muted) },
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
                shape = RoundedCornerShape(12.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { save(text) }),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Tc.accent, unfocusedBorderColor = Tc.surface3, cursorColor = Tc.accent),
            )
            note?.let { Spacer(Modifier.height(8.dp)); Text(it, color = if (checking) Tc.muted else Tc.accent, style = MaterialTheme.typography.bodySmall) }
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton(if (checking) "Checking…" else "Save", onClick = { if (!checking) save(text) }, primary = true)
                PillButton("Cancel", onClick = onClose)
                if (Store.tmdbKey.value != live.tufan.app.BuildConfig.TMDB_KEY && live.tufan.app.BuildConfig.TMDB_KEY.isNotBlank())
                    PillButton("Use built-in key", onClick = { Store.setTmdbKey(live.tufan.app.BuildConfig.TMDB_KEY); onClose() })
            }
        }
    }
}
