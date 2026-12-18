package fr.zakiev.player.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object ZakievColors {
    val Background = Color(0xFF0B0C0F)
    val Surface = Color(0xFF13151B)
    val SurfaceElevated = Color(0xFF1B1E26)
    val SurfaceHighlight = Color(0xFF272B35)
    val Accent = Color(0xFFFF3B1D)
    val AccentSoft = Color(0x33FF3B1D)
    val BridgeGreen = Color(0xFF22C55E)
    val TextPrimary = Color(0xFFF3F3EE)
    val TextSecondary = Color(0xFFA1A8B5)
    val TextMuted = Color(0xFF6E7584)
    val ScrimDark = Color(0xB8000000)
    val Divider = Color(0xFF272B35)
}

private val ZakievDarkScheme = darkColorScheme(
    primary = ZakievColors.Accent,
    onPrimary = Color.White,
    secondary = Color(0xFFFF6B52),
    onSecondary = Color.White,
    background = ZakievColors.Background,
    onBackground = ZakievColors.TextPrimary,
    surface = ZakievColors.Surface,
    onSurface = ZakievColors.TextPrimary,
    surfaceVariant = ZakievColors.SurfaceElevated,
    onSurfaceVariant = ZakievColors.TextSecondary,
    outline = ZakievColors.Divider,
)

private val ZakievTypography = Typography(
    headlineSmall = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 21.sp,
        letterSpacing = (-0.3).sp,
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
    ),
    titleSmall = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
    ),
    bodySmall = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
    ),
    labelSmall = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 11.sp,
    ),
)

@Composable
fun ZakievTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ZakievDarkScheme,
        typography = ZakievTypography,
        content = content,
    )
}
