package live.tufan.app.util

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.MetadataRetriever
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import live.tufan.app.model.Playable
import live.tufan.app.net.Http
import live.tufan.app.net.Urls
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * The audio languages of a file, as plain names ("Hindi", "English", "Kannada" …).
 * From the file name first ("1080p WEB-DL Hin+Eng"), then from the file itself (its start is read, a few hundred KB),
 * and from the player whenever a file is actually played.
 */
object AudioInfo {
    /** url → languages read from the file itself (exact). */
    private val exact = ConcurrentHashMap<String, List<String>>()
    private val gate = Semaphore(3)

    private val full = linkedMapOf(
        "english" to "English", "hindi" to "Hindi", "bangla" to "Bangla", "bengali" to "Bangla", "tamil" to "Tamil",
        "telugu" to "Telugu", "malayalam" to "Malayalam", "kannada" to "Kannada", "marathi" to "Marathi",
        "punjabi" to "Punjabi", "urdu" to "Urdu", "korean" to "Korean", "japanese" to "Japanese", "chinese" to "Chinese",
        "mandarin" to "Chinese", "cantonese" to "Chinese", "spanish" to "Spanish", "french" to "French", "german" to "German",
        "italian" to "Italian", "russian" to "Russian", "turkish" to "Turkish", "arabic" to "Arabic", "thai" to "Thai",
        "indonesian" to "Indonesian", "portuguese" to "Portuguese", "gujarati" to "Gujarati", "bhojpuri" to "Bhojpuri",
    )
    private val short = mapOf(
        "eng" to "English", "hin" to "Hindi", "ben" to "Bangla", "bng" to "Bangla", "tam" to "Tamil", "tel" to "Telugu",
        "mal" to "Malayalam", "kan" to "Kannada", "kor" to "Korean", "jap" to "Japanese", "jpn" to "Japanese",
        "chi" to "Chinese", "spa" to "Spanish", "fre" to "French", "urd" to "Urdu", "pun" to "Punjabi", "mar" to "Marathi",
    )

    /** Languages a name promises, in order. Short forms ("Hin", "Eng") count only next to another language or "+". */
    fun fromName(text: String?): List<String> {
        if (text.isNullOrBlank()) return emptyList()
        val raw = Urls.decode(text).lowercase()
        val tokens = raw.split(Regex("[^a-z]+")).filter { it.isNotBlank() }
        val out = LinkedHashSet<String>()
        tokens.forEach { t -> full[t]?.let { out += it } }
        val listy = '+' in raw || "dual" in raw || "multi" in raw || out.isNotEmpty() ||
            tokens.count { it in short } >= 2
        if (listy) tokens.forEach { t -> short[t]?.let { out += it } }
        // keep the order they appear in the name
        return out.sortedBy { n -> tokens.indexOfFirst { full[it] == n || short[it] == n }.let { if (it < 0) 999 else it } }
    }

    /** A plain name for a track's language tag or label ("hin", "hi", "Hindi DD 5.1 640kbps" → "Hindi"). */
    fun nameOf(f: Format): String? {
        f.label?.let { fromName(it).firstOrNull()?.let { n -> return n } }
        val code = f.language?.lowercase()?.substringBefore('-')?.takeIf { it.isNotBlank() && it != "und" && it != "unk" } ?: return null
        full[code]?.let { return it }
        short[code]?.let { return it }
        val d = runCatching { Locale(code).getDisplayLanguage(Locale.ENGLISH) }.getOrNull()?.takeIf { it.isNotBlank() && !it.equals(code, true) } ?: return null
        return full[d.lowercase()] ?: d
    }

    fun fromFormats(formats: List<Format>): List<String> = formats.mapNotNull { nameOf(it) }.distinct()

    /** What is known now for this version, without reading anything. */
    fun known(p: Playable?, label: String?): List<String> {
        p?.url?.let { exact[it] }?.let { return it }
        val fromLabel = fromName(label)
        if (fromLabel.isNotEmpty()) return fromLabel
        return fromName(p?.url?.substringAfterLast('/'))
    }

    fun exactFor(url: String): List<String>? = exact[url]
    fun remember(url: String, langs: List<String>) { if (langs.isNotEmpty()) exact[url] = langs }

    /** Reads the start of the file to list its audio tracks (null if it couldn't). */
    @OptIn(UnstableApi::class)
    suspend fun probe(p: Playable): List<String>? {
        if (!p.url.startsWith("http")) return null
        exact[p.url]?.let { return it }
        return gate.withPermit {
            exact[p.url] ?: withContext(Dispatchers.IO) {
                runCatching {
                    val ds = OkHttpDataSource.Factory(Http.media).setUserAgent(Http.UA)
                    if (p.headers.isNotEmpty()) ds.setDefaultRequestProperties(p.headers)
                    val fut = MetadataRetriever.retrieveMetadata(DefaultMediaSourceFactory(ds), androidx.media3.common.MediaItem.fromUri(Urls.safe(p.url)))
                    val groups = try { fut.get(10, TimeUnit.SECONDS) } catch (e: Exception) { fut.cancel(true); throw e }
                    val formats = (0 until groups.length).map { groups[it] }
                        .filter { g -> g.type == C.TRACK_TYPE_AUDIO || (g.length > 0 && androidx.media3.common.MimeTypes.isAudio(g.getFormat(0).sampleMimeType)) }
                        .flatMap { g -> (0 until g.length).map { g.getFormat(it) } }
                    val names = fromFormats(formats)
                    if (names.isNotEmpty()) exact[p.url] = names
                    names
                }.getOrNull()
            }
        }
    }

    /** The languages in display order: the one that will play first, then the rest. */
    fun ordered(langs: List<String>, wantCode: String): List<String> {
        val want = AudioLang.name(wantCode)
        val first = langs.firstOrNull { it == want }
        return if (first == null) langs else listOf(first) + langs.filter { it != first }
    }
}
