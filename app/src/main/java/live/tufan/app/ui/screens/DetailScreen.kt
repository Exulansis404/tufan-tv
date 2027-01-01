package live.tufan.app.ui.screens

import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.ui.text.withStyle
import kotlinx.coroutines.sync.withPermit
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Cast
import kotlinx.coroutines.async
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import live.tufan.app.ui.components.TvRow
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import android.widget.Toast
import kotlinx.coroutines.launch
import live.tufan.app.data.Catalog
import live.tufan.app.data.Meta
import live.tufan.app.data.MetaInfo
import live.tufan.app.data.Store
import live.tufan.app.model.Detail
import live.tufan.app.model.Kind
import live.tufan.app.model.MediaItem
import live.tufan.app.model.Playable
import live.tufan.app.ui.Nav
import live.tufan.app.ui.components.Chip
import live.tufan.app.ui.components.Loading
import live.tufan.app.ui.components.Message
import live.tufan.app.ui.components.PillButton
import live.tufan.app.ui.components.ItemRow
import live.tufan.app.ui.components.Poster
import live.tufan.app.ui.components.screenPad
import live.tufan.app.ui.components.tvEntry
import live.tufan.app.ui.theme.LocalIsTv
import live.tufan.app.ui.theme.Tc

/** The server's real name, as people know it. The file library is two machines, told apart by address. */
fun serverName(sourceId: String?, url: String? = null): String = when (sourceId) {
    "circle" -> "Circle FTP"
    "mazic" -> "Movie Mazic"
    "haat" -> "MovieHaat"
    "dflix" -> "Discovery FTP"
    "ftpbd" -> "FTP BD"
    "relax" -> "Relax Time"
    "files" -> when {
        url?.contains("172.16.50.") == true -> "SAM FTP"
        url?.contains("10.247.249.") == true -> "Tufan FTP"
        else -> "Tufan FTP"
    }
    else -> "Server"
}

private data class VersionOption(val label: String, val sub: String, val playable: Playable?, val alt: MediaItem?) {
    val sourceId: String? get() = playable?.sourceId ?: alt?.sourceId
}

/** Measures how quickly each server answers (ms), so the fastest can be started. */
private suspend fun latency(url: String): Long? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
    runCatching {
        val t0 = System.nanoTime()
        val req = okhttp3.Request.Builder().url(live.tufan.app.net.Urls.safe(url)).header("Range", "bytes=0-0").build()
        live.tufan.app.net.Http.quick.newCall(req).execute().use { r -> if (r.code >= 400) null else (System.nanoTime() - t0) / 1_000_000 }
    }.getOrNull()
}

