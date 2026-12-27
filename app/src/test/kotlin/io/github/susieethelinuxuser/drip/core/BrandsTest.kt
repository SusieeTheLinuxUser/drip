package io.github.susieethelinuxuser.drip.core

import org.junit.Assert.assertTrue
import org.junit.Test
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
            val url = brand.cancelUrl ?: continue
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
