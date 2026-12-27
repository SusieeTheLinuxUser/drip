package io.github.susieethelinuxuser.drip.core

import java.time.LocalDate

/** Charge dates of one subscription: the real ones from statements and the expected ones after them. */
data class Schedule(
    val period: Period,
    /** Due date of the newest known charge, or of the first expected one when nothing was charged yet. */
    val anchor: LocalDate,
    val billingDay: Int,
    /** True when [anchor] was already paid, so that only later dates are still expected. */
    val anchorPaid: Boolean,
) {
    fun expectedBetween(from: LocalDate, to: LocalDate): List<LocalDate> =
        period.datesBetween(anchor, billingDay, from, to).filter { !anchorPaid || it > anchor }

    /** The next expected charge on [today] or later. */
    fun next(today: LocalDate): LocalDate =
        period.nextOnOrAfter(anchor, billingDay, if (anchorPaid) maxOf(today, anchor.plusDays(1)) else today)
}