@Composable
fun DetailScreen(rawItem: MediaItem) {
    val item = remember(rawItem.key) { Catalog.normalize(rawItem) }
    val ctx = LocalContext.current
    val tv = LocalIsTv.current
    val scope = rememberCoroutineScope()
    var detail by remember(item.key) { mutableStateOf<Detail?>(null) }
    var error by remember(item.key) { mutableStateOf<String?>(null) }
    var meta by remember(item.key) { mutableStateOf<MetaInfo?>(null) }
    var alts by remember(item.key) { mutableStateOf<List<MediaItem>>(emptyList()) }
    var seasonIdx by remember(item.key) { mutableStateOf(0) }
    var fav by remember(item.key) { mutableStateOf(Store.isFavorite(item)) }
    var active by remember(item.key) { mutableStateOf(item) }
    // More like this: looked up after the page has loaded, so it never slows the page down
    var more by remember(item.key) { mutableStateOf<List<MediaItem>>(emptyList()) }
    // the film series this movie belongs to, in order (with the server copies that exist)
    var coll by remember(item.key) { mutableStateOf<Pair<String, List<Pair<live.tufan.app.data.Meta.Credit, MediaItem?>>>?>(null) }
    LaunchedEffect(item.key, detail != null) {
        if (detail != null && coll == null && item.kind == Kind.MOVIE) {
            kotlinx.coroutines.delay(300)
            coll = runCatching { Catalog.collection(item) }.getOrNull()
        }
    }
    LaunchedEffect(item.key, detail != null) {
        if (detail != null && more.isEmpty()) {
            kotlinx.coroutines.delay(600)
            more = runCatching { Catalog.moreLike(item) }.getOrDefault(emptyList())
        }
    }

    var switching by remember(item.key) { mutableStateOf(false) }
    var homeDown by remember(item.key) { mutableStateOf<String?>(null) }
    LaunchedEffect(active.key) {
        // When changing server, keep showing the current page (and keep the focus where it is)
        // until the new episode list is in, instead of blanking the screen.
        error = null; switching = detail != null
        try {
            // checked at start-up and not reachable from this network: don't wait for it to time out
            if (detail == null && active.kind == Kind.MOVIE && Catalog.offline(active.sourceId, active.ref))
                throw java.io.IOException("not reachable from this network")
            val nd = Catalog.detail(active)
            if (seasonIdx >= nd.seasons.size) seasonIdx = 0
            detail = nd
        } catch (e: Exception) {
            if (detail == null && active.kind == Kind.MOVIE) {
                // its server can't be reached (e.g. Circle while on SAM's network): keep the page and offer the
                // copies on the other servers and SAM FTP instead of stopping here
                detail = Detail(active)
                homeDown = serverName(active.sourceId, active.ref)
            } else if (detail == null) error = "Couldn't load this title: ${serverName(active.sourceId, active.ref)} can't be reached from this network."
            else Toast.makeText(ctx, "That server didn't answer", Toast.LENGTH_SHORT).show()
        }
        switching = false
    }
    LaunchedEffect(item.key) { meta = runCatching { Meta.lookup(item.title, item.year, item.kind, full = true) }.getOrNull() }
    var altsLoading by remember(item.key) { mutableStateOf(true) }
    LaunchedEffect(item.key) {
        alts = runCatching { Catalog.alternatesFor(item) }.getOrDefault(emptyList())
        altsLoading = false
        // Go back to the server used last time for this title.
        val pref = Store.titlePrefs(item).source
        if (pref != null && active.key == item.key && item.sourceId != pref) {
            alts.firstOrNull { it.sourceId == pref && it.kind == item.kind }?.let { if (it.kind == Kind.SERIES) active = it }
        }
    }
    // Each other server's copy is opened in the background, so its card shows the real version name and speed
    // instead of "Play · Not tried yet". null = that server didn't answer.
    // the film's copies in the file library (SAM FTP / DhakaFlix): servers like any other
    var fileCopies by remember(item.key) { mutableStateOf<List<Playable>>(emptyList()) }
    var fileCopiesDone by remember(item.key) { mutableStateOf(false) }
    LaunchedEffect(item.key) {
        if (item.kind == Kind.MOVIE && item.sourceId != Catalog.files.id) fileCopies = runCatching { Catalog.fileCopies(item) }.getOrDefault(emptyList())
        fileCopiesDone = true
    }
    var altDetails by remember(item.key) { mutableStateOf<Map<String, Detail?>>(emptyMap()) }
    LaunchedEffect(alts) {
        if (item.kind != Kind.MOVIE) return@LaunchedEffect
        val gate = kotlinx.coroutines.sync.Semaphore(4)
        kotlinx.coroutines.coroutineScope {
            alts.filter { it.kind == Kind.MOVIE && it.key !in altDetails }.forEach { a ->
                launch {
                    val r = gate.withPermit { runCatching { kotlinx.coroutines.withTimeout(12_000) { Catalog.detail(a) } }.getOrNull() }
                    altDetails = altDetails + (a.key to r)
                }
            }
        }
    }
    if (!tv) LaunchedEffect(Unit) { live.tufan.app.data.CastLink.discover() }
    var speeds by remember(item.key) { mutableStateOf<Map<String, Long>>(emptyMap()) }
    var deadUrls by remember(item.key) { mutableStateOf<Set<String>>(emptySet()) }
    var resolved by remember(item.key) { mutableStateOf<Map<String, Playable>>(emptyMap()) }
    var episodeFocused by remember(item.key) { mutableStateOf(false) }
    fun eff(v: VersionOption): Playable? = v.playable?.let { resolved[it.progressKey] ?: it }

    val d = detail
    val description = d?.description ?: meta?.overview
    val rating = d?.rating ?: meta?.rating
    val genres = (d?.genres?.takeIf { it.isNotEmpty() } ?: meta?.genres ?: emptyList()).take(4)
    val shown = item.let { base ->
        base.copy(
            poster = base.poster ?: item.poster ?: meta?.poster,
            backdrop = meta?.backdrop ?: base.backdrop ?: item.backdrop,
            year = base.year ?: item.year ?: meta?.year,
        )
    }
    var wasSeries by remember(item.key) { mutableStateOf(false) }
    if (d?.seasons?.isNotEmpty() == true && !wasSeries) wasSeries = true
    val isSeries = wasSeries || d?.seasons?.isNotEmpty() == true || item.kind == Kind.SERIES

    /** Every server for this movie, best first: the one asked for, then working ones by speed, failed ones last. */
    fun serverOrder(first: VersionOption?, all: List<VersionOption>): List<VersionOption> {
        fun health(v: VersionOption): Int {
            val u = v.playable?.url
            return when {
                u != null && (u in deadUrls || live.tufan.app.data.ServerHealth.isDead(u)) -> 2
                v.alt != null && live.tufan.app.data.ServerHealth.isDead(v.alt.sourceId) -> 2
                // checked at start-up and not reachable from this network (e.g. Circle while on SAM's network)
                Catalog.offline(v.sourceId, v.playable?.url) -> 2
                else -> 0
            }
        }
        // Best first: servers that work, answer quickly enough to stream (under ~0.4 s), then the best picture
        // this TV shows, then the server you used last for this title, then the quickest.
        fun responsive(v: VersionOption) = eff(v)?.url?.let { u -> speeds[u] }?.let { it < 400 } ?: true
        val rest = all.filter { it !== first }.sortedWith(compareBy<VersionOption>(
            { health(it) },
            { if (responsive(it)) 0 else 1 },
            { -live.tufan.app.util.DeviceCaps.qualityScore(it.label + " " + (it.playable?.url ?: it.alt?.title ?: "")) },
            { val ps = Store.titlePrefs(item).source; if (ps != null && it.sourceId == ps) 0 else 1 },
            { eff(it)?.url?.let { u -> speeds[u] } ?: Long.MAX_VALUE },
        ))
        return listOfNotNull(first) + rest
    }

    fun playVersion(v: VersionOption, all: List<VersionOption> = listOf(v)) {
        v.sourceId?.let { sid -> Store.updateTitlePrefs(item) { it.copy(source = sid) } }
        val servers = serverOrder(v, all).map { o ->
            live.tufan.app.player.ServerOpt(
                listOf(o.sub.substringBefore(" ·"), o.label).filter { it.isNotBlank() && it != "Play" }.joinToString(" · "),
                o.playable?.copy(title = shown.title), o.alt,
            )
        }
        if (v.playable != null) {
            Nav.playItem(ctx, shown, listOf(v.playable.copy(title = shown.title)), servers = servers)
        } else if (v.alt != null) {
            scope.launch {
                val ad = runCatching { Catalog.detail(v.alt) }.getOrNull()
                when {
                    ad == null && servers.size > 1 -> {
                        // that server is down: start from the next one instead
                        val nxt = servers.drop(1).firstOrNull { it.playable != null }
                        if (nxt != null) Nav.playItem(ctx, shown, listOf(nxt.playable!!), servers = listOf(nxt) + servers.filter { it !== nxt })
                        else Toast.makeText(ctx, "That server didn't answer", Toast.LENGTH_SHORT).show()
                    }
                    ad == null -> Toast.makeText(ctx, "That server didn't answer", Toast.LENGTH_SHORT).show()
                    ad.versions.isNotEmpty() -> {
                        val p0 = ad.versions.first().copy(title = shown.title)
                        Nav.playItem(ctx, shown, listOf(p0), servers = listOf(servers.first().copy(playable = p0)) + servers.drop(1))
                    }
                    ad.seasons.isNotEmpty() -> Nav.open(ctx, v.alt)
                    else -> Toast.makeText(ctx, "No stream on that server", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val prefSource = remember(item.key) { Store.titlePrefs(item).source }
    val versionOptionsAll: List<VersionOption> = buildList {
        d?.versions?.forEach { p ->
            val lbl = p.label?.takeIf { it.isNotBlank() } ?: listOfNotNull(shown.quality, shown.subtitle).joinToString(" · ").ifBlank { "Play" }
            add(VersionOption(lbl, serverName(p.sourceId ?: item.sourceId, p.url), p, null))
        }
        if (!isSeries) fileCopies.forEach { p ->
            if (none { it.playable?.url == p.url }) add(VersionOption(p.label ?: "Play", serverName(p.sourceId, p.url), p, null))
        }
        if (!isSeries) alts.forEach { a ->
            val vs = altDetails[a.key]?.versions.orEmpty()
            if (vs.isNotEmpty()) vs.forEach { p ->
                val lbl = p.label?.takeIf { it.isNotBlank() } ?: listOfNotNull(a.quality, a.subtitle).joinToString(" · ").ifBlank { a.title }
                add(VersionOption(lbl, serverName(p.sourceId ?: a.sourceId, p.url), p.copy(sourceId = p.sourceId ?: a.sourceId), a))
            } else add(VersionOption(listOfNotNull(a.quality, a.subtitle).joinToString(" · ").ifBlank { shown.title },
                serverName(a.sourceId, a.ref), null, a))
        }
    }
    // versions this TV can't decode are hidden (unless there's nothing else: then VLC tries in software)
    val versionOptionsRaw = versionOptionsAll.filter { live.tufan.app.util.DeviceCaps.canPlay(it.label + " " + (it.playable?.url ?: it.alt?.title ?: "")) }
        .ifEmpty { versionOptionsAll }

    // Versions whose real address is only known after asking the server (tokens etc.) are resolved in the
    // background, so every card can show its speed, its real name and its audio languages.
    LaunchedEffect(versionOptionsRaw.map { it.playable?.progressKey }) {
        val gate = kotlinx.coroutines.sync.Semaphore(4)
        kotlinx.coroutines.coroutineScope {
            versionOptionsRaw.mapNotNull { it.playable }.filter { (it.resolveRef != null || !it.url.startsWith("http")) && it.progressKey !in resolved }
                .forEach { p -> launch {
                    val r = gate.withPermit { runCatching { kotlinx.coroutines.withTimeout(10_000) { Catalog.resolve(p) } }.getOrNull() }
                    if (r != null && r.url.startsWith("http")) resolved = resolved + (p.progressKey to r)
                } }
        }
    }
    // audio languages, read from the start of each file (the file name gives a first answer straight away)
    var langs by remember(item.key) { mutableStateOf<Map<String, List<String>>>(emptyMap()) }
    LaunchedEffect(versionOptionsRaw.map { eff(it)?.url }) {
        if (isSeries) return@LaunchedEffect
        kotlinx.coroutines.coroutineScope {
            versionOptionsRaw.mapNotNull { eff(it) }.filter { it.url.startsWith("http") && it.url !in langs }.distinctBy { it.url }
                .forEach { p -> launch { live.tufan.app.util.AudioInfo.probe(p)?.takeIf { it.isNotEmpty() }?.let { langs = langs + (p.url to it) } } }
        }
    }
    // Series: each server that has the show, checked in the background: its seasons, how fast it answers and the
    // audio languages of its first episode, so the server cards show the same things as a film's version cards.
    val seriesSources = (listOf(item) + alts.filter { it.kind == Kind.SERIES }).distinctBy { it.key }
    var srvInfo by remember(item.key) { mutableStateOf<Map<String, SrvInfo>>(emptyMap()) }
    LaunchedEffect(seriesSources.map { it.key }, d?.item?.key) {
        if (!isSeries) return@LaunchedEffect
        val gate = kotlinx.coroutines.sync.Semaphore(3)
        kotlinx.coroutines.coroutineScope {
            seriesSources.filter { srvInfo[it.key]?.done != true }.forEach { src -> launch {
                gate.withPermit {
                    val det = if (src.key == active.key && d != null) d
                        else runCatching { kotlinx.coroutines.withTimeout(12_000) { Catalog.detail(src) } }.getOrNull()
                    val first = det?.seasons?.firstOrNull()?.episodes?.firstOrNull()?.playable
                    val sample = first?.let { f -> if (f.resolveRef != null || !f.url.startsWith("http"))
                        runCatching { kotlinx.coroutines.withTimeout(10_000) { Catalog.resolve(f) } }.getOrNull() else f }
                    val ms = sample?.url?.takeIf { it.startsWith("http") }?.let { latency(it) }
                    val base = SrvInfo(det?.seasons?.size ?: 0, first?.label, ms, dead = det == null || sample == null || ms == null,
                        langs = live.tufan.app.util.AudioInfo.known(sample, first?.label), done = false)
                    srvInfo = srvInfo + (src.key to base)
                    val exact = sample?.let { live.tufan.app.util.AudioInfo.probe(it) }?.takeIf { it.isNotEmpty() }
                    srvInfo = srvInfo + (src.key to base.copy(langs = exact ?: base.langs, done = true))
                }
            } }
        }
    }
    fun langsOf(v: VersionOption): List<String> = eff(v)?.url?.let { langs[it] } ?: live.tufan.app.util.AudioInfo.known(eff(v), v.label)
    val wantLang = live.tufan.app.util.AudioLang.want(item, meta?.lang)

    LaunchedEffect(versionOptionsRaw.map { eff(it)?.url }) {
        val urls = versionOptionsRaw.mapNotNull { eff(it)?.url?.takeIf { u -> u.startsWith("http") } }
        if (urls.size > 1 || alts.isNotEmpty()) {
            val m = HashMap<String, Long>()
            val dead = HashSet<String>()
            kotlinx.coroutines.coroutineScope {
                urls.map { u -> async { u to latency(u) } }.forEach { d -> d.await().let { (u, ms) -> if (ms != null) m[u] = ms else dead += u } }
            }
            speeds = m
            deadUrls = dead
            dead.forEach { live.tufan.app.data.ServerHealth.markDead(it) }
        }
    }
    val fastestUrl = speeds.minByOrNull { it.value }?.key
    // keep the order stable while the speed test runs (no jumping under the cursor)
    val versionOptions = versionOptionsRaw.distinctBy { it.sub + "|" + (it.playable?.url ?: it.alt?.key ?: it.label) }.sortedWith(compareBy { if (prefSource != null && it.sourceId == prefSource) 0 else 1 })

    fun playEpisode(si: Int, ei: Int, fromStart: Boolean = false) {
        val season = d?.seasons?.getOrNull(si) ?: return
        val sn = live.tufan.app.util.Names.seasonNumber(season.name) ?: (si + 1)
        val nums = season.episodes.mapIndexed { i, e -> sn to (e.number ?: live.tufan.app.util.Names.episodeNumber(e.title) ?: (i + 1)) }
        // the same show on the other servers (the one being browsed excluded), working ones first
        val others = (listOf(item) + alts.filter { it.kind == Kind.SERIES }).distinctBy { it.key }.filter { it.key != active.key }
            .sortedBy { if (live.tufan.app.data.ServerHealth.isDead(it.sourceId)) 1 else 0 }
        Nav.playItem(
            ctx, shown, season.episodes.map { it.playable }, ei, season.episodes.map { "${season.name} · ${it.title}" },
            seriesAlts = others, episodeNums = nums, fromStart = fromStart,
        )
    }

    /** Where you are in this title, for Resume / Start over (null when you haven't started it or finished it). */
    val resumeAt: ResumeAt? = run {
        val h = Store.history.firstOrNull { it.item.key == item.key } ?: return@run null
        if (h.caughtUp && Store.newEpisode[item.key] != true) return@run null
        if (!isSeries) {
            if (h.position < 30_000 || h.duration <= 0 || h.progress >= 0.97f) return@run null
            return@run ResumeAt("Resume from " + clock(h.position), h.progress, "Start over", leftText(h.duration - h.position) + " left · Start over plays from the beginning", null)
        }
        val at = h.playUrl?.let { u -> d?.let { Nav.findEpisode(it, u) } }
        val code = at?.let { (si, ei) ->
            val season = d!!.seasons[si]; val e = season.episodes[ei]
            val sn = live.tufan.app.util.Names.seasonNumber(season.name) ?: (si + 1)
            val en = e.number ?: live.tufan.app.util.Names.episodeNumber(e.title) ?: (ei + 1)
            "S$sn · E$en" to "E$en"
        }
        val partway = h.position >= 30_000 && h.duration > 0 && h.progress < 0.97f
        ResumeAt(
            "Resume" + (code?.let { " " + it.first } ?: ""),
            if (partway) h.progress else null,
            if (partway && at != null) "Start ${code!!.second} over" else null,
            if (partway && code != null) leftText(h.duration - h.position) + " left in " + code.first + " · Start over plays this episode from the beginning"
            else h.episodeLabel?.let { "Next: $it" },
            if (partway) at else null,
        )
    }
    fun startOver() {
        val r = resumeAt ?: return
        if (isSeries) r.episode?.let { (si, ei) -> playEpisode(si, ei, fromStart = true) }
        else {
            val ordered = serverOrder(null, versionOptions)
            if (ordered.isEmpty()) return
            Nav.nextFromStart = true
            playVersion(ordered.first(), ordered)
        }
    }

    fun mainPlay() {
        if (d == null) return
        if (d.seasons.isNotEmpty()) {
            val last = Store.history.firstOrNull { it.item.key == item.key }
            // caught up with nothing new: start the series again from the first episode
            if (last?.playUrl != null) { Nav.resume(ctx, last) { playEpisode(0, 0) }; return }
            playEpisode(0, 0)
        } else if (versionOptions.isNotEmpty()) {
            // working servers only, preferred/fastest first; dead ones stay at the back as a last resort
            val ordered = serverOrder(null, versionOptions)
            playVersion(ordered.first(), ordered)
        }
        else Toast.makeText(ctx, "No stream found for this title", Toast.LENGTH_SHORT).show()
    }

    Box(Modifier.fillMaxSize()) {
        // backdrop
        Box(Modifier.fillMaxWidth().height(if (tv) 420.dp else 280.dp)) {
            // the whole picture at its own shape on the right, edges fading into the page (never cropped)
            Poster(shown, Modifier.align(Alignment.TopEnd).fillMaxHeight().aspectRatio(16f / 9f, matchHeightConstraintsFirst = true), wantBackdrop = true, banner = true)
            // the movie plays silently behind the title after a moment (the version Play would start)
            if (tv && !episodeFocused) live.tufan.app.ui.components.BrowsePreview(
                item, Modifier.fillMaxSize(),
                playable = versionOptions.firstOrNull { it.playable != null && live.tufan.app.util.DeviceCaps.canPlay(it.label) }?.playable
                    ?: d?.seasons?.firstOrNull()?.episodes?.firstOrNull()?.playable,
                waitMs = 2500,
            )
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Tc.bg.copy(alpha = 0.25f), Tc.bg.copy(alpha = 0.75f), Tc.bg))))
            if (tv) Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Tc.bg, Tc.bg.copy(alpha = 0.6f), Color.Transparent))))
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 48.dp)) {
            item(key = "space") { Spacer(Modifier.height(if (tv) 90.dp else 150.dp)) }
            item(key = "top") {
                Row(Modifier.padding(horizontal = screenPad()), verticalAlignment = Alignment.Bottom) {
                    if (!tv) {
                        Poster(shown, Modifier.width(112.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(10.dp)))
                        Spacer(Modifier.width(16.dp))
                    }
                    Column(Modifier.weight(1f).then(if (tv) Modifier.widthIn(max = 560.dp) else Modifier)) {
                        if (tv) Text(if (isSeries) "SERIES" else "MOVIE", color = Color(0xFF8A8A98), fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp,
                            modifier = Modifier.padding(bottom = 6.dp))
                        if (tv) Text(shown.title, color = Color.White, fontSize = 38.sp, lineHeight = 40.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        else Text(shown.title, style = MaterialTheme.typography.headlineSmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (rating != null) {
                                Icon(Icons.Filled.Star, null, tint = Tc.gold, modifier = Modifier.size(16.dp))
                                Text(" $rating   ", color = Tc.text, style = MaterialTheme.typography.labelLarge)
                            }
                            val metaLine = listOfNotNull(shown.year, if (isSeries) "Series" else "Movie", d?.runtime, shown.quality).joinToString("  ·  ")
                            Text(metaLine, color = Tc.muted, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                        }
                        if (genres.isNotEmpty()) {
                            Spacer(Modifier.height(6.dp))
                            Text(genres.joinToString("  •  "), color = Tc.muted, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                        }
                        run {
                            val all = live.tufan.app.util.AudioInfo.ordered(
                                (if (isSeries) srvInfo.values.flatMap { it.langs } else versionOptions.flatMap { langsOf(it) }).distinct(), wantLang)
                            Box(Modifier.padding(top = 6.dp).height(20.dp)) {
                                if (all.isNotEmpty()) AudioLine(all, size = 13.sp, prefix = "Audio:",
                                    note = if (all.size > 1 && all.first() == live.tufan.app.util.AudioLang.name(wantLang)) "Starts in ${all.first()}" else null)
                            }
                        }
                        if (tv) {
                            // fixed room for the plot (it can arrive a moment later) so the buttons never jump
                            Box(Modifier.padding(top = 10.dp).height(58.dp)) {
                                if (description != null) Text(description, color = Color(0xFFB9B9C6), fontSize = 13.sp, lineHeight = 19.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            }
                            Box(Modifier.height(18.dp)) {
                                d?.cast?.let { c -> Text("Starring  $c", color = Tc.faint, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            }
                            Spacer(Modifier.height(12.dp))
                            Buttons(d != null, isSeries, fav, ::mainPlay, resumeAt, ::startOver) { Store.toggleFavorite(shown); fav = Store.isFavorite(shown) }
                            // fixed height, so nothing below moves when it appears
                            Box(Modifier.padding(top = 10.dp).height(18.dp)) {
                                resumeAt?.note?.let { Text(it, color = Tc.faint, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                            }
                        }
                    }
                }
            }
            if (!tv) item(key = "buttons") {
                Box(Modifier.padding(horizontal = screenPad(), vertical = 14.dp)) {
                    Buttons(d != null, isSeries, fav, ::mainPlay, resumeAt, ::startOver) { Store.toggleFavorite(shown); fav = Store.isFavorite(shown) }
                }
            }
            if (description != null && !tv) item(key = "desc") {
                Text(
                    description, color = Tc.text.copy(alpha = 0.85f), style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(horizontal = screenPad(), vertical = 12.dp).widthIn(max = 820.dp),
                    maxLines = 6, overflow = TextOverflow.Ellipsis,
                )
            }
            if (!tv) d?.cast?.let { c ->
                item(key = "cast") { Text("Starring: $c", color = Tc.muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = screenPad()), maxLines = 2) }
            }
            if (d == null && error == null) item(key = "loading") { Loading() }
            error?.let { e -> item(key = "error") { Message(e) } }

            if (!isSeries && versionOptions.isNotEmpty()) {
                item(key = "vtitle") {
                    Text(if (versionOptions.size > 1) "Choose a version" else "Version", style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.padding(start = screenPad(), top = 18.dp, bottom = 8.dp))
                }
                item(key = "versions") {
                    LazyRow(contentPadding = PaddingValues(horizontal = screenPad()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(versionOptions, key = { it.sub + "|" + (it.playable?.url ?: it.alt?.key ?: it.label) }) { v ->
                            val url = eff(v)?.url
                            val fast = url != null && url == fastestUrl && speeds.size > 1
                            val waiting = v.playable == null && v.alt != null && v.alt.key !in altDetails
                            val st = if (waiting) live.tufan.app.util.ServerStatus.Status(live.tufan.app.util.ServerStatus.Level.UNKNOWN, "Checking…", null)
                            else live.tufan.app.util.ServerStatus.forServer(
                                v.sub, v.label, answerMs = url?.let { speeds[it] },
                                dead = (url?.let { live.tufan.app.data.ServerHealth.isDead(it) } ?: false) || (v.playable == null && v.alt != null),
                            )
                            val cinema = live.tufan.app.util.ServerStatus.isCinema(v.label + " " + (url ?: v.alt?.ref ?: ""))
                            val shownLabel = if (v.label == "Play" || v.label.isBlank()) url?.let { fileLabel(it) } ?: v.label else v.label
                            VersionCard(v.copy(label = shownLabel), st.copy(word = if (fast && st.level != live.tufan.app.util.ServerStatus.Level.SLOW) "Fastest" else st.word), cinema,
                                live.tufan.app.util.AudioInfo.ordered(langsOf(v), wantLang)) { playVersion(v, versionOptions) }
                        }
                    }
                }
                if (versionOptions.size > 1) item(key = "vnote") {
                    Text("Speeds are measured right now. Cinema recordings come last, whatever their label says.",
                        color = Tc.faint, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = screenPad(), top = 8.dp))
                }
                if (altsLoading) item(key = "checking") {
                    Text("Checking other servers…", color = Tc.muted, style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(start = screenPad(), top = 8.dp))
                }
            }
            if (isSeries && d != null) {
                item(key = "srcTitle") {
                    Text("Servers", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = screenPad(), top = 16.dp))
                }
                item(key = "src") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = screenPad(), vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        items(seriesSources, key = { it.key }) { src ->
                            val info = srvInfo[src.key]
                            val name = serverName(src.sourceId, src.ref)
                            val st = if (info == null) live.tufan.app.util.ServerStatus.Status(live.tufan.app.util.ServerStatus.Level.UNKNOWN, "Checking…", null)
                                else live.tufan.app.util.ServerStatus.forServer(name, info.label ?: src.quality, answerMs = info.ms, dead = info.dead)
                            val what = listOfNotNull(
                                info?.seasons?.takeIf { it > 0 }?.let { if (it == 1) "1 season" else "$it seasons" },
                                src.quality ?: info?.label?.let { l -> Regex("(?i)\\b(2160p|1080p|720p|480p)\\b").find(l)?.value },
                            ).joinToString(" · ").ifBlank { src.subtitle ?: "" }
                            ServerCard(name, what, st, live.tufan.app.util.AudioInfo.ordered(info?.langs.orEmpty(), wantLang), src.key == active.key) {
                                active = src
                                Store.updateTitlePrefs(item) { it.copy(source = src.sourceId) }
                            }
                        }
                    }
                }
                if (switching) item(key = "switching") {
                    Text("Loading episodes from ${serverName(active.sourceId, active.ref)}…", color = Tc.muted, style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(start = screenPad(), top = 4.dp))
                }
            }
            if (d != null && d.seasons.isNotEmpty()) {
                item(key = "seasons") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = screenPad(), vertical = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(d.seasons.size) { i -> Chip(d.seasons[i].name, i == seasonIdx) { seasonIdx = i } }
                    }
                }
                val season = d.seasons.getOrNull(seasonIdx)
                if (season != null && tv) {
                    item(key = "eprow/${active.key}/$seasonIdx") {
                        @Suppress("UNUSED_VARIABLE") val tick = Store.progressVersion.value
                        TvRow(
                            firstKey = "ep/${active.key}/$seasonIdx/0",
                            contentPadding = PaddingValues(horizontal = screenPad(), vertical = 14.dp), spacing = 18.dp,
                        ) {
                            items(season.episodes.size, key = { ei -> "ep/${active.key}/$seasonIdx/$ei" }) { ei ->
                                val e = season.episodes[ei]
                                EpisodeCard(ei, e.title, e.playable.label, Store.progressOf(e.playable.progressKey), shown,
                                    focusKey = "ep/${active.key}/$seasonIdx/$ei", playable = e.playable, want = wantLang,
                                    onPreview = { f -> episodeFocused = f },
                                    onLongClick = { episodeMenu(season, ei) }) { playEpisode(seasonIdx, ei) }
                            }
                        }
                    }
                } else if (season != null) {
                    items(season.episodes.size, key = { ei -> "ep/${active.key}/$seasonIdx/$ei" }) { ei ->
                        @Suppress("UNUSED_VARIABLE") val tick = Store.progressVersion.value
                        EpisodeRow(ei, season.episodes[ei].title, season.episodes[ei].playable.label, Store.progressOf(season.episodes[ei].playable.progressKey),
                            onLongClick = { episodeMenu(season, ei) }) { playEpisode(seasonIdx, ei) }
                    }
                }
            }
            if (d != null && d.seasons.isEmpty() && d.versions.isEmpty() && versionOptions.isEmpty() && error == null) {
                item(key = "none") { Message(
                    if (altsLoading || (item.kind == Kind.MOVIE && !fileCopiesDone)) "Looking for this title on the other servers…"
                    else if (homeDown != null) "$homeDown can't be reached from this network, and no other server has this title."
                    else "No playable stream was found for this title on its server.") }
            }
            // The collection, in order: dimmed tiles are the films that aren't on the servers
            coll?.let { (name, parts) ->
                item(key = "collection") {
                    val missing = parts.count { it.second == null }
                    Column(Modifier.padding(top = 12.dp)) {
                        live.tufan.app.ui.components.SectionTitle(name, note = "In order · ${parts.size} films" + if (missing > 0) " · dimmed ones aren't on your servers" else "")
                        live.tufan.app.ui.components.TvRow(
                            firstKey = "collection", id = "collection",
                            contentPadding = PaddingValues(horizontal = screenPad(), vertical = if (tv) 14.dp else 8.dp),
                            spacing = if (tv) 18.dp else 12.dp,
                        ) {
                            itemsIndexed(parts, key = { i, p -> "c$i/" + p.first.title }) { i, (credit, found) ->
                                Box {
                                    if (found != null) live.tufan.app.ui.components.PosterCard(found, onClick = { if (found.key != item.key) Nav.open(ctx, found) }, focusKey = "c/" + found.key)
                                    else {
                                        val stand = MediaItem("tmdb", credit.title + "|" + credit.year, credit.title, Kind.MOVIE, poster = credit.poster, year = credit.year)
                                        Box(Modifier.alpha(0.38f)) {
                                            live.tufan.app.ui.components.PosterCard(stand, onClick = {
                                                Toast.makeText(ctx, "${credit.title} isn't on your servers yet", Toast.LENGTH_SHORT).show()
                                            }, focusKey = "c/missing/$i")
                                        }
                                    }
                                    Box(
                                        Modifier.padding(8.dp).size(26.dp).background(Color.Black.copy(alpha = 0.75f), RoundedCornerShape(50)),
                                        contentAlignment = Alignment.Center,
                                    ) { Text("${i + 1}", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold) }
                                }
                            }
                        }
                    }
                }
            }
            // More like this: arrives last, at the bottom, so nothing above it moves
            if (more.isNotEmpty()) item(key = "more") {
                Column(Modifier.padding(top = 12.dp)) {
                    ItemRow("More like this", more.take(16), onItem = { Nav.open(ctx, it) }, id = "more", note = "Only titles that are on your servers")
                }
            }
        }
    }
}

