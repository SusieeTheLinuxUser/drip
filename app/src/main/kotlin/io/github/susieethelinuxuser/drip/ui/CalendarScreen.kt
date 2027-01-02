package io.github.susieethelinuxuser.drip.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.susieethelinuxuser.drip.R
import io.github.susieethelinuxuser.drip.ui.theme.DripType
import io.github.susieethelinuxuser.drip.ui.theme.LocalDripColors
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.time.format.TextStyle
import java.time.temporal.WeekFields
import kotlinx.coroutines.launch

/** One charge on one day, with the real amount and never the monthly average. [expected] ones are not on any statement. */
data class DayCharge(val date: LocalDate, val sub: SubUi, val minor: Long, val expected: Boolean) {
    /** The day has passed, but no statement shows the charge. */
    fun unconfirmed(today: LocalDate) = expected && date < today
}

data class MonthUi(val charges: List<DayCharge>, val totals: List<Pair<String, Long>>, val early: Early?)

/** "By the 11th, 277.99 zł is already gone." */
data class Early(val day: Int, val minor: Long, val currency: String, val names: List<String>)

fun monthOf(state: DripState, month: YearMonth): MonthUi {
    val charges = (state.active + state.ended)
        .flatMap { it.chargesBetween(month.atDay(1), month.atEndOfMonth()) }
        .sortedWith(compareBy({ it.date }, { -it.minor }))
    val totals = charges.groupBy { it.sub.currency }.map { (c, list) -> c to list.sumOf { it.minor } }.sortedByDescending { (c, _) -> charges.count { it.sub.currency == c } }
    val main = totals.firstOrNull()
    val inMain = charges.filter { it.sub.currency == main?.first }
    var early: Early? = null
    if (main != null && inMain.size >= 3) {
        var gone = 0L
        for ((day, list) in inMain.groupBy { it.date.dayOfMonth }.toSortedMap()) {
            gone += list.sumOf { it.minor }
            if (gone * 2 >= main.second) {
                if (day <= 20 && gone < main.second) early = Early(day, gone, main.first, inMain.filter { it.date.dayOfMonth <= day }.map { it.sub.row.name }.distinct())
                break
            }
        }
    }
    return MonthUi(charges, totals, early)
}

private const val MONTHS_EACH_WAY = 60

internal fun reminderPage(today: LocalDate, chargeDay: Long?): Int {
    val target = chargeDay?.takeIf { it in LocalDate.MIN.toEpochDay()..LocalDate.MAX.toEpochDay() }
        ?.let(LocalDate::ofEpochDay) ?: today
    val offset = ChronoUnit.MONTHS.between(YearMonth.from(today), YearMonth.from(target))
    return MONTHS_EACH_WAY + offset.coerceIn(-MONTHS_EACH_WAY.toLong(), MONTHS_EACH_WAY.toLong()).toInt()
}

@Composable
fun CalendarScreen(state: DripState, padding: PaddingValues, chargeDay: Long? = null, onOpen: (Long) -> Unit) {
    val now = YearMonth.from(state.today)
    val start = reminderPage(state.today, chargeDay)
    val pager = rememberPagerState(start) { MONTHS_EACH_WAY * 2 + 1 }
    val scope = rememberCoroutineScope()
    HorizontalPager(pager, Modifier.fillMaxSize(), key = { it }) { page ->
        val month = now.plusMonths((page - MONTHS_EACH_WAY).toLong())
        Month(state, month, padding, onOpen) { step -> scope.launch { pager.animateScrollToPage(page + step) } }
    }
}

