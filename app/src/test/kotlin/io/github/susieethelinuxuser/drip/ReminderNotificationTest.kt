package io.github.susieethelinuxuser.drip

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import io.github.susieethelinuxuser.drip.core.remainingReminders
import io.github.susieethelinuxuser.drip.ui.Place
import io.github.susieethelinuxuser.drip.ui.Tab
import io.github.susieethelinuxuser.drip.ui.reminderPage
import io.github.susieethelinuxuser.drip.core.Due
import io.github.susieethelinuxuser.drip.core.Period
import io.github.susieethelinuxuser.drip.core.ReminderPlan
import io.github.susieethelinuxuser.drip.core.Renewal
import io.github.susieethelinuxuser.drip.data.Status
import io.github.susieethelinuxuser.drip.data.SubscriptionRow
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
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
            Due(Renewal(it.id, it.schedule, it.minor, it.currency), it.schedule.next(it.anchor), days)
        }
        val context: Context = RuntimeEnvironment.getApplication()
        return context.reminderNotification(ReminderPlan(due, null), rows.associateBy { it.id })
    }

    @Test @Config(sdk = [33])
    fun unblockingAppOrRenewalChannelReachesTheReceiver() {
        val app: Context = RuntimeEnvironment.getApplication()
        val channel = Intent(NotificationManager.ACTION_NOTIFICATION_CHANNEL_BLOCK_STATE_CHANGED)
            .putExtra(NotificationManager.EXTRA_NOTIFICATION_CHANNEL_ID, "renewals")
        for (intent in listOf(Intent(NotificationManager.ACTION_APP_BLOCK_STATE_CHANGED), channel)) {
            intent.setPackage(app.packageName).putExtra(NotificationManager.EXTRA_BLOCKED_STATE, false)
            assertTrue(isBlockChange(intent))
            val flags = android.content.pm.PackageManager.ResolveInfoFlags.of(0L)
            assertTrue(app.packageManager.queryBroadcastReceivers(intent, flags).any {
                it.activityInfo.name == ReminderReceiver::class.java.name
            })
        }
        assertFalse(isBlockChange(channel.putExtra(NotificationManager.EXTRA_NOTIFICATION_CHANNEL_ID, "other")))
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
        assertTrue(notice.extras.getString(Notification.EXTRA_TEXT)!!.contains("today"))
        val estimate = notification(1, row.copy(anchorPaid = true)).extras.getString(Notification.EXTRA_TEXT)!!
        assertTrue(estimate.contains("expected") && estimate.contains("tomorrow"))
    }

    @Test @Config(qualifiers = "pl")
    fun groupedPolishReminderOpensChargeMonth() {
        val notice = notification(3, row, row.copy(id = 8, name = "Music", currency = "EUR"))
        val target = shadowOf(notice.contentIntent).savedIntent
        assertEquals(0L, target.getLongExtra(OPEN_RENEWAL, -1))
        assertEquals(row.anchor.toEpochDay(), target.getLongExtra(OPEN_DATE, -1))
        val lines = notice.extras.getString(Notification.EXTRA_BIG_TEXT)!!.lines()
        assertEquals(2, lines.size)
        assertTrue(lines.all { it.contains("za 3 dni") })
        assertTrue(notification(1, row).extras.getString(Notification.EXTRA_TEXT)!!.contains("jutro"))
    }

    @Test fun dayChangesRefreshOnlyWhileRegistered() {
        val app: Context = RuntimeEnvironment.getApplication()
        var updates = 0
        val changes = DayChanges { updates++ }
        // Sent straight to this receiver: a broadcast would also reach the manifest ones, which need the real app.
        fun send(action: String) = shadowOf(app as android.app.Application).registeredReceivers
            .filter { it.broadcastReceiver === changes && it.intentFilter.hasAction(action) }
            .forEach { it.broadcastReceiver.onReceive(app, Intent(action)) }
        changes.start(app)
        for (action in listOf(Intent.ACTION_DATE_CHANGED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED)) send(action)
        assertEquals(3, updates)
        app.unregisterReceiver(changes)
        send(Intent.ACTION_DATE_CHANGED)
        assertEquals(3, updates)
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
        val updated = context.reminderNotification(ReminderPlan(kept, null), mapOf(row.id to row), previous = group)
        assertTrue(updated.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)
        assertEquals(row.id, shadowOf(updated.contentIntent).savedIntent.getLongExtra(OPEN_RENEWAL, -1))
        assertEquals(listOf(kept.single().key), updated.extras.getStringArray(SHOWN)!!.toList())
        assertTrue(remainingReminders(row.anchor, emptyList(), keys).isEmpty())
        assertTrue(remainingReminders(row.anchor.plusDays(1), active, keys).isEmpty())
        assertTrue(remainingReminders(row.anchor, active, emptySet()).isEmpty())
    }

    @Test fun priceEditRefreshesTotalAndKeepsDismissalScopedToTheOriginalBatch() {
        val other = row.copy(id = 8, name = "Music")
        val group = notification(3, row, other)
        val edited = row.copy(minor = 5300)
        val due = listOf(edited, other).map {
            Due(Renewal(it.id, it.schedule, it.minor, it.currency), it.anchor, 3)
        }
        val context: Context = RuntimeEnvironment.getApplication()
        val update = context.reminderNotification(ReminderPlan(due, null), listOf(edited, other).associateBy { it.id }, group)
        assertFalse(group.sameReminderContent(update))
        assertTrue(update.extras.getString(Notification.EXTRA_TITLE)!!.contains("95.00"))
        assertTrue(update.extras.getString(Notification.EXTRA_BIG_TEXT)!!.contains("53.00"))
        assertEquals(group.deleteIntent, update.deleteIntent)
        assertTrue(update.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)
        val fresh = notification(3, edited, other)
        assertTrue(update.sameReminderContent(fresh))
        assertNotEquals(update.deleteIntent, fresh.deleteIntent)
        assertFalse(update.sameReminderContent(notification(2, edited, other)))
    }

    @Test @Config(application = DripApp::class)
    fun delayedDismissalClearsRacingUpdateButLeavesNewBatch() = runBlocking {
        val app = RuntimeEnvironment.getApplication() as DripApp
        val manager = app.getSystemService(NotificationManager::class.java)!!
        val original = notification(3, row)
        val dismissed = shadowOf(original.deleteIntent).savedIntent.dataString!!
        val item = Due(Renewal(row.id, row.schedule, row.minor, row.currency), row.anchor, 2)
        val update = app.reminderNotification(ReminderPlan(listOf(item), null), mapOf(row.id to row), original)
        manager.notify(1, update)
        assertEquals(1, manager.activeNotifications.size)
        app.reminders.dismiss(dismissed) {}.join()
        assertTrue(manager.activeNotifications.isEmpty())
        manager.notify(1, notification(1, row.copy(id = 8)))
        app.reminders.dismiss(dismissed) {}.join()
        assertEquals(1, manager.activeNotifications.size)
    }

    @Test fun delayedTapAndAbsoluteDate() {
        val today = LocalDate.of(2027, 2, 1)
        val current = reminderPage(today, null)
        assertEquals(current - 1, reminderPage(today, today.minusDays(1).toEpochDay()))
        assertEquals(current + 1, reminderPage(today, today.plusMonths(1).toEpochDay()))
        assertEquals(current, reminderPage(today, Long.MAX_VALUE))
        val text = notification(3, row).extras.getString(Notification.EXTRA_TEXT)!!
        assertTrue(text, text.contains("in 3 days") && text.contains("2027"))
    }

    @Test @Config(application = DripApp::class)
    fun swipeDuringGroupingRetainsOnlyNewCharge() = runBlocking {
        val app = RuntimeEnvironment.getApplication() as DripApp
        val manager = app.getSystemService(NotificationManager::class.java)!!
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        val date = LocalDate.now().plusDays(2)
        val first = row.copy(id = 0, anchor = date, billingDay = date.dayOfMonth)
        val a = first.copy(id = app.repository.save(first))
        val second = first.copy(name = "Music")
        val b = second.copy(id = app.repository.save(second))
        val swipe = shadowOf(notification(2, a).deleteIntent).savedIntent
        val combined = notification(2, a, b)
        manager.notify(1, combined)
        assertEquals(2, manager.activeNotifications.single().notification.extras.getStringArray(SHOWN)!!.size)
        app.reminders.dismiss(swipe.dataString!!, swipe.getStringArrayExtra(SHOWN)!!.toSet()) {}.join()
        val remaining = manager.activeNotifications.single().notification
        assertEquals(listOf("${b.id}/$date"), remaining.extras.getStringArray(SHOWN)!!.toList())
        assertEquals(b.id, shadowOf(remaining.contentIntent).savedIntent.getLongExtra(OPEN_RENEWAL, -1))
    }
}
