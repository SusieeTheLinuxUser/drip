package io.github.susieethelinuxuser.drip

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.core.net.toUri
import androidx.core.content.edit
import io.github.susieethelinuxuser.drip.core.ReminderPlan
import io.github.susieethelinuxuser.drip.core.ReminderSettings
import io.github.susieethelinuxuser.drip.core.Renewal
import io.github.susieethelinuxuser.drip.core.planReminders
import io.github.susieethelinuxuser.drip.core.remainingReminders
import io.github.susieethelinuxuser.drip.data.Backup
import io.github.susieethelinuxuser.drip.data.Status
import io.github.susieethelinuxuser.drip.data.SubscriptionRow
import io.github.susieethelinuxuser.drip.ui.Formats
import java.time.Clock
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val CHANNEL = "renewals"
private const val ALARM = "io.github.susieethelinuxuser.drip.REMIND"
private const val DISMISS = "io.github.susieethelinuxuser.drip.DISMISS"
private const val NOTICE = 1
internal const val SHOWN = "shown"
internal const val OPEN_RENEWAL = "renewal"
internal const val OPEN_DATE = "renewal_date"
data class ReminderTarget(val id: Long, val day: Long)

@androidx.annotation.RequiresApi(28)
internal fun isBlockChange(intent: Intent): Boolean = when (intent.action) {
    NotificationManager.ACTION_APP_BLOCK_STATE_CHANGED -> true
    NotificationManager.ACTION_NOTIFICATION_CHANNEL_BLOCK_STATE_CHANGED ->
        intent.getStringExtra(NotificationManager.EXTRA_NOTIFICATION_CHANNEL_ID) == CHANNEL
    else -> false
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            DISMISS -> {
                val id = intent.dataString ?: return
                val pending = goAsync()
                (context.applicationContext as DripApp).reminders.dismiss(id, intent.getStringArrayExtra(SHOWN)?.toSet().orEmpty()) { pending.finish() }
                return
            }
            ALARM, Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_LOCALE_CHANGED -> Unit
            else -> if (Build.VERSION.SDK_INT < 28 || !isBlockChange(intent)) return
        }
        val pending = goAsync()
        val app = context.applicationContext as DripApp
        app.reminders.refresh {
            // The widgets say "today" and "tomorrow" too.
            if (intent.action == ALARM) pending.finish() else app.widgets.refresh { pending.finish() }
        }
    }
}

internal fun SubscriptionRow.canRemind() = status == Status.ACTIVE && !stopped

