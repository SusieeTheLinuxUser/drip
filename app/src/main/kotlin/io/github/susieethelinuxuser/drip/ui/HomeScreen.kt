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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(state: DripState, padding: PaddingValues, onOpen: (Long) -> Unit, onReview: () -> Unit, onAdd: () -> Unit, onPayments: () -> Unit) {
    val formats = LocalFormats.current
    val colors = LocalDripColors.current
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    val wallet = state.wallets.find { it.currency == chosen } ?: state.wallets.firstOrNull()

    // The total and the map are always there. The currencies and the questions are not.
    val firstRow = 2 + (if (state.wallets.size > 1) 1 else 0) + (if (state.questions.isNotEmpty()) 1 else 0)

    LazyColumn(Modifier.fillMaxSize(), list, padding) {
        if (wallet != null) {
            item(key = "total") {
                Column(Modifier.padding(horizontal = Side).padding(top = 14.dp)) {
                    TopLine(
                        stringResource(R.string.every_month),
                        pluralStringResource(R.plurals.subscriptions, wallet.subs.size, formats.number(wallet.subs.size)),
                    )
                    BigTotal(wallet.monthly, wallet.currency, Modifier.padding(top = 16.dp, bottom = 8.dp))
                    Text(stringResource(R.string.a_year, formats.money(wallet.yearly, wallet.currency)), style = DripType.body, color = colors.muted)
                }
            }
            if (state.wallets.size > 1) item(key = "currencies") {
                // Without exchange rates, adding currencies up would be a lie. Each one gets its own total and map.
                FlowRow(Modifier.padding(horizontal = Side).padding(top = 14.dp), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
                    for (w in state.wallets) Choice(formats.money(w.monthly, w.currency), w == wallet, { chosen = w.currency })
                }
            }
        }
        if (state.questions.isNotEmpty()) item(key = "questions") { QuestionBar(state.questions.size, onReview) }
        if (wallet != null) {
            item(key = "map") {
                Map(wallet, onOpen, Modifier.padding(horizontal = Side).padding(top = 22.dp, bottom = 14.dp)) {
                    scope.launch { list.animateScrollToItem(firstRow) }
                }
            }
            items(state.upcoming, key = { it.id }, contentType = { "row" }) { sub ->
                val amount = if (state.wallets.size == 1) formats.amount(sub.row.minor, sub.currency) else formats.money(sub.row.minor, sub.currency)
                SubRow(sub, if (sub.row.stopped) stringResource(R.string.maybe_cancelled) else dayText(sub.next, state.today), amount, { onOpen(sub.id) })
            }
        } else item(key = "none") {
            Column(Modifier.padding(horizontal = Side, vertical = 28.dp)) {
                Text(stringResource(R.string.nothing_active), style = DripType.statement, color = colors.ink)
                if (state.hasStatement) QuietButton(stringResource(R.string.find_payment), onPayments, Modifier.fillMaxWidth())
                MainButton(stringResource(R.string.tab_add), onAdd, Modifier.padding(top = 20.dp).fillMaxWidth())
            }
        }
        if (state.ended.isNotEmpty()) {
            item(key = "ended") { Text(stringResource(R.string.cancelled), Modifier.padding(horizontal = Side).padding(top = 22.dp, bottom = 6.dp), style = DripType.top, color = colors.muted) }
            items(state.ended, key = { it.id }, contentType = { "row" }) { sub ->
                SubRow(sub, sub.row.period.label(), formats.money(sub.row.minor, sub.currency), { onOpen(sub.id) })
            }
        }
        item(key = "end") { Spacer(Modifier.height(16.dp)) }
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
private fun Map(wallet: Wallet, onOpen: (Long) -> Unit, modifier: Modifier, onMore: () -> Unit) {
    val formats = LocalFormats.current
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val width = maxWidth.coerceAtMost(560.dp)
        val height = (width * 0.95f).coerceAtMost(420.dp)
        val shown = remember(wallet) { BlockMap.visible(wallet.subs.map { it.monthly }) }
        val rest = remember(wallet) { wallet.subs.drop(shown).sumOf { it.monthly } }
        val blocks = remember(wallet, width) {
            BlockMap.layout(BlockMap.weights(wallet.subs.map { it.monthly }, shown), width.value, height.value, 5f, 44f)
        }
        Box(Modifier.size(width, height)) {
            for (b in blocks) {
                val place = Modifier.offset(b.left.dp, b.top.dp).size(b.width.dp, b.height.dp)
                if (b.index < shown) {
                    val sub = wallet.subs[b.index]
                    val spoken = "${sub.row.name}, ${formats.money(sub.monthly, sub.currency)}"
                    SubBlock(
                        sub.look, sub.row.name, formats.amount(sub.monthly, sub.currency), b.width.dp, b.height.dp,
                        place.sharedBlock(sub.id).clip(RoundedCornerShape(if (minOf(b.width, b.height) < 90) 14.dp else 18.dp))
                            .background(sub.look.shownGround()).clickable { onOpen(sub.id) }
                            .clearAndSetSemantics { contentDescription = spoken; role = Role.Button; onClick { onOpen(sub.id); true } },
                    )
                } else {
                    val colors = LocalDripColors.current
                    val count = wallet.subs.size - shown
                    val label = pluralStringResource(R.plurals.more, count, formats.number(count))
                    SubBlock(
                        Look(colors.line, colors.ink, colors.ink, null, "+"), label, formats.amount(rest, wallet.currency), b.width.dp, b.height.dp,
                        place.clip(RoundedCornerShape(14.dp)).background(colors.line).clickable(role = Role.Button, onClick = onMore),
                    )
                }
            }
        }
    }
}

/** One block in one of the three shapes of the sketch, picked by how much room there is. */
@Composable
fun SubBlock(look: Look, name: String, amount: String, width: Dp, height: Dp, modifier: Modifier) {
    val scale = LocalFontScale.current
    when {
        width >= 104.dp && height >= 84.dp + 44.dp * scale -> Column(modifier.padding(13.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Logo(look, 34.dp, letterAt = Alignment.CenterStart)
            Column {
                Text(name, style = DripType.block, color = look.text, maxLines = if (height > 170.dp) 2 else 1, overflow = TextOverflow.Ellipsis)
                Fitted(amount, DripType.blockAmount.fontSize.value, width - 26.dp, look.text, true)
            }
        }
        width >= 104.dp && width > height -> Row(modifier.padding(horizontal = 13.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Logo(look, 24.dp, letterAt = Alignment.CenterStart)
            Fitted(amount, 14f, width - 58.dp, look.text)
        }
        height >= 36.dp + 18.dp * scale -> Column(modifier.padding(horizontal = 9.dp, vertical = 8.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Logo(look, 20.dp, letterAt = Alignment.CenterStart)
            Fitted(amount, 12f, width - 18.dp, look.text)
        }
        else -> Box(modifier, contentAlignment = Alignment.Center) { Logo(look, 20.dp) }
    }
}

/** One line that shrinks when the number is long, because half an amount is worse than a small one. */
@Composable
private fun Fitted(text: String, size: Float, room: Dp, color: Color, large: Boolean = false) {
    val needed = text.length * size * 0.6f * LocalFontScale.current
    val fit = (room.value / needed).coerceIn(0.55f, 1f)
    val style = if (large) DripType.blockAmount else DripType.block
    Text(text, style = style.copy(fontSize = style.fontSize * (size / style.fontSize.value) * fit), color = color, maxLines = 1, softWrap = false)
}
