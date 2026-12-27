package live.tufan.app.util

import live.tufan.app.model.MediaItem

/**
 * Which audio language a title should start in:
 * Hindi films in Hindi, Bangla films in Bangla, everything else in English when the file has English.
 * A language the viewer picked by hand for a title always wins (kept in the title's prefs).
 */
object AudioLang {
    private val words = mapOf(
        "en" to Regex("""\b(english|eng|en)\b"""),
        "hi" to Regex("""\b(hindi|hin|hi)\b"""),
        "bn" to Regex("""\b(bengali|bangla|ben|bn)\b"""),
        "ta" to Regex("""\b(tamil|tam)\b"""),
        "te" to Regex("""\b(telugu|tel)\b"""),
        "ml" to Regex("""\b(malayalam|mal)\b"""),
        "kn" to Regex("""\b(kannada|kan)\b"""),
        "ko" to Regex("""\b(korean|kor)\b"""),
        "ja" to Regex("""\b(japanese|jpn|jap)\b"""),
        "zh" to Regex("""\b(chinese|mandarin|cantonese|chi|zho)\b"""),
        "es" to Regex("""\b(spanish|spa)\b"""),
        "fr" to Regex("""\b(french|fre|fra)\b"""),
        "ur" to Regex("""\b(urdu|urd)\b"""),
    )
    private val names = mapOf("en" to "English", "hi" to "Hindi", "bn" to "Bangla", "ta" to "Tamil", "te" to "Telugu",
        "ml" to "Malayalam", "kn" to "Kannada", "ko" to "Korean", "ja" to "Japanese", "zh" to "Chinese",
        "es" to "Spanish", "fr" to "French", "ur" to "Urdu")

    /** "hi", "bn" or "en": the language to start in. [orig] is the film's original language when known. */
    fun want(item: MediaItem, orig: String?): String {
        when (orig) {
            "hi" -> return "hi"
            "bn" -> return "bn"
            null -> {}
            else -> return "en"
        }
        // not known: go by the site's category ("Hindi Movies", "Bangla", "English & Foreign Hindi Dubbed" …)
        val t = listOfNotNull(item.group, item.subtitle).joinToString(" ").lowercase()
        val foreign = "dubbed" in t || "english" in t || "foreign" in t || "hollywood" in t
        return when {
            !foreign && (Regex("""bangla|bengali|kolkata""").containsMatchIn(t)) -> "bn"
            !foreign && (Regex("""hindi|bollywood""").containsMatchIn(t)) -> "hi"
            else -> "en"
        }
    }

    fun matches(trackLabel: String, code: String): Boolean = words[code]?.containsMatchIn(trackLabel.lowercase()) == true

    /** Languages a file name promises, e.g. "1080p BluRay Hin+Eng" → [Hindi, English]. Empty when it says nothing. */
    fun fromName(text: String): List<String> {
        val t = text.lowercase().replace('+', ' ').replace('-', ' ').replace('.', ' ').replace('_', ' ')
        val found = words.filterKeys { it != "en" || Regex("""\b(english|eng)\b""").containsMatchIn(t) }
            .filter { (k, r) -> if (k == "hi") Regex("""\b(hindi|hin)\b""").containsMatchIn(t) else if (k == "bn") Regex("""\b(bengali|bangla|ben)\b""").containsMatchIn(t) else r.containsMatchIn(t) }
            .keys.mapNotNull { names[it] }
        return found
    }

    fun name(code: String) = names[code] ?: code
}
