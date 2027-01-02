package io.github.susieethelinuxuser.drip.ui

import android.icu.text.MessageFormat
import android.text.format.DateFormat
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import io.github.susieethelinuxuser.drip.core.AmountInput
import io.github.susieethelinuxuser.drip.data.SubscriptionRow
import java.math.BigDecimal
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.NumberFormat
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Numbers, dates and money the way the phone's locale writes them. */
@Immutable
class Formats(val locale: Locale) {
    private val plain = NumberFormat.getNumberInstance(locale) as DecimalFormat
    private val point = DecimalFormatSymbols.getInstance(locale).decimalSeparator
    private val symbolFirst = (NumberFormat.getCurrencyInstance(locale) as DecimalFormat).toPattern().trimStart().startsWith('¤')
    private val ordinal by lazy { MessageFormat("{0,ordinal}", locale) }

    private fun pattern(skeleton: String) = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale)
    private val dayAndMonth = pattern("EEEEdMMMM")
    private val dayMonthYear = pattern("dMMMMyyyy")
    private val month = DateTimeFormatter.ofPattern("LLLL", locale)
    private val monthYear = pattern("LLLLyyyy")
    private val year = pattern("yyyy")

    fun symbol(currency: String) = SYMBOLS[currency] ?: currency

    /** "23.99" */
    fun amount(minor: Long, currency: String): String {
        val digits = AmountInput.digits(currency)
        plain.minimumFractionDigits = digits
        plain.maximumFractionDigits = digits
        return plain.format(BigDecimal.valueOf(minor, digits))
    }

    /** The same number the way someone would type it, so it can be edited: "1299.00", never "1,299.00". */
    fun typed(minor: Long, currency: String): String =
        BigDecimal.valueOf(minor, AmountInput.digits(currency)).toPlainString().let { if (point == ',') it.replace('.', ',') else it }

    /** "23.99 zł" */
    fun money(minor: Long, currency: String): String =
        if (before(currency)) symbol(currency) + gap(currency) + amount(minor, currency) else amount(minor, currency) + "\u00A0" + symbol(currency)

    /** "$9.85 (≈ 47.99 zł)" when the service charges in another currency. */
    fun price(row: SubscriptionRow): String {
        val charged = money(row.minor, row.currency)
        return if (row.priceMinor == null || row.priceCurrency == null) charged
        else money(row.priceMinor, row.priceCurrency) + " (" + about(charged, row) + ")"
    }

    /** Marks an amount that depends on the next exchange rate. */
    fun about(text: String, row: SubscriptionRow): String = if (row.priceMinor == null) text else "≈\u00A0$text"

    /** The big number and its small rest: "365" and ".95 zł". The first part is a leading symbol, if any. */
    fun split(minor: Long, currency: String): Triple<String, String, String> {
        val text = amount(minor, currency)
        val at = if (AmountInput.digits(currency) == 0) text.length else text.lastIndexOf(point)
        val first = before(currency)
        return Triple(
            if (first) symbol(currency) + gap(currency) else "",
            text.substring(0, at),
            text.substring(at) + if (first) "" else "\u00A0" + symbol(currency),
        )
    }

    private fun before(currency: String) = symbolFirst && currency !in AFTER
    private fun gap(currency: String) = if (symbol(currency).length > 1) "\u00A0" else ""

    fun day(date: LocalDate): String = dayAndMonth.format(date).upFirst()
    /** The same, for the middle of a sentence. */
    fun dayInText(date: LocalDate): String = dayAndMonth.format(date)
    fun date(date: LocalDate): String = dayMonthYear.format(date)
    fun month(month: YearMonth): String = this.month.format(month).upFirst()
    /** After "since": Polish needs another form of the month's name there. */
    fun monthInText(month: YearMonth): String = if (locale.language == "pl") MONTHS_PL[month.monthValue - 1] else this.month.format(month)
    fun monthYear(month: YearMonth): String = monthYear.format(month)
    fun year(month: YearMonth): String = year.format(month)
    fun ordinal(day: Int): String = ordinal.format(arrayOf<Any>(day))
    fun number(n: Int): String = NumberFormat.getIntegerInstance(locale).format(n)

    private fun String.upFirst() = replaceFirstChar { it.titlecase(locale) }

    private companion object {
        val MONTHS_PL = listOf(
            "stycznia", "lutego", "marca", "kwietnia", "maja", "czerwca", "lipca", "sierpnia", "września", "października", "listopada", "grudnia",
        )
        val SYMBOLS = mapOf(
            "PLN" to "zł", "EUR" to "€", "USD" to "$", "GBP" to "£", "CZK" to "Kč", "SEK" to "kr", "NOK" to "kr", "DKK" to "kr",
            "HUF" to "Ft", "UAH" to "₴", "JPY" to "¥",
        )

        /** Written after the number even in locales that usually put the symbol first. */
        val AFTER = setOf("PLN", "CZK", "SEK", "NOK", "DKK", "HUF", "UAH")
    }
}

val LocalFormats = staticCompositionLocalOf<Formats> { error("Formats not provided") }
