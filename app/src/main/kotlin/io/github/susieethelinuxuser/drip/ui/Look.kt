package io.github.susieethelinuxuser.drip.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import io.github.susieethelinuxuser.drip.core.Brand
import io.github.susieethelinuxuser.drip.core.Brands
import io.github.susieethelinuxuser.drip.core.Merchants
import io.github.susieethelinuxuser.drip.ui.theme.DripType
import io.github.susieethelinuxuser.drip.ui.theme.LocalDripColors
import java.util.concurrent.ConcurrentHashMap

/** How one subscription is drawn: block colour, logo colour, text colour and the logo itself. */
@Immutable
data class Look(val ground: Color, val icon: Color, val text: Color, val iconId: String?, val letter: String) {
    /** White blocks would vanish on a white screen. */
    fun ground(dark: Boolean) = if (!dark && ground == Color.White) PINK else ground

    companion object {
        private val PINK = Color(0xFFFFE3E1)
        private val INK = Color(0xFF0B0B0E)
        private val byId by lazy { Brands.all.associateBy { it.id } }
        private val palette = longArrayOf(
            0xFF2F6FED, 0xFFE0457B, 0xFFF2B705, 0xFF13A89E, 0xFF8F5BE8, 0xFFE8590C, 0xFF4C9A2A, 0xFFB5478F, 0xFF3E7CB1, 0xFFB08D57,
        ).map(::Color)
        private val gym = Regex("(?<![A-Z])(GYM|SILOWNIA|FITNESS|MULTISPORT)(?![A-Z])")

        fun brand(id: String?): Brand? = byId[id]

        fun of(brandId: String?, name: String): Look {
            val letter = name.trim().firstOrNull(Char::isLetterOrDigit)?.uppercase() ?: "?"
            val brand = brand(brandId)
            if (brand != null) {
                val icon = Color(brand.onColor)
                val text = if (icon.luminance() in 0.1f..0.9f) Color(0xFF111111) else icon
                return Look(Color(brand.color), icon, text, brand.id.takeIf { brand.icon != null }, letter)
            }
            val folded = Merchants.fold(name)
            if (gym.containsMatchIn(folded)) return Look(Color(0xFFFF7A1A), Color(0xFF1D0C00), Color(0xFF1D0C00), GYM, letter)
            val ground = palette[Math.floorMod(folded.hashCode(), palette.size)]
            val on = if (ground.luminance() > 0.22f) INK else Color.White
            return Look(ground, on, on, null, letter)
        }
    }
}

private const val GYM = "gym"
private const val GYM_PATH =
    "M4 6.5h3a1 1 0 0 1 1 1V11h8V7.5a1 1 0 0 1 1-1h3a1 1 0 0 1 1 1V10h1a1 1 0 0 1 1 1v2a1 1 0 0 1-1 1h-1v2.5a1 1 0 0 1-1 1h-3a1 1 0 0 1-1-1V13H8v3.5a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V14H2a1 1 0 0 1-1-1v-2a1 1 0 0 1 1-1h1V7.5a1 1 0 0 1 1-1z"

/** Parsing a logo takes far longer than drawing it, so each one is parsed once. */
private val paths = ConcurrentHashMap<String, Path>()

internal fun logo(id: String): Path = paths.getOrPut(id) {
    PathParser().parsePathString(if (id == GYM) GYM_PATH else Look.brand(id)?.icon.orEmpty()).toPath()
}

/** The logo, or the first letter. Always next to a name or inside a labelled block, so it is silent for screen readers. */
@Composable
fun Logo(look: Look, size: Dp, modifier: Modifier = Modifier, color: Color = look.icon, letterAt: Alignment = Alignment.Center) {
    if (look.iconId != null) {
        Canvas(modifier.size(size)) { scale(this.size.width / 24f, Offset.Zero) { drawPath(logo(look.iconId), color) } }
    } else {
        Box(modifier.size(size).clearAndSetSemantics {}, contentAlignment = letterAt) {
            val text: TextUnit = (size.value * 0.94f).sp / LocalFontScale.current
            Text(look.letter, color = color, style = DripType.title.copy(fontSize = text, lineHeight = text, letterSpacing = 0.sp))
        }
    }
}

@Composable
fun Look.shownGround(): Color = ground(LocalDripColors.current.isDark)
