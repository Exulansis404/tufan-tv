package live.tufan.app.data

import android.content.Context
import live.tufan.app.model.MediaItem
import org.json.JSONArray
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * The Home rows from the last visit, so Home can show them the moment the network answers
 * instead of waiting for every site to send its lists again. Fresh lists replace them quietly.
 */
object HomeCache {
    private var dir: File? = null
    private val rows = ConcurrentHashMap<String, List<MediaItem>>()
    @Volatile var loaded = false
        private set

    /** Reads the saved rows in the background. */
    fun init(ctx: Context) {
        val d = File(ctx.filesDir, "home_cache").apply { mkdirs() }
        dir = d
        Thread {
            runCatching {
                d.listFiles()?.forEach { f ->
                    if (!f.name.endsWith(".json")) return@forEach
                    val a = JSONArray(f.readText())
                    val list = (0 until a.length()).mapNotNull { i -> runCatching { MediaItem.fromJson(a.getJSONObject(i)) }.getOrNull() }
                    if (list.isNotEmpty()) rows[f.name.removeSuffix(".json")] = list
                }
            }
            loaded = true
        }.apply { isDaemon = true; priority = Thread.MAX_PRIORITY }.start()
    }

    fun get(key: String): List<MediaItem> = rows[key].orEmpty()

    /** Every title from the saved rows (for the screensaver). */
    fun allItems(): List<MediaItem> = rows.values.flatten().distinctBy { it.key }

    fun put(key: String, items: List<MediaItem>) {
        val list = items.take(30)
        if (list.isEmpty()) return
        if (rows[key]?.map { it.key } == list.map { it.key }) return
        rows[key] = list
        val d = dir ?: return
        Thread {
            runCatching {
                val a = JSONArray().also { arr -> list.forEach { arr.put(it.toJson()) } }
                val tmp = File(d, "$key.tmp")
                tmp.writeText(a.toString())
                tmp.renameTo(File(d, "$key.json"))
            }
        }.apply { isDaemon = true }.start()
    }

    fun clear() {
        rows.clear()
        dir?.listFiles()?.forEach { it.delete() }
    }
}
