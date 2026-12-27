package io.github.susieethelinuxuser.drip.core

import kotlin.math.abs
import kotlin.math.max

data class Block(val index: Int, val left: Float, val top: Float, val width: Float, val height: Float)

/**
 * The home screen's map. Every block's area matches its cost.
 * Blocks sit in at most two columns, with small ones sharing a row, as in design/sketch-2.html.
 */
object BlockMap {
    /** How many of [weights] (biggest first) get their own block. The rest go into one "more" block. */
    fun visible(weights: List<Long>, most: Int = 9, minShare: Double = 0.03): Int {
        val total = weights.sum().toDouble()
        if (weights.size <= 2 || total <= 0) return weights.size
        val readable = weights.count { it / total >= minShare }.coerceIn(1, most)
        // A "more" block that holds one thing is silly, so it always holds two or more.
        return if (readable >= weights.size) readable else minOf(readable, weights.size - 2)
    }

    /** What [layout] needs: the first [shown] costs, then the rest as one. Costs that round to nothing still get a block. */
    fun weights(monthly: List<Long>, shown: Int): List<Long> =
        monthly.take(shown).map { it.coerceAtLeast(1) } + if (shown < monthly.size) listOf(monthly.drop(shown).sum().coerceAtLeast(1)) else emptyList()

    /**
     * [weights] must be above zero, biggest first. A "more" block goes last whatever its size, so that it never takes the top spot.
     * A block is never thinner than [minSide], even when its true size would be.
     */
    fun layout(weights: List<Long>, width: Float, height: Float, gap: Float, minSide: Float): List<Block> {
        if (weights.isEmpty()) return emptyList()
        val order = weights.indices.toList()
        var best: List<Block> = emptyList()
        var bestCost = Double.MAX_VALUE
        // Try every way to split the blocks over two columns; the first one always stays on the left.
        val splits = if (order.size <= 11) 1 shl (order.size - 1) else 1
        for (mask in 0 until splits) {
            val (right, left) = order.withIndex().partition { (i, _) -> i > 0 && mask shr (i - 1) and 1 == 1 }
            val blocks = columns(weights, left.map { it.value }, right.map { it.value }, width, height, gap, minSide)
            val cost = cost(blocks, weights, width, height, minSide)
            if (cost < bestCost - 1e-9) {
                best = blocks
                bestCost = cost
            }
        }
        return best.sortedBy { it.index }
    }

    private fun columns(w: List<Long>, left: List<Int>, right: List<Int>, width: Float, height: Float, gap: Float, min: Float): List<Block> {
        if (right.isEmpty()) return column(w, left, 0f, width, height, gap, min)
        val (a, b) = share(listOf(left.sumOf { w[it] }, right.sumOf { w[it] }), width, gap, min)
        return column(w, left, 0f, a, height, gap, min) + column(w, right, a + gap, b, height, gap, min)
    }

    private fun column(w: List<Long>, items: List<Int>, x: Float, width: Float, height: Float, gap: Float, min: Float): List<Block> {
        val rows = rows(w, items, width, height, gap, min)
        val heights = share(rows.map { r -> r.sumOf { w[it] } }, height, gap, min)
        var y = 0f
        return rows.flatMapIndexed { r, row ->
            val widths = share(row.map { w[it] }, width, gap, min)
            var left = x
            val out = row.mapIndexed { i, index -> Block(index, left, y, widths[i], heights[r]).also { left += widths[i] + gap } }
            y += heights[r] + gap
            out
        }
    }

    /** Groups neighbours into rows of one to three so that the worst block is as square as possible. */
    private fun rows(w: List<Long>, items: List<Int>, width: Float, height: Float, gap: Float, min: Float): List<List<Int>> {
        val total = items.sumOf { w[it] }.toDouble()
        val n = items.size
        val cost = DoubleArray(n + 1) { if (it == 0) 0.0 else Double.MAX_VALUE }
        val from = IntArray(n + 1)
        for (end in 1..n) for (size in 1..minOf(3, end)) {
            if (size > 1 && (width - gap * (size - 1)) / size < min) continue
            val row = items.subList(end - size, end)
            val sum = row.sumOf { w[it] }.toDouble()
            val h = height * sum / total
            val worst = row.maxOf { stretch(width * w[it] / sum, h) }
            val c = max(cost[end - size], worst)
            if (c < cost[end]) {
                cost[end] = c
                from[end] = end - size
            }
        }
        val out = ArrayDeque<List<Int>>()
        var end = n
        while (end > 0) {
            out.addFirst(items.subList(from[end], end))
            end = from[end]
        }
        return out
    }

    /** Splits [size] by weight, minus the gaps. Parts under [min] are raised to it and the others pay for that. */
    private fun share(weights: List<Long>, size: Float, gap: Float, min: Float): List<Float> {
        val room = size - gap * (weights.size - 1)
        val floor = minOf(min, room / weights.size)
        val small = BooleanArray(weights.size)
        while (true) {
            val rest = weights.indices.filter { !small[it] }
            val restRoom = room - floor * (weights.size - rest.size)
            val restSum = rest.sumOf { weights[it] }.toDouble()
            val tooSmall = rest.filter { restRoom * weights[it] / restSum < floor - 1e-3 }
            if (tooSmall.isEmpty()) return weights.indices.map { if (small[it]) floor else (restRoom * weights[it] / restSum).toFloat() }
            tooSmall.forEach { small[it] = true }
        }
    }

    private fun cost(blocks: List<Block>, w: List<Long>, width: Float, height: Float, min: Float): Double {
        val total = w.sum().toDouble()
        val worst = blocks.maxOf { stretch(it.width.toDouble(), it.height.toDouble()) }
        val mean = blocks.sumOf { stretch(it.width.toDouble(), it.height.toDouble()) } / blocks.size
        val lie = blocks.sumOf { abs(it.width * it.height / (width * height) - w[it.index] / total) }
        val cramped = blocks.count { it.width < min - 0.1f || it.height < min - 0.1f }
        return worst + mean * 0.25 + lie * 6 + cramped * 100
    }

    private fun stretch(a: Double, b: Double) = max(a / b, b / a)
}
