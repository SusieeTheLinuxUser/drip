package io.github.susieethelinuxuser.drip.core

import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class ReminderTest {
    private val enabled = ReminderSettings(enabled = true)
    private fun bill(date: String, period: Period = Period.MONTHLY, paid: Boolean = false): Renewal {
        val anchor = LocalDate.parse(date)
        return Renewal(1, Schedule(period, anchor, anchor.dayOfMonth, paid), 9999, "PLN")
    }

    private fun at(time: String, vararg items: Renewal, settings: ReminderSettings = enabled,
                   sent: Set<String> = emptySet(), zone: String = "UTC") =
        planReminders(Clock.fixed(Instant.parse(time), ZoneId.of(zone)), settings, items.toList(), sent::contains)

    @Test fun monthEndsRecoverAfterFebruary() {
        val monthly = bill("2027-01-31", paid = true)
        val plan = at("2027-02-25T10:00:00Z", monthly)
        assertEquals("1/2027-02-28", plan.due.single().key)
        assertEquals(Instant.parse("2027-03-28T10:00:00Z"), plan.nextAlarm)
    }

    @Test fun leapDayYearlyAndQuarterly() {
        val yearly = bill("2024-02-29", Period.YEARLY, true)
        assertEquals(7, at("2028-02-22T11:00:00Z", yearly).due.single().days)
        assertEquals(7, at("2027-02-21T11:00:00Z", yearly).due.single().days)
        assertEquals(3, at("2027-04-27T10:00:00Z", bill("2027-01-31", Period.QUARTERLY, true)).due.single().days)
    }

    @Test fun weeklySevenDaysBecomesOne() {
        val weekly = bill("2027-01-01", Period.WEEKLY, true)
        val now = "2027-01-05T10:00:00Z"
        assertEquals(3, at(now, weekly).due.single().days)
        assertEquals(Instant.parse("2027-01-07T10:00:00Z"), at(now, weekly, settings = enabled.copy(regular = 7)).nextAlarm)
    }

    @Test fun localMorningAcrossBothClockChanges() {
        for ((day, hour) in listOf("03-28" to "08", "10-31" to "09")) {
            val target = LocalDate.parse("2027-$day").plusDays(3)
            val plan = at("2027-${day}T00:00:00Z", bill(target.toString()), zone = "Europe/Warsaw")
            assertEquals(Instant.parse("2027-${day}T$hour:00:00Z"), plan.nextAlarm)
        }
    }

    @Test fun rebootAndClockRollbackUsePersistedKeys() {
        val bill = bill("2027-01-10")
        val plan = at("2027-01-06T09:00:00Z", bill)
        val fired = at(plan.nextAlarm.toString(), bill)
        val sent = setOf(fired.due.single().key)
        for (day in listOf("06", "07", "08", "10")) {
            val after = at("2027-01-${day}T14:00:00Z", bill.copy(minor = 700), sent = sent, zone = "America/New_York")
            assertTrue(after.due.isEmpty())
            assertEquals(Instant.parse("2027-02-07T15:00:00Z"), after.nextAlarm)
        }
    }

    @Test fun lateButNeverOvernightOrAfterCharge() {
        val bill = bill("2027-01-10")
        assertEquals(1, at("2027-01-09T19:59:59Z", bill).due.single().days)
        assertEquals(Instant.parse("2027-01-10T10:00:00Z"), at("2027-01-09T20:00:00Z", bill).nextAlarm)
        assertEquals(0, at("2027-01-10T10:00:00Z", bill).due.single().days)
        assertTrue(at("2027-01-10T20:00:00Z", bill).due.isEmpty())
        assertTrue(at("2027-01-14T12:00:00Z", bill).due.isEmpty())
    }

    @Test fun totalsAndReplanning() {
        val bill = bill("2027-01-10")
        val now = "2027-01-07T10:00:00Z"
        val plan = at(now, bill, bill.copy(id = 2), bill.copy(id = 3, currency = "EUR"))
        assertEquals(mapOf("PLN" to 19998L, "EUR" to 9999L), plan.totals)
        assertNull(at(now, bill, settings = enabled.copy(muted = setOf(1L))).nextAlarm)
        assertNull(at(now, bill, settings = enabled.copy(blocked = true)).nextAlarm)
        assertNull(at(now, bill, settings = ReminderSettings()).nextAlarm)
        assertNull(at(now).nextAlarm)
        assertEquals(Instant.parse("2027-01-09T10:00:00Z"), at(now, bill, settings = enabled.copy(regular = 1)).nextAlarm)
        assertEquals(Instant.parse("2027-01-12T10:00:00Z"), at(now, bill("2027-01-15")).nextAlarm)
    }
}
