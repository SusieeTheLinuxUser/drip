package io.github.susieethelinuxuser.drip.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import kotlin.random.Random

/**
 * All statements, names, accounts and amounts here are obviously made up
 * (JAN PRZYKLADOWY, eKonto 1111 ... 1234, 11 1111 2222 3333 4444 5555 1234).
 */
class MbankCsvTest {

    private fun parse(text: String): ParseResult = MbankCsv.parse(text.toByteArray(Charsets.UTF_8))

    private fun success(text: String): ParseResult.Success {
        val r = parse(text)
        assertTrue("expected Success, got $r", r is ParseResult.Success)
        return r as ParseResult.Success
    }

    private fun successBytes(bytes: ByteArray): ParseResult.Success {
        val r = MbankCsv.parse(bytes)
        assertTrue("expected Success, got $r", r is ParseResult.Success)
        return r as ParseResult.Success
    }

    private fun failure(text: String): ParseResult.Failure {
        val r = parse(text)
        assertTrue("expected Failure, got $r", r is ParseResult.Failure)
        return r as ParseResult.Failure
    }

    private fun failureBytes(bytes: ByteArray): ParseResult.Failure {
        val r = MbankCsv.parse(bytes)
        assertTrue("expected Failure, got $r", r is ParseResult.Failure)
        return r as ParseResult.Failure
    }

    // ------------------------------------------------------------- variants

    @Test
    fun `variant A parses suffix amounts and the rachunek column`() {
        val csv = "mBank S.A. testowy wyciag\n" +
            "#Waluta;PLN;\n" +
            "#Data operacji;#Opis operacji;#Rachunek;#Kategoria;#Kwota;\n" +
            "2026-01-02;\"SPOTIFY P12AB34 STOCKHOLM  ZAKUP PRZY UZYCIU KARTY\";\"eKonto 1111 ... 1234\";\"Muzyka\";-23,99 PLN;;\n" +
            "2026-02-02;\"SPOTIFY P12AB34 STOCKHOLM  ZAKUP PRZY UZYCIU KARTY\";\"eKonto 1111 ... 1234\";\"Muzyka\";-23,99 PLN;;\n"
        val r = success(csv)
        assertEquals(2, r.transactions.size)
        assertEquals(
            BankTransaction(
                LocalDate.of(2026, 1, 2),
                "SPOTIFY P12AB34 STOCKHOLM ZAKUP PRZY UZYCIU KARTY",
                Money(-2399, "PLN"),
                "1234",
            ),
            r.transactions[0],
        )
        assertEquals(LocalDate.of(2026, 2, 2), r.transactions[1].date)
        assertTrue(r.unreadableRows.isEmpty())
    }

    @Test
    fun `variant B parses preamble currency and account`() {
        val csv = "#Dla rachunków:\n" +
            "11 1111 2222 3333 4444 5555 1234\n" +
            "#Waluta;PLN;\n" +
            "#Data operacji;#Data księgowania;#Opis operacji;#Tytuł;#Nadawca/Odbiorca;#Numer konta;#Kwota;#Saldo po operacji;\n" +
            "2026-01-02;2026-01-03;ZAKUP PRZY UŻYCIU KARTY;\"SPOTIFY P12AB34 /STOCKHOLM  DATA TRANSAKCJI: 2026-01-02\";\"  \";'';-23,99;1 976,01;\n"
        val r = success(csv)
        assertEquals(1, r.transactions.size)
        assertEquals(
            BankTransaction(
                LocalDate.of(2026, 1, 2),
                "ZAKUP PRZY UŻYCIU KARTY SPOTIFY P12AB34 /STOCKHOLM DATA TRANSAKCJI: 2026-01-02",
                Money(-2399, "PLN"),
                "1234",
            ),
            r.transactions[0],
        )
        assertTrue(r.unreadableRows.isEmpty())
    }