@Composable
private fun Buttons(ready: Boolean, series: Boolean, fav: Boolean, onPlay: () -> Unit, resume: ResumeAt?, onStartOver: () -> Unit, onFav: () -> Unit) {
    val ctx = LocalContext.current
    val tv = LocalIsTv.current
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        PillButton(
            if (!ready) "Loading…" else resume?.label ?: if (series) "Play" else "Watch now",
            onClick = onPlay, icon = Icons.Filled.PlayArrow, primary = true, modifier = Modifier.tvEntry(),
            progress = resume?.progress?.takeIf { ready },
        )
        if (ready && resume?.startOver != null) PillButton(resume.startOver, onClick = onStartOver, icon = Icons.Filled.Replay)
        PillButton(if (fav) "In My List" else "My List", onClick = onFav, icon = if (fav) Icons.Filled.Check else Icons.Filled.Add)
        if (!tv && ready) PillButton("TV", onClick = {
            val devs = live.tufan.app.data.CastLink.devices.toList()
            if (devs.isEmpty()) {
                live.tufan.app.data.CastLink.discover()
                Toast.makeText(ctx, "No TV found. Open Tufan on the TV (same Wi-Fi) and try again.", Toast.LENGTH_LONG).show()
            } else {
                Nav.showMenu("Play on…", *devs.map { d -> d.name to { live.tufan.app.data.CastLink.target.value = d; onPlay() } }.toTypedArray())
            }
        }, icon = Icons.Filled.Cast)
    }
}

