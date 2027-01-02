package io.github.susieethelinuxuser.drip.data

import android.content.Context
import androidx.room.Room
import io.github.susieethelinuxuser.drip.canRemind
import io.github.susieethelinuxuser.drip.core.BankTransaction
import io.github.susieethelinuxuser.drip.core.Brands
import io.github.susieethelinuxuser.drip.core.MbankCsv
import io.github.susieethelinuxuser.drip.core.Merchants
import io.github.susieethelinuxuser.drip.core.Money
import io.github.susieethelinuxuser.drip.core.ParseResult
import io.github.susieethelinuxuser.drip.core.Period
import io.github.susieethelinuxuser.drip.core.Reason
import io.github.susieethelinuxuser.drip.core.ReminderSettings
import io.github.susieethelinuxuser.drip.core.Renewal
import io.github.susieethelinuxuser.drip.core.Samples
import io.github.susieethelinuxuser.drip.core.StatementParser
import io.github.susieethelinuxuser.drip.core.planReminders
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class RepositoryTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val db = Room.inMemoryDatabaseBuilder(context, DripDatabase::class.java).build()
    private var file = emptyList<BankTransaction>()
    private val parser = object : StatementParser {
        override fun parse(bytes: ByteArray) = ParseResult.Success(file, emptyList())
    }
    private val repo = Repository(db, parser, { Samples().merchants })

    @After fun close() = db.close()

    private fun monthly(text: String, first: String, count: Int, minor: Long) = List(count) {
        BankTransaction(Period.MONTHLY.step(LocalDate.parse(first), it), text, Money(-minor, "PLN"), "1234")
    }

    private fun import(vararg parts: List<BankTransaction>) = runBlocking {
        file = parts.toList().flatten().sortedByDescending { it.date }
        repo.import(ByteArray(0)) as ImportResult.Done
    }

    private fun subs() = runBlocking { repo.subscriptions.first() }
    private fun <T> run(block: suspend () -> T): T = runBlocking { block() }

    @Test fun `overlapping imports add nothing twice`() {
        val netflix = monthly("NETFLIX.COM", "2026-01-05", 8, 4900)
        assertEquals(1, import(netflix.take(6)).added)
        val again = import(netflix.drop(3))
        assertEquals(2 to 3, again.newTransactions to again.alreadyKnown)
        assertEquals(0, again.added)
        val sub = subs().single()
        assertEquals(LocalDate.parse("2026-08-05"), sub.anchor)
        assertEquals(8, run { repo.charges.first() }.count { it.subscriptionId == sub.id })
        assertEquals(0, import(netflix).newTransactions)
    }

    @Test fun `no is remembered`() {
        val gym = monthly("SILOWNIA MOCNA", "2026-01-05", 9, 9900)
        import(gym.take(5))
        run { repo.remove(subs().single().id) }
        val next = import(gym)
        assertEquals(0 to 0, next.added to next.questions)
        assertEquals(emptyList<SubscriptionRow>(), subs())
    }

    @Test fun `corrections survive the next import`() {
        val netflix = monthly("NETFLIX.COM", "2026-01-05", 8, 4900)
        import(netflix.take(5))
        val sub = subs().single()
        run { repo.save(sub.copy(name = "Films", email = "someone@example.com", minor = 2450)) }
        import(netflix.take(5) + monthly("KIOSK PRZYKLAD", "2026-05-06", 1, 300))
        assertEquals(2450L, subs().single().minor)
        import(netflix)
        with(subs().single()) {
            assertEquals("Films", name)
            assertEquals("someone@example.com", email)
            assertEquals(4900L, minor)
        }
    }

    @Test fun `a corrected period stays`() {
        import(monthly("NETFLIX.COM", "2026-01-05", 1, 19900))
        val ask = subs().single()
        assertEquals(Status.ASK, ask.status)
        run { repo.confirm(ask.id, Period.YEARLY) }
        import(monthly("NETFLIX.COM", "2026-01-05", 1, 19900) + monthly("KIOSK PRZYKLAD", "2026-01-20", 1, 300))
        with(subs().single()) {
            assertEquals(Period.YEARLY, period)
            assertEquals(Status.ACTIVE, status)
        }
    }

    @Test fun `silence is asked about once`() {
        val netflix = monthly("NETFLIX.COM", "2026-01-05", 6, 4900)
        import(netflix)
        val kiosk = monthly("KIOSK PRZYKLAD", "2026-01-20", 9, 300).mapIndexed { i, t -> t.copy(amount = Money(-300L - i * 90, "PLN")) }
        assertEquals(1, import(netflix, kiosk).questions)
        assertTrue(subs().single().stopped)
        run { repo.confirm(subs().single().id, Period.MONTHLY) }
        assertEquals(0, import(netflix, kiosk, monthly("KIOSK PRZYKLAD", "2026-10-20", 1, 999)).questions)
        assertFalse(subs().single().stopped)
    }

    @Test fun `a cancelled one that charges again is asked about`() {
        val netflix = monthly("NETFLIX.COM", "2026-01-05", 8, 4900)
        import(netflix.take(5))
        run { repo.end(subs().single().id) }
        import(netflix.take(5) + monthly("KIOSK PRZYKLAD", "2026-05-06", 1, 300))
        assertEquals(Status.ENDED, subs().single().status)
        import(netflix)
        assertEquals(Status.ASK, subs().single().status)
    }

    @Test fun `only the user can bring back a cancelled one`() {
        val netflix = monthly("NETFLIX.COM", "2026-01-05", 8, 4900)
        import(netflix.take(5))
        run { repo.end(subs().single().id) }
        import(netflix)
        import(netflix, monthly("KIOSK PRZYKLAD", "2026-08-06", 1, 300))
        assertEquals(Status.ASK, subs().single().status)
        // The charges stop again and nobody answered: it is still cancelled, not forgotten.
        import(netflix, monthly("KIOSK PRZYKLAD", "2026-11-06", 1, 300))
        assertEquals(Status.ENDED, subs().single().status)
        run { repo.confirm(subs().single().id, Period.MONTHLY) }
        assertEquals(Status.ACTIVE, subs().single().status)
    }

    @Test fun `silence is measured with the period the user picked`() {
        val netflix = monthly("NETFLIX.COM", "2026-01-05", 6, 4900)
        import(netflix)
        run { repo.confirm(subs().single().id, Period.YEARLY) }
        assertEquals(0, import(netflix, monthly("KIOSK PRZYKLAD", "2026-09-20", 1, 300)).questions)
        assertFalse(subs().single().stopped)
    }

    @Test fun `one typed in by hand is joined with its charges`() {
        run {
            repo.save(
                SubscriptionRow(
                    name = "Netflix", brandId = "netflix", minor = 4900, currency = "PLN", period = Period.MONTHLY,
                    anchor = LocalDate.parse("2026-07-05"), billingDay = 5, anchorPaid = false, status = Status.ACTIVE,
                ),
            )
        }
        import(monthly("NETFLIX.COM", "2026-01-05", 6, 4900))
        assertEquals(1, subs().size)
        assertEquals(LocalDate.parse("2026-07-05"), subs().single().schedule.next(LocalDate.parse("2026-06-10")))
    }

    @Test fun `a whole statement file, from bytes to subscriptions`() {
        val real = Repository(db, MbankCsv, { Merchants(Brands.all) })
        val rows = (1..6).joinToString("") { m ->
            "2026-0$m-05;\"NETFLIX.COM /AMSTERDAM  ZAKUP PRZY UŻYCIU KARTY\";\"eKonto 1111 ... 1234\";\"Rozrywka\";-49,00 PLN;;\r\n" +
                "2026-0$m-05;\"GOOGLE *Google Play Ap g.co/helppay ZAKUP PRZY UŻYCIU KARTY\";\"eKonto 1111 ... 1234\";\"\";-19,99 PLN;;\r\n" +
                "2026-0$m-05;\"GOOGLE *Google Play Ap g.co/helppay ZAKUP PRZY UŻYCIU KARTY\";\"eKonto 1111 ... 1234\";\"\";-29,99 PLN;;\r\n" +
                "2026-0$m-1$m;\"ŻÓŁTY MARKET PRZYKŁAD\";\"eKonto 1111 ... 1234\";\"Jedzenie\";-${m * 37},${m}0 PLN;;\r\n"
        }
        val text = "mBank S.A.;\r\n\r\n#Data operacji;#Opis operacji;#Rachunek;#Kategoria;#Kwota;\r\n$rows"
        val result = run { real.import(text.toByteArray(charset("windows-1250"))) } as ImportResult.Done
        assertEquals(24, result.newTransactions)
        assertEquals(listOf(1999L, 2999L, 4900L), subs().map { it.minor }.sorted())
        assertEquals(0, (run { real.import(text.toByteArray()) } as ImportResult.Done).newTransactions)
    }

    @Test fun `a file that cannot be read changes nothing`() {
        val real = Repository(db, MbankCsv, { Merchants(Brands.all) })
        assertEquals(ImportResult.Failed(ParseResult.Reason.NO_TABLE), run { real.import("hello;world\n".toByteArray()) })
        assertEquals(0, run { repo.transactionCount.first() })
    }

    @Test fun repeatAndUpgrade() {
        val prefs = context.getSharedPreferences("upgrade-test", Context.MODE_PRIVATE)
        prefs.edit().putInt("detection", 1).apply()
        val versioned = Repository(db, parser, { Samples().merchants }, preferences = prefs)
        val first = monthly("ZAKUP PRZY UŻYCIU KARTY KREDYTOWEJ NETFLIX", "2025-01-03", 6, 3500)
        fun seed(data: List<BankTransaction>) = run {
            db.dao.insert(data.map { TransactionRow(date = it.date, minor = it.amount.minor, account = it.account, description = it.description, currency = "PLN") })
        }
        seed(first)
        // An older manual deletion left a link to a subscription that no longer exists.
        val orphan = TransactionRow(date = first.first().date, description = "PŁATNOŚĆ KARTĄ 123456",
            minor = -500, currency = "PLN", account = "1234", subscriptionId = 99)
        run { db.dao.insert(listOf(orphan)) }
        run { versioned.refreshRules() }
        val original = subs().single()
        assertEquals(6, run { repo.charges.first() }.size)
        assertTrue(run { repo.payments() }.single { it.draft.minor == 500L }.linked == null)
        run { repo.end(original.id) }
        val second = monthly("SPOTIFY", "2025-01-06", 6, 2000)
        seed(second)
        run { versioned.refreshRules() }
        assertEquals(1, subs().size)
        val result = import(first, second)
        assertEquals(0, result.newTransactions)
        assertEquals(1, result.added)
        assertEquals(Status.ENDED, run { repo.find(original.id) }!!.status)
        run { repo.reject(subs().single { it.id != original.id }.id) }
        assertEquals(0, import(first, second).added)
        assertEquals(1, subs().size)
    }

    @Test fun manualSearchLinkAndRepeat() {
        val list = monthly("Przykładowy klub", "2025-01-01", 2, 1300)
        import(list)
        val group = run { repo.payments() }.single()
        assertTrue(group.matches("PRZYKLADOWY"))
        assertEquals(2, group.ids.size)
        assertEquals(Period.MONTHLY, group.draft.period)
        assertEquals(1300L, group.draft.minor)
        val manual = group.draft.copy(merchantKey = "", name = "My choice", minor = 1777)
        val id = run { repo.save(manual) }
        run { repo.link(group, manual.copy(id = id)); repo.link(group, group.draft) }
        assertEquals(1, subs().size)
        assertEquals(2, run { repo.charges.first() }.count { it.subscriptionId == id })
        assertEquals(0, import(list).newTransactions)
        assertEquals(1777L, subs().single().minor)
        val more = monthly("Another shop", "2025-03-01", 1, 2000)
        import(more)
        val other = run { repo.payments() }.single { it.linked == null }
        run { repo.link(other, other.draft.copy(period = Period.YEARLY, minor = 2222)) }
        assertEquals(2, subs().size)
        assertEquals(Period.YEARLY, subs().single { it.minor == 2222L }.period)
    }

    @Test fun skippedAndFuture() {
        val old = monthly("NETFLIX", "2024-01-02", 6, 2300)
        val future = monthly("Shop", "2099-12-01", 1, 300)
        assertEquals(1, import(old, future).added)
        assertEquals(1, import(old, future).matched)
        val expired = monthly("SPOTIFY", "2023-01-02", 6, 1700)
        val result = import(expired)
        assertEquals(1, result.stoppedCount)
        assertEquals(6, result.stoppedIds.size)
        assertTrue(result.report.preview(emptySet()).contains("FUTURE=1"))
    }

    @Test fun laterRefundAndRetryOnlyCountOnce() {
        val first = monthly("Netflix", "2025-01-05", 6, 2500)
        import(first)
        val sub = subs().single()
        val refund = monthly("ZWROT Netflix", "2025-06-06", 1, -2500)
        val retry = monthly("Netflix", "2025-06-07", 1, 2500)
        import(refund, retry)
        assertEquals(0, import(first, refund, retry).newTransactions)
        assertEquals(8, run { repo.transactionCount.first() })
        val paid = run { repo.charges.first() }.filter { it.subscriptionId == sub.id }
        assertEquals((first.dropLast(1) + retry).map { it.date }, paid.map { it.date })
    }

    private fun manual() = SubscriptionRow(
        name = "My films", brandId = "netflix", minor = 2500, currency = "PLN",
        period = Period.MONTHLY, periodByUser = true, anchor = LocalDate.parse("2025-06-05"),
        billingDay = 5, anchorPaid = false, status = Status.ACTIVE,
    )

    private fun assertAlreadyPaid(id: Long) {
        val today = manual().anchor
        val clock = Clock.fixed(today.atTime(11, 0).toInstant(ZoneOffset.UTC), ZoneOffset.UTC)
        val rows = run { repo.reminderRows() }.filter { it.canRemind() }
        val active = rows.map { Renewal(it.id, it.schedule, it.minor, it.currency) }
        assertEquals(id, active.single().id)
        assertTrue(planReminders(clock, ReminderSettings(enabled = true), active) { false }.due.isEmpty())
        assertEquals(today.plusMonths(1), active.single().schedule.next(today))
    }

    @Test fun detectedPaymentStopsTodaysManualReminder() {
        val id = run { repo.save(manual()) }
        val history = monthly("Netflix", "2025-01-05", 6, 2500)
        import(history)
        assertEquals(0, import(history).newTransactions)
        assertAlreadyPaid(id)
    }

    @Test fun linkingAPaymentStopsTodaysManualReminder() {
        val row = manual().copy(brandId = null)
        val id = run { repo.save(row) }
        import(monthly("Example cinema", "2025-06-05", 1, 2500))
        val group = run { repo.payments() }.single()
        run { repo.link(group, row.copy(id = id)) }
        assertAlreadyPaid(id)
    }

    @Test fun futureDebitDoesNotAdvanceTheManualDueDate() {
        val row = manual().copy(brandId = null)
        val id = run { repo.save(row) }
        val previous = monthly("Example cinema", "2025-05-05", 1, 2500)
        val future = monthly("Example cinema", LocalDate.now().plusMonths(1).withDayOfMonth(5).toString(), 1, 2500)
        import(previous, future)
        run { repo.link(repo.payments().single(), row.copy(id = id)) }
        assertEquals(row.anchor, subs().single().schedule.next(row.anchor))
        assertEquals(previous.single().date, run { repo.charges.first() }.single().date)
        assertEquals(2, run { repo.transactionCount.first() })
    }

    @Test fun earlyFirstMatchSettlesTheManualDateUntilRefunded() {
        val id = run { repo.save(manual()) }
        val history = monthly("Netflix", "2025-01-05", 5, 2500) + monthly("Netflix", "2025-06-04", 1, 2500)
        repeat(2) {
            import(history)
            assertAlreadyPaid(id)
            assertEquals(manual().anchor, subs().single().anchor)
        }
        import(monthly("ZWROT Netflix", "2025-06-04", 1, -2500))
        assertFalse(subs().single().anchorPaid)
        assertEquals(manual().anchor, subs().single().schedule.next(manual().anchor))
    }

    @Test fun linkingAcrossMonthEndHonoursBillingTolerance() {
        val due = LocalDate.parse("2025-03-01")
        val row = manual().copy(brandId = null, billingDay = 1, anchor = due)
        val cases = listOf("2025-02-01" to false, "2025-02-24" to false, "2025-02-25" to true)
        for ((name, check) in listOf("Example cinema", "Example gym", "Example club").zip(cases)) {
            val (day, paid) = check
            val id = run { repo.save(row) }
            import(monthly(name, day, 1, 2500))
            val group = run { repo.payments() }.single { it.linked == null }
            run { repo.link(group, row.copy(id = id)) }
            val saved = run { repo.find(id) }!!
            assertEquals(day, paid, saved.anchorPaid)
            assertEquals(due, saved.anchor)
        }
    }

    @Test fun refundOfAnEarlyBookingReopensItsActualDueDate() {
        val regular = monthly("Netflix", "2025-01-05", 5, 2500)
        val early = monthly("Netflix", "2025-06-04", 1, 2500)
        import(regular, early)
        val due = LocalDate.parse("2025-06-05")
        assertEquals(due, subs().single().anchor)
        assertTrue(subs().single().anchorPaid)
        import(monthly("ZWROT Netflix", "2025-06-04", 1, -2500))
        assertEquals(due, subs().single().schedule.next(due))
        assertEquals(5, run { repo.charges.first() }.size)
    }

    @Test fun refundedDebitCannotSettleADueDateEvenFromStaleSearchResults() {
        val row = manual().copy(brandId = null)
        val id = run { repo.save(row) }
        import(monthly("Example cinema", "2025-06-05", 1, 2500))
        val group = run { repo.payments() }.single()
        import(monthly("ZWROT Example cinema", "2025-06-05", 1, -2500))
        run { repo.link(group, row.copy(id = id)) }
        assertFalse(subs().single().anchorPaid)
        assertTrue(run { repo.charges.first() }.isEmpty())
        assertTrue(run { repo.payments() }.isEmpty())
    }

    @Test fun refundReopensTheManualDueDateWithoutARetry() {
        val row = manual().copy(brandId = null)
        val id = run { repo.save(row) }
        import(monthly("Example cinema", "2025-06-05", 1, 2500))
        run { repo.link(repo.payments().single(), row.copy(id = id)) }
        assertAlreadyPaid(id)
        val refund = monthly("ZWROT Example cinema", "2025-06-05", 1, -2500)
        repeat(2) {
            import(refund)
            assertEquals(row.anchor, subs().single().schedule.next(row.anchor))
            assertTrue(run { repo.charges.first() }.isEmpty())
        }
    }

    @Test fun olderStatementAfterOnlyChargeWasRefundedKeepsTheCurrentPriceAndDate() {
        import(monthly("Netflix", "2025-06-05", 1, 2500))
        val id = subs().single().id
        run { repo.confirm(id, Period.MONTHLY) }
        import(monthly("ZWROT Netflix", "2025-06-06", 1, -2500))
        assertTrue(run { repo.charges.first() }.isEmpty())
        val older = monthly("Netflix", "2025-05-05", 1, 1900)
        repeat(2) {
            import(older)
            val saved = subs().single()
            assertEquals(2500L, saved.minor)
            assertEquals(LocalDate.parse("2025-06-05"), saved.anchor)
            assertFalse(saved.anchorPaid)
            assertEquals(id, run { repo.charges.first() }.single().subscriptionId)
        }
    }

    @Test fun refundOfTheOnlyChargeDoesNotHideARetryAfterCancellation() {
        import(monthly("Netflix", "2025-06-05", 1, 2500))
        val id = subs().single().id
        run { repo.confirm(id, Period.MONTHLY); repo.end(id) }
        val refund = monthly("ZWROT Netflix", "2025-06-06", 1, -2500)
        val retry = monthly("Netflix", "2025-06-07", 1, 2500)
        repeat(2) {
            import(refund, retry)
            val review = subs().single()
            assertEquals(Status.ASK, review.status)
            assertTrue(Reason.CHARGED_AGAIN in review.reasons)
            assertEquals(retry.single().date, run { repo.charges.first() }.single().date)
        }
    }

    @Test fun newLeapDayEvidenceUpdatesAnInferredFebruaryDate() {
        val annual = listOf("2022-02-28", "2023-02-28", "2024-02-29").flatMap {
            monthly("Netflix", it, 1, 2500)
        }
        import(annual.take(2))
        assertEquals(28, subs().single().billingDay)
        import(annual.takeLast(1))
        val next = subs().single().schedule.next(LocalDate.parse("2028-02-01"))
        assertEquals(LocalDate.parse("2028-02-29"), next)
    }

    @Test fun rescanKeepsSavedFebruary28WhenLeapYearBookingCouldBeLate() {
        val annual = listOf("2024-02-29", "2025-02-28", "2026-02-28").flatMap {
            monthly("Netflix", it, 1, 2500)
        }
        import(annual)
        val sub = subs().single()
        run { repo.save(sub.copy(billingDay = 28)) }
        assertEquals(0, import(annual).newTransactions)
        assertEquals(LocalDate.parse("2028-02-28"), subs().single().schedule.next(LocalDate.parse("2028-02-01")))
    }

    @Test fun deletingAManualEntryReleasesPaymentsWithoutAMerchant() {
        import(monthly("PŁATNOŚĆ KARTĄ 123456", "2025-06-05", 1, 2500))
        val group = run { repo.payments() }.single()
        assertTrue(group.draft.merchantKey.isEmpty())
        run { repo.link(group, group.draft) }
        val id = subs().single().id
        assertEquals(id, run { repo.payments() }.single().linked)
        run { repo.remove(id) }
        assertTrue(subs().isEmpty())
        val available = run { repo.payments() }.single()
        assertEquals(null, available.linked)
        run { repo.link(available, available.draft) }
        assertEquals(subs().single().id, run { repo.payments() }.single().linked)
    }

    @Test fun firstImportCanAlreadyContainAnAnnualSwitch() {
        val id = run { repo.save(manual().copy(anchor = LocalDate.parse("2025-07-05"))) }
        val history = monthly("Netflix", "2025-01-05", 6, 2500) + monthly("Netflix", "2025-07-05", 1, 24500)
        repeat(2) {
            assertEquals(1, import(history).questions)
            val review = subs().single()
            assertEquals(id, review.id)
            assertEquals(Status.ASK, review.status)
            assertTrue(Reason.CHECK_PLAN in review.reasons)
            assertEquals(24500L, review.minor)
            assertEquals(Period.MONTHLY, review.period)
            assertFalse(review.canRemind())
        }
        run { repo.confirm(id, Period.YEARLY) }
        assertEquals(0, import(history).questions)
        assertEquals(Period.YEARLY, subs().single().period)
    }

    @Test fun annualSwitchNeedsReviewEvenWithAManualMonthlyPeriod() {
        val id = run { repo.save(manual()) }
        import(monthly("Netflix", "2025-01-05", 6, 2500))
        val annual = monthly("Netflix", "2025-07-05", 1, 24500)
        repeat(2) {
            assertEquals(1, import(annual).questions)
            val review = subs().single()
            assertEquals(Status.ASK, review.status)
            assertTrue(Reason.CHECK_PLAN in review.reasons)
            assertFalse(review.canRemind())
            assertEquals(24500L, review.minor)
        }
        run { repo.confirm(id, Period.YEARLY) }
        assertEquals(0, import(annual).questions)
        assertEquals(Period.YEARLY, subs().single().period)
        assertEquals(Status.ACTIVE, subs().single().status)
    }

    @Test fun changingPlan() {
        val old = monthly("Netflix", "2025-01-05", 6, 2500)
        import(old)
        val annual = old + monthly("Netflix", "2025-07-05", 1, 24500)
        assertEquals(1, import(annual).questions)
        assertEquals(1, import(annual).questions)
        val sub = subs().single()
        assertEquals(Period.YEARLY, sub.period)
        assertEquals(24500L, sub.minor)
        run { repo.confirm(sub.id, Period.MONTHLY) }
        assertEquals(0, import(annual).questions)
        assertEquals(Period.MONTHLY, subs().single().period)
    }

    private fun discord(charges: Int) = monthly("DISCORD NITRO", "2026-08-18", charges, 4799)
    private val kiosk = { date: String -> monthly("KIOSK PRZYKLAD", date, 1, 300) }

    @Test fun `a dollar price survives the next charge in zloty`() {
        import(discord(4))
        run { repo.save(subs().single().copy(priceMinor = 985, priceCurrency = "USD")) }
        import(discord(4) + monthly("DISCORD NITRO", "2026-12-18", 1, 4650))
        with(subs().single()) {
            assertEquals(4650L to "PLN", minor to currency)
            assertEquals(985L to "USD", priceMinor to priceCurrency)
        }
    }

    @Test fun `free months survive imports and end with the first payment`() {
        // Charged until 18 November. December and January are free.
        import(discord(4))
        val sub = subs().single()
        run { repo.save(sub.copy(stopped = true).startingOn(LocalDate.parse("2026-12-18"), 18, FreeMonths(2, gifted = true))) }
        val waiting = subs().single()
        assertEquals(LocalDate.parse("2027-02-18"), waiting.anchor)
        assertEquals(LocalDate.parse("2026-12-18"), waiting.freeFrom)
        assertFalse(waiting.stopped)
        assertTrue(waiting.isFree(LocalDate.parse("2027-01-02")))
        assertFalse(waiting.isFree(LocalDate.parse("2026-12-17")))
        assertFalse(waiting.isFree(LocalDate.parse("2027-02-18")))
    }

    @Test fun `silence during free months is not a question`() {
        import(discord(3))
        run { repo.save(subs().single().startingOn(LocalDate.parse("2026-11-18"), 18, FreeMonths(1, false))) }
        val due = LocalDate.parse("2026-12-18")
        assertEquals(0, import(discord(3), kiosk("2026-12-28")).questions)
        assertEquals(due to false, subs().single().let { it.anchor to it.stopped })
        // The statement goes on well past the first payment, but it never came.
        assertEquals(1, import(discord(3), kiosk("2026-12-28"), kiosk("2027-01-03")).questions)
        assertTrue(subs().single().stopped)
        run { repo.confirm(subs().single().id, Period.MONTHLY) }
        assertEquals(0, import(discord(3), kiosk("2027-01-03")).questions)
        assertFalse(subs().single().stopped)
    }

    @Test fun `the first payment after free months keeps the new billing day`() {
        import(discord(4))
        run { repo.save(subs().single().startingOn(LocalDate.parse("2026-11-28"), 28, FreeMonths(1, false))) }
        import(discord(4) + monthly("DISCORD NITRO", "2026-12-29", 1, 4799))
        with(subs().single()) {
            assertEquals(LocalDate.parse("2026-12-28") to 28, anchor to billingDay)
            assertTrue(anchorPaid)
            assertFalse(awaitsFirstPayment)
        }
    }

    @Test fun `free months added by hand keep the end of the month`() {
        val row = SubscriptionRow(name = "A", brandId = null, minor = 1, currency = "PLN", period = Period.MONTHLY,
            anchor = LocalDate.parse("2027-01-31"), billingDay = 31, anchorPaid = false, status = Status.ACTIVE)
            .startingOn(LocalDate.parse("2027-01-31"), 31, FreeMonths(1, false))
        assertEquals(LocalDate.parse("2027-02-28"), row.anchor)
        assertEquals(LocalDate.parse("2027-01-31"), row.freeFrom)
        assertEquals(LocalDate.parse("2027-03-31"), row.schedule.next(LocalDate.parse("2027-03-01")))
    }

    @Test fun `a first payment booked early still counts`() {
        import(discord(4))
        run { repo.save(subs().single().startingOn(LocalDate.parse("2026-11-20"), 20, FreeMonths(1, false))) }
        val early = monthly("DISCORD NITRO", "2026-12-19", 1, 4799)
        import(discord(4) + early)
        with(subs().single()) {
            assertEquals(LocalDate.parse("2026-12-20") to 20, anchor to billingDay)
            assertTrue(anchorPaid)
        }
    }

    @Test fun `linking older payments does not end the free months`() {
        import(monthly("Przykładowy klub", "2026-10-05", 2, 2399))
        val group = run { repo.payments() }.single()
        val row = SubscriptionRow(name = "Mine", brandId = null, minor = 2399, currency = "PLN", period = Period.MONTHLY,
            anchor = LocalDate.parse("2026-12-05"), billingDay = 5, anchorPaid = false, status = Status.ACTIVE)
            .startingOn(LocalDate.parse("2026-12-05"), 5, FreeMonths(2, false))
        val id = run { repo.save(row) }
        run { repo.link(group, row.copy(id = id)) }
        with(run { repo.find(id) }!!) {
            assertEquals(group.draft.merchantKey, merchantKey)
            assertEquals(LocalDate.parse("2027-02-05"), anchor)
            assertTrue(awaitsFirstPayment)
        }
    }

    @Test fun savingASuggestionKeepsItsNoteAfterRefund() {
        import(monthly("Netflix", "2025-06-05", 1, 2500))
        val row = subs().single()
        assertEquals(Status.ASK, row.status)
        run { repo.save(row.copy(cancelNote = "Call before renewal")) }
        import(monthly("ZWROT Netflix", "2025-06-06", 1, -2500))
        val saved = subs().single()
        assertEquals(row.id, saved.id)
        assertEquals(Status.ACTIVE, saved.status)
        assertEquals("Call before renewal", saved.cancelNote)
        assertFalse(saved.anchorPaid)
    }

    @Test fun editingDoesNotAnswerPlanOrCancellationQuestions() {
        for (reason in listOf(Reason.CHECK_PLAN, Reason.CHARGED_AGAIN)) {
            val row = manual().copy(status = Status.ASK, reasons = listOf(reason))
            val id = run { repo.save(row) }
            val edited = row.copy(id = id, cancelNote = "Check later")
            run { repo.save(edited) }
            assertEquals(edited, run { repo.find(id) })
        }
    }
}
