package io.github.susieethelinuxuser.drip

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.susieethelinuxuser.drip.ui.DripApp
import io.github.susieethelinuxuser.drip.ui.DripViewModel

class MainActivity : ComponentActivity() {
    private val model: DripViewModel by viewModels {
        viewModelFactory { initializer { DripViewModel((application as io.github.susieethelinuxuser.drip.DripApp).repository) } }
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

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        destination.value = if (savedInstanceState == null) intent.reminderTarget() else savedInstanceState.pendingReminder()
        setContent { DripApp(model, destination.value) { destination.value = null } }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.saveReminder(destination.value)
    }

    override fun onStart() {
        super.onStart()
        model.refreshDay()
        val app = application as io.github.susieethelinuxuser.drip.DripApp
        app.reminders.refresh()
        app.widgets.watch()
    }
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