    @Test
    fun `variant C parses the waluta column without saldo`() {
        val csv = "Dane testowe\n" +
            "#Data operacji;#Data księgowania;#Opis operacji;#Tytuł;#Nadawca/Odbiorca;#Kwota;#Waluta;\n" +
            "2026-01-05;2026-01-05;PRZELEW ZALICZKA;\"Abonament testowy\";\"JAN PRZYKLADOWY\";-29,99;EUR;\n"
        val r = success(csv)
        assertEquals(1, r.transactions.size)
        assertEquals(
            BankTransaction(
                LocalDate.of(2026, 1, 5),
                "PRZELEW ZALICZKA Abonament testowy JAN PRZYKLADOWY",
                Money(-2999, "EUR"),
                "",
            ),
            r.transactions[0],
        )
    }

    @Test
    fun `reordered columns map by header name`() {
        val csv = "#Data operacji;#Kwota;#Opis operacji;#Data księgowania;#Numer konta;#Tytuł;\n" +
            "2026-01-02;-12,34 PLN;OPIS GLOWNY;2026-01-03;99 9999 ... 8888;TYTUL DODATKOWY;\n"
        val r = success(csv)
        assertEquals(1, r.transactions.size)
        assertEquals("OPIS GLOWNY TYTUL DODATKOWY", r.transactions[0].description)
        assertEquals(Money(-1234, "PLN"), r.transactions[0].amount)
        // Numer konta is the other party's account and must never be used.
        assertEquals("", r.transactions[0].account)
    }

    @Test
    fun `header without hash and in lower case is accepted`() {
        val csv = "data operacji;opis operacji;kwota\n2026-01-02;OPIS BEZ HASH;-1,00 PLN\n"
        val r = success(csv)
        assertEquals(1, r.transactions.size)
        assertEquals(Money(-100, "PLN"), r.transactions[0].amount)
    }

    @Test
    fun `comma and tab separators are detected`() {
        val commaCsv = "#Data operacji,#Opis operacji,#Kwota,\n2026-01-02,OPIS,\"-1,00 PLN\",\n"
        assertEquals(1, success(commaCsv).transactions.size)
        val tabCsv = "#Data operacji\t#Opis operacji\t#Kwota\n2026-01-02\tOPIS\t-1,00 PLN\n"
        assertEquals(1, success(tabCsv).transactions.size)
    }

    // ------------------------------------------------------------- encodings

    @Test
    fun `utf-8 with polish letters`() {
        val csv = "#Data operacji;#Opis operacji;#Kwota;\n" +
            "2026-01-02;PŁATNOŚĆ za ą ć ę ł ń ó ś ź ż Ą Ć Ę Ł Ń Ó Ś Ź Ż;-5,55 PLN;\n"
        val r = success(csv)
        assertEquals("PŁATNOŚĆ za ą ć ę ł ń ó ś ź ż Ą Ć Ę Ł Ń Ó Ś Ź Ż", r.transactions[0].description)
        assertEquals(Money(-555, "PLN"), r.transactions[0].amount)
    }

    @Test
    fun `utf-8 bom is stripped`() {
        // The currency comes from the first preamble row, so this only works when the BOM is gone.
        val body = "#Waluta;PLN;\n#Data operacji;#Opis operacji;#Kwota;\n2026-01-02;TEST BOM;-1,00;\n"
        val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + body.toByteArray(Charsets.UTF_8)
        val r = successBytes(bytes)
        assertEquals(Money(-100, "PLN"), r.transactions[0].amount)
    }

    @Test
    fun `windows-1250 fallback keeps polish letters`() {
        val csv = "#Data operacji;#Opis operacji;#Kwota;\n" +
            "2026-03-04;PŁATNOŚĆ za ą ć ę ł ń ó ś ź ż;-6,66 PLN;\n"
        val bytes = csv.toByteArray(charset("windows-1250"))
        val r = successBytes(bytes)
        assertEquals("PŁATNOŚĆ za ą ć ę ł ń ó ś ź ż", r.transactions[0].description)
        assertEquals(Money(-666, "PLN"), r.transactions[0].amount)
    }

    @Test
    fun `preambles of different lengths are tolerated`() {
        val header = "#Data operacji;#Opis operacji;#Kwota;\n"
        val row = "2026-01-02;USLUGA TESTOWA;-1,00 PLN;\n"
        for (preamble in listOf("", "mBank S.A.\n", "a\nb\nc\n")) {
            val r = success(preamble + header + row)
            assertEquals(1, r.transactions.size)
            assertEquals(Money(-100, "PLN"), r.transactions[0].amount)
        }
    }

