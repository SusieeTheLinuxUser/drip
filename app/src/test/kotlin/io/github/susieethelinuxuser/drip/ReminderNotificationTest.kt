package io.github.susieethelinuxuser.drip

import android.app.Notification
import android.content.Context
import android.os.Bundle
import io.github.susieethelinuxuser.drip.core.remainingReminders
import io.github.susieethelinuxuser.drip.ui.Place
import io.github.susieethelinuxuser.drip.ui.Tab
import io.github.susieethelinuxuser.drip.core.Due
import io.github.susieethelinuxuser.drip.core.Period
import io.github.susieethelinuxuser.drip.core.ReminderPlan
import io.github.susieethelinuxuser.drip.core.Renewal
import io.github.susieethelinuxuser.drip.data.Status
import io.github.susieethelinuxuser.drip.data.SubscriptionRow
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en")
class ReminderNotificationTest {
    private val row = SubscriptionRow(7, "Gym", null, minor = 4200, currency = "PLN", period = Period.MONTHLY,
        anchor = LocalDate.of(2027, 1, 1), billingDay = 1, anchorPaid = false, status = Status.ACTIVE)

    private fun notification(days: Int, vararg rows: SubscriptionRow): Notification {
        val due = rows.map {
            Due(Renewal(it.id, it.schedule, it.minor, it.currency), it.schedule.next(row.anchor), days)
        }
        val context: Context = RuntimeEnvironment.getApplication()
        return context.reminderNotification(ReminderPlan(due, null), rows.associateBy { it.id })
    }

    @Test fun recheckStatusAfterPlanning() {
        assertTrue(row.canRemind())
        assertFalse(row.copy(stopped = true).canRemind())
        for (status in listOf(Status.ASK, Status.REJECTED, Status.ENDED)) {
            assertFalse(row.copy(status = status).canRemind())
        }
    }

    @Test fun privateContentAndDetailTarget() {
        val notice = notification(0, row)
        assertEquals(Notification.VISIBILITY_PRIVATE, notice.visibility)
        assertEquals("A subscription charges soon", notice.publicVersion.extras.getString(Notification.EXTRA_TITLE))
        assertNull(notice.publicVersion.extras.getCharSequence(Notification.EXTRA_TEXT))
        assertEquals(7L, shadowOf(notice.contentIntent).savedIntent.getLongExtra(OPEN_RENEWAL, -1))
        assertTrue(notice.extras.getString(Notification.EXTRA_TEXT)!!.endsWith("today"))
        val estimate = notification(1, row.copy(anchorPaid = true)).extras.getString(Notification.EXTRA_TEXT)!!
        assertTrue(estimate.contains("expected") && estimate.endsWith("tomorrow"))
    }

    @Test @Config(qualifiers = "pl")
    fun groupedPolishReminderOpensChargeMonth() {
        val notice = notification(3, row, row.copy(id = 8, name = "Music", currency = "EUR"))
        val target = shadowOf(notice.contentIntent).savedIntent
        assertEquals(0L, target.getLongExtra(OPEN_RENEWAL, -1))
        assertEquals(row.anchor.toEpochDay(), target.getLongExtra(OPEN_DATE, -1))
        val lines = notice.extras.getString(Notification.EXTRA_BIG_TEXT)!!.lines()
        assertEquals(2, lines.size)
        assertTrue(lines.all { it.endsWith("za 3 dni") })
        assertTrue(notification(1, row).extras.getString(Notification.EXTRA_TEXT)!!.endsWith("jutro"))
    }

    @Test fun pendingTapSurvivesRecreationUntilConsumed() {
        val saved = Bundle()
        val tap = ReminderTarget(0, row.anchor.toEpochDay())
        saved.saveReminder(tap)
        assertEquals(tap, Bundle(saved).pendingReminder())
        saved.saveReminder(null)
        assertNull(Bundle(saved).pendingReminder())
        val first = Place.Main(Tab.CALENDAR, tap.day, 1)
        assertNotEquals(first, first.copy(tap = 2))
    }

    @Test fun removingOneMemberSilentlyKeepsTheOtherAndChangesTheTap() {
        val group = notification(3, row, row.copy(id = 8, currency = "EUR"))
        val keys = group.extras.getStringArray(SHOWN)!!.toSet()
        assertEquals(2, keys.size)
        val active = listOf(Renewal(row.id, row.schedule, row.minor, row.currency))
        val kept = remainingReminders(row.anchor.minusDays(2), active, keys)
        assertEquals(2, kept.single().days)
        val context: Context = RuntimeEnvironment.getApplication()
        val updated = context.reminderNotification(ReminderPlan(kept, null), mapOf(row.id to row), silent = true)
        assertTrue(updated.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)
        assertEquals(row.id, shadowOf(updated.contentIntent).savedIntent.getLongExtra(OPEN_RENEWAL, -1))
        assertEquals(listOf(kept.single().key), updated.extras.getStringArray(SHOWN)!!.toList())
        assertTrue(remainingReminders(row.anchor, emptyList(), keys).isEmpty())
        assertTrue(remainingReminders(row.anchor.plusDays(1), active, keys).isEmpty())
        assertTrue(remainingReminders(row.anchor, active, emptySet()).isEmpty())
    }
}
