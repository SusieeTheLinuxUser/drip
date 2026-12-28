package io.github.susieethelinuxuser.drip.data

import android.content.Context
import androidx.room.Room
import io.github.susieethelinuxuser.drip.core.BankTransaction
import io.github.susieethelinuxuser.drip.core.Brands
import io.github.susieethelinuxuser.drip.core.MbankCsv
import io.github.susieethelinuxuser.drip.core.Merchants
import io.github.susieethelinuxuser.drip.core.Money
import io.github.susieethelinuxuser.drip.core.ParseResult
import io.github.susieethelinuxuser.drip.core.Period
import io.github.susieethelinuxuser.drip.core.Samples
import io.github.susieethelinuxuser.drip.core.StatementParser
import java.time.LocalDate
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
        val versioned = Repository(db, parser, { Samples().merchants }, preferences = prefs)
        val first = monthly("ZAKUP PRZY UŻYCIU KARTY KREDYTOWEJ NETFLIX", "2025-01-03", 6, 3500)
        fun seed(data: List<BankTransaction>) = run {
            db.dao.insert(data.map { TransactionRow(date = it.date, minor = it.amount.minor, account = it.account, description = it.description, currency = "PLN") })
        }
        seed(first)
        run { versioned.refreshRules() }
        val original = subs().single()
        assertEquals(6, run { repo.charges.first() }.size)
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
}