    @Test
    fun `crlf line endings are accepted`() {
        val csv = "#Data operacji;#Opis operacji;#Kwota;\r\n2026-01-02;OPIS CRLF;-1,00 PLN;\r\n"
        val r = success(csv)
        assertEquals(1, r.transactions.size)
        assertEquals("OPIS CRLF", r.transactions[0].description)
    }

    // ------------------------------------------------------------- CSV fields

    @Test
    fun `quoted fields with separators doubled quotes and line breaks`() {
        val csv = "#Data operacji;#Opis operacji;#Kwota;\n" +
            "2026-01-02;\"SKLEP \"\"TEST\"\"; SPRAWA ZAGRANICZNA\";-10,00 PLN;\n" +
            "2026-01-03;\"OPIS WIELOLINIOWY\nDRUGA LINIA\";-20,00 PLN;\n" +
            "2026-01-04;OSTATNI BEZ CUDZYSLOWOW;-30,00 PLN;\n"
        val r = success(csv)
        assertEquals(3, r.transactions.size)
        assertEquals("SKLEP \"TEST\"; SPRAWA ZAGRANICZNA", r.transactions[0].description)
        assertEquals("OPIS WIELOLINIOWY DRUGA LINIA", r.transactions[1].description)
        assertEquals("OSTATNI BEZ CUDZYSLOWOW", r.transactions[2].description)
        assertTrue(r.unreadableRows.isEmpty())
    }

    @Test
    fun `unreadable row after a multi-line record gets the right line number`() {
        val csv = "#Data operacji;#Opis operacji;#Kwota;\n" +
            "2026-01-02;\"OPIS WIELOLINIOWY\nDRUGA LINIA\";-1,00 PLN;\n" +
            "2026-99-99;ZLA DATA;-2,00 PLN;\n"
        val r = success(csv)
        assertEquals(1, r.transactions.size)
        assertEquals("OPIS WIELOLINIOWY DRUGA LINIA", r.transactions[0].description)
        assertEquals(listOf(4), r.unreadableRows)
    }

    // ------------------------------------------------------------- amounts

    @Test
    fun `every amount form parses and zero rows are skipped silently`() {
        val csv = "#Waluta;PLN;\n" +
            "#Data operacji;#Opis operacji;#Kwota;\n" +
            "2026-01-02;A;-1 234,56;\n" +
            "2026-01-03;B;1234.56;\n" +
            "2026-01-04;C;-23,99 PLN;\n" +
            "2026-01-05;D;+5,00;\n" +
            "2026-01-06;E;1\u00A0234,56;\n" +
            "2026-01-07;F;1\u202F234,56;\n" +
            "2026-01-08;G;\u22125,00;\n" +
            "2026-01-09;H;1.234,56;\n" +
            "2026-01-10;I;1,234.56;\n" +
            "2026-01-11;J;50;\n" +
            "2026-01-12;K;5,5;\n" +
            "2026-01-13;L;1 200 JPY;\n" +
            "2026-01-14;M;0,00;\n"
        val r = success(csv)
        assertEquals(
            listOf(
                Money(-123456, "PLN"),
                Money(123456, "PLN"),
                Money(-2399, "PLN"),
                Money(500, "PLN"),
                Money(123456, "PLN"),
                Money(123456, "PLN"),
                Money(-500, "PLN"),
                Money(123456, "PLN"),
                Money(123456, "PLN"),
                Money(5000, "PLN"),
                Money(550, "PLN"),
                Money(1200, "JPY"),
            ),
            r.transactions.map { it.amount },
        )
        assertTrue(r.unreadableRows.isEmpty())
    }

