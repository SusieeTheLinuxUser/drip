package io.github.susieethelinuxuser.drip.core

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class PeriodTest {
    private fun d(s: String) = LocalDate.parse(s)

    @Test fun `the 31st comes back after short months`() {
        val dates = Period.MONTHLY.datesBetween(d("2027-01-31"), 31, d("2027-01-01"), d("2027-05-31"))
        assertEquals(listOf("2027-01-31", "2027-02-28", "2027-03-31", "2027-04-30", "2027-05-31").map(::d), dates)
    }

    @Test fun `29 February renews on the 28th in normal years`() {
        val dates = Period.YEARLY.datesBetween(d("2024-02-29"), 29, d("2024-01-01"), d("2028-12-31"))
        assertEquals(listOf("2024-02-29", "2025-02-28", "2026-02-28", "2027-02-28", "2028-02-29").map(::d), dates)
    }

    @Test fun `far away windows match counting one by one`() {
        for (p in Period.entries) {
            val first = d("2020-03-31")
            val all = p.datesBetween(first, 31, first, d("2031-12-31"))
            for (year in 2020..2031) for (month in 1..12) {
                val from = LocalDate.of(year, month, 1)
                val to = from.plusMonths(1).minusDays(1)
                assertEquals(all.filter { it in from..to }, p.datesBetween(first, 31, from, to))
            }
        }
    }

    @Test fun `billing day ignores weekend shifts and short months`() {
        assertEquals(31, Period.MONTHLY.billingDay(listOf("2027-01-31", "2027-02-28", "2027-03-31").map(::d)))
        assertEquals(5, Period.MONTHLY.billingDay(listOf("2026-10-05", "2026-11-05", "2026-12-07").map(::d)))
    }

    @Test fun `a late charge does not skip the next one`() {
        val due = Period.MONTHLY.dueDate(d("2027-03-01"), 31)
        assertEquals(d("2027-02-28"), due)
        assertEquals(d("2027-03-31"), Period.MONTHLY.step(due, 1, 31))
        assertEquals(d("2027-07-01"), Period.MONTHLY.step(Period.MONTHLY.dueDate(d("2027-05-31"), 1), 1, 1))
    }

    @Test fun `next charge can be today but never in the past`() {
        assertEquals(d("2027-01-05"), Period.MONTHLY.nextOnOrAfter(d("2026-10-05"), 5, d("2027-01-05")))
        assertEquals(d("2027-02-05"), Period.MONTHLY.nextOnOrAfter(d("2026-10-05"), 5, d("2027-01-06")))
        assertEquals(d("2027-10-05"), Period.YEARLY.nextOnOrAfter(d("2026-10-05"), 5, d("2026-10-06")))
    }

    @Test fun `monthly cost of other periods is rounded, not cut`() {
        assertEquals(1000, Period.monthlyFromYearly(Period.YEARLY.yearly(12_000)))
        assertEquals(833, Period.monthlyFromYearly(Period.YEARLY.yearly(9_999)))
        assertEquals(4333, Period.monthlyFromYearly(Period.WEEKLY.yearly(1_000)))
        assertEquals(36_595, Period.monthlyFromYearly(Period.MONTHLY.yearly(36_595)))
    }
}
