package live.tufan.app.util

import androidx.compose.ui.graphics.Color
import live.tufan.app.data.Store

/**
 * How a server is doing for a video, in words people understand: Smooth, Slow (may buffer), Lagging
 * (buffering right now) or Not answering, with its speed and a colour.
 */
object ServerStatus {
    val Green = Color(0xFF3ECF73)
    val Amber = Color(0xFFF2C66D)
    val Red = Color(0xFFE5484D)
    val Grey = Color(0xFF8A8A98)

    enum class Level { SMOOTH, SLOW, LAGGING, DOWN, UNKNOWN }
    data class Status(val level: Level, val word: String, val speed: String?) {
        val color: Color get() = when (level) { Level.SMOOTH -> Green; Level.SLOW, Level.LAGGING -> Amber; Level.DOWN -> Red; Level.UNKNOWN -> Grey }
        /** "9.4 MB/s · Smooth" */
        val line: String get() = listOfNotNull(speed, word).joinToString(" · ")
    }

    /** About how many MB/s a version needs to play without stopping, by its picture size. */
    fun needMBs(label: String?, height: Int = 0): Double = when {
        height >= 1800 || (label != null && Regex("""2160|\b4k\b|uhd""", RegexOption.IGNORE_CASE).containsMatchIn(label)) -> 3.5
        height >= 900 || (label != null && label.contains("1080")) -> 1.5
        height >= 600 || (label != null && label.contains("720")) -> 0.8
        else -> 1.0
    }

    fun mbs(bps: Long) = bps / 8.0 / 1_000_000
    fun speedText(mbs: Double) = String.format(java.util.Locale.US, "%.1f MB/s", mbs)

    /** The last real speed seen from this server in the past day, in MB/s. */
    fun known(server: String): Double? =
        Store.speeds()[server]?.takeIf { System.currentTimeMillis() - it.second < 24 * 3600_000L }?.first?.let { mbs(it) }

    /** For a server that isn't playing: from its last real speed, else how quickly it answers. */
    fun forServer(server: String, label: String?, answerMs: Long? = null, dead: Boolean = false): Status {
        if (dead || answerMs == -1L) return Status(Level.DOWN, "Not answering", null)
        val k = known(server)
        val need = needMBs(label)
        return when {
            k != null && k < need -> Status(Level.SLOW, "Slow · may buffer", speedText(k))
            k != null -> Status(Level.SMOOTH, "Smooth", speedText(k))
            answerMs != null && answerMs > 600 -> Status(Level.SLOW, "Slow to answer", "$answerMs ms")
            answerMs != null -> Status(Level.UNKNOWN, "Answers quickly", "$answerMs ms")
            else -> Status(Level.UNKNOWN, "Not tried yet", null)
        }
    }

    /** For the server playing right now, from its live speed. */
    fun live(speedBps: Long, buffering: Boolean, recentStalls: Int, label: String?, height: Int): Status {
        val m = mbs(speedBps)
        val need = needMBs(label, height)
        val sp = if (speedBps > 0) speedText(m) else null
        return when {
            buffering && sp != null -> Status(Level.LAGGING, "lagging", sp)
            buffering -> Status(Level.LAGGING, "loading", null)
            speedBps <= 0 -> Status(Level.UNKNOWN, "measuring", null)
            m < need || recentStalls >= 2 -> Status(Level.SLOW, "slow", sp)
            else -> Status(Level.SMOOTH, if (m >= need * 3) "fast" else "smooth", sp)
        }
    }

    /** A cinema recording (camera or telesync), whatever resolution its name claims. */
    private val cinemaRx = Regex("""(?i)(?<![a-z])(hd-?cam(rip)?|cam-?rip|hd-?ts|hd-?tc|tele-?sync|tele-?cine|pre-?dvd(rip)?|hq-?cam|hd-?tc|\bcam\b)(?![a-z])""")
    fun isCinema(text: String?): Boolean = text != null && cinemaRx.containsMatchIn(text)
}
