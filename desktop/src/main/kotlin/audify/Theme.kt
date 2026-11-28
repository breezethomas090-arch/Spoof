package audify

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val Violet = Color(0xFF8B5CF6)
val Pink = Color(0xFFEC4899)
val BrandBrush = Brush.linearGradient(listOf(Violet, Pink))
val SpotifyBrush = Brush.linearGradient(listOf(Color(0xFF1ED760), Color(0xFF0F7A37)))
val YtMusicBrush = Brush.linearGradient(listOf(Color(0xFFFF3B30), Color(0xFFB3001B)))
val Panel = Color(0xFF121212)

private val Scheme = darkColorScheme(
    primary = Color(0xFFB79CFF),
    onPrimary = Color(0xFF1A0B3D),
    primaryContainer = Color(0xFF2A1D52),
    onPrimaryContainer = Color(0xFFE9DDFF),
    secondary = Color(0xFFF48FC4),
    secondaryContainer = Color(0xFF1C1C1C),
    onSecondaryContainer = Color(0xFFEDEDED),
    background = Color.Black,
    onBackground = Color(0xFFF2F2F2),
    surface = Color.Black,
    onSurface = Color(0xFFF2F2F2),
    surfaceVariant = Color(0xFF1A1A1A),
    onSurfaceVariant = Color(0xFFA7A7A7),
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF0B0B0B),
    surfaceContainer = Color(0xFF121212),
    surfaceContainerHigh = Color(0xFF1C1C1C),
    surfaceContainerHighest = Color(0xFF2A2A2A),
    outline = Color(0xFF3A3A3A),
    outlineVariant = Color(0xFF282828),
    error = Color(0xFFFF8A80),
)

private val Type = Typography().let { t ->
    t.copy(
        headlineLarge = t.headlineLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
        headlineMedium = t.headlineMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
        headlineSmall = t.headlineSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.25).sp),
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.Bold),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        titleSmall = t.titleSmall.copy(fontWeight = FontWeight.Medium),
    )
}

@Composable
fun AudifyTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Scheme, typography = Type, content = content)
}

/** The Audify mark: five rounded sound-wave bars in the brand gradient. */
@Composable
fun LogoMark(size: Dp, brush: Brush = BrandBrush) {
    Canvas(Modifier.size(size)) {
        val heights = floatArrayOf(0.38f, 0.72f, 1f, 0.6f, 0.3f)
        val gap = this.size.width / 5f
        val barW = gap * 0.56f
        heights.forEachIndexed { i, h ->
            val barH = this.size.height * h
            drawRoundRect(
                brush = brush,
                topLeft = Offset(gap * i + (gap - barW) / 2f, (this.size.height - barH) / 2f),
                size = Size(barW, barH),
                cornerRadius = CornerRadius(barW / 2f, barW / 2f),
            )
        }
    }
}

@Composable
fun Wordmark(modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        LogoMark(26.dp)
        Spacer(Modifier.width(10.dp))
        Text(
            "audify",
            style = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Black, letterSpacing = (-1).sp),
            color = MaterialTheme.colorScheme.onBackground,
        )
    }
}
