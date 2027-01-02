package io.github.susieethelinuxuser.drip.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.susieethelinuxuser.drip.DripApp
import io.github.susieethelinuxuser.drip.R
import io.github.susieethelinuxuser.drip.ui.theme.DripType
import io.github.susieethelinuxuser.drip.ui.theme.LocalDripColors

@Composable
private fun reminders() = (LocalContext.current.applicationContext as DripApp).reminders

@Composable
fun ReminderOffer(open: () -> Unit) {
    val service = reminders()
    val state by service.settings.collectAsStateWithLifecycle()
    val settings = state ?: return
    var visible by rememberSaveable { mutableStateOf(!settings.offered) }
    if (!visible || settings.enabled) return
    LaunchedEffect(Unit) { service.change { it.copy(offered = true) } }
    val colors = LocalDripColors.current
    fun dismiss() { visible = false }
    Column(Modifier.padding(horizontal = Side).padding(top = 16.dp).fillMaxWidth()
        .background(colors.card, RoundedCornerShape(18.dp)).padding(16.dp, 10.dp)) {
        Text(stringResource(R.string.reminder_offer), style = DripType.body, color = colors.ink)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(ButtonGap)) {
            TextAction(stringResource(R.string.reminders), { dismiss(); open() })
            TextAction(stringResource(R.string.reminder_later), ::dismiss, color = colors.muted)
        }
    }
}

@Composable
fun MuteReminder(id: Long) {
    val service = reminders()
    val state by service.settings.collectAsStateWithLifecycle()
    val settings = state ?: return
    Toggle(stringResource(R.string.reminder_mute), id in settings.muted) { mute ->
        service.change { it.copy(muted = if (mute) it.muted + id else it.muted - id) }
    }
}

@Composable
internal fun Toggle(label: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = change).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.weight(1f), style = DripType.body, color = LocalDripColors.current.ink)
        Switch(checked, onCheckedChange = null)
    }
}

@Composable
fun ReminderScreen(padding: PaddingValues, back: () -> Unit) {
    val context = LocalContext.current
    val service = reminders()
    val state by service.settings.collectAsStateWithLifecycle()
    val settings = state ?: return
    val colors = LocalDripColors.current
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        service.change { it.copy(enabled = true, offered = true) }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding).padding(horizontal = Side),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        TextAction(stringResource(R.string.back), back)
        Text(stringResource(R.string.reminders), style = DripType.title, color = colors.ink)
        Toggle(stringResource(R.string.reminder_on), settings.enabled) { enable ->
            if (enable && Build.VERSION.SDK_INT >= 33 &&
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) request.launch(Manifest.permission.POST_NOTIFICATIONS)
            else service.change { it.copy(enabled = enable, offered = true) }
        }
        if (settings.blocked && settings.enabled) {
            Text(stringResource(R.string.reminder_blocked), style = DripType.body, color = colors.danger)
            QuietButton(stringResource(R.string.reminder_system), {
                context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
            })
        }
        Lead(stringResource(R.string.reminder_regular), settings.regular) { days -> service.change { it.copy(regular = days) } }
        Lead(stringResource(R.string.period_yearly), settings.yearly) { days -> service.change { it.copy(yearly = days) } }
        Text(stringResource(R.string.reminder_time), Modifier.padding(bottom = 24.dp), style = DripType.body, color = colors.muted)
    }
}

@Composable
private fun Lead(label: String, selected: Int, change: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = DripType.body, color = LocalDripColors.current.ink)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(ButtonGap), verticalArrangement = Arrangement.spacedBy(ButtonGap)) {
            for (days in listOf(1, 3, 7)) {
                Choice(pluralStringResource(R.plurals.lead_days, days, days), selected == days, { change(days) })
            }
        }
    }
}
