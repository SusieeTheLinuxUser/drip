package io.github.susieethelinuxuser.drip.core

import java.time.LocalDate
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Made-up histories with a known right answer. This shows whether a change makes detection better or worse.
 * It says nothing about accuracy on real statements.
 */
class DetectionCorpusTest {
    private class Case(val name: String, val subscriptions: Int, val charges: Samples.() -> List<Charge>)

    private fun Samples.spaced(text: String, first: String, everyDays: IntArray, prices: (Int) -> Long): List<Charge> {
        var date = LocalDate.parse(first)
        return List(everyDays.size + 1) { i -> charge(date.toString(), -prices(i), text).also { if (i < everyDays.size) date = date.plusDays(everyDays[i].toLong()) } }
    }

    private fun Samples.random(text: String, count: Int, prices: LongRange, seed: Int): List<Charge> {
        val r = Random(seed)
        return List(count) { charge(LocalDate.parse("2026-01-01").plusDays(r.nextLong(350)).toString(), -r.nextLong(prices.first, prices.last), text) }
    }

    private val card = "ZAKUP PRZY UŻYCIU KARTY"
    private val play = "GOOGLE *Google Play Ap g.co/helppay"

    private val cases = listOf(
        Case("Netflix, steady", 1) { monthly("$card NETFLIX.COM /AMSTERDAM", "2026-01-05", 10, 4900) },
        Case("Spotify, price rise", 1) { monthly("SPOTIFY P1AB2 /STOCKHOLM", "2026-01-28", 7, 1999) + monthly("SPOTIFY P9ZZ1 /STOCKHOLM", "2026-08-28", 4, 2399) },
        Case("Spotify, plan change", 1) { monthly("SPOTIFY P1", "2026-01-28", 6, 2399) + monthly("SPOTIFY P2", "2026-07-28", 5, 3799) },
        Case("ChatGPT, foreign currency wobble", 1) { val r = Random(5); monthly("OPENAI *CHATGPT SUBSCR", "2026-02-11", 9, 9999).map { it.copy(minor = it.minor - r.nextLong(500)) } },
        Case("unknown tool, dollars", 1) { val r = Random(6); monthly("ACME CLOUD HOSTING INC.", "2026-02-11", 9, 4100).map { it.copy(minor = it.minor - r.nextLong(200)) } },
        Case("unknown gym, weekends moved", 1) { spaced("SILOWNIA MOCNA SP. Z O.O.", "2026-01-01", intArrayOf(32, 28, 30, 33, 28, 30, 33)) { 12900 } },
        Case("month-end", 1) { monthly("KLUB FITNESS PRZYKLAD", "2026-01-31", 9, 8900) },
        Case("four-week billing", 1) { spaced("STREFA RUCHU PRZYKLAD", "2026-01-05", IntArray(9) { 28 }) { 7900 } },
        Case("yearly domain, three years", 1) { paid("DOMENY PRZYKLAD", "PLN", "2024-05-02" to 7900, "2025-05-02" to 7900, "2026-05-02" to 9900) },
        Case("yearly known, twice", 1) { paid("NORDVPN COM", "PLN", "2025-05-02" to 27900, "2026-05-03" to 27900) },
        Case("yearly known, once", 1) { paid("NORDVPN COM", "PLN", "2026-05-02" to 27900) + charge("2026-12-01", -500, "KIOSK") },
        Case("quarterly magazine", 1) { paid("PRENUMERATA PRZYKLAD", "PLN", "2026-01-10" to 5400, "2026-04-10" to 5400, "2026-07-10" to 5400, "2026-10-12" to 5400) },
        Case("weekly box", 1) { spaced("WARZYWA W PUDELKU", "2026-01-06", IntArray(20) { 7 }) { 6900 } },
        Case("failed card, new billing day", 1) { monthly("DISCORD* NITRO", "2026-01-05", 4, 1999) + monthly("DISCORD* NITRO", "2026-05-17", 5, 1999) },
        Case("one month skipped", 1) { monthly("PATREON* MEMBERSHIP", "2026-01-02", 4, 2150) + monthly("PATREON* MEMBERSHIP", "2026-06-02", 4, 2150) },
        Case("one month refunded", 1) { monthly("NETFLIX.COM", "2026-01-05", 8, 4900) + charge("2026-04-09", 4900, "ZWROT NETFLIX.COM") },
        Case("two plans, one service", 2) { monthly("PROTON AG", "2026-01-05", 8, 4999) + monthly("PROTON AG", "2026-01-22", 8, 1799) },
        Case("two Google Play, two prices", 2) { monthly(play, "2026-01-05", 8, 2599) + monthly(play, "2026-01-05", 8, 1099) },
        Case("two Google Play, two days", 2) { monthly(play, "2026-01-05", 8, 1999) + monthly(play, "2026-01-21", 8, 1999) },
        Case("Google Play between single purchases", 1) { monthly(play, "2026-01-05", 8, 1999) + paid(play, "PLN", "2026-01-09" to 499, "2026-02-26" to 8900, "2026-05-13" to 1349, "2026-07-30" to 349) },
        Case("three Google Play", 3) { monthly(play, "2026-01-05", 8, 599) + monthly(play, "2026-01-11", 8, 1299) + monthly(play, "2026-01-27", 8, 4999) },
        Case("Apple, two prices", 2) { monthly("APPLE.COM/BILL", "2026-01-05", 8, 499) + monthly("APPLE.COM/BILL", "2026-01-15", 8, 3499) },
        Case("phone plan with small changes", 1) { val r = Random(8); monthly("ORANGE POLSKA S.A.", "2026-01-15", 9, 5500).map { it.copy(minor = it.minor - r.nextLong(300)) } },
        Case("euro and zloty at one service", 2) { monthly("SPOTIFY", "2026-01-05", 7, 2399) + monthly("SPOTIFY", "2026-01-05", 7, 599, "EUR") },
        Case("new, two charges", 1) { monthly("TIDAL COM", "2026-10-05", 2, 2499) },
        Case("cheap start, then the full price", 1) { paid("CRUNCHYROLL", "PLN", "2026-01-03" to 100) + monthly("CRUNCHYROLL", "2026-02-03", 7, 2499) },

        Case("supermarket", 0) { random("MARKET PRZYKLAD 114", 160, 400L..24_000L, 1) },
        Case("supermarket every Saturday", 0) { val r = Random(2); spaced("MARKET PRZYKLAD", "2026-01-03", IntArray(45) { 7 }) { r.nextLong(6_000, 40_000) } },
        Case("fuel twice a month", 0) { val r = Random(3); spaced("STACJA PALIW PRZYKLAD", "2026-01-08", IntArray(22) { r.nextInt(12, 18) }) { r.nextLong(15_000, 34_000) } },
        Case("lunch, one price", 0) { spaced("BAR MLECZNY PRZYKLAD", "2026-01-05", IntArray(120) { if (it % 5 == 4) 3 else 1 }) { 2500 } },
        Case("coffee now and then, one price", 0) { val r = Random(9); spaced("KAWIARNIA PRZYKLAD", "2026-01-05", IntArray(60) { r.nextInt(1, 9) }) { 1400 } },
        Case("tram tickets", 0) { val r = Random(10); spaced("BILETY PRZYKLAD", "2026-01-05", IntArray(80) { r.nextInt(1, 7) }) { if (r.nextBoolean()) 440 else 340 } },
        Case("electricity bill", 0) { val r = Random(11); monthly("ENERGIA PRZYKLAD", "2026-01-12", 9, 1).map { it.copy(minor = -r.nextLong(9_000, 31_000)) } },
        Case("haircut every six weeks", 0) { val r = Random(12); spaced("FRYZJER PRZYKLAD", "2026-01-09", IntArray(7) { r.nextInt(36, 52) }) { 9000 } },
        Case("online shop", 0) { random("ALLEGRO SP. Z O.O.", 40, 900L..45_000L, 13) },
        Case("food delivery", 0) { random("PIZZA PRZYKLAD", 35, 2_800L..9_500L, 14) },
        Case("cinema twice, a month apart", 0) { paid("KINO PRZYKLAD", "PLN", "2026-03-07" to 3200, "2026-04-07" to 3200) },
        Case("pharmacy", 0) { random("APTEKA PRZYKLAD", 18, 700L..9_000L, 15) },
        Case("salary", 0) { monthly("PRZELEW PRZYCHODZACY WYNAGRODZENIE", "2026-01-28", 9, 1).map { it.copy(minor = 700_000) } },
        Case("loan", 0) { monthly("SPLATA KREDYTU NR 1", "2026-01-10", 9, 85_000) },
        Case("cash machine", 0) { monthly("WYPLATA Z BANKOMATU", "2026-01-10", 9, 20_000) },
        Case("own savings", 0) { monthly("PRZELEW WLASNY OSZCZEDNOSCI", "2026-01-10", 9, 50_000) },
        Case("Google Play games, random", 0) { random(play, 14, 199L..9_900L, 16) },
        Case("parking, one price", 0) { val r = Random(17); spaced("PARKING PRZYKLAD", "2026-01-03", IntArray(24) { r.nextInt(4, 24) }) { 1000 } },
    )

