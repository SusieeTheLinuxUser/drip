package io.github.susieethelinuxuser.drip.core

import java.time.temporal.ChronoUnit

/** Only fixed labels, counts and names looked up in the built-in catalogue cross this boundary. */
class DetectionReport private constructor(private val totals: String, val brands: List<String>, private val lines: List<String>) {
    fun preview(selected: Set<Int>) = buildString {
        append(totals)
        lines.forEachIndexed { index, line -> if (index in selected) append('\n').append(line) }
    }

    enum class Outcome { FOUND, MATCHED, REVIEW, ENDED, REJECTED, FUTURE, INCOMING, EXCLUDED, SINGLE, NO_PATTERN }

    companion object {
        fun create(rows: List<Charge>, decisions: Map<Long, Outcome>, skipped: Int = 0): DetectionReport {
            val groups = rows.groupBy { it.merchant.key to it.currency }
            val counts = mutableMapOf<Outcome, Int>()
            val names = Brands.all.associate { it.id to it.name }
            val details = mutableListOf<Pair<String, String>>()
            for (group in groups.values) {
                val paid = group.filter { it.minor < 0 }
                val merchant = group.first().merchant
                val fallback = when {
                    paid.isEmpty() -> Outcome.INCOMING
                    merchant.key.isEmpty() -> Outcome.EXCLUDED
                    paid.size == 1 -> Outcome.SINGLE
                    else -> Outcome.NO_PATTERN
                }
                val outcomes = paid.map { decisions[it.id] ?: fallback }.ifEmpty { listOf(fallback) }.groupingBy { it }.eachCount()
                for (reason in outcomes.keys) counts[reason] = (counts[reason] ?: 0) + 1
                val name = names[merchant.brandId] ?: continue
                details += name to ("$name · ${paid.size} · " + outcomes.entries.joinToString { "${it.key}=${it.value}" })
            }
            val span = if (rows.isEmpty()) 0 else ChronoUnit.DAYS.between(rows.minOf { it.date }, rows.maxOf { it.date })
            val summary = buildString {
                append("payments=${rows.size} outgoing=${rows.count { it.minor < 0 }} incoming=${rows.count { it.minor > 0 }}")
                append("\ndays=$span merchants=${rows.map { it.merchant.key }.filter { it.isNotEmpty() }.distinct().size}")
                append(" skippedStopped=$skipped")
                append("\ngroups: " + Outcome.entries.joinToString { "$it=${counts[it] ?: 0}" })
            }
            val combined = details.groupBy({ it.first }, { it.second })
            return DetectionReport(summary, combined.keys.toList(), combined.values.map { it.joinToString("\n") })
        }
    }
}