@Composable
private fun VersionCard(v: VersionOption, status: live.tufan.app.util.ServerStatus.Status, cinema: Boolean, langs: List<String>, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Column(
        Modifier.width(if (cinema) 250.dp else 210.dp).clip(RoundedCornerShape(10.dp))
            .background(if (focused) Color.White else Tc.surface2)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.PlayArrow, null, tint = if (focused) Color.Black else Tc.accent, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
            Text(v.label, color = if (focused) Color.Black else Color.White, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false))
            if (cinema) {
                Spacer(Modifier.width(6.dp))
                Text("CINEMA RECORDING", color = Color(0xFF1A1200), fontSize = 9.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1,
                    modifier = Modifier.background(live.tufan.app.util.ServerStatus.Amber, RoundedCornerShape(4.dp)).padding(horizontal = 5.dp, vertical = 1.dp))
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(v.sub, color = if (focused) Color.DarkGray else Tc.muted, style = MaterialTheme.typography.bodySmall, maxLines = 1)
        Spacer(Modifier.height(4.dp))
        // how this server is doing: speed and Smooth / Slow / Not answering, with a coloured dot
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).background(status.color, RoundedCornerShape(50)))
            Spacer(Modifier.width(6.dp))
            Text(status.line, color = if (focused) Color.Black else status.color, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, maxLines = 1)
        }
        // audio languages in this file; the one in bold plays first (fixed height, so cards stay the same size)
        Spacer(Modifier.height(4.dp))
        Box(Modifier.height(18.dp)) { if (langs.isNotEmpty()) AudioLine(langs, focused) }
    }
}

