package live.tufan.app.util

import java.util.Locale

/** Turns messy release/file names into clean titles, years and quality labels. */
object Names {
    private val videoExt = setOf(
        "mp4", "mkv", "avi", "m4v", "mov", "wmv", "flv", "webm", "mpg", "mpeg", "ts", "m2ts", "vob", "3gp", "divx", "m3u8"
    )
    private val subExt = setOf("srt", "vtt", "ass", "ssa")
    private val imageExt = setOf("jpg", "jpeg", "png", "webp")

    fun ext(name: String): String = name.substringBefore('?').substringAfterLast('.', "").lowercase(Locale.ROOT)
    fun isVideo(name: String) = ext(name) in videoExt
    fun isSubtitle(name: String) = ext(name) in subExt
    fun isImage(name: String) = ext(name) in imageExt

    private val yearRx = Regex("""(?<![0-9])(19[2-9][0-9]|20[0-4][0-9])(?![0-9])""")
    private val qualityRx = Regex("""(?i)\b(2160p|4k|uhd|1080p|720p|480p|360p)\b""")
    private val junkRx = Regex(
        """(?i)\b(2160p|1080p|720p|480p|360p|4k|uhd|hdr10?|dv|bluray|blu-ray|brrip|bdrip|web-?dl|webrip|web|hdrip|dvdrip|dvdscr|hdtv|hdtc|hdcam|camrip|cam|x264|x265|h\.?264|h\.?265|hevc|avc|10bit|8bit|aac(2\.0|5\.1)?|ac3|dts|ddp?\d?\.?\d?|atmos|esub|esubs|msubs|dual audio|multi audio|dual|org|hq|uncut|extended|remastered|proper|repack|yts(\.[a-z]+)?|yify|rarbg|psa|pahe|mkvcbox|mkvc|ftbd\.net|ft bd\.net|hindi|english|bangla|tamil|telugu|eng|hin)\b"""
    )

    fun year(s: String): String? = yearRx.findAll(s).lastOrNull()?.value

    fun quality(s: String): String? {
        val q = qualityRx.find(s)?.value?.lowercase(Locale.ROOT) ?: return null
        return when (q) {
            "4k", "uhd", "2160p" -> "4K"
            else -> q.uppercase(Locale.ROOT).replace("P", "p")
        }
    }

    /** "Avatar.2009.EXTENDED.1080p.BluRay.x264-[YTS].mkv" -> "Avatar" */
    fun cleanTitle(raw: String): String {
        var s = raw.trim()
        val e = ext(s)
        if (e in videoExt || e in subExt || e in imageExt || e == "rar" || e == "zip") s = s.substringBeforeLast('.')
        s = s.replace('_', ' ')
        // dots used as spaces
        if (s.count { it == '.' } >= 2 && !s.contains(' ')) s = s.replace('.', ' ')
        // cut at the (last) year if present, so "Blade Runner 2049 (2017)" keeps 2049
        val y = yearRx.findAll(s).lastOrNull()
        if (y != null && y.range.first > 1) {
            s = s.substring(0, y.range.first)
        }
        s = s.replace(Regex("""\[[^\]]*\]"""), " ")
            .replace(Regex("""\{[^}]*\}"""), " ")
            .replace(Regex("""\(\s*\)"""), " ")
        s = junkRx.replace(s, " ")
        s = dropLanguages(s)
        s = s.replace(Regex("""[(\[]\s*$"""), "")
        s = s.replace(Regex("""\s+-\s*$"""), "")
        s = s.replace(Regex("""\s{2,}"""), " ").trim(' ', '-', '.', '(', '[', ',', '|')
        return if (s.isBlank()) raw.substringBeforeLast('.').trim() else s
    }

    private val tidyRx = Regex(
        """(?i)(?<![a-z])(2160p|1080p|720p|480p|360p|4k|uhd|hdr10\+?|hdr|web-?dl|web-?rip|webrip|blu-?ray|brrip|bdrip|hdrip|dvdrip|dvdscr|hdtv|hdtc|hd-?cam|camrip|pre-?dvd|x264|x265|h\.?264|h\.?265|hevc|10-?bit|esubs?|msubs?|dual[ -]audio|multi[ -]audio|full movie|org audio|uncut|extended cut|extended|remastered)(?![a-z])"""
    )

