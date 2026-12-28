package io.github.susieethelinuxuser.drip.data

import io.github.susieethelinuxuser.drip.core.Brands
import io.github.susieethelinuxuser.drip.core.Merchants
import java.time.LocalDate
import kotlin.system.measureTimeMillis
import org.junit.Assert.*
import org.junit.Test

class PaymentsTest {
    @Test fun largeIndex() {
        val date = LocalDate.of(2024, 1, 1)
        val rows = List(10_000) { i ->
            val name = "TESTSHOP" + ('A' + i % 26) + ('A' + i / 26 % 26) + ('A' + i / 676 % 26)
            TransactionRow(i.toLong(), date.plusDays(i / 20L), name, -1234, "PLN", "")
        }
        val index = groupPayments(rows, Merchants(Brands.all))
        val time = measureTimeMillis {
            repeat(50) { assertEquals(1, index.count { it.matches("TESTSHOPABC") }) }
        }
        println("Payment search: ${rows.size} rows, ${index.size} groups, 50 queries in $time ms")
        assertEquals(10_000, index.size)
    }

    @Test fun separateStoresAndCurrencies() {
        val row = TransactionRow(1, LocalDate.of(2025, 1, 1), "GOOGLE *Google Play Ap", -700, "PLN", "")
        val groups = groupPayments(listOf(row, row.copy(id = 2, minor = -300), row.copy(id = 3, currency = "EUR"),
            row.copy(id = 4, subscriptionId = 99), row.copy(id = 5, minor = 300)), Merchants(Brands.all))
        assertEquals(4, groups.size)
        assertTrue(groups.all { it.ids.size == 1 })
    }
}
