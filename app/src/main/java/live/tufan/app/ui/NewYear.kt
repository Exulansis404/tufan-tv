package live.tufan.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import live.tufan.app.BuildConfig
import live.tufan.app.ui.components.PillButton
import live.tufan.app.ui.theme.LocalIsTv
import live.tufan.app.ui.theme.Tc
import java.util.Calendar
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

val NewYearGold = Color(0xFFF2C66D)

/** 31 December to 7 January, by the device's own date. */
fun isNewYearSeason(): Boolean {
    val c = Calendar.getInstance()
    val m = c.get(Calendar.MONTH); val d = c.get(Calendar.DAY_OF_MONTH)
    return (m == Calendar.DECEMBER && d >= 31) || (m == Calendar.JANUARY && d <= 7)
}

/** The year being welcomed: next year on 31 December, this year in January. */
fun newYearNumber(): Int {
    val c = Calendar.getInstance()
    return c.get(Calendar.YEAR) + if (c.get(Calendar.MONTH) == Calendar.DECEMBER) 1 else 0
}

/** Slowly twinkling gold, white and red sparkles plus four soft firework bursts, kept away from the middle. */
@Composable
fun NewYearSparkles(modifier: Modifier = Modifier, clearCentre: Boolean = true) {
    val t by rememberInfiniteTransition(label = "sparkle").animateFloat(
        0f, 1f, infiniteRepeatable(tween(5000, easing = LinearEasing), RepeatMode.Restart), label = "t",
    )
    val dots = remember {
        val r = java.util.Random(2027)
        List(70) { floatArrayOf(r.nextFloat(), r.nextFloat(), 1.2f + r.nextFloat() * 1.8f, r.nextFloat(), r.nextInt(4).toFloat()) }
    }
    Canvas(modifier.fillMaxSize()) {
        val colours = listOf(NewYearGold, NewYearGold, Color.White, Color(0xFFFF8A8A))
        dots.forEach { (x, y, rad, phase, ci) ->
            if (clearCentre && x in 0.3f..0.7f && y in 0.28f..0.72f) return@forEach
            val a = 0.25f + 0.55f * (0.5f + 0.5f * sin(2 * PI * (t + phase)).toFloat())
            val c = colours[ci.toInt()]
            val p = Offset(x * size.width, y * size.height)
            drawCircle(c.copy(alpha = a * 0.35f), rad.dp.toPx() * 2.6f, p)
            drawCircle(c.copy(alpha = a), rad.dp.toPx(), p)
        }
        fun burst(cx: Float, cy: Float, radius: Float, c: Color, rays: Int, base: Float, phase: Float) {
            val pulse = 0.65f + 0.35f * (0.5f + 0.5f * sin(2 * PI * (t + phase)).toFloat())
            for (i in 0 until rays) {
                val ang = 2 * PI * i / rays
                listOf(0.45f, 0.7f, 1f).forEachIndexed { k, f ->
                    val p = Offset(cx + cos(ang).toFloat() * radius * f, cy + sin(ang).toFloat() * radius * f)
                    drawCircle(c.copy(alpha = base * (1 - k * 0.25f) * pulse), (1f + k * 0.5f).dp.toPx(), p)
                }
            }
        }
        burst(size.width * 0.15f, size.height * 0.21f, size.minDimension * 0.12f, NewYearGold, 14, 0.55f, 0f)
        burst(size.width * 0.85f, size.height * 0.24f, size.minDimension * 0.10f, Color(0xFFFF8A8A), 14, 0.5f, 0.3f)
        burst(size.width * 0.82f, size.height * 0.78f, size.minDimension * 0.08f, NewYearGold, 12, 0.4f, 0.6f)
        burst(size.width * 0.18f, size.height * 0.79f, size.minDimension * 0.075f, Color.White, 12, 0.35f, 0.8f)
    }
}

