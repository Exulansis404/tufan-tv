package live.tufan.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object Tc {
    val bg = Color(0xFF0B0B10)
    val surface = Color(0xFF15151D)
    val surface2 = Color(0xFF1F1F2A)
    val surface3 = Color(0xFF2A2A37)
    val accent = Color(0xFFE2232E)
    val accentSoft = Color(0xFFFF5A64)
    val text = Color(0xFFF4F4F7)
    val muted = Color(0xFF9EA2B0)
    val faint = Color(0xFF5F6372)
    val gold = Color(0xFFF5C518)
    val green = Color(0xFF34C77B)
}

/** True when running on a TV (D-pad navigation, 10-foot layout). */
val LocalIsTv = staticCompositionLocalOf { false }

private val scheme = darkColorScheme(
    primary = Tc.accent,
    onPrimary = Color.White,
    secondary = Tc.accentSoft,
    background = Tc.bg,
    onBackground = Tc.text,
    surface = Tc.surface,
    onSurface = Tc.text,
    surfaceVariant = Tc.surface2,
    onSurfaceVariant = Tc.muted,
    outline = Tc.surface3,
)

private val typo = Typography(
    displaySmall = TextStyle(fontSize = 34.sp, fontWeight = FontWeight.Black, letterSpacing = (-0.5).sp),
    headlineMedium = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Bold),
    headlineSmall = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(fontSize = 19.sp, fontWeight = FontWeight.Bold),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontSize = 13.5.sp, lineHeight = 19.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
    labelSmall = TextStyle(fontSize = 10.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.4.sp),
)

@Composable
fun TufanTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, typography = typo) {
        // Text defaults to white everywhere (without this, plain Text renders black).
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.material3.LocalContentColor provides Tc.text,
            content = content,
        )
    }
}
