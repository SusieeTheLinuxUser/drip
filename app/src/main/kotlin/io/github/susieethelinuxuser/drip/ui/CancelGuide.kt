package io.github.susieethelinuxuser.drip.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.susieethelinuxuser.drip.R
import io.github.susieethelinuxuser.drip.core.CancelPage
import io.github.susieethelinuxuser.drip.core.CancelSteps
import io.github.susieethelinuxuser.drip.core.LinkType
import io.github.susieethelinuxuser.drip.core.isWebLink
import io.github.susieethelinuxuser.drip.data.Seller
import io.github.susieethelinuxuser.drip.data.SubscriptionRow
import io.github.susieethelinuxuser.drip.ui.theme.DripType
import io.github.susieethelinuxuser.drip.ui.theme.LocalDripColors
import java.net.URLEncoder

private const val NEW_ISSUE = "https://github.com/SusieeTheLinuxUser/drip/issues/new"
const val ISSUE_CHOOSER = "$NEW_ISSUE/choose"

// An edited name can retain a catalogue logo. Never send that name or infer a service from it.
fun SubscriptionRow.cancelReport(): String {
    val service = Look.brand(brandId)?.name?.takeIf { it == name }
    val form = "$NEW_ISSUE?template=cancel-link.yml"
    return if (service == null) form else "$form&service=" + URLEncoder.encode(service, "UTF-8")
}

data class Cancellation(val provider: String?, val page: CancelPage?)

fun SubscriptionRow.cancellation(): Cancellation {
    val store = boughtThrough == Seller.GOOGLE_PLAY.id || boughtThrough == Seller.APPLE.id
    if (!store && cancelLink != null && isWebLink(cancelLink)) {
        return Cancellation(null, CancelPage(cancelLink, LinkType.NEEDS_STEPS, CancelSteps.UNVERIFIED))
    }
    val brand = Look.brand(if (store) boughtThrough else brandId)
    return Cancellation(brand?.name, brand?.cancelPage)
}

private fun CancelSteps.instructions() = when (this) {
    CancelSteps.UNVERIFIED -> R.string.steps_unverified
    CancelSteps.ADOBE -> R.string.steps_adobe
    CancelSteps.AMAZONPRIME -> R.string.steps_amazonprime
    CancelSteps.APPLE -> R.string.steps_apple
    CancelSteps.BITWARDEN -> R.string.steps_bitwarden
    CancelSteps.BOOKBEAT -> R.string.steps_bookbeat
    CancelSteps.CALM -> R.string.steps_calm
    CancelSteps.CHATGPT -> R.string.steps_chatgpt
    CancelSteps.CLAUDE -> R.string.steps_claude
    CancelSteps.CURSOR -> R.string.steps_cursor
    CancelSteps.DISCORD -> R.string.steps_discord
    CancelSteps.DISNEYPLUS -> R.string.steps_disneyplus
    CancelSteps.DROPBOX -> R.string.steps_dropbox
    CancelSteps.EA -> R.string.steps_ea
    CancelSteps.EVERNOTE -> R.string.steps_evernote
    CancelSteps.FIGMA -> R.string.steps_figma
    CancelSteps.GARMIN -> R.string.steps_garmin
    CancelSteps.GITHUB -> R.string.steps_github
    CancelSteps.GITHUBCOPILOT -> R.string.steps_githubcopilot
    CancelSteps.GOOGLEGEMINI -> R.string.steps_googlegemini
    CancelSteps.GOOGLEONE -> R.string.steps_googleone
    CancelSteps.GOOGLEPLAY -> R.string.steps_googleplay
    CancelSteps.GRAMMARLY -> R.string.steps_grammarly
    CancelSteps.HBOMAX -> R.string.steps_hbomax
    CancelSteps.ICLOUD -> R.string.steps_icloud
    CancelSteps.MEDIUM -> R.string.steps_medium
    CancelSteps.MICROSOFT365 -> R.string.steps_microsoft365
    CancelSteps.MIDJOURNEY -> R.string.steps_midjourney
    CancelSteps.NETFLIX -> R.string.steps_netflix
    CancelSteps.NORDVPN -> R.string.steps_nordvpn
    CancelSteps.NOTION -> R.string.steps_notion
    CancelSteps.ONE_PASSWORD -> R.string.steps_one_password
    CancelSteps.PATREON -> R.string.steps_patreon
    CancelSteps.PLAYSTATION -> R.string.steps_playstation
    CancelSteps.PRIMEVIDEO -> R.string.steps_primevideo
    CancelSteps.PROTON -> R.string.steps_proton
    CancelSteps.SPOTIFY -> R.string.steps_spotify
    CancelSteps.STRAVA -> R.string.steps_strava
    CancelSteps.SUBSTACK -> R.string.steps_substack
    CancelSteps.SURFSHARK -> R.string.steps_surfshark
    CancelSteps.TELEGRAM -> R.string.steps_telegram
    CancelSteps.TIDAL -> R.string.steps_tidal
    CancelSteps.TINDER -> R.string.steps_tinder
    CancelSteps.TODOIST -> R.string.steps_todoist
    CancelSteps.TWITCH -> R.string.steps_twitch
    CancelSteps.UBER -> R.string.steps_uber
    CancelSteps.YOUTUBE -> R.string.steps_youtube
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CancelActions(row: SubscriptionRow, onLink: (String) -> Unit) {
    val colors = LocalDripColors.current
    val (provider, page) = row.cancellation()
    var showing by rememberSaveable(row.id) { mutableStateOf(false) }
    val title = if (provider != null && page != null) stringResource(R.string.cancel_in, provider)
        else stringResource(R.string.cancel_guide)
    val url = page?.url
    val direct = page?.type == LinkType.DIRECT
    MainButton(title, {
        if (url != null && direct) onLink(url) else showing = true
    }, Modifier.padding(top = 12.dp).fillMaxWidth())
    if (direct) TextAction(stringResource(R.string.show_steps), { showing = true }, Modifier.fillMaxWidth())
    if (url != null && provider != null && row.boughtThrough.isEmpty()) {
        Text(stringResource(R.string.cancel_hint), Modifier.padding(top = if (direct) 0.dp else 10.dp), style = DripType.small, color = colors.muted)
    }
    if (!showing) return
    ModalBottomSheet(
        onDismissRequest = { showing = false },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.ground,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = Side).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(title, Modifier.semantics { heading() }, style = DripType.statement, color = colors.ink)
            Text(stringResource((page?.steps ?: CancelSteps.UNVERIFIED).instructions()), style = DripType.row, color = colors.ink)
            row.cancelNote?.let {
                Text(stringResource(R.string.your_note), style = DripType.small, color = colors.muted)
                Text(it, style = DripType.body, color = colors.ink)
            }
            if (url != null) {
                if (provider == null) Text(url, style = DripType.body, color = colors.ink)
                Text(stringResource(R.string.redirect_hint), style = DripType.body, color = colors.muted)
                val label = if (provider == null) R.string.open_own else R.string.open_site
                MainButton(stringResource(label), { onLink(url) }, Modifier.fillMaxWidth())
            }
            TextAction(stringResource(R.string.report_cancel), { onLink(row.cancelReport()) }, Modifier.fillMaxWidth(), colors.muted)
        }
    }
}
