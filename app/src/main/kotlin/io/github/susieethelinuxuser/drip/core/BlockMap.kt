package io.github.susieethelinuxuser.drip.core

import kotlin.math.pow

data class Block(val index: Int, val left: Float, val top: Float, val width: Float, val height: Float)

object BlockMap {
    const val GAP = 5f
    private const val ASPECT = 2.2

    fun minWidth(scale: Float) = 18f + 80f * scale
    fun minHeight(scale: Float) = 40f + 54f * scale

    /** Largest remainders, with ties going to the first service in display order. */
    fun percentages(costs: List<Long>): List<Int> {
        val total = costs.sumOf { it.toDouble() }
        if (total == 0.0) return List(costs.size) { 0 }
        val exact = costs.map { 100.0 * it / total }
        val parts = exact.map { it.toInt() }.toMutableList()
        val order = costs.indices.sortedByDescending { exact[it] - parts[it] }
        for (i in order.take(100 - parts.sum())) parts[i]++
        return parts
    }

    /** Costs are sorted descending. Spend a little extra height on long lists instead of hiding entries. */
    fun home(costs: List<Long>, width: Float, scale: Float): List<Block> {
        if (costs.isEmpty()) return emptyList()
        val minW = minOf(width, minWidth(scale))
        val minH = minHeight(scale)
        val columns = ((width + GAP) / (minW + GAP)).toInt().coerceIn(1, costs.size)
        val rows = (costs.size + columns - 1) / columns
        val preferred = when (costs.size) {
            1 -> width * 0.52f
            2 -> width * 0.55f
            3 -> if (columns == 3 && costs.first() == costs.last()) width * 0.4f else width * 0.95f
            else -> minOf(width * 0.95f, 420f)
        }
        val height = maxOf(preferred, rows * (minH * 1.24f + GAP))
        return layout(costs, width, height, GAP, minW, minH)
    }

    /** The unlabelled illustration can use smaller square minimums. */
    fun layout(costs: List<Long>, width: Float, height: Float, gap: Float, minW: Float, minH: Float = minW): List<Block> {
        if (costs.isEmpty()) return emptyList()
        val base = costs.map { it.coerceAtLeast(1).toDouble() }
        fun fit(power: Double, limit: Double): List<Block>? {
            val weights = DoubleArray(base.size) { (base[it] / base.last()).pow(power) }
            return pack(weights, width.toDouble(), limit, gap.toDouble(), minW.toDouble(), minH.toDouble())
        }

        // An odd number of equal tiles sometimes needs more space than a rectangular grid.
        val equal = checkNotNull(fit(0.0, Double.POSITIVE_INFINITY))
        val limit = maxOf(height.toDouble(), (equal.last().top + equal.last().height) * 1.08)
        fit(1.0, limit)?.let { return it }
        var best = equal
        var low = 0.0
        // Different row counts can fit in disjoint ranges. Check from the top before refining.
        var high = 1.0
        for (step in 15 downTo 1) {
            val power = step / 16.0
            val candidate = fit(power, limit)
            if (candidate != null) {
                low = power
                best = candidate
                break
            }
            high = power
        }
        repeat(10) {
            val mid = (low + high) / 2
            val candidate = fit(mid, limit)
            if (candidate == null) high = mid else {
                low = mid
                best = candidate
            }
        }
        return best
    }

    // All tiles share one area multiplier. For a row, height = multiplier * sum / usable width.
    // Thus both the minimum height and the aspect bounds translate into limits on that multiplier.
    private data class Row(val start: Int, val rate: Double, val low: Double, val high: Double)

    private fun pack(w: DoubleArray, width: Double, limit: Double, gap: Double, minW: Double, minH: Double): List<Block>? {
        val n = w.size
        val ceiling = limit * width / w.sum()
        val floor = minW * minH
        if (ceiling < floor) return null
        val rows = Array(n + 1) { mutableListOf<Row>() }
        val scales = sortedSetOf<Double>()
        for (end in 1..n) {
            var sum = 0.0
            for (start in end - 1 downTo 0) {
                sum += w[start]
                val room = width - gap * (end - start - 1)
                if (room <= 0) break
                val rate = sum / room
                val narrow = w[end - 1] / rate
                if (narrow + 1e-6 < minW) break
                val wide = w[start] / rate
                val low = maxOf(minH, wide / ASPECT) / rate
                val high = maxOf(narrow * ASPECT, minH) / rate
                if (low <= high && low <= ceiling) {
                    rows[end].add(Row(start, rate, low, high))
                    if (low >= floor) scales.add(low)
                }
            }
        }

        // A feasible partition first becomes possible at one of its rows' lower bounds.
        // Keep the shortest way to reach each row end, including the actual gaps.
        val heights = DoubleArray(n + 1)
        val previous = arrayOfNulls<Row>(n + 1)
        heights[0] = -gap
        scales.add(floor)
        for (area in scales) {
            for (end in 1..n) {
                heights[end] = Double.POSITIVE_INFINITY
                for (row in rows[end]) {
                    if (area < row.low || area > row.high) continue
                    val h = heights[row.start] + gap + area * row.rate
                    if (h < heights[end]) {
                        heights[end] = h
                        previous[end] = row
                    }
                }
            }
            if (heights[n] > limit || !heights[n].isFinite()) continue
            val chosen = ArrayDeque<Row>()
            var end = n
            while (end > 0) {
                val row = checkNotNull(previous[end])
                chosen.addFirst(row)
                end = row.start
            }
            // Fill spare height without changing area ratios or exceeding any row's aspect limit.
            val usable = limit - gap * (chosen.size - 1)
            val unit = if (limit.isFinite()) minOf(usable / chosen.sumOf { it.rate }, chosen.minOf { it.high }) else area
            val result = ArrayList<Block>(n)
            var top = 0.0
            for ((index, row) in chosen.withIndex()) {
                val height = unit * row.rate
                var x = 0.0
                val next = chosen.getOrNull(index + 1)?.start ?: n
                for (i in row.start until next) {
                    val tile = w[i] / row.rate
                    result.add(Block(i, x.toFloat(), top.toFloat(), tile.toFloat(), height.toFloat()))
                    x += tile + gap
                }
                top += height + gap
            }
            return result
        }
        return null
    }
}