    // language tags stuck to a title by some servers: "King Hin+Tam+Tel", "Movie (Hindi-English)", "Film [Tam/Tel]"
    private const val LANG = "hin|hindi|tam|tamil|tel|telugu|eng|english|ben|bangla|bengali|mal|malayalam|kan|kannada|kor|korean|jap|japanese|chi|chinese|urd|urdu|pun|punjabi|mar|marathi|guj|gujarati|spa|spanish|fre|french"
    private val langGroupRx = Regex("""(?i)\(?\b($LANG)(\s*[+&/,-]\s*($LANG)\b)+\)?""")
    private val langParenRx = Regex("""(?i)\(\s*($LANG)\s*\)""")
    fun dropLanguages(s: String): String = langParenRx.replace(langGroupRx.replace(s, " "), " ")

    private val dubRx = Regex("""(?i)\(?\b((hindi|bangla|bengali|english|tamil|telugu|korean|multi)\s+)?dubbed\b\)?""")

    /** "Hindi Dubbed" etc. if the raw title says so. */
    fun dubTag(raw: String): String? = dubRx.find(raw)?.value?.trim('(', ')', ' ')
        ?.split(' ')?.joinToString(" ") { w -> w.lowercase(Locale.ROOT).replaceFirstChar { it.uppercase() } }

    /**
     * Display title for catalogue items: strips resolution / release tags and a trailing
     * "(2024)" but, unlike [cleanTitle], never cuts real words or numbers out of the name.
     */
    fun tidyTitle(raw: String): String {
        var s = raw.replace('_', ' ').trim()
        s = s.replace(Regex("""\[[^\]]*\]"""), " ").replace(Regex("""\{[^}]*\}"""), " ")
        s = s.replace(Regex("""\(\(?\s*(19|20)\d{2}\s*\)?\)"""), " ")
        s = s.replace(Regex("""\s+I\s+.*$"""), " ")              // "Movie I Hindi Dubbed I WEBDL"
        s = s.replace(Regex("""(?i)\(?\s*TV (Series|Mini-?Series|Show)[^)]*\)?"""), " ")
        s = s.replace(Regex("""(?i)\s+(Season|S)\s*\d{1,2}\b.*$"""), " ")
        s = tidyRx.replace(s, " ")
        s = dubRx.replace(s, " ")
        s = dropLanguages(s)
        s = s.replace(Regex("""\(\s*\)"""), " ")
        s = s.replace(Regex("""\s{2,}"""), " ").trim(' ', '-', '|', '·', ',', '.', ':')
        return s.ifBlank { raw.trim() }
    }

    /** Key used to merge the same title found on different servers. */
    fun titleKey(title: String): String = mergeKey(tidyTitle(title), null).removeSuffix("|")

    fun mergeKey(title: String, year: String?): String {
        val t = title.lowercase(Locale.ROOT)
            .replace("&", "and")
            .replace(Regex("""[^a-z0-9]+"""), "")
            .removePrefix("the")
        return t + "|" + (year ?: "")
    }

    /** Episode number from names like "S01E05", "1x05", "Episode 5", "E05". */
    fun episodeNumber(s: String): Int? {
        Regex("""(?i)s\d{1,2}\s*e(\d{1,3})""").find(s)?.let { return it.groupValues[1].toInt() }
        Regex("""(?i)\b\d{1,2}x(\d{1,3})\b""").find(s)?.let { return it.groupValues[1].toInt() }
        Regex("""(?i)(?:episode|ep|e)[\s.:_-]*(\d{1,3})\b""").find(s)?.let { return it.groupValues[1].toInt() }
        return null
    }

    fun seasonNumber(s: String): Int? {
        Regex("""(?i)season[\s._-]*(\d{1,2})""").find(s)?.let { return it.groupValues[1].toInt() }
        Regex("""(?i)\bs(\d{1,2})(?:e\d|\b)""").find(s)?.let { return it.groupValues[1].toInt() }
        return null
    }

    fun humanSize(bytes: Long?): String? {
        if (bytes == null || bytes <= 0) return null
        val gb = bytes / 1024.0 / 1024.0 / 1024.0
        return if (gb >= 1) String.format(Locale.US, "%.2f GB", gb)
        else String.format(Locale.US, "%.0f MB", bytes / 1024.0 / 1024.0)
    }

    fun stripHtml(s: String?): String? {
        if (s == null) return null
        val t = org.jsoup.Jsoup.parse(s).text().trim()
        return t.ifBlank { null }
    }
}
