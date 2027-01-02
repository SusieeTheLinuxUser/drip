package io.github.susieethelinuxuser.drip

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.susieethelinuxuser.drip.ui.DripApp
import io.github.susieethelinuxuser.drip.ui.DripViewModel
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val model: DripViewModel by viewModels {
        viewModelFactory { initializer { (application as io.github.susieethelinuxuser.drip.DripApp).run { DripViewModel(repository, reminders) } } }
    }

    private val destination = mutableStateOf<ReminderTarget?>(null)

    private fun Intent.reminderTarget(): ReminderTarget? {
        val id = getLongExtra(OPEN_RENEWAL, -1)
        return if (id < 0) null else ReminderTarget(id, getLongExtra(OPEN_DATE, 0))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.reminderTarget()?.let { destination.value = it }
    }

    private val app get() = application as io.github.susieethelinuxuser.drip.DripApp
    private val owner = OwnerCheck(this) { app.lock }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        destination.value = if (savedInstanceState == null) intent.reminderTarget() else savedInstanceState.pendingReminder()
        setContent { DripApp(model, app.lock, owner::ask, destination.value) { destination.value = null } }
        lifecycleScope.launch { app.lock.enabled.collect(::hideFromRecents) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.saveReminder(destination.value)
    }

    private val dayChanges = DayChanges { model.refreshDay() }

    override fun onStart() {
        super.onStart()
        dayChanges.start(this)
        model.refreshDay()
        app.reminders.refresh()
        app.widgets.watch()
        if (app.lock.arrived()) owner.ask(OwnerWants.OPEN)
    }

    override fun onStop() {
        unregisterReceiver(dayChanges)
        if (!isChangingConfigurations) app.lock.left()
        super.onStop()
    }
}

internal class DayChanges(private val refresh: () -> Unit) : BroadcastReceiver() {
    fun start(context: Context) {
        val filter = IntentFilter(Intent.ACTION_DATE_CHANGED).apply {
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        ContextCompat.registerReceiver(context, this, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onReceive(context: Context, intent: Intent) = refresh()
}

internal fun Bundle.saveReminder(target: ReminderTarget?) {
    if (target == null) {
        remove(OPEN_RENEWAL)
        remove(OPEN_DATE)
    } else {
        putLong(OPEN_RENEWAL, target.id)
        putLong(OPEN_DATE, target.day)
    }
}

internal fun Bundle.pendingReminder() =
    if (containsKey(OPEN_RENEWAL)) ReminderTarget(getLong(OPEN_RENEWAL), getLong(OPEN_DATE)) else null