    @Test
    fun `ambiguous and overflowing amounts are unreadable rows`() {
        val csv = "#Waluta;PLN;\n" +
            "#Data operacji;#Opis operacji;#Kwota;\n" +
            "2026-01-02;A;1.234;\n" +
            "2026-01-03;B;1,234;\n" +
            "2026-01-04;C;5,555;\n" +
            "2026-01-05;D;1,2345;\n" +
            "2026-01-06;E;99999999999999999999,99;\n" +
            "2026-01-07;F;-1,00 PLN;\n"
        val r = success(csv)
        assertEquals(1, r.transactions.size)
        assertEquals(Money(-100, "PLN"), r.transactions[0].amount)
        assertEquals(listOf(3, 4, 5, 6, 7), r.unreadableRows)
    }

    @Test
    fun `mixed currencies in variant A`() {
        val csv = "#Data operacji;#Opis operacji;#Rachunek;#Kategoria;#Kwota;\n" +
            "2026-01-02;\"USLUGA TESTOWA PL\";\"eKonto 1111 ... 1234\";\"Inne\";-23,99 PLN;;\n" +
            "2026-01-02;\"USLUGA TESTOWA EUR\";\"eKonto 1111 ... 1234\";\"Inne\";-9,99 EUR;;\n" +
            "2026-01-02;\"USLUGA TESTOWA JPY\";\"eKonto 1111 ... 1234\";\"Inne\";-1 200 JPY;;\n" +
            "2026-01-02;\"USLUGA TESTOWA HUF\";\"eKonto 1111 ... 1234\";\"Inne\";-2 500 HUF;;\n"
        val r = success(csv)
        assertEquals(
            listOf(
                Money(-2399, "PLN"),
                Money(-999, "EUR"),
                Money(-1200, "JPY"),
                Money(-250000, "HUF"),
            ),
            r.transactions.map { it.amount },
        )
        assertEquals(listOf("1234", "1234", "1234", "1234"), r.transactions.map { it.account })
    }

    // ------------------------------------------------------------- dates

    @Test
    fun `all three date formats parse`() {
        val csv = "#Data operacji;#Opis operacji;#Kwota;\n" +
            "2026-01-02;A;-1,00 PLN;\n" +
            "02.01.2026;B;-1,00 PLN;\n" +
            "02-01-2026;C;-1,00 PLN;\n"
        val r = success(csv)
        assertEquals(
            listOf(LocalDate.of(2026, 1, 2), LocalDate.of(2026, 1, 2), LocalDate.of(2026, 1, 2)),
            r.transactions.map { it.date },
        )
    }

    @Test
    fun `bad dates are unreadable rows with their line numbers`() {
        val csv = "#Data operacji;#Opis operacji;#Kwota;\n" +
            "2026-01-02;OK1;-1,00 PLN;\n" +
            "2026-02-30;ZLY DZIEN;-2,00 PLN;\n" +
            "2026-01-04;OK2;-3,00 PLN;\n" +
            "31.02.2026;ZLY DZIEN;-4,00 PLN;\n" +
            "2026-13-01;ZLY MIESIAC;-5,00 PLN;\n"
        val r = success(csv)
        assertEquals(2, r.transactions.size)
        assertEquals(listOf(3, 5, 6), r.unreadableRows)
    }

    // ------------------------------------------------------------- descriptions and rows

    @Test
    fun `blank or quote-only description makes the row unreadable`() {
        val csv = "#Data operacji;#Opis operacji;#Kwota;\n" +
            "2026-01-02;;-1,00 PLN;\n" +
            "2026-01-03;'';-2,00 PLN;\n" +
            "2026-01-04;\"\"\"\";-3,00 PLN;\n" +
            "2026-01-05;OK;-4,00 PLN;\n"
        val r = success(csv)
        assertEquals(1, r.transactions.size)
        assertEquals("OK", r.transactions[0].description)
        assertEquals(listOf(2, 3, 4), r.unreadableRows)
    }

    @Test
    fun `footer and section rows are skipped`() {
        val csv = "#Data operacji;#Data księgowania;#Opis operacji;#Tytuł;#Nadawca/Odbiorca;#Numer konta;#Kwota;#Saldo po operacji;\n" +
            "2026-01-02;2026-01-02;ZAKUP TESTOWY;\"tytul\";\"odbiorca\";'';-1,00 PLN;1 000,00;\n" +
            "\n" +
            ";;;;;;#Saldo końcowe;1 976,01;\n" +
            "#Liczba operacji: 1\n"
        val r = success(csv)
        assertEquals(1, r.transactions.size)
        assertTrue(r.unreadableRows.isEmpty())
    }

