package io.github.susieethelinuxuser.drip.core

import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import kotlin.math.abs

enum class Period(
    /** How many charges make a year. */
    val perYear: Int,
    /** How many days a charge may move because of weekends and slow banks. */
    internal val slack: Int,
) {
    WEEKLY(52, 2), MONTHLY(12, 4), QUARTERLY(4, 6), YEARLY(1, 10);

    private val months get() = 12 / perYear

    /** The date [count] periods after [from]. [billingDay] brings back the 31st after a short month. */
    fun step(from: LocalDate, count: Int, billingDay: Int = from.dayOfMonth): LocalDate =
        if (this == WEEKLY) from.plusWeeks(count.toLong())
        else YearMonth.from(from).plusMonths(count.toLong() * months).let { it.atDay(billingDay.coerceAtMost(it.lengthOfMonth())) }

    /** Every charge date from [first] on, inside [from]..[to]. Stepping from [first] keeps short months from causing drift. */
    fun datesBetween(first: LocalDate, billingDay: Int, from: LocalDate, to: LocalDate): List<LocalDate> {
        val out = ArrayList<LocalDate>()
        val daysBefore = ChronoUnit.DAYS.between(first, from)
        var i = if (daysBefore <= 0) 0 else (daysBefore * perYear / 366).toInt().coerceAtLeast(1) - 1
        while (true) {
            val date = if (i == 0) first else step(first, i, billingDay)
            if (date > to) return out
            if (date >= from) out += date
            i++
        }
    }

    fun nextOnOrAfter(first: LocalDate, billingDay: Int, today: LocalDate): LocalDate =
        datesBetween(first, billingDay, today, maxOf(first, today).plusDays(367)).first()

    /**
     * The day of the month that explains [dates] best. For 31 Jan, 28 Feb, 31 Mar it is 31, not 28.
     * Banks book late (after a weekend) far more often than early, so early costs double.
     * Ties go to the day of the newest charge.
     */
    fun billingDay(dates: List<LocalDate>): Int {
        val newest = dates.last().dayOfMonth
        // A 28th in a normal year is consistent with either day. Require an actual leap-day payment.
        if (this == YEARLY && dates.any { it.dayOfMonth == 29 } &&
            dates.all { it.monthValue == 2 && it.dayOfMonth == it.lengthOfMonth() }
        ) return 29
        if (this == WEEKLY || this == YEARLY) return newest
        return (1..31).minWith(compareBy({ d -> dates.sumOf { late(it, d).let { off -> if (off < 0) -2 * off else off } } }, { abs(it - newest) }))
    }

    /** Undoes a weekend shift: a charge meant for the 31st but booked on the 1st belongs to the month before. */
    fun dueDate(charged: LocalDate, billingDay: Int): LocalDate {
        if (this == WEEKLY || this == YEARLY) return charged
        return (-1L..1L).map { m ->
            YearMonth.from(charged).plusMonths(m).let { it.atDay(billingDay.coerceAtMost(it.lengthOfMonth())) }
        }.minBy { abs(ChronoUnit.DAYS.between(charged, it)) }
    }

    /** What this costs in a year, in minor units. */
    fun yearly(minor: Long): Long = Math.multiplyExact(minor, perYear.toLong())

    companion object {
        /** Rounds half up, as people expect with money. Only for amounts that are not negative. */
        fun monthlyFromYearly(yearly: Long): Long = (yearly + 6) / 12

        /** Days between [date] and the closest [day] of a month. */
        internal fun distance(date: LocalDate, day: Int): Int = abs(late(date, day))

        /** The same, but negative when [date] comes before that day. */
        private fun late(date: LocalDate, day: Int): Int = (-1L..1L).map { m ->
            val month = YearMonth.from(date).plusMonths(m)
            ChronoUnit.DAYS.between(month.atDay(day.coerceAtMost(month.lengthOfMonth())), date).toInt()
        }.minBy { abs(it) }
    }
}
