package live.tufan.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.SpaceBar
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import live.tufan.app.data.Catalog
import live.tufan.app.data.Meta
import live.tufan.app.data.Store
import live.tufan.app.model.Kind
import live.tufan.app.model.MediaItem
import live.tufan.app.ui.Nav
import live.tufan.app.ui.components.ChannelCard
import live.tufan.app.ui.components.FocusCard
import live.tufan.app.ui.components.ItemRow
import live.tufan.app.ui.components.Loading
import live.tufan.app.ui.components.Message
import live.tufan.app.ui.components.Poster
import live.tufan.app.ui.components.SectionTitle
import live.tufan.app.ui.components.TvRow
import live.tufan.app.ui.components.tvEntry
import live.tufan.app.ui.theme.Tc

private var tvLastQuery = ""
private var tvLastResult: Catalog.SearchResult? = null
private var tvHandledFocus = 0
private var tvHandledVoice = 0

private val LETTERS = "abcdefghijklmnopqrstuvwxyz'-".map { it.toString() }
private val NUMBERS = "1234567890&.,:!?()+#@/".map { it.toString() }

/**
 * Search on TV: Tufan's own on-screen keyboard on the left, suggestions and results on the right.
 * One press right from the letters reaches the results; no system keyboard to close first.
 */
@Composable
fun TvSearchScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val kb = LocalSoftwareKeyboardController.current
    var query by rememberSaveable { mutableStateOf(tvLastQuery) }
    var result by remember { mutableStateOf(tvLastResult) }
    var actor by remember { mutableStateOf<Pair<String, List<live.tufan.app.model.MediaItem>>?>(null) }
    var loading by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    var numbers by remember { mutableStateOf(false) }
    var systemKeyboard by remember { mutableStateOf(false) }
    var suggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    var picked by remember { mutableStateOf<String?>(null) }
    val fieldFocus = remember { FocusRequester() }
    val firstKey = remember { FocusRequester() }

    fun run(q: String, debounce: Boolean) {
        job?.cancel()
        tvLastQuery = q
        actor = null
        if (q.isBlank()) { result = null; tvLastResult = null; loading = false; return }
        job = scope.launch {
            // a short pause so quick key presses become one search; the search itself runs off the main thread
            if (debounce) delay(320)
            // an actor's name: their films on the servers arrive as their own row, without holding up the results
            if (q.trim().length >= 4) launch { actor = runCatching { Catalog.actorSearch(q) }.getOrNull() }
            loading = true
            val r = runCatching { Catalog.search(q) }.getOrNull()
            result = r; tvLastResult = r
            loading = false
        }
    }
    fun set(q: String) { query = q; if (q != picked) picked = null; run(q, debounce = true) }
    fun pick(s: String) {
        picked = s; query = s; suggestions = emptyList()
        Store.addRecentSearch(s)
        run(s, debounce = false)
    }
    fun openResult(m: MediaItem) { Store.addRecentSearch(query); Nav.open(ctx, m) }

    LaunchedEffect(query) {
        val q = query.trim()
        if (q.isEmpty() || q == picked) { suggestions = emptyList(); return@LaunchedEffect }
        delay(120)
        val local = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { Catalog.suggest(q, 6) }
        suggestions = local
        val web = Meta.suggestTitles(q)
        suggestions = (local + web).distinctBy { it.lowercase() }.filterNot { it.equals(q, true) }.take(6)
    }

    // voice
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
    fun startVoice() { if (canVoice) runCatching { voice.launch(voiceIntent) } }

    // Search chosen from the menu: the cursor goes to the first letter. Mic button: listening.
    LaunchedEffect(Nav.searchFocus.value) {
        val v = Nav.searchFocus.value
        if (v > tvHandledFocus) { tvHandledFocus = v; delay(120); runCatching { firstKey.requestFocus() } }
    }
    LaunchedEffect(Nav.voiceRequest.value) {
        val v = Nav.voiceRequest.value
        if (v > tvHandledVoice) { tvHandledVoice = v; delay(150); startVoice() }
    }
    LaunchedEffect(systemKeyboard) {
        if (systemKeyboard) { delay(80); runCatching { fieldFocus.requestFocus() }; kb?.show() }
    }

    Row(Modifier.fillMaxSize()) {
        // ---------------------------------------------------------------- keyboard panel
        Column(
            Modifier.padding(start = 16.dp, top = 18.dp, bottom = 18.dp).width(318.dp).fillMaxHeight()
                .clip(RoundedCornerShape(22.dp)).background(Color(0xFF121219))
                .border(1.dp, Color.White.copy(alpha = 0.07f), RoundedCornerShape(22.dp))
                .padding(horizontal = 18.dp, vertical = 20.dp)
        ) {
            Text("SEARCH TUFAN", color = Tc.faint, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
            Spacer(Modifier.height(4.dp))
            Box(Modifier.height(42.dp).fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                if (systemKeyboard) {
                    BasicTextField(
                        value = query, onValueChange = { set(it) }, singleLine = true,
                        textStyle = TextStyle(color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold),
                        cursorBrush = SolidColor(Tc.accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { kb?.hide(); systemKeyboard = false; Store.addRecentSearch(query); runCatching { firstKey.requestFocus() } }),
                        modifier = Modifier.fillMaxWidth().focusRequester(fieldFocus),
                    )
                } else Row(verticalAlignment = Alignment.CenterVertically) {
                    if (query.isEmpty()) {
                        Box(Modifier.width(2.dp).height(30.dp).background(Tc.accent))
                        Spacer(Modifier.width(8.dp))
                        Text("Movies, series, channels", color = Color(0xFF5F5F6E), fontSize = 20.sp, maxLines = 1)
                    } else {
                        Text(query, color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        Spacer(Modifier.width(3.dp))
                        Box(Modifier.width(2.dp).height(30.dp).background(Tc.accent))
                    }
                }
            }
            Box(Modifier.padding(top = 10.dp, bottom = 12.dp).fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.08f)))
            val keys = if (numbers) NUMBERS else LETTERS
            keys.chunked(7).forEachIndexed { r, row ->
                Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEachIndexed { c, k ->
                        KeyButton(k, Modifier.weight(1f).then(if (r == 0 && c == 0) Modifier.focusRequester(firstKey).tvEntry() else Modifier)) { set(query + k) }
                    }
                    repeat(7 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                KeyButton("Space", Modifier.weight(3f), icon = Icons.Filled.SpaceBar, filled = true) { set("$query ") }
                KeyButton("", Modifier.weight(1f), icon = Icons.AutoMirrored.Filled.Backspace, filled = true, label = "Delete") { set(query.dropLast(1)) }
                KeyButton(if (numbers) "abc" else "123", Modifier.weight(1f), filled = true) { numbers = !numbers }
                KeyButton("", Modifier.weight(1f), icon = Icons.Filled.Close, filled = true, label = "Clear") { set("") }
                KeyButton("", Modifier.weight(1f), icon = Icons.Filled.Mic, accent = true, label = "Voice search") { startVoice() }
            }
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically) {
                SmallLink("TV keyboard for Bangla", Icons.Filled.Keyboard) { systemKeyboard = true }
                Spacer(Modifier.weight(1f))
                Text("Results", color = Tc.muted, fontSize = 11.sp)
                Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = Color.White, modifier = Modifier.size(14.dp))
            }
        }

        // ---------------------------------------------------------------- results
        val r = result
        LazyColumn(Modifier.weight(1f).fillMaxHeight(), contentPadding = PaddingValues(top = 20.dp, bottom = 40.dp)) {
            if (query.isBlank()) {
                item(key = "recent") { RecentPanel(onPick = { pick(it) }) }
            } else {
                val top = r?.titles?.firstOrNull()
                if (top != null || suggestions.isNotEmpty()) item(key = "top") {
                    Row(Modifier.padding(start = 28.dp, end = 24.dp, bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                        if (top != null) Column(Modifier.width(320.dp)) {
                            SmallLabel("TOP RESULT")
                            TopResultCard(top) { openResult(top) }
                        }
                        if (suggestions.isNotEmpty()) Column(Modifier.weight(1f)) {
                            SmallLabel("SUGGESTIONS")
                            suggestions.forEach { s -> SuggestionRow(s, query) { pick(s) } }
                        }
                    }
                }
                if (loading && r == null) item(key = "loading") { Loading() }
                if (r != null) {
                    if (r.titles.isEmpty() && r.channels.isEmpty() && r.files.isEmpty() && !loading && actor == null)
                        item(key = "none") { Message("No results for “$query”.") }
                    r.didYouMean?.let { alt ->
                        item(key = "dym") { Text("Showing results for “$alt”", color = Tc.muted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 28.dp, bottom = 6.dp)) }
                    }
                    actor?.let { (name, list) -> item(key = "actor") { ItemRow("Movies & shows with $name", list.take(30), onItem = { openResult(it) }) } }
                    val movies = r.titles.filter { it.kind == Kind.MOVIE }
                    val series = r.titles.filter { it.kind == Kind.SERIES }
                    if (movies.isNotEmpty()) item(key = "movies") { ItemRow("Movies", movies.take(30), onItem = { openResult(it) }) }
                    if (series.isNotEmpty()) item(key = "series") { ItemRow("Series", series.take(30), onItem = { openResult(it) }) }
                    if (r.channels.isNotEmpty()) item(key = "channels") {
                        Column {
                            SectionTitle("Channels")
                            TvRow(
                                firstKey = "ch/" + r.channels.first().key,
                                contentPadding = PaddingValues(horizontal = 40.dp, vertical = 14.dp), spacing = 18.dp,
                            ) { items(r.channels.distinctBy { it.key }, key = { it.key }) { ch -> ChannelCard(ch, { Nav.playChannel(ctx, ch, r.channels) }) } }
                        }
                    }
                    if (r.files.isNotEmpty()) item(key = "files") { ItemRow("In the library", r.files, onItem = { openResult(it) }) }
                }
            }
        }
    }
}

