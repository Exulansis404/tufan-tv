package live.tufan.app.util

import android.content.Context
import android.util.Log
import live.tufan.app.model.Kind
import live.tufan.app.model.MediaItem
import live.tufan.app.sources.DirIndex
import java.io.File

/** Crash capture + a self-test used by the automated emulator check. */
object Diag {
    private const val TAG = "TufanDiag"
    private lateinit var crashFile: File

    fun install(ctx: Context) {
        crashFile = File(ctx.filesDir, "last_crash.txt")
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            runCatching { crashFile.writeText("Thread: ${t.name}\n" + Log.getStackTraceString(e)) }
            prev?.uncaughtException(t, e)
        }
    }

    /** Returns and clears the last crash report, if any. */
    fun takeCrash(): String? {
        if (!::crashFile.isInitialized || !crashFile.exists()) return null
        val s = runCatching { crashFile.readText() }.getOrNull()
        crashFile.delete()
        return s?.takeIf { it.isNotBlank() }
    }

    fun log(msg: String) { Log.i(TAG, msg) }

    fun selfTest() {
        fun check(name: String, block: () -> String) {
            try { Log.i(TAG, "PASS $name: ${block()}") } catch (t: Throwable) { Log.e(TAG, "FAIL $name", t) }
        }
        check("tidyTitle") { listOf("Jailer 2 1080p", "Avatar (2009) 1080p BluRay [Dual Audio]", "The Man with the Bag (2026) Hindi Dubbed I WEBDL").joinToString(" | ") { Names.tidyTitle(it) } }
        check("cleanTitle") { Names.cleanTitle("Baywatch.2017.720p.BluRay.x264-[YTS.AG].mp4") }
        check("dubTag") { Names.dubTag("Movie (2026) Hindi Dubbed") ?: "none" }
        check("titleKey") { Names.titleKey("The Avengers 1080p") }
        check("normalize") { live.tufan.app.data.Catalog.normalize(MediaItem("x", "r", "Jailer 2 1080p WEB-DL", Kind.MOVIE)).toString() }
        check("jsoup") { org.jsoup.Jsoup.parse("<div><a href='/a b/'>A</a></div>", "http://h/x/").select("a").first()!!.absUrl("href") }
        check("dirIndex") {
            DirIndex.parse(
                "<table><tr><td class='fb-n'><a href='/x/Movie%20(2020)/'>Movie (2020)</a></td><td class='fb-s'></td></tr></table>",
                "http://h/x/",
            ).toString()
        }
        check("shelves") { live.tufan.app.data.Catalog.files.collections.size.toString() }
    }
}