/** 🔈 English · Hindi — the first one (bold) is the one that plays. */
@Composable
fun AudioLine(langs: List<String>, dark: Boolean = false, size: androidx.compose.ui.unit.TextUnit = 12.sp, prefix: String? = null, note: String? = null) {
    val lo = if (dark) Color(0xFF55556A) else Color(0xFF9A9AA8)
    val hi = if (dark) Color.Black else Color.White
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.AutoMirrored.Filled.VolumeUp, null, tint = lo, modifier = Modifier.size(13.dp))
        Spacer(Modifier.width(5.dp))
        Text(
            androidx.compose.ui.text.buildAnnotatedString {
                prefix?.let { withStyle(androidx.compose.ui.text.SpanStyle(color = lo)) { append("$it ") } }
                withStyle(androidx.compose.ui.text.SpanStyle(color = hi, fontWeight = FontWeight.Bold)) { append(langs.first()) }
                langs.drop(1).forEach { withStyle(androidx.compose.ui.text.SpanStyle(color = lo)) { append(" · $it") } }
                note?.let { withStyle(androidx.compose.ui.text.SpanStyle(color = Color(0xFF6D6D7A))) { append("    $it") } }
            },
            fontSize = size, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

/** A short name for a version from its file name: "Movie.2024.1080p.WEB-DL.Hindi.x264.mkv" → "1080p WEB-DL". */
private fun fileLabel(url: String): String? {
    val n = live.tufan.app.net.Urls.decode(url.substringAfterLast('/').substringBefore('?'))
    val q = Regex("(?i)\\b(2160p|4k|1080p|720p|480p)\\b").find(n)?.value
    val src = Regex("(?i)\\b(web-?dl|webrip|blu-?ray|brrip|bdrip|hdrip|dvdrip|hdtc|hdts|hdcam|camrip|hdtv)\\b").find(n)?.value
    return listOfNotNull(q, src).joinToString(" ").ifBlank { null }
}

/** Long-press on an episode: tick or untick it, or tick everything up to it (watched somewhere else). */
private fun episodeMenu(season: live.tufan.app.model.Season, ei: Int) {
    val e = season.episodes[ei]
    val key = e.playable.progressKey
    val watched = Store.progressOf(key) >= 1f
    val options = mutableListOf<Pair<String, () -> Unit>>(
        if (watched) "Mark as unwatched" to { Store.setWatched(key, false) } else "Mark as watched" to { Store.setWatched(key, true) },
    )
    if (ei > 0) options += "Mark this and earlier episodes as watched" to { for (i in 0..ei) Store.setWatched(season.episodes[i].playable.progressKey, true) }
    live.tufan.app.ui.Nav.showMenu(e.title, *options.toTypedArray())
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun EpisodeRow(index: Int, title: String, sub: String?, progress: Float, onLongClick: () -> Unit, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Row(
        Modifier.padding(horizontal = screenPad(), vertical = 4.dp).fillMaxWidth().widthIn(max = 900.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (focused) Color.White else Tc.surface)
            .combinedClickable(interactionSource = interaction, indication = null, onLongClick = onLongClick, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("${index + 1}".padStart(2, '0'), color = if (focused) Tc.accent else Tc.faint, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = if (focused) Color.Black else Color.White, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub != null) Text(sub, color = if (focused) Color.DarkGray else Tc.muted, style = MaterialTheme.typography.bodySmall)
            if (progress in 0.01f..0.99f) {
                androidx.compose.material3.LinearProgressIndicator(
                    progress = { progress }, color = Tc.accent, trackColor = if (focused) Color.LightGray else Tc.surface3,
                    modifier = Modifier.padding(top = 6.dp).fillMaxWidth(0.6f).height(3.dp),
                )
            }
        }
        if (progress >= 1f) Icon(Icons.Filled.CheckCircle, "Watched", tint = Tc.green)
        else Icon(Icons.Filled.PlayArrow, null, tint = if (focused) Color.Black else Tc.muted)
    }
}

/** TV episode tile: a wide card with the episode number, a ✓ once watched, and a progress line. */
@Composable
private fun EpisodeCard(index: Int, title: String, sub: String?, progress: Float, show: MediaItem, focusKey: String,
                        playable: Playable? = null, want: String? = null, onPreview: (Boolean) -> Unit = {},
                        onLongClick: () -> Unit, onClick: () -> Unit) {
    var langs by remember(playable?.url) { mutableStateOf(live.tufan.app.util.AudioInfo.known(playable, playable?.label)) }
    var hasFocus by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    Column(Modifier.width(220.dp)) {
        live.tufan.app.ui.components.FocusCard(onClick, Modifier.fillMaxWidth().aspectRatio(16f / 9f), shape = RoundedCornerShape(14.dp), focusKey = focusKey, onLongClick = onLongClick,
            onFocus = { f -> hasFocus = f; onPreview(f); if (!f) playing = false }) { focused ->
            Poster(show, Modifier.fillMaxSize(), wantBackdrop = true)
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)))
            // the episode itself plays in its tile, a moment after the highlight lands on it
            if (focused && playable != null) live.tufan.app.ui.components.EpisodePreview(show, playable, Modifier.fillMaxSize(), want,
                onLangs = { if (it.isNotEmpty()) langs = it }) { playing = it }
            Text("E${index + 1}", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.TopStart).padding(8.dp).background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(6.dp)).padding(horizontal = 7.dp, vertical = 2.dp))
            if (focused && playing) Text("PREVIEW", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.5.sp,
                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(6.dp)).padding(horizontal = 7.dp, vertical = 2.dp))
            else if (progress >= 1f) Box(Modifier.align(Alignment.TopEnd).padding(8.dp).size(24.dp).background(Color.Black.copy(alpha = 0.6f), androidx.compose.foundation.shape.CircleShape),
                contentAlignment = Alignment.Center) { Icon(Icons.Filled.Check, "Watched", tint = Color.White, modifier = Modifier.size(15.dp)) }
            if (progress in 0.01f..0.99f && !(focused && playing)) Box(Modifier.align(Alignment.BottomStart).padding(horizontal = 10.dp, vertical = 9.dp).fillMaxWidth().height(4.dp)
                .background(Color.White.copy(alpha = 0.25f), RoundedCornerShape(2.dp))) {
                Box(Modifier.fillMaxWidth(progress).height(4.dp).background(Tc.accent, RoundedCornerShape(2.dp)))
            }
        }
        Text(title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 7.dp))
        // highlighted: the episode's audio languages (bold one plays first); otherwise the usual line
        Box(Modifier.height(16.dp)) {
            if (hasFocus && langs.isNotEmpty()) AudioLine(live.tufan.app.util.AudioInfo.ordered(langs, want ?: "en"), size = 11.sp)
            else if (sub != null) Text(sub, color = Color(0xFF8A8A98), fontSize = 11.sp, maxLines = 1)
        }
    }
}

