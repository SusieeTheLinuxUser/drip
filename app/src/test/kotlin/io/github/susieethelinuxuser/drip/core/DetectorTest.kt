package io.github.susieethelinuxuser.drip.core

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DetectorTest {
    private val s = Samples()
    private fun only(charges: List<Charge>): Candidate {
        val found = Detector.find(charges)
        assertEquals("$found", 1, found.size)
        return found.single()
    }

    @Test fun `steady monthly service is added`() {
        val c = only(s.monthly("SPOTIFY P1 /STOCKHOLM", "2026-01-14", 6, 2399))
        assertTrue(c.sure)
        assertEquals(Period.MONTHLY, c.period)
        assertEquals(14, c.billingDay)
    }

    @Test fun `price rise stays one subscription with the new price`() {
        val c = only(s.monthly("SPOTIFY P1", "2026-01-14", 7, 1999) + s.monthly("SPOTIFY P1", "2026-08-14", 4, 2399))
        assertTrue(c.sure)
        assertEquals(11, c.charges.size)
        assertEquals(2399L, c.latest.minor)
        assertTrue(Reason.PRICE_CHANGED in c.reasons)
    }

    @Test fun `month end dates`() {
        val c = only(s.monthly("SILOWNIA MOCNA", "2026-01-31", 6, 12900))
        assertTrue("$c", c.sure)
        assertEquals(31, c.billingDay)
        assertEquals(LocalDate.parse("2026-07-31"), c.period.step(c.anchor, 1, c.billingDay))
    }

    @Test fun `weekend shifts`() {
        val c = only(s.paid("SILOWNIA MOCNA", "PLN", "2026-01-01" to 12900, "2026-02-02" to 12900, "2026-03-02" to 12900, "2026-04-01" to 12900, "2026-05-04" to 12900))
        assertTrue("$c", c.sure)
        assertEquals(1, c.billingDay)
    }

    @Test fun `yearly known service with two charges is asked about, three are added`() {
        val two = s.paid("NETFLIX.COM", "PLN", "2025-03-10" to 19900, "2026-03-11" to 19900)
        assertEquals(Period.YEARLY, only(two).period)
        assertFalse(only(two).sure)
        val three = s.paid("DOMENY EXAMPLE", "PLN", "2024-03-10" to 9900, "2025-03-10" to 9900, "2026-03-11" to 9900)
        assertTrue("${only(three)}", only(three).sure)
    }

    @Test fun importedYearlyChargesRecoverLeapDay() {
        val c = only(s.paid("DOMENY EXAMPLE", "PLN",
            "2024-02-29" to 9900, "2025-02-28" to 9900, "2026-02-28" to 9900))
        assertEquals(Period.YEARLY, c.period)
        val schedule = Schedule(c.period, c.anchor, c.billingDay, anchorPaid = true)
        assertEquals(LocalDate.parse("2027-02-28"), schedule.next(c.anchor))
        assertEquals(LocalDate.parse("2028-02-29"), schedule.next(LocalDate.parse("2028-02-01")))
        assertEquals(28, Period.YEARLY.billingDay(listOf("2024-02-28", "2025-02-28").map(LocalDate::parse)))
    }

    @Test fun `quarterly and weekly`() {
        val q = s.paid("KLUB KSIAZKI", "PLN", "2026-01-15" to 4500, "2026-04-15" to 4500, "2026-07-15" to 4500, "2026-10-15" to 4500)
        assertEquals(Period.QUARTERLY, only(q).period)
        assertTrue(only(q).sure)
        val start = LocalDate.parse("2026-01-05")
        val w = List(8) { s.charge(start.plusWeeks(it.toLong()).toString(), -1200, "NETFLIX WEEKLY") }
        assertEquals(Period.WEEKLY, only(w).period)
        assertTrue(only(w).sure)
    }

    @Test fun `foreign currency wobble`() {
        val c = only(s.paid("SOME CLOUD TOOL", "PLN", "2026-01-03" to 4012, "2026-02-03" to 4101, "2026-03-03" to 3987, "2026-04-03" to 4055))
        assertTrue("$c", c.sure)
        assertTrue(Reason.SMALL_CHANGES in c.reasons)
    }

    @Test fun `a refunded month does not count as paid`() {
        val c = only(s.monthly("NETFLIX.COM", "2026-01-05", 5, 4900) + s.charge("2026-05-07", 4900, "ZWROT NETFLIX.COM"))
        assertEquals(4, c.charges.size)
    }

    @Test fun `double charge with refund`() {
        val c = only(s.monthly("NETFLIX.COM", "2026-01-05", 5, 4900) + s.charge("2026-03-05", -4900, "NETFLIX.COM") + s.charge("2026-03-09", 4900, "NETFLIX.COM"))
        assertEquals(5, c.charges.size)
        assertTrue(c.sure)
    }

    @Test fun `one missed month`() {
        val c = only(s.monthly("SPOTIFY", "2026-01-14", 3, 2399) + s.monthly("SPOTIFY", "2026-05-14", 3, 2399))
        assertEquals(6, c.charges.size)
        assertTrue(Reason.MISSED_CHARGE in c.reasons)
    }

    @Test fun `a new billing day is still the same subscription`() {
        val c = only(s.monthly("SPOTIFY", "2026-01-05", 5, 2399) + s.monthly("SPOTIFY", "2026-06-14", 4, 2399))
        assertEquals(9, c.charges.size)
        assertEquals(LocalDate.parse("2026-09-14"), c.latest.date)
        val oneAfter = only(s.monthly("SPOTIFY", "2026-01-05", 5, 2399) + s.charge("2026-06-14", -2399, "SPOTIFY"))
        assertEquals(LocalDate.parse("2026-06-14"), oneAfter.latest.date)
    }

    @Test fun `one transfer in the row is enough to ask`() {
        val found = Detector.find(s.monthly("FORMA GYM", "2026-01-05", 1, 9900) + s.monthly("PRZELEW ZEWNETRZNY WYCHODZACY FORMA GYM", "2026-02-05", 5, 9900)).single()
        assertFalse(found.sure)
    }

    @Test fun `a refund on another account changes nothing`() {
        val paid = s.monthly("NETFLIX.COM", "2026-01-05", 3, 4900)
        val refund = s.charge("2026-03-10", 4900, "NETFLIX.COM", account = "2222")
        assertEquals(3, Detector.find(paid + refund).single().charges.size)
    }

    @Test fun `two Google Play subscriptions with different prices`() {
        val g = "GOOGLE *Google Play Ap g.co/helppay"
        val found = Detector.find(s.monthly(g, "2026-01-05", 6, 1999) + s.monthly(g, "2026-01-05", 6, 2999))
        assertEquals("$found", setOf(1999L, 2999L), found.map { it.latest.minor }.toSet())
        assertTrue(found.all { it.charges.size == 6 && Reason.SHARED_STORE in it.reasons })
    }

    @Test fun `two Google Play subscriptions with the same price on different days`() {
        val g = "GOOGLE *Google Play Ap"
        val found = Detector.find(s.monthly(g, "2026-01-05", 6, 1999) + s.monthly(g, "2026-01-19", 6, 1999))
        assertEquals(listOf(5, 19), found.map { it.billingDay }.sorted())
        assertTrue(found.all { it.charges.size == 6 })
    }

    @Test fun `Google Play subscriptions that cannot be told apart are asked about, not merged`() {
        val g = "GOOGLE *Google Play Ap"
        val found = Detector.find(s.monthly(g, "2026-01-05", 6, 1999) + s.monthly(g, "2026-01-06", 6, 1999))
        assertEquals("$found", 2, found.size)
        assertTrue(found.none { it.sure })
    }

    @Test fun `a Google Play price change is not merged silently`() {
        val g = "GOOGLE *Google Play Ap"
        val found = Detector.find(s.monthly(g, "2026-01-05", 5, 1999) + s.monthly(g, "2026-06-05", 5, 2999))
        assertEquals("$found", 2, found.size)
        assertTrue(found.single { it.latest.minor == 1999L }.stopped)
    }

    @Test fun `irregular shopping is not flagged`() {
        val random = kotlin.random.Random(3)
        val start = LocalDate.parse("2026-01-01")
        val shop = List(150) { s.charge(start.plusDays(random.nextLong(330)).toString(), -random.nextLong(500, 20_000), "MARKET PRZYKLAD 12 /WARSZAWA") }
        assertEquals(emptyList<Candidate>(), Detector.find(shop))
    }

    @Test fun `weekly shopping trips with different totals are not flagged`() {
        val random = kotlin.random.Random(4)
        val start = LocalDate.parse("2026-01-03")
        val shop = List(40) { s.charge(start.plusWeeks(it.toLong()).toString(), -random.nextLong(4_000, 30_000), "MARKET PRZYKLAD") }
        assertEquals(emptyList<Candidate>(), Detector.find(shop))
    }

    @Test fun `same lunch price most days is not flagged`() {
        val start = LocalDate.parse("2026-01-01")
        val lunch = (0L..200L).map(start::plusDays).filter { it.dayOfWeek.value < 6 }.map { s.charge(it.toString(), -2500, "BAR MLECZNY PRZYKLAD") }
        assertEquals("${Detector.find(lunch).map { it.period to it.score }}", 0, Detector.find(lunch).size)
    }

    @Test fun `mixed currencies stay apart`() {
        val found = Detector.find(s.monthly("SPOTIFY", "2026-01-05", 5, 2399) + s.monthly("SPOTIFY", "2026-01-05", 5, 599, "EUR"))
        assertEquals(setOf("PLN", "EUR"), found.map { it.currency }.toSet())
    }

    @Test fun `rent by transfer is a question, not a fact`() {
        val c = only(s.monthly("PRZELEW ZEWNETRZNY WYCHODZACY CZYNSZ JAN PRZYKLADOWY", "2026-01-10", 8, 200_000))
        assertFalse(c.sure)
        assertTrue(Reason.TRANSFER in c.reasons)
    }

    @Test fun `one charge from a known service is a question`() {
        assertEquals(listOf(Reason.KNOWN_SERVICE, Reason.ONE_CHARGE), only(s.paid("NETFLIX.COM", "PLN", "2026-01-05" to 4900)).reasons)
        assertEquals(0, Detector.find(s.paid("SHOP PRZYKLAD", "PLN", "2026-01-05" to 4900)).size)
    }

    @Test fun `stopped when the statement goes on without it`() {
        val end = s.charge("2026-12-20", -500, "KIOSK PRZYKLAD")
        assertTrue(only(s.monthly("NETFLIX.COM", "2026-01-05", 6, 4900) + end).stopped)
        assertFalse(only(s.monthly("NETFLIX.COM", "2026-07-05", 6, 4900) + end).stopped)
        val otherAccount = s.charge("2026-12-20", -500, "KIOSK PRZYKLAD", account = "9999")
        assertFalse(only(s.monthly("NETFLIX.COM", "2026-01-05", 6, 4900) + otherAccount).stopped)
    }

    @Test fun `5000 transactions are quick`() {
        val random = kotlin.random.Random(1)
        val start = LocalDate.parse("2023-01-01")
        val all = List(5000) { s.charge(start.plusDays(random.nextLong(1400)).toString(), -random.nextLong(300, 30_000), "SHOP ${'A' + random.nextInt(8)}${'A' + random.nextInt(3)} X") }
        Detector.find(all)
        val t = System.nanoTime()
        Detector.find(all)
        val ms = (System.nanoTime() - t) / 1_000_000
        println("detector: 5000 rows in $ms ms")
        assertTrue("$ms ms", ms < 2000)
    }
}