/** One writer for settings changes, database updates and system broadcasts. */
class Reminders(private val app: DripApp) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private val prefs by lazy { app.getSharedPreferences("renewals", Context.MODE_PRIVATE) }
    private val notifications by lazy { app.getSystemService(NotificationManager::class.java)!! }
    val settings = MutableStateFlow<ReminderSettings?>(null)

    private fun alarmIntent() = Intent(app, ReminderReceiver::class.java).setAction(ALARM)

    private var observer: Job? = null

    private fun postedNotice() = notifications.activeNotifications.firstOrNull { it.id == NOTICE }?.notification

    // A swipe may race a silent replacement. Never clear a newer batch.
    fun dismiss(id: String, keys: Set<String> = emptySet(), finished: () -> Unit) = scope.launch {
        try {
            lock.withLock {
                val posted = postedNotice() ?: return@withLock
                if (posted.extras.getString(DISMISS) == id) {
                    notifications.cancel(NOTICE)
                } else if (keys.isNotEmpty()) {
                    removeDismissed(posted, keys)
                }
            }
        } finally {
            finished()
        }
    }

    private suspend fun removeDismissed(posted: Notification, keys: Set<String>) {
        val shown = posted.extras.getStringArray(SHOWN)?.toSet().orEmpty()
        if (shown.none { it in keys }) return
        val rows = app.repository.reminderRows().filter { it.canRemind() }
        val active = rows.map { Renewal(it.id, it.schedule, it.minor, it.currency) }
        val kept = remainingReminders(LocalDate.now(), active, shown - keys)
        if (kept.isEmpty()) {
            notifications.cancel(NOTICE)
            return
        }
        val replacement = app.reminderNotification(ReminderPlan(kept, null), rows.associateBy { it.id }, posted)
        if (postedNotice()?.deleteIntent != posted.deleteIntent || blocked()) return
        if (Build.VERSION.SDK_INT >= 33 && app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        try {
            notifications.notify(NOTICE, replacement)
        } catch (_: SecurityException) {
            // Notification permission changed during the refresh.
        }
    }

    private fun blocked() = !notifications.areNotificationsEnabled() ||
        notifications.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE

    fun refresh(finished: () -> Unit = {}) = scope.launch {
        try {
            reconcile()
        } finally {
            finished()
        }
    }

    fun change(update: (ReminderSettings) -> ReminderSettings) {
        scope.launch {
            reconcile(update)
        }
    }

    private fun stored() = ReminderSettings(
        enabled = prefs.getBoolean("enabled", false),
        regular = prefs.getInt("regular", 3),
        yearly = prefs.getInt("yearly", 7),
        muted = prefs.getStringSet("muted", null).orEmpty().map(String::toLong).toSet(),
        offered = prefs.getBoolean("offered", false),
    )

    private fun SharedPreferences.Editor.put(choice: ReminderSettings) {
        putBoolean("enabled", choice.enabled)
        putInt("regular", choice.regular)
        putInt("yearly", choice.yearly)
        putStringSet("muted", choice.muted.map(Long::toString).toSet())
        putBoolean("offered", choice.offered)
    }

    suspend fun backup(): Backup = lock.withLock { app.repository.backup(stored()) }

    /** Returns true when reminders are on but Android blocks them, as on a phone that was never asked. */
    suspend fun restore(backup: Backup): Boolean {
        // The lock keeps database updates from pairing the new rows with the old settings.
        lock.withLock {
            app.repository.restore(backup)
            notifications.cancel(NOTICE)
            prefs.edit(commit = true) {
                // Delivered charges are remembered by row id, and the ids now mean other subscriptions.
                clear()
                put(backup.reminders.copy(offered = true))
            }
        }
        reconcile()
        return settings.value?.let { it.enabled && it.blocked } == true
    }

    private suspend fun reconcile(update: ((ReminderSettings) -> ReminderSettings)? = null): Unit = lock.withLock {
        val current = stored()
        val choice = update?.invoke(current) ?: current
        if (choice.enabled && observer == null) {
            observer = scope.launch { app.repository.subscriptionChanges.collect { reconcile() } }
        } else if (!choice.enabled) {
            observer?.cancel()
            observer = null
        }
        if (choice != current) prefs.edit(commit = true) { put(choice) }
        if (!choice.enabled) {
            settings.value = choice
            notifications.cancel(NOTICE)
            val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE
            PendingIntent.getBroadcast(app, 0, alarmIntent(), flags)?.let {
                app.getSystemService(AlarmManager::class.java)!!.cancel(it)
            }
            return@withLock
        }
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, app.getString(R.string.reminders), NotificationManager.IMPORTANCE_DEFAULT)
        )
        val blocked = blocked()
        settings.value = choice.copy(blocked = blocked)
        val alarms = app.getSystemService(AlarmManager::class.java)!!
        val alarm = PendingIntent.getBroadcast(app, 0, alarmIntent(), PendingIntent.FLAG_IMMUTABLE)
        if (blocked) {
            if (Build.VERSION.SDK_INT >= 28) alarms.cancel(alarm) else {
                // Android 8 has no block-state broadcasts. Recheck once next morning without waking the phone.
                val zone = java.time.ZoneId.systemDefault()
                val next = LocalDate.now(zone).plusDays(1).atTime(10, 0).atZone(zone)
                alarms.set(AlarmManager.RTC, next.toInstant().toEpochMilli(), alarm)
            }
            notifications.cancel(NOTICE)
            return@withLock
        }

        val rows = app.repository.reminderRows().filter { it.canRemind() && it.id !in choice.muted }
        val active = rows.map { Renewal(it.id, it.schedule, it.minor, it.currency) }
        val clock = Clock.systemDefaultZone().let { Clock.fixed(it.instant(), it.zone) }
        val today = LocalDate.now(clock)
        val posted = postedNotice()
        val previous = posted?.extras?.getStringArray(SHOWN)?.toSet().orEmpty()
        // Android may have accepted the notification just before our process stopped.
        if (previous.any { !prefs.contains(it) }) prefs.edit(commit = true) {
            for (key in previous) if (!prefs.contains(key)) putLong(key, today.toEpochDay())
        }
        val plan = planReminders(clock, choice, active, prefs::contains)
        val next = plan.nextAlarm
        if (next == null) alarms.cancel(alarm)
        else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next.toEpochMilli(), alarm)

        val silent = plan.due.isEmpty()
        if (silent && posted == null) return@withLock
        val retained = remainingReminders(today, active, previous)
        if (silent && retained.isEmpty()) {
            notifications.cancel(NOTICE)
            return@withLock
        }
        val earlier = retained.filter { silent || prefs.getLong(it.key, -1) == today.toEpochDay() }
        val batch = plan.copy(due = (earlier + plan.due).sortedBy { it.date })
        if (Build.VERSION.SDK_INT >= 33 && app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return@withLock
        try {
            val notice = app.reminderNotification(batch, rows.associateBy { it.id }, if (silent) posted else null)
            if (silent) {
                if (posted!!.sameReminderContent(notice)) return@withLock
                if (postedNotice()?.deleteIntent != posted.deleteIntent) return@withLock
            }
            notifications.notify(NOTICE, notice)
            if (blocked()) {
                settings.value = choice.copy(blocked = true)
                return@withLock
            }
        } catch (_: SecurityException) {
            // Android can revoke permission while the database is being read.
            return@withLock
        }
        prefs.edit(commit = true) {
            for (item in plan.due) putLong(item.key, today.toEpochDay())
        }
    }
}

