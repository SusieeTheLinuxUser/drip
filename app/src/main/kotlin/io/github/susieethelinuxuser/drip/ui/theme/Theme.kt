@file:OptIn(ExperimentalTextApi::class)

package io.github.susieethelinuxuser.drip.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import io.github.susieethelinuxuser.drip.R

@Immutable
data class DripColors(
    val ground: Color,
    val ink: Color,
    val muted: Color,
    val card: Color,
    val line: Color,
    val quietBar: Color,
    val danger: Color,
    val isDark: Boolean,
)

private val Dark = DripColors(
    ground = Color(0xFF0B0B0E), ink = Color.White, muted = Color(0xFF9C9CA6), card = Color(0xFF18181D),
    line = Color(0xFF26262D), quietBar = Color(0xFF3A3A43), danger = Color(0xFFFF6B70), isDark = true,
)
private val Light = DripColors(
    ground = Color.White, ink = Color(0xFF111114), muted = Color(0xFF6A6A74), card = Color(0xFFF3F3F5),
    line = Color(0xFFE6E6EA), quietBar = Color(0xFFD2D2D9), danger = Color(0xFFC4141C), isDark = false,
)

private fun onest(weight: FontWeight) =
    Font(R.font.onest, weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))

private val Onest = FontFamily(onest(FontWeight.Normal), onest(FontWeight.Medium), onest(FontWeight.SemiBold))

private fun style(size: Int, weight: FontWeight, spacing: Double = 0.0, line: Double = 1.3, tabular: Boolean = true) =
    TextStyle(
        fontFamily = Onest,
        fontWeight = weight,
        fontSize = size.sp,
        letterSpacing = spacing.sp,
        lineHeight = (size * line).sp,
        fontFeatureSettings = if (tabular) "tnum" else null,
    )

/** Text sizes from design/sketch-2.html. */
object DripType {
    val total = style(58, FontWeight.SemiBold, -3.2, 1.0)
    val totalSmall = style(28, FontWeight.Medium, -1.0, 1.0)
    val title = style(30, FontWeight.SemiBold, -1.2, 1.15)
    val statement = style(25, FontWeight.SemiBold, -0.9, 1.18, tabular = false)
    val blockAmount = style(23, FontWeight.SemiBold, -0.8, 1.2)
    val block = style(14, FontWeight.SemiBold)
    val blockSmall = style(12, FontWeight.SemiBold, line = 1.2)
    val row = style(15, FontWeight.Medium)
    val button = style(15, FontWeight.SemiBold)
    val top = style(14, FontWeight.Medium, tabular = false)
    val body = style(14, FontWeight.Normal, line = 1.4, tabular = false)
    val small = style(13, FontWeight.Normal, tabular = false)
    val tiny = style(12, FontWeight.Normal, tabular = false)
}

val LocalDripColors = staticCompositionLocalOf { Dark }

@Composable
fun DripTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val c = if (dark) Dark else Light
    val base = if (dark) darkColorScheme() else lightColorScheme()
    MaterialTheme(
        colorScheme = base.copy(
            primary = c.ink, onPrimary = c.ground, background = c.ground, onBackground = c.ink,
            surface = c.ground, onSurface = c.ink, surfaceVariant = c.card, onSurfaceVariant = c.muted,
            surfaceContainer = c.card, surfaceContainerHigh = c.card, surfaceContainerHighest = c.card,
            secondaryContainer = c.line, onSecondaryContainer = c.ink, outline = c.muted, outlineVariant = c.line,
            error = c.danger, onError = c.ground,
        ),
        typography = MaterialTheme.typography.copy(
            bodyLarge = DripType.row, bodyMedium = DripType.body, bodySmall = DripType.tiny,
            labelLarge = DripType.button, labelMedium = DripType.tiny, titleLarge = DripType.statement,
        ),
    ) {
        CompositionLocalProvider(LocalDripColors provides c, content = content)
    }
}
