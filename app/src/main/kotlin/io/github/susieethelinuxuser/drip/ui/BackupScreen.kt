package io.github.susieethelinuxuser.drip.ui

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.susieethelinuxuser.drip.R
import io.github.susieethelinuxuser.drip.data.Backup
import io.github.susieethelinuxuser.drip.ui.theme.DripType
import io.github.susieethelinuxuser.drip.ui.theme.LocalDripColors

@Composable
fun BackupScreen(model: DripViewModel, state: DripState, padding: PaddingValues, back: () -> Unit, openReminders: () -> Unit) {
    val colors = LocalDripColors.current
    val resolver = LocalContext.current.contentResolver
    val step by model.backup.collectAsStateWithLifecycle()
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) model.saveBackup(resolver, uri)
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) model.readBackup(resolver, uri)
    }
    fun pick(launch: () -> Unit) = try {
        launch()
    } catch (_: ActivityNotFoundException) {
        // A phone without any file app.
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding).padding(horizontal = Side).padding(bottom = 16.dp),
        Arrangement.spacedBy(ButtonGap),
    ) {
        TextAction(stringResource(R.string.back), back)
        Text(stringResource(R.string.backup), Modifier.semantics { heading() }, style = DripType.title, color = colors.ink)
        val ready = step as? BackupState.Ready
        if (ready != null) {
            Contents(ready.backup)
            val replaces = !state.isEmpty || state.hasStatement
            if (replaces) Text(stringResource(R.string.restore_sure), style = DripType.body, color = colors.danger)
            MainButton(stringResource(R.string.restore_yes), { model.restoreBackup(ready.backup) }, Modifier.padding(top = 10.dp).fillMaxWidth())
            QuietButton(stringResource(R.string.restore_no), model::closeBackup, Modifier.fillMaxWidth())
            return@Column
        }
        Text(stringResource(R.string.backup_text), style = DripType.body, color = colors.muted)
        Text(stringResource(R.string.backup_private), style = DripType.body, color = colors.muted)
        if (step == BackupState.Working) {
            CircularProgressIndicator(color = colors.ink, trackColor = colors.line)
            return@Column
        }
        Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(ButtonGap)) {
            when (val done = step) {
                BackupState.Saved -> Text(stringResource(R.string.backup_saved), style = DripType.row, color = colors.ink)
                is BackupState.Restored -> {
                    Text(stringResource(R.string.restored), style = DripType.row, color = colors.ink)
                    Contents(done.backup)
                    if (done.remindersBlocked) {
                        Text(stringResource(R.string.reminder_blocked), style = DripType.body, color = colors.danger)
                        TextAction(stringResource(R.string.reminders), openReminders)
                    }
                }
                is BackupState.Failed -> Text(stringResource(done.reason), style = DripType.body, color = colors.danger)
                else -> Unit
            }
        }
        if (!state.isEmpty || state.hasStatement) {
            MainButton(stringResource(R.string.backup_save), { pick { create.launch("drip-${state.today}.json") } }, Modifier.padding(top = 10.dp).fillMaxWidth())
        }
        // File apps disagree on the type of a JSON file, so every file can be picked and the reader checks it.
        QuietButton(stringResource(R.string.backup_restore), { pick { open.launch(arrayOf("*/*")) } }, Modifier.fillMaxWidth())
    }
}

@Composable
private fun Contents(backup: Backup) {
    val formats = LocalFormats.current
    Text(
        stringResource(
            R.string.backup_contents, formats.date(backup.created),
            pluralStringResource(R.plurals.subscriptions, backup.shown, formats.number(backup.shown)),
            formats.number(backup.payments.size),
        ),
        style = DripType.body, color = LocalDripColors.current.ink,
    )
}