    @Test fun `made-up histories`() {
        var added = 0
        var asked = 0
        val missed = ArrayList<String>()
        val wronglyAdded = ArrayList<String>()
        val wronglyAsked = ArrayList<String>()
        for (case in cases) {
            val found = Detector.find(Samples(Brands.all).let { case.charges(it) }).filter { !it.stopped }
            val sure = found.count { it.sure }
            val line = "${case.name}: want ${case.subscriptions}, got ${found.map { "${it.period} ${it.latest.minor} n=${it.charges.size} score=${it.score}" }}"
            added += minOf(sure, case.subscriptions)
            asked += minOf(found.size - sure, (case.subscriptions - sure).coerceAtLeast(0))
            if (found.size < case.subscriptions) missed += line
            if (sure > case.subscriptions) wronglyAdded += line else if (found.size > case.subscriptions) wronglyAsked += line
        }
        val real = cases.sumOf { it.subscriptions }
        val none = cases.count { it.subscriptions == 0 }
        println("corpus: $real subscriptions: $added added, $asked asked, ${real - added - asked} missed. $none histories without one: ${wronglyAdded.size} wrongly added, ${wronglyAsked.size} wrongly asked")
        (missed + wronglyAdded + wronglyAsked).forEach { println("corpus: $it") }
        assertEquals("$wronglyAdded", 0, wronglyAdded.size)
        assertTrue("$missed", missed.size <= 1)
        assertTrue("$wronglyAsked", wronglyAsked.size <= 1)
    }
}