/** What a server has for a series. */
data class SrvInfo(val seasons: Int, val label: String?, val ms: Long?, val dead: Boolean, val langs: List<String>, val done: Boolean)

/** A series server: name (SHOWING when it's the one being browsed), seasons and quality, speed, audio languages. */
@Composable
private fun ServerCard(name: String, what: String, status: live.tufan.app.util.ServerStatus.Status, langs: List<String>, current: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Column(
        Modifier.width(236.dp).clip(RoundedCornerShape(12.dp))
            .background(if (focused) Color.White else Color.White.copy(alpha = 0.07f))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(name, color = if (focused) Color.Black else Color.White, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            if (current) {
                Spacer(Modifier.width(8.dp))
                Text("SHOWING", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.4.sp,
                    modifier = Modifier.background(Tc.accent, RoundedCornerShape(5.dp)).padding(horizontal = 7.dp, vertical = 2.dp))
            }
        }
        Text(what.ifBlank { " " }, color = if (focused) Color(0xFF55556A) else Color(0xFF9A9AA8), fontSize = 13.sp, maxLines = 1, modifier = Modifier.padding(top = 3.dp))
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
            Box(Modifier.size(9.dp).background(status.color, androidx.compose.foundation.shape.CircleShape))
            Spacer(Modifier.width(7.dp))
            Text(status.line, color = if (focused) Color.Black else status.color, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
        Box(Modifier.padding(top = 4.dp).height(18.dp)) { if (langs.isNotEmpty()) AudioLine(langs, focused) }
    }
}

/** What the title page's Resume / Start over buttons show. */
class ResumeAt(val label: String, val progress: Float?, val startOver: String?, val note: String?, val episode: Pair<Int, Int>?)

private fun clock(ms: Long): String {
    val t = ms.coerceAtLeast(0) / 1000
    val h = t / 3600; val m = (t % 3600) / 60; val sec = t % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

/** Time left, written the way people say it: "31 min", or "1:48:21" past an hour. */
private fun leftText(ms: Long): String = if (ms >= 3_600_000) clock(ms) else "${(ms / 60_000).coerceAtLeast(1)} min"
