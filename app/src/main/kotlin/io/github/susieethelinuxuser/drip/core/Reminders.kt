package io.github.susieethelinuxuser.drip.core

import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

data class ReminderSettings(
    val enabled: Boolean = false,
    val regular: Int = 3,
    val yearly: Int = 7,
    val muted: Set<Long> = emptySet(),
    val offered: Boolean = false,
    val blocked: Boolean = false,
)

data class Renewal(val id: Long, val schedule: Schedule, val minor: Long, val currency: String)
data class Due(val renewal: Renewal, val date: LocalDate, val days: Int) {
    // Amount, lead time and time zone can change without creating a new charge.
    val key get() = "${renewal.id}/$date"
}

data class ReminderPlan(val due: List<Due>, val nextAlarm: Instant?) {
    val totals get() = due.groupBy { it.renewal.currency }.mapValues { (_, items) -> items.sumOf { it.renewal.minor } }
}

/** Recompute from the current local day even when an old alarm fires late. */
fun planReminders(
    clock: Clock,
    settings: ReminderSettings,
    active: List<Renewal>,
    delivered: (String) -> Boolean,
): ReminderPlan {
    if (!settings.enabled || settings.blocked) return ReminderPlan(emptyList(), null)
    val now = ZonedDateTime.now(clock)
    val today = now.toLocalDate()
    // Once the daytime window closes, today's charge can no longer be announced.
    val earliest = if (now.hour >= 20) today.plusDays(1) else today
    val due = mutableListOf<Due>()
    var next: Instant? = null
    for (item in active) {
        if (item.id in settings.muted) continue
        val schedule = item.schedule
        val lead = when (schedule.period) {
            Period.YEARLY -> settings.yearly
            Period.WEEKLY -> if (settings.regular >= 7) 1 else settings.regular
            else -> settings.regular
        }
        var date = schedule.next(earliest)
        while (true) {
            val charge = Due(item, date, ChronoUnit.DAYS.between(today, date).toInt())
            if (!delivered(charge.key)) {
                val morning = maxOf(earliest, date.minusDays(lead.toLong())).atTime(10, 0).atZone(clock.zone)
                if (morning > now) {
                    next = minOf(next ?: morning.toInstant(), morning.toInstant())
                    break
                }
                due += charge
            }
            date = schedule.period.step(date, 1, schedule.billingDay)
        }
    }
    return ReminderPlan(due.sortedBy { it.date }, next)
}

/** Only retain charges that Android still displays and that are still expected. */
fun remainingReminders(today: LocalDate, active: List<Renewal>, shown: Set<String>): List<Due> =
    active.mapNotNull { item ->
        val date = item.schedule.next(today)
        Due(item, date, ChronoUnit.DAYS.between(today, date).toInt()).takeIf { it.key in shown }
    }.sortedBy { it.date }
