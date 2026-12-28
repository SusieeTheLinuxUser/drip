package io.github.susieethelinuxuser.drip.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import io.github.susieethelinuxuser.drip.R
import io.github.susieethelinuxuser.drip.core.Merchants
import io.github.susieethelinuxuser.drip.data.PaymentGroup
import io.github.susieethelinuxuser.drip.data.SubscriptionRow
import io.github.susieethelinuxuser.drip.ui.theme.DripType
import io.github.susieethelinuxuser.drip.ui.theme.LocalDripColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun PaymentsScreen(
    model: DripViewModel, state: DripState, padding: PaddingValues, stopped: Boolean, back: () -> Unit,
    open: (Long) -> Unit, save: (PaymentGroup, SubscriptionRow) -> Unit,
) {
    val formats = LocalFormats.current
    val colors = LocalDripColors.current
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<PaymentGroup?>(null) }
    var editing by remember { mutableStateOf(false) }
    val groups by produceState<List<PaymentGroup>?>(null, stopped) {
        value = model.payments(stopped)
    }
    val visible by produceState<List<PaymentGroup>?>(null, groups, query) {
        val all = groups
        val term = Merchants.fold(query.trim())
        value = withContext(Dispatchers.Default) { all?.filter { it.matches(term) } }
    }
    val group = selected
    if (group != null) {
        val close = { selected = null; editing = false }
        BackHandler { close() }
        val row = group.draft
        val manual = state.active.filter { it.row.merchantKey.isEmpty() && it.currency == row.currency }
            .sortedByDescending { it.row.brandId != null && it.row.brandId == row.brandId || it.row.name.equals(row.name, true) }
        if (editing || manual.isEmpty()) {
            EditScreen(null, state.today, row.currency, padding, close, { save(group, it) }, {}, {}, draft = row)
            return
        }
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = Side),
            verticalArrangement = Arrangement.spacedBy(ButtonGap),
            contentPadding = PaddingValues(bottom = Side),
        ) {
            item {
                TextAction(stringResource(R.string.back), close)
                Text(row.name, style = DripType.title, color = colors.ink)
                Text(stringResource(R.string.link_existing), Modifier.padding(top = 20.dp).semantics { heading() },
                    style = DripType.row, color = colors.ink)
                Text(stringResource(R.string.link_hint), Modifier.padding(vertical = ButtonGap), style = DripType.body, color = colors.muted)
            }
            items(manual) { sub ->
                QuietButton(sub.row.name + " · " + formats.money(sub.row.minor, row.currency), { save(group, sub.row) }, Modifier.fillMaxWidth())
            }
            item {
                QuietButton(stringResource(R.string.add_as_new), { editing = true }, Modifier.fillMaxWidth(), ground = colors.ground)
            }
        }
        return
    }
    Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = Side)) {
        TextAction(stringResource(R.string.back), back)
        Text(stringResource(if (stopped) R.string.stopped_payments else R.string.search_payments), style = DripType.statement, color = colors.ink)
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(vertical = 12.dp),
            label = { Text(stringResource(R.string.search_merchant)) }, singleLine = true)
        val results = visible
        if (results == null) CircularProgressIndicator() else if (results.isEmpty()) {
            Text(stringResource(R.string.no_payments), color = colors.muted)
        } else LazyColumn {
            items(results, key = { it.ids.first() }) { entry ->
                val row = entry.draft
                val linked = entry.linked?.let(state::find)
                val action = when {
                    linked != null -> Modifier.clickable(role = Role.Button) { open(linked.id) }
                    entry.linked == null -> {
                        val status = stringResource(R.string.not_linked)
                        Modifier.semantics { stateDescription = status }.clickable(role = Role.Button) { selected = entry }
                    }
                    else -> Modifier
                }
                Column(Modifier.fillMaxWidth().then(action).padding(vertical = 14.dp)) {
                    Text(row.name, style = DripType.row, color = colors.ink)
                    Text(stringResource(R.string.payment_facts, entry.ids.size, formats.date(row.anchor), formats.money(row.minor, row.currency)),
                        style = DripType.small, color = colors.muted)
                    val label = when {
                        linked != null -> "✓ " + stringResource(R.string.linked_to, linked.row.name)
                        entry.linked == null -> stringResource(R.string.link_or_add)
                        else -> stringResource(R.string.dismissed_group)
                    }
                    Text(label, Modifier.padding(top = ButtonGap), style = DripType.top,
                        color = if (entry.linked != null && linked == null) colors.muted else colors.ink)
                }
                HorizontalDivider(color = colors.line)
            }
        }
    }
}
