package io.github.susieethelinuxuser.drip

import io.github.susieethelinuxuser.drip.core.Brands
import io.github.susieethelinuxuser.drip.core.Charge
import io.github.susieethelinuxuser.drip.core.Detector
import io.github.susieethelinuxuser.drip.core.MbankCsv
import io.github.susieethelinuxuser.drip.core.Merchants
import io.github.susieethelinuxuser.drip.core.ParseResult
import io.github.susieethelinuxuser.drip.core.Period
import java.io.File
import java.time.LocalDate
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Test

/** Writes made-up mBank files to app/build/demo, for trying the app by hand. Every name and number is invented. */
class DemoStatements {
    private val end = LocalDate.parse("2026-12-26")
    private val rows = ArrayList<Triple<LocalDate, Long, String>>()

    private fun add(date: LocalDate, minor: Long, text: String) {
        if (date <= end) rows += Triple(date, minor, text)
    }

    private fun sub(text: String, first: String, minor: Long, period: Period = Period.MONTHLY, raisedOn: String? = null, before: Long = minor) {
        val start = LocalDate.parse(first)
        for (date in period.datesBetween(start, start.dayOfMonth, start, end)) {
            add(date, if (raisedOn != null && date < LocalDate.parse(raisedOn)) before else minor, "$text /PRZYKLADOWO  ZAKUP PRZY UŻYCIU KARTY")
        }
    }

    private fun shopping(count: Int, from: String) {
        val random = Random(42)
        val shops = List(40) { "SKLEP ${('A' + it % 26)}${('A' + it / 26)}RKA" } + listOf("ŻÓŁTY MARKET", "PIEKARNIA PRZYKŁAD", "STACJA PALIW PRZYKŁAD", "APTEKA PRZYKŁAD")
        val start = LocalDate.parse(from)
        val days = end.toEpochDay() - start.toEpochDay() + 1
        repeat(count) { add(start.plusDays(random.nextLong(days)), random.nextLong(350, 28_000), shops.random(random) + " ${random.nextInt(100, 999)}  ZAKUP PRZY UŻYCIU KARTY") }
    }

    private fun seven() {
        sub("SILOWNIA PRZYKLAD", "2026-01-01", 12900)
        sub("NETFLIX.COM", "2026-01-05", 4900)
        sub("OPENAI *CHATGPT SUBSCR", "2026-01-11", 9999)
        sub("GOOGLE *YOUTUBEPREMIUM", "2026-01-14", 2599)
        sub("PROTON AG", "2026-01-19", 1799)
        sub("DISCORD* NITRO", "2026-01-22", 1999)
        sub("SPOTIFY P1AB2", "2026-01-28", 2399, raisedOn = "2026-08-01", before = 1999)
    }

    private fun write(name: String): ByteArray {
        val body = rows.sortedByDescending { it.first }.joinToString("") { (date, minor, text) ->
            val whole = (minor / 100).toString().reversed().chunked(3).joinToString(" ").reversed()
            "$date;\"$text\";\"eKonto 1111 ... 1234\";\"Bez kategorii\";-$whole,${(minor % 100).toString().padStart(2, '0')} PLN;;\r\n"
        }
        val text = "mBank S.A. PRZYKLAD, DANE ZMYSLONE;\r\n\r\n#Klient;\r\nJAN PRZYKLADOWY;\r\n\r\n#Data operacji;#Opis operacji;#Rachunek;#Kategoria;#Kwota;\r\n$body"
        val bytes = text.toByteArray(charset("windows-1250"))
        File("build/demo").apply { mkdirs() }.resolve(name).writeBytes(bytes)
        return bytes
    }

    private fun found(bytes: ByteArray): Pair<Int, Int> {
        val merchants = Merchants(Brands.all)
        val list = (MbankCsv.parse(bytes) as ParseResult.Success).transactions
        assertEquals(rows.size, list.size)
        val all = Detector.find(list.mapIndexed { i, t -> Charge(i.toLong(), t.date, t.amount.minor, t.amount.currency, t.account, merchants.read(t.description)) }).filter { !it.stopped }
        return all.count { it.sure } to all.count { !it.sure }
    }

    @Test fun `seven subscriptions, as in the sketch, plus questions`() {
        seven()
        shopping(300, "2026-01-02")
        assertEquals(7 to 0, found(write("demo-7.csv")))
        // An app priced in another currency, so the amount moves a little: a question, not a sure find.
        for ((day, minor) in listOf("2026-10-08" to 1999L, "2026-11-08" to 2049L, "2026-12-08" to 2019L)) {
            add(LocalDate.parse(day), minor, "GOOGLE *Google Play Ap g.co/helppay  ZAKUP PRZY UŻYCIU KARTY")
        }
        add(LocalDate.parse("2026-12-15"), 8900, "NORDVPN COM  ZAKUP PRZY UŻYCIU KARTY")
        assertEquals(7 to 2, found(write("demo-7-questions.csv")))
    }

    @Test fun `25 subscriptions and 5000 transactions`() {
        seven()
        for ((i, name) in listOf(
            "CLAUDE.AI", "GITHUB", "FIGMA", "NOTION LABS", "DUOLINGO", "STRAVA", "PATREON* MEMBERSHIP", "TIDAL COM", "CRUNCHYROLL", "AUDIBLE",
            "BITWARDEN", "DROPBOX", "DISNEY PLUS", "HBOMAX", "STORYTEL", "KLUB KSIAZKI Z BARDZO DLUGA NAZWA PRZYKLAD", "TWITCH INTERACTIVE",
        ).withIndex()) sub(name, "2024-0${1 + i % 9}-${(2 + i).toString().padStart(2, '0')}", 990L + i * 310)
        sub("1PASSWORD", "2023-03-09", 14900, Period.YEARLY)
        shopping(5000 - rows.size, "2023-01-01")
        assertEquals(5000, rows.size)
        assertEquals(25 to 0, found(write("demo-25.csv")))
    }
}
