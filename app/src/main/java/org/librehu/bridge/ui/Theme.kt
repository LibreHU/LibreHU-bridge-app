package org.librehu.bridge.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import org.librehu.bridge.R

/*
 * Material 3 Expressive, as LibreHU-service on the head unit: the phone's wallpaper colours (Material You) on Android 12
 * and later, LibreHU's blue below; Material's own type scale and shapes, in Google Sans Flex (SIL OFL 1.1,
 * third_party/GoogleSansFlex-OFL.txt).
 */

private val SeedDark =
    darkColorScheme(
        primary = Color(0xFF94CDF7),
        onPrimary = Color(0xFF00344F),
        primaryContainer = Color(0xFF004C70),
        onPrimaryContainer = Color(0xFFCAE6FF),
        secondary = Color(0xFFB6C9D8),
        onSecondary = Color(0xFF21323E),
        secondaryContainer = Color(0xFF374955),
        onSecondaryContainer = Color(0xFFD2E5F5),
        tertiary = Color(0xFFE9BF8F),
        onTertiary = Color(0xFF442B07),
        tertiaryContainer = Color(0xFF5E411B),
        onTertiaryContainer = Color(0xFFFFDDB8),
        error = Color(0xFFFFB4AB),
        onError = Color(0xFF690005),
        errorContainer = Color(0xFF93000A),
        onErrorContainer = Color(0xFFFFDAD6),
        background = Color(0xFF0F1417),
        onBackground = Color(0xFFDFE3E7),
        surface = Color(0xFF0F1417),
        onSurface = Color(0xFFDFE3E7),
        surfaceVariant = Color(0xFF41484D),
        onSurfaceVariant = Color(0xFFC1C7CE),
        outline = Color(0xFF8B9198),
        outlineVariant = Color(0xFF41484D),
        inverseSurface = Color(0xFFDFE3E7),
        inverseOnSurface = Color(0xFF2C3134),
        inversePrimary = Color(0xFF2A6A92),
        surfaceDim = Color(0xFF0F1417),
        surfaceBright = Color(0xFF353A3D),
        surfaceContainerLowest = Color(0xFF0A0F12),
        surfaceContainerLow = Color(0xFF171C20),
        surfaceContainer = Color(0xFF1B2024),
        surfaceContainerHigh = Color(0xFF262B2E),
        surfaceContainerHighest = Color(0xFF303539),
    )

private val SeedLight =
    lightColorScheme(
        primary = Color(0xFF2A6A92),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFFCAE6FF),
        onPrimaryContainer = Color(0xFF001E30),
        secondary = Color(0xFF4F6170),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFFD2E5F5),
        onSecondaryContainer = Color(0xFF0B1D29),
        tertiary = Color(0xFF775A2F),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFFFDDB8),
        onTertiaryContainer = Color(0xFF2A1800),
        error = Color(0xFFBA1A1A),
        onError = Color(0xFFFFFFFF),
        errorContainer = Color(0xFFFFDAD6),
        onErrorContainer = Color(0xFF410002),
        background = Color(0xFFF6FAFE),
        onBackground = Color(0xFF171C20),
        surface = Color(0xFFF6FAFE),
        onSurface = Color(0xFF171C20),
        surfaceVariant = Color(0xFFDDE3EA),
        onSurfaceVariant = Color(0xFF41484D),
        outline = Color(0xFF71787E),
        outlineVariant = Color(0xFFC1C7CE),
        inverseSurface = Color(0xFF2C3134),
        inverseOnSurface = Color(0xFFEDF1F5),
        inversePrimary = Color(0xFF94CDF7),
        surfaceDim = Color(0xFFD6DADF),
        surfaceBright = Color(0xFFF6FAFE),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFF0F4F8),
        surfaceContainer = Color(0xFFEAEEF2),
        surfaceContainerHigh = Color(0xFFE4E9ED),
        surfaceContainerHighest = Color(0xFFDFE3E7),
    )

private fun sans(w: Int) = Font(R.font.google_sans_flex, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))

private val GoogleSans = FontFamily(sans(400), sans(500), sans(600), sans(700))

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private val Type = Typography(fontFamily = GoogleSans)

private val ColorScheme.dark get() = surface.luminance() < 0.5f

/** Good state (GPS fix, cool sensor, charging): 4.5:1 at least on every surface of the scheme. */
val ColorScheme.good get() = if (dark) Color(0xFF81C995) else Color(0xFF146C2E)

/** To watch (searching, warm): light orange on dark, dark orange on light (5:1). */
val ColorScheme.warning get() = if (dark) Color(0xFFFFB74D) else Color(0xFF8F4700)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BridgeTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    // The configuration too: the wallpaper's colours change with it.
    val scheme =
        remember(dark, context, LocalConfiguration.current) {
            when {
                Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
                dark -> SeedDark
                else -> SeedLight
            }
        }
    MaterialExpressiveTheme(colorScheme = scheme, motionScheme = MotionScheme.expressive(), typography = Type, content = content)
}