    // ------------------------------------------------------------- accounts

    @Test
    fun `account from numer rachunku label row`() {
        val csv = "#Numer rachunku;11 1111 1111 1111 1111 1111 1234;\n" +
            "#Data operacji;#Opis operacji;#Kwota;\n" +
            "2026-01-02;OPIS;-1,00 PLN;\n"
        val r = success(csv)
        assertEquals("1234", r.transactions[0].account)
    }

    @Test
    fun `several accounts in the preamble mean no account`() {
        val csv = "#Dla rachunków:\n" +
            "11 1111 1111 1111 1111 1111 1234\n" +
            "22 2222 2222 2222 2222 2222 5678\n" +
            "#Waluta;PLN;\n" +
            "#Data operacji;#Opis operacji;#Kwota;\n" +
            "2026-01-02;OPIS;-1,00;\n"
        val r = success(csv)
        assertEquals("", r.transactions[0].account)
    }

    // ------------------------------------------------------------- currencies

    @Test
    fun `multi currency preamble without row currency fails`() {
        val csv = "#Waluta;#Wpływy;#Wydatki;\n" +
            "PLN;1 234,56;2 345,67;\n" +
            "EUR;12,34;56,78;\n" +
            "#Data operacji;#Opis operacji;#Kwota;\n" +
            "2026-01-02;USLUGA TESTOWA;-12,34;\n"
        assertEquals(ParseResult.Reason.NO_CURRENCY, failure(csv).reason)
    }

    @Test
    fun `missing currency fails`() {
        val csv = "#Data operacji;#Opis operacji;#Kwota;\n2026-01-02;USLUGA BEZ WALUTY;-12,34;\n"
        assertEquals(ParseResult.Reason.NO_CURRENCY, failure(csv).reason)
    }

    // ------------------------------------------------------------- failures

    @Test
    fun `every failure reason is returned`() {
        assertEquals(ParseResult.Reason.EMPTY_FILE, failureBytes(ByteArray(0)).reason)
        assertEquals(ParseResult.Reason.EMPTY_FILE, failure("   \n \t \n").reason)
        assertEquals(ParseResult.Reason.NOT_TEXT, failureBytes(byteArrayOf(0, 1, 2, 3)).reason)
        assertEquals(ParseResult.Reason.NO_TABLE, failure("mBank S.A.\nDane historyczne za okres\n").reason)
        assertEquals(ParseResult.Reason.MISSING_COLUMNS, failure("#Data operacji;#Opis operacji;\n2026-01-02;OPIS;\n").reason)
        assertEquals(ParseResult.Reason.MISSING_COLUMNS, failure("#Data operacji;#Kwota;\n2026-01-02;-1,00 PLN;\n").reason)
        assertEquals(ParseResult.Reason.NO_CURRENCY, failure("#Data operacji;#Opis operacji;#Kwota;\n2026-01-02;OPIS;-1,00;\n").reason)
        assertEquals(ParseResult.Reason.NO_TRANSACTIONS, failure("#Data operacji;#Opis operacji;#Kwota;\n").reason)
        assertEquals(ParseResult.Reason.NO_TRANSACTIONS, failure("#Data operacji;#Opis operacji;#Kwota;\n2026-01-02;OPIS;0,00 PLN;\n").reason)
    }

    @Test
    fun `conflicting or odd currencies and broken amounts are not guessed`() {
        val r = success(
            "#Waluta;PLN;\n#Data operacji;#Opis operacji;#Kwota;#Waluta;\n" +
                "2026-01-02;ZGODNE;-12,34 EUR;EUR;\n2026-01-02;SPRZECZNE;-12,34 EUR;PLN;\n2026-01-02;DZIWNE;-12,34;EURO;\n2026-01-02;PUSTE;-12,34;;\n" +
                "2026-01-02;ODSTEP;-12,3 4;PLN;\n2026-01-02;KROPKA;-1.234.567.;PLN;\n2026-01-02;TYSIACE;-1 234,56;PLN;\n",
        )
        assertEquals(listOf(Money(-1234, "EUR"), Money(-1234, "PLN"), Money(-123456, "PLN")), r.transactions.map { it.amount })
        assertEquals(listOf(4, 5, 7, 8), r.unreadableRows)
    }

