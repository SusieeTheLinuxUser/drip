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
        destination.value = intent.reminderTarget()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) destination.value = intent.reminderTarget()
        setContent { DripApp(model, destination.value) { destination.value = null } }
    }

    override fun onStart() {
        super.onStart()
        model.refreshDay()
        (application as io.github.susieethelinuxuser.drip.DripApp).reminders.refresh()
    }
}
