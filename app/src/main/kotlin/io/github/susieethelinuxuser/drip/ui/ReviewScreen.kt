package io.github.susieethelinuxuser.drip.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.susieethelinuxuser.drip.R
import io.github.susieethelinuxuser.drip.core.Period
import io.github.susieethelinuxuser.drip.core.Reason
import io.github.susieethelinuxuser.drip.ui.theme.DripType
import io.github.susieethelinuxuser.drip.ui.theme.LocalDripColors

@Composable
fun ReviewScreen(state: DripState, padding: PaddingValues, onBack: () -> Unit, onYes: (Long, Period) -> Unit, onNo: (Long) -> Unit, onEnded: (Long) -> Unit) {
    val colors = LocalDripColors.current
    LazyColumn(Modifier.fillMaxSize(), contentPadding = padding, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item(key = "top") {
            Column(Modifier.padding(horizontal = Side)) {
                TextAction(stringResource(R.string.back), onBack)
                Text(
                    if (state.questions.isEmpty()) stringResource(R.string.all_checked) else stringResource(R.string.review_title),
                    Modifier.padding(top = 10.dp).semantics { heading() }, style = DripType.title, color = colors.ink,
                )
                if (state.questions.isEmpty()) MainButton(stringResource(R.string.done), onBack, Modifier.padding(top = 20.dp).fillMaxWidth())
                else Text(stringResource(R.string.review_sub), Modifier.padding(top = 6.dp), style = DripType.body, color = colors.muted)
            }
        }
        items(state.questions, key = { it.id }) { sub ->
            Question(sub, Modifier.animateItem(), onYes, onNo, onEnded)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Question(sub: SubUi, modifier: Modifier, onYes: (Long, Period) -> Unit, onNo: (Long) -> Unit, onEnded: (Long) -> Unit) {
    val colors = LocalDripColors.current
    val formats = LocalFormats.current
    var period by rememberSaveable(sub.id) { mutableStateOf(sub.row.period) }
    val silent = sub.row.stopped
    Column(modifier.padding(horizontal = Side).fillMaxWidth().background(colors.card, RoundedCornerShape(24.dp)).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LogoTile(sub.look)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(sub.row.name, style = DripType.row, color = colors.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(period.priced(formats.money(sub.row.minor, sub.currency)), style = DripType.small, color = colors.muted)
            }
        }
        Column(Modifier.padding(top = 14.dp), Arrangement.spacedBy(5.dp)) {
            if (silent) {
                sub.charges.lastOrNull()?.let { Text(stringResource(R.string.why_silent, formats.date(it.date)), style = DripType.body, color = colors.ink) }
            } else {
                for (reason in sub.row.reasons) Text(reason.text(sub), style = DripType.body, color = colors.ink)
                val recent = sub.charges.takeLast(3).asReversed()
                Text(
                    recent.joinToString("\n") { formats.date(it.date) + "  " + formats.money(-it.minor, it.currency) },
                    Modifier.padding(top = 5.dp), style = DripType.small, color = colors.muted,
                )
            }
        }
        if (!silent) FlowRow(Modifier.padding(top = 14.dp), Arrangement.spacedBy(7.dp), Arrangement.spacedBy(7.dp)) {
            for (p in Period.entries) Choice(p.label(), p == period, { period = p })
        }
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), Arrangement.spacedBy(8.dp)) {
            if (silent) {
                MainButton(stringResource(R.string.yes_cancelled), { onEnded(sub.id) }, Modifier.weight(1f))
                QuietButton(stringResource(R.string.still_paying), { onYes(sub.id, sub.row.period) }, Modifier.weight(1f), ground = colors.ground)
            } else {
                MainButton(stringResource(R.string.yes_add), { onYes(sub.id, period) }, Modifier.weight(1f))
                QuietButton(stringResource(R.string.no_skip), { onNo(sub.id) }, Modifier.weight(1f), ground = colors.ground)
            }
        }
    }
}

@Composable
private fun Reason.text(sub: SubUi): String {
    val n = sub.charges.size
    return when (this) {
        Reason.KNOWN_SERVICE -> stringResource(R.string.why_known, Look.brand(sub.row.brandId)?.name ?: sub.row.name)
        Reason.REGULAR -> stringResource(R.string.why_regular)
        Reason.SAME_AMOUNT -> stringResource(R.string.why_same)
        Reason.SMALL_CHANGES -> stringResource(R.string.why_small)
        Reason.PRICE_CHANGED -> stringResource(R.string.why_price)
        Reason.ONE_CHARGE -> stringResource(R.string.why_one)
        Reason.FEW_CHARGES -> pluralStringResource(R.plurals.why_few, n, LocalFormats.current.number(n))
        Reason.UNEVEN_DATES -> stringResource(R.string.why_uneven)
        Reason.MISSED_CHARGE -> stringResource(R.string.why_missed)
        Reason.SHARED_STORE -> stringResource(R.string.why_store)
        Reason.TRANSFER -> stringResource(R.string.why_transfer)
        Reason.OTHER_PURCHASES -> stringResource(R.string.why_other)
        Reason.WEEKLY_HABIT -> stringResource(R.string.why_weekly)
        Reason.CHARGED_AGAIN -> stringResource(R.string.why_again)
        Reason.CHECK_PLAN -> stringResource(R.string.confirm_plan)
    }
}
