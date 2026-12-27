package io.github.susieethelinuxuser.drip.core

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BlockMapTest {
    private fun layout(w: List<Long>) = BlockMap.layout(w, 306f, 300f, 5f, 40f)

    @Test fun `sketch numbers give the sketch layout`() {
        val b = layout(listOf(12900, 9999, 4900, 2599, 2399, 1999, 1799))
        val left = b.filter { it.left == 0f }.map { it.index }
        assertEquals("$b", listOf(0, 2), left)
        assertEquals(b[3].top, b[4].top)
        assertEquals(b[5].top, b[6].top)
    }

    @Test fun `subscriptions that round to nothing still get a more block`() {
        val monthly = listOf(100L, 0L, 0L)
        val shown = BlockMap.visible(monthly)
        assertEquals(1, shown)
        assertEquals(listOf(100L, 1L), BlockMap.weights(monthly, shown))
    }

    @Test fun `blocks fill the map, never overlap and stay big enough to tap`() {
        val random = Random(7)
        for (n in listOf(1, 2, 3, 5, 7, 9, 10, 25)) repeat(40) {
            val all = List(n) { random.nextLong(300, 20_000) }.sortedDescending()
            val shown = BlockMap.visible(all)
            val w = BlockMap.weights(all, shown)
            assertTrue(shown == n || n - shown >= 2)
            val b = layout(w)
            assertEquals(w.indices.toList(), b.map { it.index })
            for (x in b) {
                assertTrue("$w $x", x.width >= 39.9f && x.height >= 39.9f)
                assertTrue("$x", x.left >= -0.1f && x.top >= -0.1f && x.left + x.width <= 306.1f && x.top + x.height <= 300.1f)
                for (y in b) if (x.index < y.index) assertTrue(
                    "$x $y",
                    x.left + x.width <= y.left + 0.1f || y.left + y.width <= x.left + 0.1f ||
                        x.top + x.height <= y.top + 0.1f || y.top + y.height <= x.top + 0.1f,
                )
            }
        }
    }

    @Test fun `area follows cost`() {
        val w = listOf(12900L, 9999, 4900, 2599, 2399, 1999, 1799)
        val perUnit = layout(w).map { it.width * it.height / w[it.index] }
        assertTrue("$perUnit", perUnit.max() / perUnit.min() < 1.15f)
    }

    @Test fun `one huge and one tiny still both show`() = assertEquals(2, layout(listOf(100_000L, 1)).size)
}
