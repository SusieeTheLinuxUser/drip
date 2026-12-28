package io.github.susieethelinuxuser.drip.core

import org.junit.Assert.assertTrue
import org.junit.Test
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.vector.PathParser
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

class BrandsTest {
    private val brands = Brands.all

    @Test
    fun idsAreUnique() {
        val seen = mutableSetOf<String>()
        for (brand in brands) {
            assertTrue("Duplicate brand id: ${brand.id}", seen.add(brand.id))
        }
    }

    @Test
    fun noAliasBelongsToTwoBrands() {
        val owners = mutableMapOf<String, String>()
        for (brand in brands) {
            for (alias in brand.aliases) {
                val previous = owners.put(alias, brand.id)
                assertTrue(
                    "Alias $alias is used by both $previous and ${brand.id}",
                    previous == null,
                )
            }
        }
    }

    @Test
    fun aliasesAreCleanUpperCase() {
        val pattern = Regex("^[A-Z0-9]+( [A-Z0-9]+)*$")
        for (brand in brands) {
            assertTrue("${brand.id} has too few aliases", brand.aliases.size in 1..4)
            for (alias in brand.aliases) {
                assertTrue("${brand.id} has a short alias: '$alias'", alias.length >= 3)
                assertTrue("${brand.id} has a bad alias: '$alias'", pattern.matches(alias))
            }
        }
    }

    @Test
    fun onColorContrastsWithColor() {
        for (brand in brands) {
            val ratio = contrast(brand.color, brand.onColor)
            assertTrue(
                "${brand.id} contrast is $ratio, below 3.0",
                ratio >= 3.0,
            )
        }
    }

    @Test
    fun cancelUrlsUseHttps() {
        for (brand in brands) {
            val url = brand.cancelPage?.url ?: continue
            assertTrue("${brand.id} has a non-https cancelUrl: $url", url.startsWith("https://"))
        }
    }

    @Test
    fun iconsStartWithMoveCommand() {
        for (brand in brands) {
            val icon = brand.icon ?: continue
            assertTrue("${brand.id} icon does not start with M", icon.startsWith("M") || icon.startsWith("m"))
        }
    }

    /** Android draws a wrong shape when the flags of an arc are glued to the next number ("0 00-4.8" instead of "0 0 0-4.8"). */
    @Test
    fun iconArcsAreWrittenOut() {
        val number = Regex("""[+-]?(?:\d+\.?\d*|\.\d+)""")
        for (brand in brands) for (arc in Regex("[aA]([^a-zA-Z]*)").findAll(brand.icon.orEmpty())) {
            val n = number.findAll(arc.groupValues[1]).map { it.value }.toList()
            val good = n.size % 7 == 0 && n.withIndex().all { (i, v) -> i % 7 !in 3..4 || v == "0" || v == "1" }
            assertTrue("${brand.id}: ${arc.value}", good)
        }
    }

    private fun contrast(a: Long, b: Long): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    private fun luminance(color: Long): Double {
        val red = linear(((color shr 16) and 0xFF) / 255.0)
        val green = linear(((color shr 8) and 0xFF) / 255.0)
        val blue = linear((color and 0xFF) / 255.0)
        return 0.2126 * red + 0.7152 * green + 0.0722 * blue
    }

    private fun linear(channel: Double): Double =
        if (channel <= 0.03928) channel / 12.92 else ((channel + 0.055) / 1.055).pow(2.4)
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BrandPathTest {
    @Test
    fun distinctLogosFitTheViewport() {
        val seen = mutableSetOf<String>()
        for (brand in Brands.all) {
            val icon = brand.icon ?: continue
            assertTrue("Duplicate logo for ${brand.id}", seen.add(icon))
            val path = PathParser().parsePathString(icon).toPath().asAndroidPath()
            val points = path.approximate(0.01f)
            assertTrue("Empty logo for ${brand.id}", !path.isEmpty)
            // Fraction, x, y. Allow for rounding in the source artwork.
            assertTrue("Outside viewport: ${brand.id}", points.indices.all { it % 3 == 0 || points[it] in -0.05f..24.05f })
        }
    }
}
