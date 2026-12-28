package io.github.susieethelinuxuser.drip.core

import java.time.LocalDate
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class HistoryCorpusTest {
    @Test fun busyAccount() {
        val names = Merchants(Brands.all)
        val start = LocalDate.of(2025, 7, 1)
        val random = Random(313)
        val rows = mutableListOf<Charge>()
        fun add(day: LocalDate, description: String, cost: Long) {
            rows += Charge(rows.size.toLong(), day, -cost, "PLN", "1234", names.read(description))
        }
        val shops = listOf("Piekarnia", "Market", "Kiosk", "Apteka", "Taxi", "Bistro", "Stacja", "Kawiarnia")
        repeat(946) {
            add(start.plusDays(random.nextLong(545)), shops.random(random) + " /WARSZAWA PL", random.nextLong(150, 45000))
        }
        repeat(18) { i ->
            val day = start.plusMonths(i.toLong()).plusDays(5)
            val ai = listOf("OPENAI *CHATGPT", "CHAT GPT", "OPENAI.COM")[i % 3]
            add(day, "ZAKUP PRZY UŻYCIU KARTY KREDYTOWEJ $ai /DUBLIN IE DATA TRANSAKCJI: $day", 9100L + i % 4 * 120)
            add(day, "PŁATNOŚĆ KARTĄ DATA TRANSAKCJI: $day SPOTIFY /STOCKHOLM SE", 2400)
            add(day, "PAYPAL *NETFLIX /AMSTERDAM DATA TRANSAKCJI: $day", 3500)
            add(day, "GOOGLE *Google Play Ap g.co/helppay", 1999)
            add(day, "BLIK ZAKUP E-COMMERCE Klub Sztuki /KRAKOW", 3900)
        }
        val candidates = Detector.find(rows).filterNot { it.stopped }
        val hits = candidates.filter { it.charges.all { charge -> charge.id >= 946 } }
        println("history: ${rows.size} found=${hits.count { it.sure }} asked=${hits.count { !it.sure }} missed=${5-hits.size} false=${candidates.size-hits.size} keys=${hits.map { it.merchant.key }}")
        assertEquals(5, hits.size)
        assertEquals(0, candidates.size - hits.size)
        assertFalse(hits.single { it.merchant.isStore }.sure)
    }

    @Test fun report() {
        val date = LocalDate.of(2025, 4, 17)
        val custom = Merchant("Private shop", "Test User", "custom")
        val brand = Merchant("brand:chatgpt", "Private name", "chatgpt")
        val charges = listOf(Charge(1, date, -87543, "PLN", "4321", brand), Charge(2, date.plusDays(2), 500, "PLN", "4321", custom))
        val report = DetectionReport.create(charges, mapOf(1L to DetectionReport.Outcome.REJECTED))
        val shown = report.preview(setOf(0))
        assertTrue("ChatGPT" in shown && "REJECTED=1" in shown)
        assertTrue("outgoing=1 incoming=1" in shown && "days=2" in shown)
        assertFalse("ChatGPT" in report.preview(emptySet()))
        for (secret in listOf("Private", "User", "2025", "PLN", "87543", "4321", "500", "custom")) assertFalse(secret in shown)
    }

    @Test fun signedAmountsAndFooter() {
        val csv = "#Data księgowania;#Data operacji;#Opis operacji;#Tytuł;#Nadawca/Odbiorca;#Kwota;#Saldo po operacji;\n" +
            "2025-05-04;2025-05-02;ZAKUP PRZY UŻYCIU KARTY;DATA TRANSAKCJI: 2025-05-01;OPENAI;-95,00 PLN;500;\n" +
            "2025-05-05;2025-05-03;WPŁATA;;;25 PLN;525;\n;;;;Koniec zestawienia;;;\n;;not a date;broken;;-14;51;"
        val result = MbankCsv.parse(csv.toByteArray()) as ParseResult.Success
        assertEquals(listOf(5), result.unreadableRows)
        assertEquals(listOf(-9500L, 2500L), result.transactions.map { it.amount.minor })
        val names = Merchants(Brands.all)
        assertEquals("chatgpt", names.read(result.transactions.first().description).brandId)
        for (word in listOf("ATM", "RATA KREDYTU", "SPŁATA KARTY KREDYTOWEJ")) assertEquals("", names.read(word).key)
        val sample = Samples()
        val monthly = sample.monthly("Netflix", "2025-01-03", 8, 3200)
        assertTrue(Detector.find(monthly.mapIndexed { i, charge -> charge.copy(account = i.toString()) }).single().sure)
        assertTrue(Detector.find(monthly.map { it.copy(minor = -it.minor) }).isEmpty())
    }
}