/** "What's new in Tufan 1.1": shown once, after the update, when the startup screen has gone. */
object WhatsNew {
    val show = mutableStateOf(false)

    fun check(ctx: android.content.Context) {
        val prefs = ctx.getSharedPreferences("tufan", android.content.Context.MODE_PRIVATE)
        if (prefs.getBoolean("seen_1_1", false) || !BuildConfig.VERSION_NAME.startsWith("1.1")) return
        // only for people updating from 1.0 (a fresh install has nothing "new" to compare with)
        val existing = prefs.all.size > 4
        if (!existing) { prefs.edit().putBoolean("seen_1_1", true).apply(); return }
        show.value = true
    }

    fun dismiss(ctx: android.content.Context) {
        show.value = false
        ctx.getSharedPreferences("tufan", android.content.Context.MODE_PRIVATE).edit().putBoolean("seen_1_1", true).apply()
    }
}

private class Feature(val icon: ImageVector, val title: String, val text: String)

private val features = listOf(
    Feature(Icons.Filled.VolumeUp, "Audio boost", "Quiet movies louder, dialogue clearer"),
    Feature(Icons.Filled.Bookmark, "My List on Home", "Hold OK on any poster to save it"),
    Feature(Icons.Filled.PlayArrow, "Next episode", "Up next plays during the credits"),
    Feature(Icons.Filled.Replay, "Start over", "Plus the clock and Ends at in the player"),
    Feature(Icons.Filled.Search, "Smarter search", "Find by actor, forgives spelling"),
    Feature(Icons.Filled.Subtitles, "Online subtitles", "Download subtitles when a file has none"),
    Feature(Icons.Filled.LiveTv, "Recent channels", "Press 0 to flip back to the last one"),
    Feature(Icons.Filled.Dns, "Fewer dead ends", "Switches to a working server by itself"),
)

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun WhatsNewOverlay(splashGone: Boolean) {
    if (!WhatsNew.show.value || !splashGone) return
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val tv = LocalIsTv.current
    val focus = remember { FocusRequester() }
    BackHandler { WhatsNew.dismiss(ctx) }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(150); runCatching { focus.requestFocus() } }
    Box(
        // a full screen of its own: taps don't fall through, and the highlight can't wander behind it
        Modifier.fillMaxSize()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
            .focusProperties { exit = { FocusRequester.Cancel } }
            .focusGroup(),
    ) {
        Box(Modifier.fillMaxSize().background(Tc.bg))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF241A2E), Tc.bg), endY = 900f)))
        if (isNewYearSeason()) NewYearSparkles(clearCentre = false, modifier = Modifier.fillMaxSize().padding(bottom = 400.dp))
        Column(
            Modifier.fillMaxSize().padding(horizontal = if (tv) 80.dp else 20.dp, vertical = if (tv) 40.dp else 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (isNewYearSeason()) Text("HAPPY NEW YEAR ${newYearNumber()}", color = NewYearGold, fontSize = 14.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
            Text("What's new in Tufan 1.1", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.ExtraBold, fontSize = if (tv) 40.sp else 26.sp)
            Text("Everything we added this month, in one place", color = Tc.muted, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(if (tv) 28.dp else 16.dp))
            val perRow = if (tv) 4 else 2
            Column(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                features.chunked(perRow).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.fillMaxWidth()) {
                        row.forEach { f ->
                            Column(
                                Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = 0.06f)).padding(if (tv) 18.dp else 12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(Tc.accent.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                                    Icon(f.icon, null, tint = Color(0xFFFF6B6B), modifier = Modifier.size(22.dp))
                                }
                                Text(f.title, fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 1)
                                Text(f.text, color = Tc.muted, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(if (tv) 28.dp else 16.dp))
            PillButton("Let's watch", onClick = { WhatsNew.dismiss(ctx) }, icon = Icons.Filled.PlayArrow, modifier = Modifier.focusRequester(focus).widthIn(min = 180.dp))
        }
    }
}
