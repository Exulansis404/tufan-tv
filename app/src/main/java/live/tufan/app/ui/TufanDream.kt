package live.tufan.app.ui

import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.service.dreams.DreamService
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import coil.imageLoader
import coil.request.ImageRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import live.tufan.app.R
import live.tufan.app.data.HomeCache
import live.tufan.app.data.Meta
import live.tufan.app.model.Kind

/**
 * Tufan's screensaver: big pictures of titles on your servers, one after another with a slow zoom,
 * and their names. Chosen in the TV's own Settings > Screensaver.
 */
class TufanDream : DreamService() {
    private var scope: CoroutineScope? = null
    private lateinit var images: Array<ImageView>
    private lateinit var title: TextView
    private lateinit var sub: TextView
    private var front = 0

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = false
        isFullscreen = true
        val d = resources.displayMetrics.density
        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        images = Array(2) {
            ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; alpha = 0f }.also { root.addView(it, FrameLayout.LayoutParams(-1, -1)) }
        }
        // darken the left and bottom so the words read well
        root.addView(View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0xE6000000.toInt(), 0x66000000, 0x00000000))
        }, FrameLayout.LayoutParams(-1, -1))
        root.addView(View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0xCC000000.toInt(), 0x00000000))
        }, FrameLayout.LayoutParams(-1, (260 * d).toInt(), Gravity.BOTTOM))
        val words = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        title = TextView(this).apply { setTextColor(Color.WHITE); textSize = 34f; typeface = Typeface.DEFAULT_BOLD; maxLines = 2 }
        sub = TextView(this).apply { setTextColor(0xFFC9C9D3.toInt()); textSize = 16f }
        words.addView(title); words.addView(sub)
        root.addView(words, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START).apply {
            leftMargin = (56 * d).toInt(); bottomMargin = (52 * d).toInt(); rightMargin = (360 * d).toInt()
        })
        root.addView(ImageView(this).apply { setImageResource(R.drawable.logo_full); alpha = 0.85f; adjustViewBounds = true },
            FrameLayout.LayoutParams(-2, (34 * d).toInt(), Gravity.BOTTOM or Gravity.END).apply { rightMargin = (56 * d).toInt(); bottomMargin = (56 * d).toInt() })
        setContentView(root)
    }

    override fun onDreamingStarted() {
        super.onDreamingStarted()
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        scope = s
        s.launch {
            val items = HomeCache.allItems().shuffled().take(30)
            if (items.isEmpty()) { title.text = "Tufan"; sub.text = "Open Tufan once to fill the screensaver with titles"; return@launch }
            var i = 0
            while (true) {
                val it = items[i % items.size]; i++
                // the widest picture TMDB has for it, or the server's own
                val art = runCatching { Meta.lookup(it.title, it.year, it.kind, full = true)?.backdrop }.getOrNull() ?: it.backdrop ?: it.poster
                if (art == null) continue
                val result = imageLoader.execute(ImageRequest.Builder(this@TufanDream).data(art).allowHardware(false).build())
                val drawable = result.drawable ?: continue
                val next = images[1 - front]
                next.setImageDrawable(drawable)
                next.scaleX = 1f; next.scaleY = 1f
                next.animate().alpha(1f).setDuration(1500).start()
                next.animate().scaleX(1.08f).scaleY(1.08f).setDuration(11_000).start()
                images[front].animate().alpha(0f).setDuration(1500).start()
                front = 1 - front
                title.text = it.title
                sub.text = listOfNotNull(it.year, if (it.kind == Kind.SERIES) "Series" else "Movie", "On your Tufan servers").joinToString("  ·  ")
                delay(10_000)
            }
        }
    }

    override fun onDreamingStopped() {
        scope?.cancel(); scope = null
        super.onDreamingStopped()
    }
}
