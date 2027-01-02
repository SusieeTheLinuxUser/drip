package io.github.susieethelinuxuser.drip.core

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Currency

/** Turns what a person types into minor units and back, without floating point. */
object AmountInput {
    private val grouped = Regex("""[0-9]{1,3}(?:[ \u00A0\u202F][0-9]{3})++(?:[.,][0-9]+)?""")

    /** Only remove spaces that separate complete thousands. "19 99" must never become 1999. */
    internal fun ungroup(text: String): String? {
        if (text.none(Char::isWhitespace)) return text
        if (!grouped.matches(text)) return null
        return text.filterNot(Char::isWhitespace)
    }

    fun digits(currency: String): Int =
        runCatching { Currency.getInstance(currency).defaultFractionDigits }.getOrDefault(2).coerceIn(0, 3)

    /** What the card will be charged after a price change, at the exchange rate of the last payment. */
    fun rescale(charged: Long, oldPrice: Long, newPrice: Long): Long =
        (BigDecimal(charged) * BigDecimal(newPrice)).divide(BigDecimal(oldPrice), 0, RoundingMode.HALF_UP).toLong().coerceAtLeast(1)

    /** Accepts "23,99", "23.9" and "23". Returns null for anything unclear, zero or negative. */
    fun parse(text: String, currency: String): Long? {
        val clean = ungroup(text.trim()) ?: return null
        val parts = clean.split(',', '.')
        val digits = digits(currency)
        val fraction = parts.getOrElse(1) { "" }
        if (parts.size > 2 || parts[0].length !in 1..9 || fraction.length > digits) return null
        if (!(parts[0] + fraction).all { it in '0'..'9' }) return null
        return (parts[0] + fraction.padEnd(digits, '0')).toLong().takeIf { it > 0 }
    }
}
