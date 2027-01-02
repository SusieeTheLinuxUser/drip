package io.github.susieethelinuxuser.drip.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.susieethelinuxuser.drip.R
import io.github.susieethelinuxuser.drip.data.Seller
import io.github.susieethelinuxuser.drip.data.Status
import io.github.susieethelinuxuser.drip.data.TransactionRow
import io.github.susieethelinuxuser.drip.ui.theme.DripType
import io.github.susieethelinuxuser.drip.ui.theme.LocalDripColors
import java.time.LocalDate
import java.time.YearMonth

/** A price that started on [since]. */
data class PriceStep(val since: LocalDate, val minor: Long, val before: Long)

/** Price steps only, newest first. Moves of a few percent back and forth are exchange rates, not news. */
fun priceSteps(charges: List<TransactionRow>): List<PriceStep> {
    val out = ArrayList<PriceStep>()
    var level = charges.firstOrNull()?.minor?.unaryMinus() ?: return out
    for (c in charges) {
        val now = -c.minor
        val percent = kotlin.math.abs(now - level) * 100 / minOf(now, level).coerceAtLeast(1)
        if (percent > 8) {
            out += PriceStep(c.date, now, level)
            level = now
        }
    }
    return out.asReversed()
}

@Composable
fun DetailScreen(sub: SubUi, today: LocalDate, padding: PaddingValues, onBack: () -> Unit, onEdit: () -> Unit, onLink: (String) -> Unit) {
    val colors = LocalDripColors.current
    val formats = LocalFormats.current
    val look = sub.look
    val row = sub.row
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        val bottom = RoundedCornerShape(bottomStart = 32.dp, bottomEnd = 32.dp)
        Column(Modifier.fillMaxWidth().sharedBlock(sub.id).clip(bottom).background(look.shownGround()).padding(20.dp, 4.dp, 20.dp, 24.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                TextAction(stringResource(R.string.back), onBack, color = look.text)
                TextAction(stringResource(R.string.edit), onEdit, color = look.text)
            }
            Logo(look, 54.dp, Modifier.padding(top = 16.dp, bottom = 16.dp), letterAt = Alignment.CenterStart)
            Text(row.name, Modifier.semantics { heading() }, style = DripType.title, color = look.text, maxLines = 3, overflow = TextOverflow.Ellipsis)
            val price = row.period.priced(formats.price(row))
            val line = when {
                row.status == Status.ENDED -> stringResource(R.string.line_cancelled, price)
                row.stopped -> stringResource(R.string.line_silent, price, sub.charges.lastOrNull()?.let { formats.date(it.date) }.orEmpty())
                row.isFree(today) -> price + "\n" + stringResource(if (row.gifted) R.string.gift_until else R.string.free_until, formats.date(sub.next))
                sub.next == today -> stringResource(R.string.line_today, price)
                sub.next == today.plusDays(1) -> stringResource(R.string.line_tomorrow, price)
                else -> stringResource(R.string.line_next, price, if (sub.next < today.plusMonths(10)) formats.dayInText(sub.next) else formats.date(sub.next))
            }
            Text(line, Modifier.padding(top = 4.dp), style = DripType.row.copy(fontWeight = DripType.body.fontWeight, fontFeatureSettings = null), color = look.text)
        }
        Column(Modifier.padding(horizontal = Side).padding(top = 20.dp)) {
            if (sub.charges.isNotEmpty()) History(sub, today)
            // With only one year of charges the line above the bars already says it.
            if (sub.charges.distinctBy { it.date.year }.size > 1) Fact(stringResource(R.string.paid_so_far), formats.money(sub.charges.sumOf { -it.minor }, sub.currency))
            if (row.period.perYear != 12) Fact(stringResource(R.string.works_out), stringResource(R.string.priced_monthly, formats.about(formats.money(sub.monthly, sub.currency), row)))
            if (row.awaitsFirstPayment) {
                Fact(stringResource(if (row.gifted) R.string.gifted_months else R.string.free_months), formats.date(row.freeFrom!!) + " – " + formats.date(row.freeUntil!!))
                Fact(stringResource(R.string.first_payment), formats.date(row.freeUntil))
            }
            sellerText(row.boughtThrough)?.let { Fact(stringResource(R.string.subscribed_through), it) }
            if (row.email.isNotBlank()) Fact(stringResource(R.string.email), row.email)
            sub.charges.lastOrNull()?.account?.takeIf { it.isNotEmpty() }?.let { Fact(stringResource(R.string.paid_from), stringResource(R.string.account_ending, it)) }
            if (row.status == Status.ACTIVE && !row.stopped) MuteReminder(row.id)
            if (row.status == Status.ACTIVE && !row.awaitsFirstPayment) {
                QuietButton(stringResource(R.string.add_free), onEdit, Modifier.padding(vertical = ButtonGap).fillMaxWidth())
            }
            if (row.status != Status.ENDED) CancelActions(row, onLink)
            val steps = remember(sub) { priceSteps(sub.charges) }
            if (steps.isNotEmpty()) {
                Text(stringResource(R.string.price_history), Modifier.padding(top = 26.dp, bottom = 12.dp).semantics { heading() }, style = DripType.top, color = colors.ink)
                for (s in steps) Fact(formats.date(s.since), stringResource(R.string.from_to, formats.amount(s.before, sub.currency), formats.money(s.minor, sub.currency)))
            }
            Spacer(Modifier.height(24.dp + padding.calculateBottomPadding()))
        }
    }
}

