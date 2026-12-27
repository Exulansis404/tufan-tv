package live.tufan.app.util

import android.content.Context
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build

/**
 * What this TV can actually decode, so versions it can't play are hidden
 * and Play picks the best version it can.
 */
object DeviceCaps {
    @Volatile private var loaded = false
    var hevc = true; private set          // H.265 / x265
    var hevc10 = true; private set        // 10-bit H.265 (most HDR rips)
    var uhd = true; private set           // can decode 3840x2160
    var uhdScreen = true; private set     // the screen itself is 4K

    fun init(ctx: Context) {
        if (loaded) return
        runCatching {
            val list = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { !it.isEncoder }
            fun decoders(mime: String) = list.filter { info -> info.supportedTypes.any { it.equals(mime, true) } }
            val h = decoders("video/hevc")
            hevc = h.isNotEmpty()
            hevc10 = h.any { info ->
                runCatching { info.getCapabilitiesForType("video/hevc").profileLevels.any { it.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10 } }.getOrDefault(false)
            }
            val anyUhd = (h + decoders("video/avc")).any { info ->
                runCatching {
                    val t = info.supportedTypes.first { it.equals("video/hevc", true) || it.equals("video/avc", true) }
                    info.getCapabilitiesForType(t).videoCapabilities?.isSizeSupported(3840, 2160) == true
                }.getOrDefault(false)
            }
            uhd = anyUhd
            val dm = (ctx.getSystemService(Context.DISPLAY_SERVICE) as android.hardware.display.DisplayManager).getDisplay(android.view.Display.DEFAULT_DISPLAY)
            uhdScreen = if (Build.VERSION.SDK_INT >= 23) dm.supportedModes.any { maxOf(it.physicalWidth, it.physicalHeight) >= 3800 } else false
        }
        loaded = true
    }

    private fun isHevc(l: String) = Regex("""x265|hevc|h\.?265""", RegexOption.IGNORE_CASE).containsMatchIn(l)
    private fun is10bit(l: String) = Regex("""10[ -]?bit|hdr|dolby ?vision|\bdv\b""", RegexOption.IGNORE_CASE).containsMatchIn(l)
    private fun is4k(l: String) = Regex("""2160|\b4k\b|uhd""", RegexOption.IGNORE_CASE).containsMatchIn(l)

    /** False when the label says it's a format this TV can't decode (it would fail or stutter). */
    fun canPlay(label: String?): Boolean {
        val l = label ?: return true
        if (isHevc(l) && !hevc) return false
        if (isHevc(l) && is10bit(l) && !hevc10) return false
        if (is4k(l) && !uhd) return false
        return true
    }

    /**
     * How good a version looks on this TV: 4K counts only on a 4K screen (on a 1080p screen it's just
     * a heavier file that buffers more), then 1080p, 720p, and so on.
     */
    fun qualityScore(label: String?): Int {
        val l = label ?: return 2
        if (ServerStatus.isCinema(l)) return -1 // a cinema recording, whatever its resolution says
        return when {
            is4k(l) -> if (uhdScreen) 5 else 1
            Regex("""1080""").containsMatchIn(l) -> 4
            Regex("""720""").containsMatchIn(l) -> 3
            Regex("""480|576|\bsd\b""", RegexOption.IGNORE_CASE).containsMatchIn(l) -> 1
            else -> 2
        }
    }
}