@Composable
private fun Month(state: DripState, month: YearMonth, padding: PaddingValues, onOpen: (Long) -> Unit, onStep: (Int) -> Unit) {
    val formats = LocalFormats.current
    val colors = LocalDripColors.current
    val ui = remember(state, month) { monthOf(state, month) }
    var picked by rememberSaveable(month) { mutableStateOf<Int?>(null) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding).padding(top = 14.dp)) {
        Column(Modifier.padding(horizontal = Side)) {
            Row(Modifier.fillMaxWidth().height(20.dp * LocalFontScale.current), verticalAlignment = Alignment.CenterVertically) {
                Text(formats.month(month), Modifier.weight(1f).semantics { heading() }, style = DripType.top, color = colors.ink)
                Step(R.drawable.ic_back, R.string.previous_month) { onStep(-1) }
                Text(formats.year(month), Modifier.padding(horizontal = 4.dp), style = DripType.top, color = colors.muted)
                Step(R.drawable.ic_forward, R.string.next_month) { onStep(1) }
            }
            val main = ui.totals.firstOrNull() ?: (state.wallets.firstOrNull()?.currency ?: "PLN").to(0L)
            BigTotal(main.second, main.first, Modifier.padding(top = 16.dp, bottom = 8.dp))
            val coming = ui.charges.count { it.date >= state.today }
            val count = if (coming > 0 && month >= YearMonth.from(state.today)) {
                pluralStringResource(R.plurals.charges_coming, coming, formats.number(coming))
            } else {
                pluralStringResource(R.plurals.charges, ui.charges.size, formats.number(ui.charges.size))
            }
            val others = ui.totals.drop(1).joinToString("") { (c, sum) -> " · " + formats.money(sum, c) }
            val unconfirmed = ui.charges.count { it.unconfirmed(state.today) }
            val guessed = if (unconfirmed > 0) " · " + pluralStringResource(R.plurals.expected, unconfirmed, formats.number(unconfirmed)) else ""
            Text(count + guessed + others, style = DripType.body, color = colors.muted)
            Grid(state.today, month, ui.charges, picked) { picked = if (picked == it) null else it }
        }
        val day = picked
        if (day != null) {
            Spacer(Modifier.height(16.dp))
            for (c in ui.charges.filter { it.date.dayOfMonth == day }) {
                val guessed = if (c.unconfirmed(state.today)) " · " + stringResource(R.string.expected_charge) else ""
                SubRow(c.sub, dayText(c.date, state.today) + guessed, formats.money(c.minor, c.sub.currency).let { if (c.expected) formats.about(it, c.sub.row) else it }, { onOpen(c.sub.id) })
            }
        } else if (ui.early != null) {
            val e = ui.early
            Column(Modifier.padding(horizontal = Side)) {
                Text(
                    stringResource(R.string.already_gone, formats.ordinal(e.day), formats.money(e.minor, e.currency)),
                    Modifier.padding(top = 24.dp, bottom = 10.dp), style = DripType.statement, color = colors.ink,
                )
                val names = when (e.names.size) {
                    1 -> null
                    2, 3 -> stringResource(R.string.and, e.names.dropLast(1).joinToString(", "), e.names.last())
                    else -> pluralStringResource(R.plurals.and_more, e.names.size - 2, e.names.take(2).joinToString(", "), formats.number(e.names.size - 2))
                }
                if (names != null) Text(stringResource(R.string.charge_early, names), style = DripType.body, color = colors.muted)
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun Step(icon: Int, label: Int, onClick: () -> Unit) {
    Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(painterResource(icon), stringResource(label), Modifier.size(18.dp), tint = LocalDripColors.current.muted)
    }
}

@Composable
private fun Grid(today: LocalDate, month: YearMonth, charges: List<DayCharge>, picked: Int?, onPick: (Int) -> Unit) {
    val formats = LocalFormats.current
    val colors = LocalDripColors.current
    val byDay = charges.groupBy { it.date.dayOfMonth }
    val firstDay = WeekFields.of(formats.locale).firstDayOfWeek
    val lead = Math.floorMod(month.atDay(1).dayOfWeek.value - firstDay.value, 7)
    Column(Modifier.padding(top = 20.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            for (i in 0..6) {
                val d: DayOfWeek = firstDay.plus(i.toLong())
                Text(
                    d.getDisplayName(TextStyle.NARROW_STANDALONE, formats.locale).uppercase(formats.locale),
                    Modifier.weight(1f).clearAndSetSemantics {}, style = DripType.tiny, color = colors.muted, textAlign = TextAlign.Center,
                )
            }
        }
        val shape = RoundedCornerShape(11.dp)
        for (week in 0..(lead + month.lengthOfMonth() - 1) / 7) Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            for (i in 0..6) {
                val day = week * 7 + i - lead + 1
                val cell = Modifier.weight(1f).aspectRatio(0.82f)
                if (day !in 1..month.lengthOfMonth()) {
                    Spacer(cell)
                    continue
                }
                val here = byDay[day].orEmpty()
                val top = here.firstOrNull()
                val isToday = month.atDay(day) == today
                val guessed = stringResource(R.string.expected_charge)
                val spoken = formats.day(month.atDay(day)) + here.joinToString("") {
                    ", ${it.sub.row.name} ${formats.money(it.minor, it.sub.currency)}" + if (it.unconfirmed(today)) ", $guessed" else ""
                }
                val ring = when {
                    picked == day -> Modifier.border(2.dp, colors.ink, shape)
                    isToday -> Modifier.border(1.dp, colors.muted, shape)
                    else -> Modifier
                }
                Column(
                    cell.clip(shape).background(top?.sub?.look?.shownGround() ?: colors.card)
                        .then(if (top == null) Modifier else Modifier.clickable { onPick(day) }).then(ring)
                        .clearAndSetSemantics {
                            contentDescription = spoken
                            if (top != null) {
                                selected = picked == day
                                onClick { onPick(day); true }
                            }
                        }.padding(horizontal = 6.dp, vertical = 5.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(formats.number(day), style = DripType.tiny, color = top?.sub?.look?.text ?: if (isToday) colors.ink else colors.muted, maxLines = 1)
                    if (top != null) Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Text(if (here.size > 1) "+" + formats.number(here.size - 1) else "", style = DripType.tiny, color = top.sub.look.text, maxLines = 1, softWrap = false)
                        Logo(top.sub.look, 17.dp)
                    }
                }
            }
        }
    }
}
