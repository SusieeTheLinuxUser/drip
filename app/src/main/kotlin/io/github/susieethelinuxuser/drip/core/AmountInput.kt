package io.github.susieethelinuxuser.drip.core

import java.util.Currency

/** Turns what a person types into minor units and back, without floating point. */
object AmountInput {
    fun digits(currency: String): Int =
        runCatching { Currency.getInstance(currency).defaultFractionDigits }.getOrDefault(2).coerceIn(0, 3)

    /** Accepts "23,99", "23.9" and "23". Returns null for anything unclear, zero or negative. */
    fun parse(text: String, currency: String): Long? {
        val clean = text.filterNot { it.isWhitespace() || it == '\u00A0' || it == '\u202F' }
        val parts = clean.split(',', '.')
        val digits = digits(currency)
        val fraction = parts.getOrElse(1) { "" }
        if (parts.size > 2 || parts[0].length !in 1..9 || fraction.length > digits) return null
        if (!(parts[0] + fraction).all { it in '0'..'9' }) return null
        return (parts[0] + fraction.padEnd(digits, '0')).toLong().takeIf { it > 0 }
    }
}
