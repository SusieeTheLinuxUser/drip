@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package io.github.susieethelinuxuser.drip.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.susieethelinuxuser.drip.R
import io.github.susieethelinuxuser.drip.core.AmountInput
import io.github.susieethelinuxuser.drip.core.Brands
import io.github.susieethelinuxuser.drip.core.Merchants
import io.github.susieethelinuxuser.drip.core.Period
import io.github.susieethelinuxuser.drip.core.isWebLink
import io.github.susieethelinuxuser.drip.data.FreeMonths
import io.github.susieethelinuxuser.drip.data.Seller
import io.github.susieethelinuxuser.drip.data.Status
import io.github.susieethelinuxuser.drip.data.SubscriptionRow
import io.github.susieethelinuxuser.drip.ui.theme.DripType
import io.github.susieethelinuxuser.drip.ui.theme.LocalDripColors
import java.time.LocalDate

private val currencies = listOf("PLN", "EUR", "USD", "GBP", "CZK", "CHF")

/** Finds the service someone is typing by hand, so its block gets the right colour and logo. */
private fun brandByName(typed: String): String? {
    val text = Merchants.fold(typed).trim()
    if (text.length < 2) return null
    return (Brands.all.firstOrNull { Merchants.fold(it.name) == text } ?: Brands.all.firstOrNull { b -> text in b.aliases })?.id
}