    @Test fun brokenSpaceGroupsAreNotJoinedIntoLargerAmounts() {
        val result = success(
            "Data operacji;Opis;Kwota\n" +
                "2025-01-02;Shop;-19 99 PLN\n" +
                "2025-01-03;Music;-1\u00a023,45 PLN\n" +
                "2025-01-04;Club;-1\u202f234 567,89 PLN\n",
        )
        assertEquals(listOf(2, 3), result.unreadableRows)
        assertEquals(Money(-123456789, "PLN"), result.transactions.single().amount)
    }

    @Test fun unclearCurrencyCannotOverrideOrHideBehindASuffix() {
        val result = success(
            "Data operacji;Opis;Kwota;Waluta\n" +
                "2025-01-02;Shop;-15 EUR;zł\n" +
                "2025-01-03;Music;-12,34;XXX\n" +
                "2025-01-04;Gym;-19,99 PLM;\n" +
                "2025-01-05;Club;-12,34 eur;EUR\n",
        )
        assertEquals(listOf(2, 3, 4), result.unreadableRows)
        assertEquals(Money(-1234, "EUR"), result.transactions.single().amount)
    }

    // ------------------------------------------------------------- robustness

    @Test
    fun `random byte arrays never throw`() {
        val rng = Random(20261227L)
        val alphabet = " ;,\n\r\"'#0123456789-.+abcDataOperacjiKwta".toCharArray()
        repeat(1000) {
            val size = rng.nextInt(300)
            val bytes = ByteArray(size)
            for (i in bytes.indices) {
                bytes[i] = if (rng.nextBoolean()) {
                    rng.nextInt(256).toByte()
                } else {
                    alphabet[rng.nextInt(alphabet.size)].code.toByte()
                }
            }
            MbankCsv.parse(bytes) // must never throw
        }
    }

    @Test
    fun `truncated file parses the good rows and marks the cut row`() {
        val csv = "#Data operacji;#Opis operacji;#Kwota;\n" +
            "2026-01-02;PIERWSZY;-1,00 PLN;\n" +
            "2026-01-03;DRUGI OPIS KTORY ZOSTANIE PRZERWANY W POLOWIE;-2,00 PLN;\n"
        val bytes = csv.toByteArray(Charsets.UTF_8)
        val cut = bytes.copyOf(bytes.size - 30)
        val result = MbankCsv.parse(cut)
        assertTrue(result is ParseResult.Success)
        val r = result as ParseResult.Success
        assertEquals(1, r.transactions.size)
        assertEquals("PIERWSZY", r.transactions[0].description)
        assertEquals(listOf(3), r.unreadableRows)
    }

    @Test
    fun `five thousand rows parse in one pass`() {
        val sb = StringBuilder("#Data operacji;#Opis operacji;#Kwota;\n")
        repeat(5000) { i -> sb.append("2026-01-02;USLUGA TESTOWA NUMER ").append(i).append(";-1,00 PLN;\n") }
        val r = success(sb.toString())
        assertEquals(5000, r.transactions.size)
        assertTrue(r.unreadableRows.isEmpty())
    }

    @Test
    fun `a quote that is never closed loses one row, not the rest of the file`() {
        val csv = "#Waluta;PLN;\n#Data operacji;#Opis operacji;#Kwota;\n" +
            "2026-01-02;\"PIZZERIA PRZYKLAD;-10,00;\n2026-01-03;KIOSK;-5,00;\n2026-01-04;\"KINO\";-30,00;\n"
        val r = success(csv)
        assertEquals(listOf(-500L, -3000L), r.transactions.map { it.amount.minor })
        assertEquals(listOf(3), r.unreadableRows)
    }
}