internal fun Notification.sameReminderContent(other: Notification): Boolean =
    extras.getStringArray(SHOWN).contentEquals(other.extras.getStringArray(SHOWN)) &&
        listOf(Notification.EXTRA_TITLE, Notification.EXTRA_BIG_TEXT).all { key ->
            extras.getCharSequence(key)?.toString() == other.extras.getCharSequence(key)?.toString()
        }

internal fun Context.reminderNotification(plan: ReminderPlan, rows: Map<Long, SubscriptionRow>, previous: Notification? = null): Notification {
    val formats = Formats(resources.configuration.locales[0])
    val lines = plan.due.map { item ->
        val row = rows.getValue(item.renewal.id)
        val whenText = when (item.days) {
            0 -> getString(R.string.charge_today)
            1 -> getString(R.string.charge_tomorrow)
            else -> resources.getQuantityString(R.plurals.charge_in, item.days, item.days)
        }
        val template = if (row.anchorPaid || item.date != row.anchor) R.string.charge_estimate else R.string.charge_due
        getString(template, row.name, formats.price(row), whenText) + " · " + formats.date(item.date)
    }
    val single = plan.due.singleOrNull()
    val destination = Intent(this, MainActivity::class.java)
        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        .putExtra(OPEN_RENEWAL, single?.renewal?.id ?: 0L)
        .putExtra(OPEN_DATE, plan.due.first().date.toEpochDay())
    val tap = PendingIntent.getActivity(this, 0, destination, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    val title = if (single != null) getString(R.string.reminders) else {
        val amounts = plan.totals.entries.joinToString(" · ") { (code, minor) -> formats.money(minor, code) }
        getString(R.string.charge_total, amounts)
    }
    val public = Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_calendar)
        .setContentTitle(getString(R.string.charge_private)).build()
    val body = lines.joinToString("\n")
    val id = previous?.extras?.getString(DISMISS) ?: "drip:notice/${UUID.randomUUID()}"
    val keys = plan.due.map { it.key }.toTypedArray()
    val dismiss = Intent(this, ReminderReceiver::class.java).setAction(DISMISS).setData(id.toUri())
        .putExtra(SHOWN, keys)
    return Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_calendar)
        .setOnlyAlertOnce(previous != null)
        .setDeleteIntent(PendingIntent.getBroadcast(this, 0, dismiss, PendingIntent.FLAG_IMMUTABLE))
        .addExtras(Bundle().apply {
            putString(DISMISS, id)
            putStringArray(SHOWN, keys)
        })
        .setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(public)
        .setContentTitle(title).setContentText(body).setStyle(Notification.BigTextStyle().bigText(body))
        .setContentIntent(tap).setAutoCancel(true).build()
}
