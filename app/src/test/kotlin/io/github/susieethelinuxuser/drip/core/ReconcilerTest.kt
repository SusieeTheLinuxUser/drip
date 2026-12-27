package io.github.susieethelinuxuser.drip.core

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReconcilerTest {
    private val s = Samples()
    private val google = "GOOGLE *Google Play Ap"
    private fun known(c: Candidate, id: Long, rejected: Boolean = false, charges: Set<Long> = c.charges.map { it.id }.toSet()) =
        Known(id, c.merchant.key, c.merchant.brandId, c.merchant.isStore, c.currency, c.latest.minor, rejected, charges)

    @Test fun `later charges join the stored subscription, even at a new price`() {
        val old = s.monthly("NETFLIX.COM", "2026-01-05", 5, 4900)
        val first = Detector.find(old).single()
        val next = Detector.find(old + s.monthly("NETFLIX.COM", "2026-06-05", 3, 6000)).single()
        assertEquals(7L, Reconciler.match(listOf(known(first, 7)), listOf(next))[next]?.id)
    }

    @Test fun `a shop the user rejected stays rejected in a file without the old rows`() {
        val c = Detector.find(s.monthly("SILOWNIA MOCNA", "2026-01-05", 5, 4900)).single()
        val later = Detector.find(s.monthly("SILOWNIA MOCNA", "2026-08-05", 4, 9900)).single()
        assertEquals(true, Reconciler.match(listOf(known(c, 1, rejected = true)), listOf(later))[later]?.rejected)
    }

    @Test fun `rejecting one Google Play charge does not hide another`() {
        val a = Detector.find(s.monthly(google, "2026-01-05", 5, 1999)).single()
        val b = Detector.find(s.monthly(google, "2026-01-20", 5, 4999)).single()
        val match = Reconciler.match(listOf(known(a, 1, rejected = true)), listOf(a, b))
        assertEquals(1L, match[a]?.id)
        assertNull(match[b])
    }

    @Test fun `a matching amount goes before a matching name`() {
        val a = Detector.find(s.monthly("NETFLIX.COM", "2026-01-05", 5, 9900)).single()
        val b = Detector.find(s.monthly("NETFLIX.COM", "2026-01-20", 5, 4900)).single()
        val typed = Known(3, "", "netflix", false, "PLN", 4900, false, emptySet())
        val match = Reconciler.match(listOf(typed), listOf(a, b))
        assertEquals(3L, match[b]?.id)
        assertNull(match[a])
    }

    @Test fun `a subscription typed in by hand is not added twice`() {
        val c = Detector.find(s.monthly("NETFLIX.COM", "2026-01-05", 5, 4900)).single()
        val typed = Known(3, "", "netflix", false, "PLN", 6000, false, emptySet())
        assertEquals(3L, Reconciler.match(listOf(typed), listOf(c))[c]?.id)
    }
}

class DuplicatesTest {
    private val merchants = Samples().merchants
    private fun t(date: String, minor: Long, text: String, account: String = "1234") =
        BankTransaction(LocalDate.parse(date), text, Money(minor, "PLN"), account)

    @Test fun `overlapping files add only what is new`() {
        val a = listOf(t("2026-01-01", -500, "KAWA"), t("2026-01-01", -500, "KAWA"), t("2026-01-02", -900, "KIOSK"))
        val b = listOf(t("2026-01-01", -500, "KAWA"), t("2026-01-01", -500, "KAWA"), t("2026-01-01", -500, "KAWA"), t("2026-01-03", -900, "KIOSK"))
        assertEquals(listOf(b[2], b[3]), Duplicates.newOnes(a, b, merchants))
        assertEquals(emptyList<BankTransaction>(), Duplicates.newOnes(a, a, merchants))
    }

    @Test fun `the same payment in the other file layout is still the same`() {
        val a = listOf(t("2026-01-02", -2399, "SPOTIFY P12AB34 STOCKHOLM ZAKUP PRZY UŻYCIU KARTY"))
        val b = listOf(t("2026-01-02", -2399, "ZAKUP PRZY UŻYCIU KARTY SPOTIFY P12AB34 /STOCKHOLM DATA TRANSAKCJI: 2026-01-01"))
        assertEquals(0, Duplicates.newOnes(a, b, merchants).size)
    }

    @Test fun `a file that does not name the account overlaps with one that does`() {
        val named = listOf(t("2026-01-02", -2399, "SPOTIFY", "1111"), t("2026-01-02", -2399, "SPOTIFY", "2222"))
        val unnamed = named.map { it.copy(account = "") }
        assertEquals(0, Duplicates.newOnes(named, unnamed, merchants).size)
        assertEquals(0, Duplicates.newOnes(unnamed, named, merchants).size)
        assertEquals(1, Duplicates.newOnes(unnamed.take(1), named, merchants).size)
        // The exact match is used up first, whatever the order.
        assertEquals(0, Duplicates.newOnes(listOf(named[0], unnamed[0]), named.reversed(), merchants).size)
    }

    @Test fun `equal payments from two accounts are both kept`() {
        val a = listOf(t("2026-01-02", -2399, "SPOTIFY", "1111"))
        assertEquals(1, Duplicates.newOnes(a, listOf(t("2026-01-02", -2399, "SPOTIFY", "2222")), merchants).size)
    }
}
