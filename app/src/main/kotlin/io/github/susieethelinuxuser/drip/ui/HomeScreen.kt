@file:OptIn(ExperimentalSharedTransitionApi::class)

package io.github.susieethelinuxuser.drip.ui

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.susieethelinuxuser.drip.R
import io.github.susieethelinuxuser.drip.core.BlockMap
import io.github.susieethelinuxuser.drip.ui.theme.DripType
import io.github.susieethelinuxuser.drip.ui.theme.LocalDripColors

@Composable
fun HomeScreen(state: DripState, padding: PaddingValues, onOpen: (Long) -> Unit, onReview: () -> Unit, onAdd: () -> Unit, onPayments: () -> Unit, onReminders: () -> Unit) {
    val formats = LocalFormats.current
    val colors = LocalDripColors.current
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    val wallet = state.wallets.find { it.currency == chosen } ?: state.wallets.firstOrNull()

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = (maxWidth - Side * 2).coerceIn(1.dp, 560.dp)
        val scale = LocalFontScale.current
        val subs = wallet?.paying.orEmpty()
        val rows = remember(subs, width, scale) {
            BlockMap.home(subs.map { it.monthly }, width.value, scale).groupBy { it.top }.values.toList()
        }
        val costs = remember(subs) { subs.map { it.row.period.yearly(it.row.minor) } }
        val shares = remember(costs) { BlockMap.percentages(costs) }
        val total = remember(costs) { costs.sumOf { it.toDouble() } }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
            if (wallet != null) {
                item(key = "total") {
                    Column(Modifier.padding(horizontal = Side).padding(top = 14.dp)) {
                        TopLine(
                            stringResource(R.string.every_month),
                            pluralStringResource(R.plurals.subscriptions, wallet.subs.size, formats.number(wallet.subs.size)),
                        )
                        BigTotal(wallet.monthly, wallet.currency, Modifier.padding(top = 16.dp, bottom = 8.dp))
                        Text(stringResource(R.string.a_year, formats.money(wallet.yearly, wallet.currency)), style = DripType.body, color = colors.muted)
                        if (wallet.paying.any { it.row.priceMinor != null }) {
                            Text(stringResource(R.string.rates_move), style = DripType.body, color = colors.muted)
                        }
                        val free = (wallet.subs - wallet.paying.toSet()).sumOf { it.monthly }
                        if (free > 0) Text(stringResource(R.string.free_later, formats.money(free, wallet.currency)), style = DripType.body, color = colors.muted)
                    }
                }
                if (state.wallets.size > 1) item(key = "currencies") {
                    // Without exchange rates, adding currencies up would be a lie. Each one gets its own total and map.
                    FlowRow(Modifier.padding(horizontal = Side).padding(top = 14.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
                        for (w in state.wallets) Choice(formats.money(w.monthly, w.currency), w == wallet, { chosen = w.currency })
                    }
                }
            }
            if (state.upcoming.any { !it.row.stopped }) item(key = "offer") { ReminderOffer(onReminders) }
            if (state.questions.isNotEmpty()) item(key = "questions") { QuestionBar(state.questions.size, onReview) }
            if (wallet != null) {
                items(rows.size, key = { "map-$it" }, contentType = { "map" }) { index ->
                    val top = if (index == 0) 22.dp else BlockMap.GAP.dp
                    val bottom = if (index == rows.lastIndex) 14.dp else 0.dp
                    Box(Modifier.padding(horizontal = Side).padding(top = top, bottom = bottom).fillMaxWidth()) {
                        for (b in rows[index]) {
                            val sub = subs[b.index]
                            val share = if (costs[b.index] * 100.0 < total) "<1%" else "${formats.number(shares[b.index])}%"
                            val spoken = "${sub.row.name}, ${formats.money(sub.monthly, sub.currency)}, $share"
                            SubBlock(
                                sub.look, sub.row.name, formats.amount(sub.monthly, sub.currency), share, b.width.dp, b.height.dp,
                                Modifier.offset(x = b.left.dp).size(b.width.dp, b.height.dp).sharedBlock(sub.id)
                                    .clip(RoundedCornerShape(if (minOf(b.width, b.height) < 110) 14.dp else 18.dp))
                                    .background(sub.look.shownGround()).clickable { onOpen(sub.id) }
                                    .clearAndSetSemantics { contentDescription = spoken; role = Role.Button; onClick { onOpen(sub.id); true } },
                            )
                        }
                    }
                }
                items(state.upcoming, key = { it.id }, contentType = { "row" }) { sub ->
                    val amount = if (state.wallets.size == 1) formats.amount(sub.row.minor, sub.currency) else formats.money(sub.row.minor, sub.currency)
                    val line = when {
                        sub.row.stopped -> stringResource(R.string.maybe_cancelled)
                        sub.row.isFree(state.today) -> stringResource(if (sub.row.gifted) R.string.gift_until else R.string.free_until, formats.date(sub.next))
                        else -> dayText(sub.next, state.today)
                    }
                    SubRow(sub, line, formats.about(amount, sub.row), { onOpen(sub.id) })
                }
            } else item(key = "none") {
                Column(Modifier.padding(horizontal = Side, vertical = 28.dp)) {
                    Text(stringResource(R.string.nothing_active), style = DripType.statement, color = colors.ink)
                    if (state.hasStatement) QuietButton(stringResource(R.string.find_payment), onPayments, Modifier.padding(top = ButtonGap).fillMaxWidth())
                    MainButton(stringResource(R.string.tab_add), onAdd, Modifier.padding(top = ButtonGap).fillMaxWidth())
                }
            }
            if (state.ended.isNotEmpty()) {
                item(key = "ended") { Text(stringResource(R.string.cancelled), Modifier.padding(horizontal = Side).padding(top = 22.dp, bottom = 6.dp), style = DripType.top, color = colors.muted) }
                items(state.ended, key = { it.id }, contentType = { "row" }) { sub ->
                    SubRow(sub, sub.row.period.label(), formats.money(sub.row.minor, sub.currency), { onOpen(sub.id) })
                }
            }
            item(key = "reminders") { TextAction(stringResource(R.string.reminders), onReminders, Modifier.padding(horizontal = Side)) }
            item(key = "end") { Spacer(Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun QuestionBar(count: Int, onReview: () -> Unit) {
    val colors = LocalDripColors.current
    Row(
        Modifier.padding(horizontal = Side).padding(top = 18.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(colors.card)
            .clickable(role = Role.Button, onClick = onReview).padding(horizontal = 16.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(pluralStringResource(R.plurals.to_check, count, LocalFormats.current.number(count)), Modifier.weight(1f), style = DripType.row, color = colors.ink)
        Icon(painterResource(R.drawable.ic_forward), null, Modifier.size(20.dp), tint = colors.muted)
    }
}

@Composable
private fun SubBlock(look: Look, name: String, amount: String, share: String, width: Dp, height: Dp, modifier: Modifier) {
    val scale = LocalFontScale.current
    val large = height >= 64.dp + 66.dp * scale && width >= 136.dp * scale
    val pad = if (large) 13.dp else 8.dp
    val price = if (large) DripType.blockAmount else DripType.block
    val label = if (large) DripType.block else DripType.blockSmall
    val room = (width - pad * 2).value
    val fit = (room / (amount.length * price.fontSize.value * 0.63f * scale)).coerceAtMost(1f)
    Column(modifier.padding(pad), verticalArrangement = Arrangement.SpaceBetween) {
        Logo(look, if (large) 34.dp else 22.dp, letterAt = Alignment.CenterStart)
        Column {
            val lines = if (height >= (if (large) 64.dp + 85.dp * scale else 40.dp + 70.dp * scale)) 2 else 1
            Text(name, style = label, color = look.text, maxLines = lines, overflow = TextOverflow.Ellipsis)
            Text(amount, style = price.copy(fontSize = price.fontSize * fit), color = look.text, maxLines = 1, softWrap = false)
            Text(share, style = DripType.blockSmall, color = look.text.copy(alpha = 0.8f), maxLines = 1)
        }
    }
}
