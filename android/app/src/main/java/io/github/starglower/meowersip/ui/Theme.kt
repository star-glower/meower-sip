package io.github.starglower.meowersip.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Immutable
data class Palette(
    val isDark: Boolean,
    val window: Color,
    val text: Color,
    val secondary: Color,
    val accent: Color,
    val onAccent: Color,
    /** Cards that hold lists. */
    val card: Color,
    val line: Color,
    /** The body of the glass, over the blurred content. */
    val glass: Color,
    val glow: Color,
    val cool: Color,
) {
    val green = Color(0xFF2FA84F)
    val red = Color(0xFFDC4035)
    val orange = if (isDark) Color(0xFFFFAA42) else Color(0xFFC96A00)

    companion object {
        val light = Palette(
            isDark = false, window = Color(0xFFFFF8F1), text = Color(0xFF2A1B12), secondary = Color(0xFF78635A),
            accent = Color(0xFFB95A1B), onAccent = Color.White, card = Color.White.copy(alpha = 0.66f),
            line = Color(0xFF2A1B12).copy(alpha = 0.09f), glass = Color(0xFFFFFCF8).copy(alpha = 0.42f),
            glow = Color(0xFFF7A04C), cool = Color(0xFF7FC4BC),
        )
        val dark = Palette(
            isDark = true, window = Color(0xFF15100D), text = Color(0xFFF8EEE7), secondary = Color(0xFFB7A398),
            accent = Color(0xFFF7A04C), onAccent = Color(0xFF2B1404), card = Color.White.copy(alpha = 0.075f),
            line = Color.White.copy(alpha = 0.09f), glass = Color(0xFF241A15).copy(alpha = 0.42f),
            glow = Color(0xFFD65C28), cool = Color(0xFF2B6F6B),
        )

        /** The call screen is always dark, like the system's. */
        val call = dark.copy(window = Color(0xFF120C0A), glow = Color(0xFFE77F3C), glass = Color.White.copy(alpha = 0.10f))
    }
}

val LocalPalette = staticCompositionLocalOf { Palette.light }

val palette @Composable get() = LocalPalette.current

object Type {
    val hero = TextStyle(fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp)
    val title = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold)
    val headline = TextStyle(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
    val body = TextStyle(fontSize = 16.sp, lineHeight = 22.sp)
    val small = TextStyle(fontSize = 13.5.sp, lineHeight = 18.sp)
    val tiny = TextStyle(fontSize = 11.5.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium)
}

/** Digits of equal width, so that a running clock does not wobble. */
val TextStyle.digits get() = copy(fontFeatureSettings = "tnum")

@Composable
fun MeowerTheme(colors: Palette = if (isSystemInDarkTheme()) Palette.dark else Palette.light, content: @Composable () -> Unit) {
    val scheme = (if (colors.isDark) darkColorScheme() else lightColorScheme()).copy(
        primary = colors.accent, onPrimary = colors.onAccent, secondary = colors.accent, tertiary = colors.accent,
        primaryContainer = colors.accent, onPrimaryContainer = colors.onAccent,
        background = colors.window, onBackground = colors.text,
        surface = colors.window, onSurface = colors.text, onSurfaceVariant = colors.secondary,
        surfaceContainer = colors.solidCard, surfaceContainerHigh = colors.solidCard, surfaceContainerLow = colors.solidCard,
        surfaceContainerHighest = colors.solidCard, outline = colors.secondary, outlineVariant = colors.line, error = colors.red,
    )
    MaterialTheme(scheme) {
        CompositionLocalProvider(
            LocalPalette provides colors,
            LocalContentColor provides colors.text,
            LocalTextStyle provides Type.body,
            content = content,
        )
    }
}

/** For menus and dialogs, which have nothing to shine through. */
val Palette.solidCard get() = if (isDark) Color(0xFF2A211C) else Color(0xFFFFFCF9)

@Composable
fun t(@StringRes id: Int, vararg values: Any) = stringResource(id, *values)

/**
 * What lies behind everything: warm light, and rings spreading from a corner like those of the
 * app's icon. Glass needs something to bend, and lines show it best.
 */
@Composable
fun AmbientBackground(modifier: Modifier = Modifier) {
    val colors = palette
    Canvas(modifier.fillMaxSize()) { ambient(colors) }
}

private fun DrawScope.ambient(colors: Palette) {
    drawRect(colors.window)
    val reach = size.maxDimension
    fun light(color: Color, alpha: Float, center: Offset, radius: Float) = drawRect(
        Brush.radialGradient(listOf(color.copy(alpha = alpha), color.copy(alpha = 0f)), center, radius),
    )
    val strength = if (colors.isDark) 0.34f else 0.42f
    light(colors.glow, strength, Offset(size.width * 1.02f, -size.height * 0.02f), reach * 0.55f)
    light(colors.cool, strength * 0.55f, Offset(-size.width * 0.1f, size.height * 0.62f), reach * 0.42f)
    light(colors.glow, strength * 0.7f, Offset(size.width * 0.8f, size.height * 1.05f), reach * 0.45f)
    val source = Offset(size.width * 0.96f, size.height * 0.02f)
    for (ring in 1..9) {
        drawCircle(
            colors.accent.copy(alpha = 0.13f - ring * 0.011f), radius = ring * 74.dp.toPx(), center = source,
            style = Stroke(width = (5f - ring * 0.35f).dp.toPx()),
        )
    }
}
