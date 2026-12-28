package io.github.susieethelinuxuser.drip.core

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class StatementTest {
    private val preamble = """
        mBank S.A.;
        #Klient;
        Testowa Osoba;
        #Za okres:;
        2026-01-01;2026-12-31;
        #Rodzaj rachunku;
        Konto;
        #Waluta;
        PLN;
        #Numer rachunku;
        '00 0000 0000 0000 0000 0000 1234';
        #Data kapitalizacji;2026-12-31;
        #Oprocentowanie;0;
        #Limit kredytu;0;
        #Oprocentowanie kredytu;0;
        #Podsumowanie;#Kwota;
        #Saldo początkowe;#Uznania;#Obciążenia;
        100,00;0,00;-35,00;
    """.trimIndent() + "\n"

    private fun read(csv: String) = MbankCsv.parse(csv.toByteArray()) as ParseResult.Success

    @Test fun historyAndStatement() {
        val history = read("#Data operacji;#Opis operacji;#Rachunek;#Kategoria;#Kwota;#Saldo po operacji;\n2026-12-10;Netflix;1234;;-35,00 PLN;65,00;")
        for (bookingFirst in listOf(true, false)) {
            val header = if (bookingFirst) "#Data księgowania;#Data operacji" else "#Data operacji;#Data księgowania"
            val dates = if (bookingFirst) "2026-12-11;2026-12-10" else "2026-12-10;2026-12-11"
            val csv = preamble + "$header;#Opis operacji;#Tytuł;#Nadawca/Odbiorca;#Numer konta;#Kwota;#Saldo po operacji;\n" +
                ";;Saldo początkowe;;;;;100,00;\n" +
                "$dates;ZAKUP;\"Netflix;\n  \"\"Netflix\"\"\";;' 9999 ';-35,00;65,00;\n" +
                ";;;;;;#Saldo końcowe;65,00;"
            val result = read(csv)
            assertTrue(result.unreadableRows.isEmpty())
            val tx = result.transactions.single()
            assertEquals(LocalDate.parse("2026-12-10"), tx.date)
            assertEquals(Money(-3500, "PLN"), tx.amount)
            assertEquals("1234", tx.account)
            for (stored in listOf(history, read(csv))) {
                assertTrue(Duplicates.newOnes(stored.transactions, result.transactions, Samples().merchants).isEmpty())
            }
        }
    }

    @Test fun reorderedAndAmbiguous() {
        val row = ";Shop;77,00;01.02.2026;-12,34 PLN"
        val header = "Lp;Opis transakcji;Saldo;Data transakcji;Kwota transakcji"
        assertEquals(-1234L, read("$header\n$row").transactions.single().amount.minor)
        assertTrue(MbankCsv.parse((header.replace("Saldo", "Kwota") + "\n$row").toByteArray()) is ParseResult.Failure)
        assertTrue(MbankCsv.parse(row.toByteArray()) is ParseResult.Failure)
    }

    @Test fun html() {
        val html = """<html><table><tr><td>Waluta:</td><td>PLN</td></tr></table>
            <table><tr><th>Data ksi&#281;gowania<th>Opis operacji<th>Kwota<th>Saldo po operacji
            <tr><td>10.12.2026<td><b>Shop</b><br>A &amp; B<td>-1&nbsp;234,56<td>900,00</table></html>"""
        val tx = read(html).transactions.single()
        assertEquals("Shop A & B", tx.description)
        assertEquals(Money(-123456, "PLN"), tx.amount)
    }

    @Test fun brokenOrUnusualHeaders() {
        val header = "#Data operacji;#Opis operacji;#Kwota"
        val row = "2026-01-03;Netflix;-35 PLN"
        for (text in listOf(
            ";$header\n;$row", "Lp;$header\n1;$row", "\"$header\"\n$row",
            "\"broken\n$header\n$row", "$header\r$row", "$header\n$row".replace(';', '|'),
        )) assertEquals(-3500L, read(text).transactions.single().amount.minor)
        for (text in listOf(
            "Booking date;Memo;Amount\n$row", "Data operacji Opis operacji;Kwota\n$row",
            preamble + row, "Data operacji;Opis;Saldo po operacji\n$row",
            "Data operacji;Opis;Kwota;Saldo po operacji\n2026-01-03;Netflix;900 PLN",
        )) assertTrue(text, MbankCsv.parse(text.toByteArray()) is ParseResult.Failure)
        assertEquals(ParseResult.Reason.NOT_TEXT, (MbankCsv.parse("$header\n$row".toByteArray(Charsets.UTF_16LE)) as ParseResult.Failure).reason)
    }

    @Test fun binaryFiles() {
        for ((prefix, reason) in listOf("%PDF-1.7" to ParseResult.Reason.PDF, "PK\u0003\u0004" to ParseResult.Reason.ARCHIVE)) {
            val bytes = (prefix + "Private\u0000").toByteArray()
            assertEquals(reason, (MbankCsv.parse(bytes) as ParseResult.Failure).reason)
            assertFalse(FileLayout.from(bytes).preview().contains("Private"))
        }
    }

    @Test fun layout() {
        val csv = "#Klient;Emilia Fikcyjna;\nUlica Leśna 857;12345678901234567890123456;\n" +
            "#Data księgowania;#Nowy opisany;#Kwota;#Saldo;\n" +
            "13.02.2026;SklepFantazja;-645,72 PLN;876,23;\n".repeat(75)
        val layout = FileLayout.from(csv.toByteArray(charset("windows-1250")))
        val preview = layout.preview()
        assertTrue(preview, "windows-1250" in preview && "separator ;" in preview && "lines 78" in preview)
        assertTrue(preview, "data ksiegowania" in preview && "? xx xx" in preview && "99.99.9999" in preview && "×57" in preview)
        assertFalse("Nowy" in preview)
        val chosen = layout.preview(setOf(layout.words.indexOf("Nowy")))
        assertTrue("Nowy" in chosen)
        for (secret in listOf("Emilia", "Fikcyjna", "Ulica", "Leśna", "857", "123456", "opisany", "2026", "SklepFantazja", "645", "876", "PLN")) {
            assertFalse(secret, chosen.contains(secret, ignoreCase = true))
        }
        assertEquals(preview, layout.preview())
    }

    @Test fun generatedHistory() {
        val merchants = Samples().merchants
        repeat(96) { seed ->
            val random = kotlin.random.Random(seed)
            val sep = listOf(";", "|", ",", "\t")[seed % 4]
            val nl = listOf("\n", "\r", "\r\n")[seed % 3]
            val encoding = listOf(Charsets.UTF_8, charset("windows-1250"), Charsets.UTF_16)[seed / 4 % 3]
            val multiple = random.nextBoolean()
            val columns = mutableListOf("Data księgowania", if (random.nextBoolean()) "Data operacji" else "Data transakcji",
                if (random.nextBoolean()) "Opis" else "Opis operacji", if (random.nextBoolean()) "Kwota operacji" else "Kwota")
            if (random.nextBoolean()) columns += "Saldo po operacji"
            if (multiple) columns += "Rachunek"
            val order = columns.indices.shuffled(random)
            fun row(values: List<String>) = order.joinToString(sep) { i ->
                val v = values[i]
                if (random.nextBoolean() || sep in v || '\n' in v) "\"$v\"" else v
            }
            val expected = mutableListOf<BankTransaction>()
            val csv = buildString {
                append(preamble.replace(";", sep))
                if (multiple) append("#Numer rachunku${sep}5678\n")
                appendLine(row(columns.map { "#$it" }))
                appendLine(sep.repeat(random.nextInt(4)) + "#Saldo początkowe" + sep + "999")
                repeat(15) { month ->
                    for ((account, name, cost) in listOf(Triple("1234", "Netflix", 35), Triple(if (multiple) "5678" else "1234", "Spotify", 24))) {
                        val date = LocalDate.of(2025, 10, 10).plusMonths(month.toLong())
                        expected += BankTransaction(date, "$name Online", Money(-cost * 100L, "PLN"), account)
                        val values = mutableListOf(date.plusDays(2).toString(), date.toString(), "$name\nOnline", "-$cost,00")
                        if ("Saldo po operacji" in columns) values += "734,50"
                        if (multiple) values += "  0000 $account "
                        appendLine(row(values))
                    }
                }
                appendLine(sep.repeat(random.nextInt(4)) + "Saldo końcowe" + sep + "114")
            }.replace("\n", nl)
            val parsed = MbankCsv.parse(csv.toByteArray(encoding))
            assertTrue("seed $seed $parsed", parsed is ParseResult.Success)
            parsed as ParseResult.Success
            assertEquals("seed $seed", expected, parsed.transactions)
            assertTrue("seed $seed", parsed.unreadableRows.isEmpty())
            val detected = Detector.find(parsed.transactions.mapIndexed { i, t ->
                Charge(i.toLong(), t.date, t.amount.minor, t.amount.currency, t.account, merchants.read(t.description))
            })
            assertEquals("seed $seed", setOf("netflix", "spotify"), detected.filter { it.sure }.map { it.merchant.brandId }.toSet())
        }
    }

    @Test fun independentLayouts() {
        val history = read("Tytuł transakcji;Kwota w walucie rachunku;Data księgowania;Waluta\nSpotify;-9,99;02-02-2026;EUR")
        val item = history.transactions.single()
        assertEquals(BankTransaction(LocalDate.of(2026, 2, 2), "Spotify", Money(-999, "EUR")), item)
        val html = read("""<table><tr><th>Saldo<th>Kontrahent<th>Kwota<th>Data operacji
            <tr><td>210,00<td>Spotify<td>-9,99 EUR<td>02.02.2026</table>""")
        assertEquals(history.transactions, html.transactions)
        assertTrue(Duplicates.newOnes(history.transactions, html.transactions, Samples().merchants).isEmpty())
        val unknown = listOf(item.copy(description = "Inny sklep"))
        assertTrue(Duplicates.possibleOverlap(history.transactions, unknown))
        assertFalse(Duplicates.possibleOverlap(history.transactions, listOf(item.copy(date = item.date.plusDays(1)))))
    }

    @Test fun ambiguousTables() {
        val table = "Data operacji;Opis;Kwota;Saldo po operacji;\n2026-02-01;Shop;-9 PLN;100 PLN;\n"
        assertEquals(ParseResult.Reason.MULTIPLE_TABLES, (MbankCsv.parse((table + table).toByteArray()) as ParseResult.Failure).reason)
        for (text in listOf(
            table.replace("-9 PLN;", ""), table.replace("Saldo po operacji", "Kwota operacji"),
            "#Waluta,PLN\nData operacji,Opis,Kwota\n2026-02-01,Shop,-12,34",
        )) assertTrue(text, MbankCsv.parse(text.toByteArray()) is ParseResult.Failure)
    }

    @Test fun privateWordsStayOutOfHeaderChoices() {
        val layout = FileLayout.from("#Data operacji;#Tajemnicza kolumna;#Kwota\n2026-02-01;Rachunek;Sklep\n".toByteArray())
        assertEquals(listOf("Tajemnicza", "kolumna"), layout.words)
        assertFalse(layout.preview(setOf(0)).contains("Sklep"))
    }
}
