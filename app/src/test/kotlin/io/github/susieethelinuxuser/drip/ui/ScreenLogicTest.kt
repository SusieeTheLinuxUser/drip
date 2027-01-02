package io.github.susieethelinuxuser.drip.ui

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import io.github.susieethelinuxuser.drip.ReminderTarget
import java.time.Duration
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import io.github.susieethelinuxuser.drip.core.AmountInput
import io.github.susieethelinuxuser.drip.core.Period
import io.github.susieethelinuxuser.drip.data.FreeMonths
import io.github.susieethelinuxuser.drip.data.Status
import io.github.susieethelinuxuser.drip.data.SubscriptionRow
import io.github.susieethelinuxuser.drip.data.TransactionRow
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class ScreenLogicTest {
    private val today = LocalDate.parse("2026-12-27")

    @Test
    fun savedBrandUsesCurrentLogoEvenAfterRename() {
        val row = sub(1, "Personal", 1000, "2027-01-01").copy(brandId = "chatgpt")
        assertEquals("chatgpt", state(row).active.single().look.iconId)
    }

    private fun sub(id: Long, name: String, minor: Long, next: String, currency: String = "PLN", period: Period = Period.MONTHLY, status: Status = Status.ACTIVE) =
        LocalDate.parse(next).let { SubscriptionRow(id, name, null, minor = minor, currency = currency, period = period, anchor = it, billingDay = it.dayOfMonth, anchorPaid = false, status = status) }

    private fun state(vararg rows: SubscriptionRow, charges: List<TransactionRow> = emptyList()) = DripViewModel.build(rows.toList(), charges, true, today)

    private val sketch = arrayOf(
        sub(1, "Gym", 12900, "2027-01-01"), sub(2, "ChatGPT", 9999, "2027-01-11"), sub(3, "Netflix", 4900, "2027-01-05"),
        sub(4, "YouTube", 2599, "2027-01-14"), sub(5, "Spotify", 2399, "2026-12-28"), sub(6, "Discord", 1999, "2027-01-22"), sub(7, "Proton", 1799, "2027-01-19"),
    )

    @Test fun `the numbers from the sketch`() {
        val s = state(*sketch)
        val w = s.wallets.single()
        assertEquals(36595L to 439140L, w.monthly to w.yearly)
        assertEquals(listOf("Spotify", "Gym", "Netflix"), s.upcoming.take(3).map { it.row.name })
        val january = monthOf(s, YearMonth.of(2027, 1))
        assertEquals(7, january.charges.size)
        assertEquals(listOf("PLN" to 36595L), january.totals)
        assertEquals(Early(11, 27799, "PLN", listOf("Gym", "Netflix", "ChatGPT")), january.early)
    }

    @Test fun `currencies are never added together`() {
        val s = state(sub(1, "A", 1000, "2027-01-01"), sub(2, "B", 1000, "2027-01-01", "EUR"), sub(3, "C", 500, "2027-01-02"))
        assertEquals(listOf(Triple("PLN", 1500L, 2), Triple("EUR", 1000L, 1)), s.wallets.map { Triple(it.currency, it.monthly, it.subs.size) })
        assertEquals(setOf("PLN" to 1500L, "EUR" to 1000L), monthOf(s, YearMonth.of(2027, 1)).totals.toSet())
    }

    @Test fun `a yearly plan is spread over the total but charged once in the calendar`() {
        val s = state(sub(1, "Domain", 12000, "2027-03-10", period = Period.YEARLY))
        assertEquals(1000L, s.wallets.single().monthly)
        assertEquals(0, monthOf(s, YearMonth.of(2027, 2)).charges.size)
        assertEquals(12000L, monthOf(s, YearMonth.of(2027, 3)).charges.single().minor)
    }

    @Test fun `past months show what was really paid`() {
        val row = sub(1, "Spotify", 2399, "2026-11-28").copy(anchorPaid = true)
        val paid = listOf("2026-10-28" to -1999L, "2026-11-28" to -2399L).mapIndexed { i, (d, m) -> TransactionRow(i + 1L, LocalDate.parse(d), "", m, "PLN", "", 1) }
        val s = state(row, charges = paid)
        assertEquals(listOf(1999L), monthOf(s, YearMonth.of(2026, 10)).charges.map { it.minor })
        assertEquals(1, monthOf(s, YearMonth.of(2026, 11)).charges.size)
        assertEquals(LocalDate.parse("2026-12-28"), monthOf(s, YearMonth.of(2026, 12)).charges.single().date)
        assertEquals(listOf(PriceStep(LocalDate.parse("2026-11-28"), 2399, 1999)), priceSteps(paid))
    }

    @Test fun `a past charge that no statement shows is marked as expected`() {
        val row = sub(1, "Spotify", 2399, "2026-10-28").copy(anchorPaid = true)
        val s = state(row, charges = listOf(TransactionRow(1, LocalDate.parse("2026-10-28"), "", -2399, "PLN", "", 1)))
        fun month(m: Int) = monthOf(s, YearMonth.of(2026, m)).charges.single()
        assertEquals(listOf(false, true, true), listOf(10, 11, 12).map { month(it).expected })
        assertEquals("only days that have passed", listOf(false, true, false), listOf(10, 11, 12).map { month(it).unconfirmed(today) })
    }

    @Test fun `a date set by hand before known charges does not count them twice`() {
        val paid = listOf("2026-10-05", "2026-11-04", "2026-12-04").mapIndexed { i, d -> TransactionRow(i + 1L, LocalDate.parse(d), "", -4900, "PLN", "", 1) }
        val s = state(sub(1, "Netflix", 4900, "2026-10-05"), charges = paid)
        for (m in 10..12) assertEquals(listOf(false), monthOf(s, YearMonth.of(2026, m)).charges.map { it.expected })
        assertEquals(LocalDate.parse("2027-01-05"), monthOf(s, YearMonth.of(2027, 1)).charges.single().date)
    }

    @Test fun `an amount loaded for editing can be changed`() {
        for (tag in listOf("en-US", "pl-PL", "de-DE", "de-CH", "ar-EG")) {
            val typed = Formats(Locale.forLanguageTag(tag)).typed(129900, "PLN")
            assertEquals(tag, 129901L, AmountInput.parse(typed.dropLast(1) + "1", "PLN"))
        }
        assertEquals("1299,00", Formats(Locale.forLanguageTag("pl-PL")).typed(129900, "PLN"))
        assertEquals("1500", Formats(Locale.US).typed(1500, "JPY"))
    }

    @Test fun `questions and cancelled ones are not in the total`() {
        val s = state(sub(1, "A", 1000, "2027-01-01"), sub(2, "B", 900, "2027-01-01", status = Status.ASK), sub(3, "C", 800, "2027-01-01", status = Status.ENDED))
        assertEquals(1000L, s.wallets.single().monthly)
        assertEquals(1 to 1, s.questions.size to s.ended.size)
    }

    @Test fun `cancel URL follows the seller even for an unknown service`() {
        assertNull(state(sub(1, "Some gym", 1000, "2027-01-01")).active.single().row.cancellation().page?.url)
        val store = sub(1, "Some app", 1000, "2027-01-01").copy(boughtThrough = "googleplay")
        assertEquals("https://play.google.com/store/account/subscriptions", state(store).active.single().row.cancellation().page?.url)
    }

    @Test fun `money follows the locale`() {
        fun String.plain() = replace('\u00A0', ' ').replace('\u202F', ' ')
        val en = Formats(Locale.US)
        val pl = Formats(Locale.forLanguageTag("pl-PL"))
        assertEquals("4,391.40 zł", en.money(439140, "PLN").plain())
        assertEquals("14 391,40 zł", pl.money(1439140, "PLN").plain())
        assertEquals("$9.99", en.money(999, "USD").plain())
        assertEquals("9,99 $", pl.money(999, "USD").plain())
        assertEquals("¥1,500", en.money(1500, "JPY").plain())
        assertEquals(listOf("", "365", ".95 zł"), en.split(36595, "PLN").toList().map { it.plain() })
        assertEquals("11th", en.ordinal(11))
    }

    // Compose keeps a scheduler per sandbox that goes stale after one activity test. Another SDK gets a fresh one.
    @Test @Config(sdk = [33])
    fun restoredPaymentSelectionDefersTapUntilLeavingEditor() {
        val list = Place.Payments(stopped = true)
        val editor = list.copy(selected = 42L)
        val bytes = java.io.ByteArrayOutputStream()
        java.io.ObjectOutputStream(bytes).use { it.writeObject(editor) }
        val restored = java.io.ObjectInputStream(bytes.toByteArray().inputStream()).use { it.readObject() as Place.Payments }
        assertEquals(editor, restored)
        val current = mutableStateOf(restored)
        val opened = mutableListOf<Place>()
        val main = shadowOf(Looper.getMainLooper())
        Robolectric.buildActivity(ComponentActivity::class.java).setup().use { activity ->
            activity.get().setContent {
                ReminderNavigation(ReminderTarget(0, today.toEpochDay()), state(), current.value.defersReminder(),
                    exists = { false }, show = { opened.add(it.last()) }, consumed = {})
            }
            main.idleFor(Duration.ofMillis(100))
            assertEquals(emptyList<Place>(), opened)
            current.value = list
            main.idleFor(Duration.ofMillis(100))
            assertEquals(Place.Main(Tab.CALENDAR, today.toEpochDay(), 1), opened.single())
        }
    }

    @Test fun tapWaitsForCommittedSubscriptionToReachUi() {
        val ui = mutableStateOf(state())
        val tap = mutableStateOf<ReminderTarget?>(ReminderTarget(7, today.toEpochDay()))
        val opened = mutableListOf<Place>()
        var lookups = 0
        var consumed = 0
        val main = shadowOf(Looper.getMainLooper())
        Robolectric.buildActivity(ComponentActivity::class.java).setup().use { activity ->
            activity.get().setContent {
                ReminderNavigation(tap.value, ui.value, false,
                    exists = { lookups++; it == 7L },
                    show = { opened.add(it.last()) },
                    consumed = { consumed++; tap.value = null },
                )
            }
            main.idleFor(Duration.ofMillis(100))
            assertEquals(1, lookups)
            assertEquals(0, consumed)
            assertEquals(emptyList<Place>(), opened)

            val row = sub(7, "Gym", 4200, "2027-01-01")
            ui.value = state(row)
            main.idleFor(Duration.ofMillis(100))
            assertEquals(listOf(Place.Detail(7)), opened)
            assertEquals(1, consumed)

            ui.value = state(row.copy(minor = 5300))
            main.idleFor(Duration.ofMillis(100))
            assertEquals(listOf(Place.Detail(7)), opened)
            assertEquals(1, consumed)
        }
    }

    @Test fun `a free subscription costs nothing until the first payment`() {
        val start = LocalDate.parse("2026-12-18")
        val discord = sub(1, "Discord", 4799, "2026-12-18").copy(priceMinor = 985, priceCurrency = "USD").startingOn(start, 18, FreeMonths(2, true))
        val s = state(discord, sub(2, "Netflix", 4900, "2027-01-05"))
        val wallet = s.wallets.single()
        assertEquals(4900L to 2, wallet.monthly to wallet.subs.size)
        assertEquals(listOf(2L), wallet.paying.map { it.id })
        assertEquals(listOf("Netflix"), monthOf(s, YearMonth.of(2027, 1)).charges.map { it.sub.row.name })
        assertEquals(listOf("Netflix", "Discord"), monthOf(s, YearMonth.of(2027, 2)).charges.map { it.sub.row.name })
        assertEquals("$9.85 (≈ 47.99 zł)", Formats(Locale.US).price(discord).replace('\u00A0', ' '))
    }

    @Test fun `a new dollar price moves the estimate at the same rate`() {
        assertEquals(5842L, AmountInput.rescale(4799, 985, 1199))
        assertEquals(4799L, AmountInput.rescale(4799, 985, 985))
    }
}
