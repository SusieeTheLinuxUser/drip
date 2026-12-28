package io.github.susieethelinuxuser.drip.core

import org.junit.Assert.*
import org.junit.Test

class PlanTest {
    private val s = Samples(Brands.all)
    private val services = listOf("NETFLIX", "DISCORD* NITRO", "PAYPAL *DISCORD", "DISCORD.COM", "OPENAI *CHATGPT")
    private fun history(name: String) = s.monthly(name, "2025-01-12", 6, 2500)
    private val end = s.charge("2025-07-30", -500, "Bakery")

    @Test fun priceSteps() {
        for (name in services) for (cost in listOf(5000L, 12500L, 900L, 24000L)) for (day in listOf("09", "12")) {
            val last = s.charge("2025-07-$day", -cost, name)
            for (extra in listOf(emptyList(), listOf(end))) {
                val result = Detector.find(history(name) + last + extra).single()
                assertFalse(name, result.stopped)
                assertEquals(cost, result.latest.minor)
                assertTrue(Reason.PRICE_CHANGED in result.reasons)
                assertEquals(7, result.charges.size)
                if (cost == 24000L) {
                    assertEquals(Period.YEARLY, result.period)
                    assertFalse(result.sure)
                }
            }
        }
    }

    @Test fun shortHistoriesAndPartialPayments() {
        for (name in services) {
            val full = s.charge("2025-07-12", -8000, name)
            val partial = s.charge("2025-06-27", -430, name)
            for (rows in listOf(listOf(full), listOf(partial, full), history(name) + partial + full)) {
                val active = Detector.find(rows + end).single { !it.stopped }
                assertEquals(8000L, active.latest.minor)
                if (rows.size < 3) assertFalse(active.sure)
            }
        }
    }

    @Test fun replacementStillMatchesNextMonth() {
        val result = Detector.find(history("Netflix") + s.monthly("Netflix", "2025-07-12", 3, 9000)).single()
        assertEquals(9, result.charges.size)
        assertEquals(9000L, result.latest.minor)
    }

    @Test fun parallelProductsAndShopping() {
        val other = s.monthly("DISCORD", "2025-03-19", 4, 8500)
        assertEquals(2, Detector.find(history("DISCORD") + other).size)
        val shopping = history("Bookshop") + s.charge("2025-07-12", -8000, "Bookshop")
        assertTrue(Detector.find(shopping + end).none { !it.stopped })
    }
}