@Composable
fun sellerText(id: String): String? = when (id) {
    Seller.GOOGLE_PLAY.id -> "Google Play"
    Seller.APPLE.id -> "Apple"
    Seller.WEBSITE.id -> stringResource(R.string.seller_web)
    Seller.APP.id -> stringResource(R.string.seller_app)
    else -> null
}

/** The bars: this year's charges, or the last twelve when the year is young. */
@Composable
private fun History(sub: SubUi, today: LocalDate) {
    val formats = LocalFormats.current
    val colors = LocalDripColors.current
    val thisYear = sub.charges.filter { it.date.year == today.year }
    val useYear = thisYear.size >= 4
    val bars = (if (useYear) thisYear else sub.charges).takeLast(if (sub.row.period.perYear > 12) 24 else 12)
    val year = if (thisYear.isNotEmpty()) thisYear else sub.charges.filter { it.date.year == sub.charges.last().date.year }
    Text(
        stringResource(R.string.paid_in, formats.money(year.sumOf { -it.minor }, sub.currency), formats.year(YearMonth.from(year.last().date))),
        style = DripType.top, color = colors.ink,
    )
    val step = priceSteps(sub.charges).firstOrNull { it.since >= bars.first().date }
    val most = bars.maxOf { -it.minor }.coerceAtLeast(1)
    val strong = sub.look.shownGround().let { if (it == colors.ground) colors.ink else it }
    Row(Modifier.fillMaxWidth().height(100.dp).padding(top = 14.dp).clearAndSetSemantics {}, Arrangement.spacedBy(5.dp), Alignment.Bottom) {
        for (b in bars) {
            Box(
                Modifier.weight(1f).fillMaxHeight((-b.minor).toFloat() / most)
                    .background(if (step == null || b.date >= step.since) strong else colors.quietBar, RoundedCornerShape(6.dp)),
            )
        }
        // A short history should not turn into a few huge slabs.
        if (bars.size < 6) Spacer(Modifier.weight((6 - bars.size).toFloat()))
    }
    Row(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 16.dp), Arrangement.SpaceBetween) {
        val first = YearMonth.from(bars.first().date)
        Text(if (first.year == today.year) formats.month(first) else formats.monthYear(first), style = DripType.tiny, color = colors.muted)
        if (step != null) {
            val month = YearMonth.from(step.since)
            val money = formats.money(kotlin.math.abs(step.minor - step.before), sub.currency)
            val since = if (month.year == today.year) formats.monthInText(month) else formats.monthInText(month) + " " + formats.year(month)
            Text(stringResource(if (step.minor > step.before) R.string.up_since else R.string.down_since, money, since), style = DripType.tiny, color = colors.muted)
        }
    }
}
