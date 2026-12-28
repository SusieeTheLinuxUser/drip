package io.github.susieethelinuxuser.drip.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.github.susieethelinuxuser.drip.R
import io.github.susieethelinuxuser.drip.core.Period
import io.github.susieethelinuxuser.drip.ui.theme.DripType
import io.github.susieethelinuxuser.drip.ui.theme.LocalDripColors
import java.time.LocalDate

val LocalFontScale = staticCompositionLocalOf { 1f }

/** Space between the screen edge and the content. */
val Side = 18.dp
internal val ButtonGap = 8.dp

/** "365.95 zł", with the whole part big and the rest small, as in the sketch. */
@Composable
fun BigTotal(minor: Long, currency: String, modifier: Modifier = Modifier) {
    val colors = LocalDripColors.current
    val formats = LocalFormats.current
    val (before, whole, rest) = formats.split(minor, currency)
    // Long totals step down a size instead of breaking the line.
    val size = DripType.total.fontSize * if (whole.length + before.length > 6) 0.72f else 1f
    val spoken = formats.money(minor, currency)
    val quiet = SpanStyle(fontSize = DripType.totalSmall.fontSize, letterSpacing = DripType.totalSmall.letterSpacing, fontWeight = DripType.totalSmall.fontWeight, color = colors.muted)
    Text(
        buildAnnotatedString {
            withStyle(quiet) { append(before) }
            append(whole)
            withStyle(quiet) { append(rest) }
        },
        modifier.semantics { contentDescription = spoken },
        style = DripType.total.copy(fontSize = size), color = colors.ink, maxLines = 1,
    )
}

@Composable
fun TopLine(left: String, right: String, modifier: Modifier = Modifier) {
    val colors = LocalDripColors.current
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(left, Modifier.semantics { heading() }, style = DripType.top, color = colors.ink)
        Text(right, style = DripType.top, color = colors.muted)
    }
}

/** The rounded square with a logo that starts a list row. */
@Composable
fun LogoTile(look: Look, modifier: Modifier = Modifier) {
    Box(modifier.size(40.dp).background(look.shownGround(), RoundedCornerShape(13.dp)), contentAlignment = Alignment.Center) { Logo(look, 21.dp) }
}

@Composable
fun SubRow(sub: SubUi, line: String, amount: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalDripColors.current
    Row(
        modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = Side, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LogoTile(sub.look)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(sub.row.name, style = DripType.row, color = colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(line, Modifier.padding(top = 1.dp), style = DripType.small, color = colors.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(amount, style = DripType.row, color = colors.ink)
    }
}

@Composable
fun Fact(label: String, value: String) {
    val colors = LocalDripColors.current
    HorizontalDivider(color = colors.line)
    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, Modifier.weight(1f, fill = false), style = DripType.body, color = colors.muted)
        Spacer(Modifier.width(12.dp))
        Text(value, Modifier.weight(1f, fill = false), style = DripType.body, color = colors.ink, textAlign = TextAlign.End)
    }
}

@Composable
fun MainButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val colors = LocalDripColors.current
    FlatButton(text, if (enabled) colors.ink else colors.card, if (enabled) colors.ground else colors.muted, onClick, modifier, enabled)
}

@Composable
fun QuietButton(
    text: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    color: Color = LocalDripColors.current.ink, ground: Color = LocalDripColors.current.card,
) = FlatButton(text, ground, color, onClick, modifier)

@Composable
private fun FlatButton(text: String, ground: Color, ink: Color, onClick: () -> Unit, modifier: Modifier, enabled: Boolean = true) {
    Box(
        modifier.clip(RoundedCornerShape(18.dp)).background(ground).clickable(enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 50.dp).padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = DripType.button, color = ink, textAlign = TextAlign.Center) }
}

@Composable
fun Choice(text: String, chosen: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalDripColors.current
    val shape = RoundedCornerShape(13.dp)
    Box(
        modifier.clip(shape).background(if (chosen) colors.ink else colors.ground)
            .then(if (chosen) Modifier else Modifier.border(1.dp, colors.line, shape))
            .selectable(chosen, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 44.dp).padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = DripType.top, color = if (chosen) colors.ground else colors.ink) }
}

@Composable
fun TextAction(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = LocalDripColors.current.ink) {
    Box(
        modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onClick).heightIn(min = 44.dp).padding(horizontal = 2.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = DripType.top, color = color) }
}

@Composable
fun NavBar(selected: Tab?, onSelect: (Tab) -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalDripColors.current
    Column(modifier.background(colors.ground, RectangleShape)) {
        HorizontalDivider(color = colors.line)
        Row(Modifier.fillMaxWidth().heightIn(min = 65.dp), horizontalArrangement = Arrangement.SpaceAround, verticalAlignment = Alignment.CenterVertically) {
            for (tab in Tab.entries) {
                Box(
                    Modifier.size(64.dp, 52.dp).clip(RoundedCornerShape(16.dp)).selectable(tab == selected, role = Role.Tab) { onSelect(tab) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(painterResource(tab.icon), stringResource(tab.label), Modifier.size(25.dp), tint = if (tab == selected) colors.ink else colors.muted)
                }
            }
        }
    }
}

enum class Tab(@param:DrawableRes val icon: Int, val label: Int) {
    HOME(R.drawable.ic_home, R.string.tab_home), CALENDAR(R.drawable.ic_calendar, R.string.tab_calendar), ADD(R.drawable.ic_add, R.string.tab_add)
}

@Composable
fun dayText(date: LocalDate, today: LocalDate): String = when (date) {
    today -> stringResource(R.string.today)
    today.plusDays(1) -> stringResource(R.string.tomorrow)
    else -> LocalFormats.current.run { if (date < today.plusMonths(10)) day(date) else date(date) }
}

@Composable
fun Period.label(): String = stringResource(
    when (this) {
        Period.WEEKLY -> R.string.period_weekly
        Period.MONTHLY -> R.string.period_monthly
        Period.QUARTERLY -> R.string.period_quarterly
        Period.YEARLY -> R.string.period_yearly
    },
)

/** "23.99 zł a month" */
@Composable
fun Period.priced(money: String): String = stringResource(
    when (this) {
        Period.WEEKLY -> R.string.priced_weekly
        Period.MONTHLY -> R.string.priced_monthly
        Period.QUARTERLY -> R.string.priced_quarterly
        Period.YEARLY -> R.string.priced_yearly
    },
    money,
)
