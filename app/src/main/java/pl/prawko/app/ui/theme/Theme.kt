package pl.prawko.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pl.prawko.app.R

object PrawkoPalette {
    val Ink = Color(0xFF142640)
    val Forest = Color(0xFF225D4B)
    val Hero = Color(0xFF10253D)
    val HeroRaised = Color(0xFF293F54)
    val HeroMuted = Color(0xFFBED0DD)
    val Mint = Color(0xFFBDEFD2)
}

private val LightColors = lightColorScheme(
    primary = PrawkoPalette.Forest,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFC9EDDB),
    onPrimaryContainer = Color(0xFF14352B),
    inversePrimary = PrawkoPalette.Mint,
    secondary = Color(0xFF475D4A),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDEF3E8),
    onSecondaryContainer = Color(0xFF164231),
    tertiary = Color(0xFF385C75),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFD9ECFA),
    onTertiaryContainer = Color(0xFF17394F),
    background = Color(0xFFF4F7FA),
    onBackground = PrawkoPalette.Ink,
    surface = Color.White,
    onSurface = PrawkoPalette.Ink,
    surfaceVariant = Color(0xFFEBEFEA),
    onSurfaceVariant = Color(0xFF46564F),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF7F9FC),
    surfaceContainer = Color(0xFFEDF2F6),
    surfaceContainerHigh = Color(0xFFE8EEF3),
    surfaceContainerHighest = Color(0xFFE0E8EF),
    surfaceDim = Color(0xFFDCE5DA),
    surfaceBright = Color.White,
    inverseSurface = PrawkoPalette.Hero,
    inverseOnSurface = Color(0xFFEDF4F7),
    outline = Color(0xFF6B7D71),
    outlineVariant = Color(0xFFD7E1E9),
)

private val DarkColors = darkColorScheme(
    primary = PrawkoPalette.Mint,
    onPrimary = Color(0xFF102C25),
    primaryContainer = Color(0xFF234A3D),
    onPrimaryContainer = Color(0xFFD8F5E5),
    inversePrimary = PrawkoPalette.Forest,
    secondary = Color(0xFFC2D5BE),
    onSecondary = Color(0xFF223527),
    secondaryContainer = Color(0xFF234236),
    onSecondaryContainer = Color(0xFFD9F4E3),
    tertiary = Color(0xFFA6CFEA),
    onTertiary = Color(0xFF143247),
    tertiaryContainer = Color(0xFF263E51),
    onTertiaryContainer = Color(0xFFD6ECF9),
    background = Color(0xFF101B2A),
    onBackground = Color(0xFFE9F1F6),
    surface = Color(0xFF182637),
    onSurface = Color(0xFFE9F1F6),
    surfaceVariant = Color(0xFF24343E),
    onSurfaceVariant = Color(0xFFBFCCD2),
    surfaceContainerLowest = Color(0xFF0F1920),
    surfaceContainerLow = Color(0xFF16242E),
    surfaceContainer = Color(0xFF1C2B35),
    surfaceContainerHigh = Color(0xFF23333D),
    surfaceContainerHighest = Color(0xFF2B3B44),
    surfaceDim = Color(0xFF101C25),
    surfaceBright = Color(0xFF303F49),
    inverseSurface = Color(0xFFE9F1F6),
    inverseOnSurface = PrawkoPalette.Ink,
    outline = Color(0xFF879A98),
    outlineVariant = Color(0xFF35465B),
)

private val DmSans = FontFamily(
    Font(R.font.dm_sans_400, FontWeight.Normal),
    Font(R.font.dm_sans_500, FontWeight.Medium),
    Font(R.font.dm_sans_600, FontWeight.SemiBold),
    Font(R.font.dm_sans_700, FontWeight.Bold),
)

private fun textStyle(
    weight: FontWeight,
    size: Int,
    lineHeight: Int,
    tracking: Double = 0.0,
) = TextStyle(
    fontFamily = DmSans,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = lineHeight.sp,
    letterSpacing = tracking.sp,
)

private val PrawkoTypography = Typography(
    displayLarge = textStyle(FontWeight.Bold, 54, 58, -2.4),
    displayMedium = textStyle(FontWeight.Bold, 46, 50, -1.9),
    displaySmall = textStyle(FontWeight.Bold, 38, 42, -1.45),
    headlineLarge = textStyle(FontWeight.Bold, 32, 36, -1.0),
    headlineMedium = textStyle(FontWeight.Bold, 28, 32, -0.75),
    headlineSmall = textStyle(FontWeight.Bold, 24, 28, -0.55),
    titleLarge = textStyle(FontWeight.Bold, 22, 27, -0.45),
    titleMedium = textStyle(FontWeight.Bold, 17, 22, -0.2),
    titleSmall = textStyle(FontWeight.SemiBold, 15, 20),
    bodyLarge = textStyle(FontWeight.Normal, 16, 24),
    bodyMedium = textStyle(FontWeight.Normal, 14, 21),
    bodySmall = textStyle(FontWeight.Normal, 12, 17, 0.1),
    labelLarge = textStyle(FontWeight.Bold, 14, 20, 0.1),
    labelMedium = textStyle(FontWeight.SemiBold, 12, 16, 0.15),
    labelSmall = textStyle(FontWeight.SemiBold, 11, 15, 0.3),
)

private val PrawkoShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

@Composable
fun PrawkoTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = PrawkoTypography,
        shapes = PrawkoShapes,
        content = content,
    )
}
