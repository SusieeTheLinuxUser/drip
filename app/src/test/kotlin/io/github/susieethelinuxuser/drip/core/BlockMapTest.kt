package io.github.susieethelinuxuser.drip.core

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BlockMapTest {
    @Test fun rounding() {
        assertEquals(listOf(34, 33, 33), BlockMap.percentages(listOf(1, 1, 1)))
        assertEquals(listOf(73, 26, 1), BlockMap.percentages(listOf(732, 262, 6)))
        assertEquals(listOf(100, 0), BlockMap.percentages(listOf(10000, 1)))
    }

    @Test fun exactWhenRoomAllows() {
        val blocks = BlockMap.home(listOf(3, 2), 360f, 1f)
        assertEquals(1.5f, blocks.first().area / blocks.last().area, 0.001f)
    }

    @Test fun dominantCostStillLeavesSeparateTiles() {
        val blocks = BlockMap.home(listOf(9000, 600, 300), 375f, 1f)
        assertEquals(3, blocks.size)
        assertTrue(blocks[0].area > blocks[1].area)
        assertTrue(blocks[1].area > blocks[2].area)
        assertEquals(3, BlockMap.home(listOf(10, 0, 0), 284f, 2f).size)
    }

    private val Block.area get() = width * height

    @Test fun generatedMaps() {
        val random = Random(7)
        for (n in 1..60) {
            val cases = listOf(
                List(n) { 1L },
                List(n) { if (it == 0) 10000L else 1L },
                List(n) { random.nextLong(1, 10001) }.sortedDescending(),
                List(n) { random.nextLong(1, 20) }.sortedDescending(),
            )
            for (costs in cases) {
                assertEquals(100, BlockMap.percentages(costs).sum())
                for (width in listOf(284f, 324f, 375f, 560f)) for (scale in listOf(1f, 1.4f, 2f)) {
                    val blocks = BlockMap.home(costs, width, scale)
                    assertEquals(blocks, BlockMap.home(costs, width, scale))
                    assertEquals(costs.indices.toList(), blocks.map { it.index })
                    val height = blocks.last().top + blocks.last().height
                    for (b in blocks) {
                        assertTrue(b.width >= BlockMap.minWidth(scale) - 0.01f)
                        assertTrue(b.height >= BlockMap.minHeight(scale) - 0.01f)
                        assertTrue(b.left >= 0 && b.top >= 0 && b.left + b.width <= width + 0.01f && b.top + b.height <= height + 0.01f)
                        assertTrue(b.width <= b.height * 2.201 && b.height <= b.width * 2.201)
                        for (a in blocks.take(b.index)) {
                            assertTrue(a.left + a.width < b.left || a.top + a.height < b.top)
                            assertTrue(a.area >= b.area - 0.1f)
                            if (costs[a.index] == costs[b.index]) assertEquals(a.area, b.area, 0.1f)
                        }
                    }
                }
            }
        }
    }
}