@Composable
private fun SmallLabel(t: String) {
    Text(t, color = Tc.faint, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp, modifier = Modifier.padding(bottom = 8.dp))
}

/** One key of the Tufan keyboard: plain until highlighted, then a white tile that lifts a little. */
@Composable
private fun KeyButton(
    text: String, modifier: Modifier, icon: ImageVector? = null, filled: Boolean = false, accent: Boolean = false,
    label: String? = null, onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val bg = when { focused -> Color.White; accent -> Tc.accent; filled -> Color.White.copy(alpha = 0.07f); else -> Color.Transparent }
    val fg = if (focused) Color(0xFF0B0B10) else Color(0xFFE9E9EF)
    Box(
        modifier.height(38.dp)
            .graphicsLayer { val s = if (focused) 1.12f else 1f; scaleX = s; scaleY = s }
            .clip(RoundedCornerShape(10.dp)).background(bg)
            .clickable(interactionSource = interaction, indication = null, onClickLabel = label ?: text, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) Icon(icon, label ?: text, tint = fg, modifier = Modifier.size(18.dp))
            if (text.isNotEmpty()) {
                if (icon != null) Spacer(Modifier.width(6.dp))
                Text(text, color = fg, fontSize = if (text.length == 1) 17.sp else 12.sp,
                    fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun SmallLink(text: String, icon: ImageVector, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Row(
        Modifier.clip(RoundedCornerShape(8.dp)).background(if (focused) Color.White else Color.Transparent)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val c = if (focused) Color(0xFF0B0B10) else Tc.muted
        Icon(icon, null, tint = c, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, color = c, fontSize = 11.sp)
    }
}

@Composable
private fun TopResultCard(item: MediaItem, onClick: () -> Unit) {
    Column {
        FocusCard(onClick, Modifier.fillMaxWidth().aspectRatio(16f / 9f), shape = RoundedCornerShape(16.dp), focusKey = "top/" + item.key) { _ ->
            Poster(item, Modifier.fillMaxSize(), wantBackdrop = true)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f)))))
            Column(Modifier.align(Alignment.BottomStart).padding(14.dp)) {
                Text(item.title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val meta = listOfNotNull(item.year, if (item.kind == Kind.SERIES) "Series" else "Movie", item.quality).joinToString("  •  ")
                Text(meta, color = Color(0xFFD6D3E8), fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

@Composable
private fun SuggestionRow(s: String, typed: String, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val text = buildAnnotatedString {
        val i = s.indexOf(typed.trim(), ignoreCase = true)
        if (i >= 0 && typed.isNotBlank()) {
            append(s.substring(0, i))
            withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = if (focused) Color(0xFF0B0B10) else Color.White)) { append(s.substring(i, i + typed.trim().length)) }
            append(s.substring(i + typed.trim().length))
        } else append(s)
    }
    Text(
        text, color = if (focused) Color(0xFF333340) else Tc.muted, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (focused) Color.White else Color.Transparent)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

@Composable
private fun RecentPanel(onPick: (String) -> Unit) {
    Row(Modifier.padding(start = 28.dp, end = 32.dp), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
        if (Store.recentSearches.isNotEmpty()) Column(Modifier.width(280.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SmallLabel("RECENT")
                Spacer(Modifier.weight(1f))
                SmallLink("Clear all", Icons.Filled.Close) { Store.clearRecentSearches() }
            }
            Store.recentSearches.toList().forEach { q -> RecentRow(q) { onPick(q) } }
        }
        Column(Modifier.weight(1f).padding(top = 22.dp)) {
            Text("Type 2–3 letters.\nPick from the right.", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 27.sp)
            Spacer(Modifier.height(10.dp))
            Text("Suggestions and results show up here as you type. Press → to jump to them, ← to keep typing.",
                color = Tc.muted, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(26.dp).clip(RoundedCornerShape(8.dp)).background(Tc.accent), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Mic, null, tint = Color.White, modifier = Modifier.size(15.dp))
                }
                Spacer(Modifier.width(10.dp))
                Text("Or say it: the mic key, or your remote's mic button", color = Color(0xFFC9C9D3), fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun RecentRow(q: String, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Row(
        Modifier.padding(bottom = 6.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(if (focused) Color.White else Color.White.copy(alpha = 0.04f))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.History, null, tint = if (focused) Color(0xFF0B0B10) else Tc.faint, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(10.dp))
        Text(q, color = if (focused) Color(0xFF0B0B10) else Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
