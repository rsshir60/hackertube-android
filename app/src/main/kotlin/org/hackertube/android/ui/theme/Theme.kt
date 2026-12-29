package org.hackertube.android.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import org.hackertube.data.model.ThemeMode

val HtAccentOrange = Color(0xFFFF6600)
val HtGoodBlueLight = Color(0xFF065FD4)
val HtGoodBlueDark = Color(0xFF3EA6FF)

@Immutable
data class HackerTubeColors(
    val bg: Color,
    val bg2: Color,
    val bg3: Color,
    val text: Color,
    val muted: Color,
    val line: Color,
    val accent: Color,
    val chipBg: Color,
    val chipActiveBg: Color,
    val chipActiveText: Color,
    val good: Color,
    val overlayBadgeBg: Color = Color(0xCC000000),
    val danger: Color = Color(0xFFDC2626)
)

private val LightHtColors = HackerTubeColors(
    bg = Color(0xFFFFFFFF),
    bg2 = Color(0xFFF2F2F2),
    bg3 = Color(0xFFE5E5E5),
    text = Color(0xFF0F0F0F),
    muted = Color(0xFF606060),
    line = Color(0xFFE5E5E5),
    accent = HtAccentOrange,
    chipBg = Color(0xFFF2F2F2),
    chipActiveBg = Color(0xFF0F0F0F),
    chipActiveText = Color(0xFFFFFFFF),
    good = HtGoodBlueLight
)

private val DarkHtColors = HackerTubeColors(
    bg = Color(0xFF0F0F0F),
    bg2 = Color(0xFF272727),
    bg3 = Color(0xFF3F3F3F),
    text = Color(0xFFF1F1F1),
    muted = Color(0xFFAAAAAA),
    line = Color(0xFF303030),
    accent = HtAccentOrange,
    chipBg = Color(0xFF272727),
    chipActiveBg = Color(0xFFF1F1F1),
    chipActiveText = Color(0xFF0F0F0F),
    good = HtGoodBlueDark
)

private val OledHtColors = DarkHtColors.copy(
    bg = Color(0xFF000000),
    bg2 = Color(0xFF121212),
    bg3 = Color(0xFF242424),
    muted = Color(0xFF9A9A9A),
    line = Color(0xFF1E1E1E),
    chipBg = Color(0xFF181818),
    chipActiveText = Color(0xFF000000)
)

val LocalHtColors = staticCompositionLocalOf { DarkHtColors }

private val HtTypography = Typography(
    headlineMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 30.sp, letterSpacing = (-0.5).sp),
    headlineSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 26.sp, letterSpacing = (-0.3).sp),
    titleLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 18.sp, lineHeight = 24.sp),
    titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 22.sp),
    titleSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 21.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp),
    labelSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 14.sp)
)

@Composable
fun HackerTubeTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val useDark = when (themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK, ThemeMode.OLED -> true
    }

    val htColors = when {
        themeMode == ThemeMode.OLED -> OledHtColors
        useDark -> DarkHtColors
        else -> LightHtColors
    }

    val materialScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val ctx = LocalContext.current
            if (useDark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        }
        useDark -> darkColorScheme(
            primary = htColors.accent,
            onPrimary = Color.White,
            secondary = htColors.good,
            background = htColors.bg,
            onBackground = htColors.text,
            surface = htColors.bg,
            onSurface = htColors.text,
            surfaceVariant = htColors.bg2,
            onSurfaceVariant = htColors.muted,
            outline = htColors.line
        )
        else -> lightColorScheme(
            primary = htColors.accent,
            onPrimary = Color.White,
            secondary = htColors.good,
            background = htColors.bg,
            onBackground = htColors.text,
            surface = htColors.bg,
            onSurface = htColors.text,
            surfaceVariant = htColors.bg2,
            onSurfaceVariant = htColors.muted,
            outline = htColors.line
        )
    }

    CompositionLocalProvider(LocalHtColors provides htColors) {
        MaterialTheme(
            colorScheme = materialScheme,
            typography = HtTypography,
            content = content
        )
    }
}
