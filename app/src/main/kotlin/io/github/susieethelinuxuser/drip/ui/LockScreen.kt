package io.github.susieethelinuxuser.drip.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.susieethelinuxuser.drip.AppLock
import io.github.susieethelinuxuser.drip.OwnerWants
import io.github.susieethelinuxuser.drip.R
import io.github.susieethelinuxuser.drip.ui.theme.DripType
import io.github.susieethelinuxuser.drip.ui.theme.LocalDripColors

@Composable
fun LockScreen(unlock: () -> Unit) {
    Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(horizontal = Side, vertical = 14.dp), Arrangement.Center) {
        Text(stringResource(R.string.locked), Modifier.semantics { heading() }, style = DripType.title, color = LocalDripColors.current.ink)
        MainButton(stringResource(R.string.unlock), unlock, Modifier.padding(top = 22.dp).fillMaxWidth())
    }
}

/** [ask] checks the owner first, also for turning it off: a borrowed phone must not stay open for good. */
@Composable
fun LockSetting(lock: AppLock, ask: (OwnerWants) -> Unit) {
    val colors = LocalDripColors.current
    val enabled by lock.enabled.collectAsStateWithLifecycle()
    var missing by remember { mutableStateOf(false) }
    Toggle(stringResource(R.string.app_lock), enabled) { enable ->
        missing = !lock.canLock()
        if (!missing) ask(if (enable) OwnerWants.TURN_ON else OwnerWants.TURN_OFF) else if (!enable) lock.turn(false)
    }
    Text(stringResource(R.string.app_lock_text), style = DripType.small, color = colors.muted)
    if (missing) Text(stringResource(R.string.app_lock_missing), Modifier.padding(top = 6.dp), style = DripType.small, color = colors.danger)
}