/** Adds a new subscription ([sub] is null) or changes one. */
@Composable
fun EditScreen(
    sub: SubUi?, today: LocalDate, defaultCurrency: String, padding: PaddingValues,
    onBack: () -> Unit, onSave: (SubscriptionRow) -> Unit, onRemove: () -> Unit, onEnd: () -> Unit, draft: SubscriptionRow? = null,
) {
    val colors = LocalDripColors.current
    val formats = LocalFormats.current
    val old = sub?.row ?: draft
    var name by rememberSaveable { mutableStateOf(old?.name.orEmpty()) }
    var amount by rememberSaveable { mutableStateOf(old?.let { formats.typed(it.priceMinor ?: it.minor, it.priceCurrency ?: it.currency) }.orEmpty()) }
    var currency by rememberSaveable { mutableStateOf(old?.priceCurrency ?: old?.currency ?: defaultCurrency) }
    var period by rememberSaveable { mutableStateOf(old?.period ?: Period.MONTHLY) }
    // The date can move on by itself while this screen is open, for example at midnight.
    val freeBefore = remember { old?.takeIf { it.awaitsFirstPayment && it.freeUntil!! > today } }
    val firstNext = rememberSaveable { (freeBefore?.freeFrom ?: sub?.next ?: draft?.schedule?.next(today) ?: today).toEpochDay() }
    var next by rememberSaveable { mutableStateOf(firstNext) }
    var free by rememberSaveable { mutableStateOf(freeBefore != null) }
    var gifted by rememberSaveable { mutableStateOf(freeBefore?.gifted == true) }
    var freeMonths by rememberSaveable { mutableStateOf(freeBefore?.freeMonths ?: 1) }
    var email by rememberSaveable { mutableStateOf(old?.email.orEmpty()) }
    var link by rememberSaveable { mutableStateOf(old?.cancelLink.orEmpty()) }
    var note by rememberSaveable { mutableStateOf(old?.cancelNote.orEmpty()) }
    var seller by rememberSaveable { mutableStateOf(old?.boughtThrough.orEmpty()) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var asking by rememberSaveable { mutableStateOf(false) }

    // A renamed subscription keeps its logo unless the new name is another known service.
    val brandId = remember(name) { brandByName(name) ?: old?.brandId }
    val look = remember(name, brandId) { Look.of(brandId, name) }
    val minor = remember(amount, currency) { AmountInput.parse(amount, currency) }
    // Payments from a statement fix the currency of the card. The service may still ask for dollars.
    val fixed = draft != null || old != null && (old.merchantKey.isNotEmpty() || sub?.charges.orEmpty().isNotEmpty())
    val home = if (old != null && (fixed || old.priceCurrency != null)) old.currency else defaultCurrency
    val foreign = currency != home
    var chargedTyped by rememberSaveable { mutableStateOf<String?>(null) }
    val charged = chargedTyped ?: old?.takeIf { it.currency == home }?.let {
        val price = it.priceMinor
        formats.typed(if (price != null && minor != null && currency == it.priceCurrency) AmountInput.rescale(it.minor, price, minor) else it.minor, home)
    }.orEmpty()
    val chargedMinor = remember(charged, home) { AmountInput.parse(charged, home) }
    val validCharge = !foreign || chargedMinor != null || !fixed && charged.isBlank()
    fun pickCurrency(code: String) {
        // "47.99 zł" must not turn into "$47.99". The old amount moves to the field for the card.
        if (!foreign && code != home && old != null && amount == formats.typed(old.minor, home)) amount = ""
        else if (foreign && code == home && amount.isBlank()) amount = charged
        currency = code
    }
    // A weekly plan has no day of the month of its own.
    val day = if (old != null && next == firstNext && old.period != Period.WEEKLY) old.billingDay else LocalDate.ofEpochDay(next).dayOfMonth
    val firstPayment = Period.MONTHLY.step(LocalDate.ofEpochDay(next), if (free) freeMonths else 0, day)
    val validLink = remember(link) { link.isBlank() || isWebLink(link.trim()) }
    val ready = name.isNotBlank() && minor != null && validCharge && validLink

    fun save() {
        val date = LocalDate.ofEpochDay(next)
        val base = old ?: SubscriptionRow(
            name = "", brandId = null, minor = 0, currency = currency, period = period, anchor = date,
            billingDay = date.dayOfMonth, anchorPaid = false, status = Status.ACTIVE,
        )
        // Only a date or period the user really changed replaces what the statement said.
        val freed = free != (freeBefore != null) || free && freeMonths != freeBefore?.freeMonths
        val moved = old == null || next != firstNext || period != old.period || freed
        val price = minor ?: return
        val converted = chargedMinor?.takeIf { foreign }
        val dated = if (moved) base.startingOn(date, day, if (free) FreeMonths(freeMonths, gifted) else null) else base
        onSave(
            dated.copy(
                name = name.trim(), brandId = brandId, minor = converted ?: price, currency = if (converted != null) home else currency, period = period,
                priceMinor = price.takeIf { converted != null }, priceCurrency = currency.takeIf { converted != null },
                gifted = if (free) gifted else dated.gifted,
                periodByUser = old == null || base.periodByUser || period != old.period,
                email = email.trim(), boughtThrough = seller,
                cancelLink = link.trim().ifEmpty { null }, cancelNote = note.trim().ifEmpty { null },
            ),
        )
    }

    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState())) {
        val ground by animateColorAsState(if (name.isBlank()) colors.card else look.shownGround(), label = "ground")
        val ink = if (name.isBlank()) colors.ink else look.text
        Column(Modifier.fillMaxWidth().background(ground, RoundedCornerShape(bottomStart = 32.dp, bottomEnd = 32.dp)).padding(20.dp, 4.dp, 20.dp, 22.dp)) {
            TextAction(stringResource(R.string.back), onBack, color = ink)
            Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Logo(look.copy(letter = if (name.isBlank()) "+" else look.letter), 40.dp, color = if (name.isBlank()) ink else look.icon)
                Text(
                    name.ifBlank { stringResource(R.string.new_subscription) }, Modifier.padding(start = 14.dp).semantics { heading() },
                    style = DripType.statement, color = ink, maxLines = 2,
                )
            }
        }
        Column(Modifier.padding(horizontal = Side).padding(top = 18.dp), Arrangement.spacedBy(14.dp)) {
            Field(name, { name = it.take(60) }, stringResource(R.string.name), KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
            Field(
                amount, { amount = it.take(14) }, stringResource(R.string.amount), KeyboardOptions(keyboardType = KeyboardType.Decimal),
                error = if (amount.isNotBlank() && minor == null) stringResource(R.string.amount_unclear) else null, suffix = formats.symbol(currency),
            )
            Choices { for (c in currencies.union(listOf(home, currency))) Choice(c, c == currency, { pickCurrency(c) }) }
            if (foreign) Field(
                charged, { chargedTyped = it.take(14) }, stringResource(if (fixed) R.string.card_charged else R.string.card_charged_optional),
                KeyboardOptions(keyboardType = KeyboardType.Decimal),
                error = if (validCharge) null else stringResource(R.string.amount_unclear), suffix = formats.symbol(home), hint = stringResource(R.string.card_hint),
            )
            Label(stringResource(R.string.how_often))
            Choices { for (p in Period.entries) Choice(p.label(), p == period, { period = p }) }
            Label(stringResource(R.string.free_or_gifted))
            Choices {
                Choice(stringResource(R.string.free_none), !free, { free = false })
                Choice(stringResource(R.string.free_kind), free && !gifted, { free = true; gifted = false })
                Choice(stringResource(R.string.gift_kind), free && gifted, { free = true; gifted = true })
            }
            if (free) Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                val (fewer, more) = stringResource(R.string.fewer_months) to stringResource(R.string.more_months)
                QuietButton("−", { if (freeMonths > 1) freeMonths-- }, Modifier.semantics { contentDescription = fewer })
                Text(pluralStringResource(R.plurals.months, freeMonths, formats.number(freeMonths)), style = DripType.row, color = colors.ink)
                QuietButton("+", { if (freeMonths < 36) freeMonths++ }, Modifier.semantics { contentDescription = more })
            }
            Label(stringResource(if (free) R.string.free_from else R.string.next_charge))
            QuietButton(formats.date(LocalDate.ofEpochDay(next)), { picking = true }, Modifier.fillMaxWidth())
            if (free) Text(stringResource(R.string.first_payment) + ": " + formats.date(firstPayment), style = DripType.row, color = colors.ink)
            Label(stringResource(R.string.where_bought))
            Choices { for (s in Seller.entries) Choice(sellerText(s.id).orEmpty(), s.id == seller, { seller = if (seller == s.id) "" else s.id }) }
            Field(email, { email = it.take(120) }, stringResource(R.string.email_optional), KeyboardOptions(keyboardType = KeyboardType.Email))
            Field(
                link, { link = it }, stringResource(R.string.cancel_link), KeyboardOptions(keyboardType = KeyboardType.Uri),
                error = if (validLink) null else stringResource(R.string.invalid_link),
            )
            Field(note, { note = it.take(1000) }, stringResource(R.string.cancel_note), KeyboardOptions.Default, lines = 4)
            MainButton(stringResource(R.string.save), ::save, Modifier.fillMaxWidth(), ready)
            if (old != null && draft == null) {
                if (old.status == Status.ACTIVE) QuietButton(stringResource(R.string.i_cancelled), onEnd, Modifier.fillMaxWidth())
                if (asking) {
                    Text(stringResource(if (old.merchantKey.isEmpty()) R.string.delete_sure else R.string.not_sub_sure), style = DripType.body, color = colors.muted)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        QuietButton(stringResource(R.string.keep), { asking = false }, Modifier.weight(1f))
                        QuietButton(stringResource(R.string.remove), onRemove, Modifier.weight(1f), colors.danger)
                    }
                } else {
                    QuietButton(stringResource(if (old.merchantKey.isEmpty()) R.string.delete else R.string.not_a_sub), { asking = true }, Modifier.fillMaxWidth(), colors.danger)
                }
            }
            Spacer(Modifier.height(16.dp + padding.calculateBottomPadding()))
        }
    }

    if (picking) {
        // The picker counts in UTC days, and so does toEpochDay.
        val picker = rememberDatePickerState(next * DAY_MS)
        DatePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = {
                TextAction(
                    stringResource(R.string.done),
                    {
                        picker.selectedDateMillis?.let { next = Math.floorDiv(it, DAY_MS) }
                        picking = false
                    },
                    Modifier.padding(horizontal = 16.dp),
                )
            },
            dismissButton = { TextAction(stringResource(R.string.back), { picking = false }) },
        ) { DatePicker(picker) }
    }
}

private const val DAY_MS = 86_400_000L

@Composable
private fun Choices(content: @Composable () -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) { content() }

@Composable
private fun Label(text: String) = Text(text, Modifier.padding(top = 4.dp), style = DripType.top, color = LocalDripColors.current.muted)

@Composable
private fun Field(value: String, onChange: (String) -> Unit, label: String, options: KeyboardOptions, error: String? = null, suffix: String? = null, lines: Int = 1, hint: String? = null) {
    OutlinedTextField(
        value, onChange, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = lines == 1, maxLines = lines, keyboardOptions = options, isError = error != null,
        supportingText = (error ?: hint)?.let { { Text(it) } }, suffix = suffix?.let { { Text(it) } }, shape = RoundedCornerShape(16.dp), textStyle = DripType.row,
    )
}
