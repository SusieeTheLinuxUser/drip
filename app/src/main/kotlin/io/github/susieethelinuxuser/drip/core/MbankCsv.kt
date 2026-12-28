package io.github.susieethelinuxuser.drip.core

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.time.DateTimeException
import java.time.LocalDate
import java.util.Currency
import java.util.Locale
import java.util.regex.Pattern

/**
 * Reads the CSV export of the Polish bank mBank.
 *
 * The layout comes from other projects' parsers and was never checked against a real export,
 * so this is tolerant about harmless variety (encodings, preamble length, separator, column
 * order, extra columns, footers) and strict about anything that could silently produce wrong
 * money: ambiguous or overflowing amounts, missing currencies and unreadable rows are
 * reported, never guessed. Amounts are parsed with integer arithmetic only.
 */
object MbankCsv : StatementParser {

    /** Never throws, whatever the bytes contain. */
    override fun parse(bytes: ByteArray): ParseResult =
        try {
            parseInternal(bytes)
        } catch (_: Exception) {
            // Last resort, so that no input can crash the app.
            ParseResult.Failure(ParseResult.Reason.NOT_TEXT)
        }

    private fun parseInternal(bytes0: ByteArray): ParseResult {
        val doc = document(bytes0)
        doc.failure?.let { return ParseResult.Failure(it) }
        var missing = false
        for (sep in doc.separators) {
            val records = doc.records(sep)
            for ((index, record) in records.withIndex()) {
                if (record.cells.size < 2) continue
                val columns = mapColumns(record)
                if (columns.ok) return readTable(records, index, columns)
                if (columns.date >= 0) missing = true
            }
        }
        return ParseResult.Failure(if (missing) ParseResult.Reason.MISSING_COLUMNS else ParseResult.Reason.NO_TABLE)
    }

    internal class Document(
        val type: String,
        val failure: ParseResult.Reason? = null,
        val text: String = "",
        val encoding: String = "-",
    ) {
        val separators = if (type == "HTML") listOf(null) else listOf(';', '\t', ',', '|')
        fun records(sep: Char?, limit: Int = Int.MAX_VALUE) =
            if (sep == null) HtmlRows.read(text, limit) else parseRecords(text, sep, limit)
    }

    internal fun document(raw: ByteArray): Document {
        val bytes = stripUtf8Bom(raw)
        val signature = String(bytes, 0, minOf(32, bytes.size), Charsets.ISO_8859_1).trimStart()
        if (signature.startsWith("%PDF")) return Document("PDF", ParseResult.Reason.PDF)
        if (listOf("PK\u0003\u0004", "PK\u0005\u0006", "PK\u0007\u0008").any(signature::startsWith)) {
            return Document("ZIP/XLSX", ParseResult.Reason.ARCHIVE)
        }
        val bom = signature.take(2)
        val wide = when (bom) {
            "\u00ff\u00fe", "\u00fe\u00ff" -> Charsets.UTF_16
            else -> null
        }
        val utf = if (wide == null) decodeStrictUtf8(bytes) else wide.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
        val decoded = utf ?: String(bytes, windows1250)
        if ('\u0000' in decoded) return Document("binary", ParseResult.Reason.NOT_TEXT)
        val text = decoded.replace("\r\n", "\n").replace('\r', '\n')
        val type = if (HtmlRows.looksLikeHtml(text)) "HTML" else "CSV/text"
        return Document(type, if (isBlankText(text)) ParseResult.Reason.EMPTY_FILE else null,
            text, wide?.name() ?: if (utf == null) "windows-1250" else "UTF-8")
    }

    // ------------------------------------------------------------- encoding

    private val utf8 = Charset.forName("UTF-8")
    private val windows1250 = Charset.forName("windows-1250")

    private fun stripUtf8Bom(b: ByteArray): ByteArray =
        if (b.size >= 3 && (b[0].toInt() and 0xFF) == 0xEF && (b[1].toInt() and 0xFF) == 0xBB && (b[2].toInt() and 0xFF) == 0xBF) {
            b.copyOfRange(3, b.size)
        } else {
            b
        }

    /** Strict UTF-8 (REPORT), or null when the bytes are not valid UTF-8. */
    private fun decodeStrictUtf8(bytes: ByteArray): String? = try {
        utf8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString()
    } catch (e: CharacterCodingException) {
        null
    }

    internal class Rec(val cells: ArrayList<String>, val startLine: Int)

    private fun csvRecord(cells: ArrayList<String>, line: Int, sep: Char): Rec {
        val wrapped = cells.singleOrNull()
        if (wrapped != null && sep in wrapped && '\n' !in wrapped) {
            val names = wrapped.split(sep, limit = 513)
            if (names.size in 3..512 && names.any { normLabel(it) in dates }) return Rec(ArrayList(names), line)
        }
        return Rec(cells, line)
    }

    /**
     * One pass over the text. Fields may be wrapped in '"' with doubled quotes inside, and may
     * contain separators and line breaks. Line endings have already been normalised.
     */
    private fun parseRecords(text: String, sep: Char, limit: Int): ArrayList<Rec> {
        val records = ArrayList<Rec>()
        var cells = ArrayList<String>()
        val sb = StringBuilder()
        var inQuotes = false
        var quotedField = false
        var line = 1
        var recordStart = 1
        var i = 0
        val n = text.length
        var count = 0
        while (i < n) {
            require(count < 600_000 && cells.size < 512 && records.size < 100_000)
            val c = text[i]
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < n && text[i + 1] == '"') {
                        sb.append('"')
                        i += 2
                    } else {
                        inQuotes = false
                        i++
                    }
                } else if (c == '\n' && (startsRow(text, i + 1, sep) || startsHeader(text, i + 1, sep))) {
                    // A quote that was never closed must not swallow the transactions after it.
                    inQuotes = false
                } else {
                    if (c == '\n') line++
                    sb.append(c)
                    i++
                }
            } else {
                when {
                    c == sep -> {
                        count++
                        cells.add(sb.toString())
                        sb.setLength(0)
                        quotedField = false
                        i++
                    }
                    c == '"' && sb.length == 0 && !quotedField -> {
                        inQuotes = true
                        quotedField = true
                        i++
                    }
                    c == '\n' -> {
                        cells.add(sb.toString())
                        sb.setLength(0)
                        records.add(csvRecord(cells, recordStart, sep))
                        if (records.size == limit) return records
                        cells = ArrayList()
                        inQuotes = false
                        quotedField = false
                        line++
                        recordStart = line
                        i++
                    }
                    else -> {
                        sb.append(c)
                        i++
                    }
                }
            }
        }
        if (sb.length > 0 || cells.isNotEmpty()) {
            cells.add(sb.toString())
            records.add(csvRecord(cells, recordStart, sep))
        }
        return records
    }

    private fun startsHeader(text: String, at: Int, sep: Char): Boolean {
        val end = text.indexOf('\n', at).let { if (it < 0) text.length else it }
        if (end - at !in 12..2048) return false
        val names = text.substring(at, end).split(sep).map { normLabel(it.trim('"')) }
        return names.any { it in dates } && names.any { it in amounts }
    }

    /** Recover a date-first row after an unterminated quoted field. */
    private fun startsRow(text: String, at: Int, sep: Char): Boolean {
        val end = at + if (at < text.length && text[at] == '"') 12 else 10
        if (end >= text.length || text[end] != sep) return false
        return parseDate(text.substring(at, end).trim('"')) != null
    }

    // ------------------------------------------------------------- columns

    private class Columns(
        val date: Int,
        val amount: Int,
        val opis: Int,
        val tytul: Int,
        val nadawca: Int,
        val rachunek: Int,
        val waluta: Int,
        val balance: Int,
    ) {
        val ok = date >= 0 && amount >= 0 && (opis >= 0 || tytul >= 0 || nadawca >= 0)
    }

    internal val dates = listOf("data operacji", "data transakcji", "data ksiegowania")
    internal val amounts = setOf("kwota", "kwota operacji", "kwota transakcji", "kwota w walucie rachunku")
    internal val descriptions = setOf("opis operacji", "opis transakcji", "opis", "rodzaj operacji", "typ operacji")
    internal val titles = setOf("tytul", "tytul operacji", "tytul transakcji", "szczegoly operacji")
    internal val parties = setOf("nadawca/odbiorca", "odbiorca/nadawca", "kontrahent", "odbiorca", "nadawca")
    private val FOOTERS = setOf("koniec zestawienia", "koniec wyciagu", "koniec listy operacji")
    internal val summaries = setOf("saldo poczatkowe", "saldo koncowe", "podsumowanie", "razem", "suma", "liczba operacji")

    private fun mapColumns(header: Rec): Columns {
        val labels = header.cells.map(::normLabel)
        val date = dates.firstOrNull { it in labels }
        return Columns(
            if (date == null) -1 else labels.indexOf(date),
            labels.indices.singleOrNull { labels[it] in amounts } ?: -1,
            labels.indexOfFirst { it in descriptions },
            labels.indexOfFirst { it in titles },
            labels.indexOfFirst { it in parties },
            labels.indexOf("rachunek"),
            labels.indexOf("waluta"),
            labels.indexOfFirst { it == "saldo po operacji" || it == "saldo" },
        )
    }

    /** Lower case, Polish letters folded to ASCII, whitespace runs collapsed, leading '#' dropped. */
    private fun normName(raw: String): String {
        val sb = StringBuilder(raw.length)
        for (ch in raw) {
            var c = ch.lowercaseChar()
            c = when (c) {
                'ą' -> 'a'
                'ć' -> 'c'
                'ę' -> 'e'
                'ł' -> 'l'
                'ń' -> 'n'
                'ó' -> 'o'
                'ś' -> 's'
                'ź' -> 'z'
                'ż' -> 'z'
                else -> c
            }
            sb.append(c)
        }
        var s = trimWs(wsRun.matcher(sb.toString()).replaceAll(" "))
        if (s.startsWith("#")) s = trimWs(s.removePrefix("#"))
        return s
    }

    internal fun normLabel(raw: String) = normName(raw).trimEnd(':', ' ')

    // ------------------------------------------------------------- preamble

    private class PreambleInfo(val currencies: Set<String>, val account: String)

    /**
     * Preamble rows `#Waluta` / `#Waluta rachunku` and `#Numer rachunku` / `#dla rachunków:`
     * carry their value in the next cell of the same row or in the first cell of the next
     * non-empty row. Several listed accounts (or none) mean no account; several currencies
     * stay ambiguous, and rows that name no currency of their own then fail the file.
     */
    private fun scanPreamble(records: List<Rec>, headerIndex: Int): PreambleInfo {
        val currencies = LinkedHashSet<String>()
        val accounts = LinkedHashSet<String>()
        for (k in 0 until headerIndex) {
            val r = records[k]
            val first = trimWs(r.cells.firstOrNull() ?: "")
            if (first.isEmpty()) continue
            val label = normLabel(first)
            val currencyLabel = label == "waluta" || label == "waluta rachunku"
            val accountLabel = label == "numer rachunku" || label == "dla rachunkow"
            if (!currencyLabel && !accountLabel) continue
            val sameRow = if (r.cells.size > 1) trimWs(r.cells[1]) else ""
            val usedSameRow = sameRow.isNotEmpty() && !sameRow.startsWith("#") &&
                ((currencyLabel && isCurrencyCode(sameRow)) || (accountLabel && digitsOf(sameRow).length >= 4))
            if (usedSameRow) {
                if (currencyLabel) currencies.add(sameRow.uppercase(Locale.ROOT)) else accounts.add(digitsOf(sameRow))
            } else {
                var j = k + 1
                var found = false
                while (j < headerIndex) {
                    val f = records[j]
                    if (isBlankRecord(f)) {
                        if (found) break
                        j++
                        continue
                    }
                    val fc = trimWs(f.cells.firstOrNull() ?: "")
                    if (fc.startsWith("#")) break
                    if (currencyLabel) {
                        if (!isCurrencyCode(fc)) break
                        currencies.add(fc.uppercase(Locale.ROOT))
                    } else {
                        if (fc.isEmpty() || fc.trimStart('\'', ' ').firstOrNull()?.isDigit() != true || digitsOf(fc).length < 4) break
                        accounts.add(digitsOf(fc))
                    }
                    found = true
                    j++
                }
            }
        }
        val account = if (accounts.size == 1) accounts.first().takeLast(4) else ""
        return PreambleInfo(currencies, account)
    }

    // ------------------------------------------------------------- table

    private fun readTable(records: List<Rec>, headerIndex: Int, columns: Columns): ParseResult {
        val preamble = scanPreamble(records, headerIndex)
        val data = records.subList(headerIndex + 1, records.size)
        val width = records[headerIndex].cells.indexOfLast { it.isNotBlank() } + 1

        // One pre-pass: split the amount text and see whether any row names its own currency.
        val parts = arrayOfNulls<AmountParts>(data.size)
        var rowStatesCurrency = false
        for (i in data.indices) {
            val r = data[i]
            // A missing delimiter can move the balance into the amount column.
            // Extra fields can also mean an unquoted decimal comma.
            if (r.cells.size < width || (width until r.cells.size).any { r.cells[it].isNotBlank() }) continue
            if (columns.balance > columns.amount && cell(r, columns.balance).isBlank()) continue
            val p = parseAmountParts(cell(r, columns.amount))
            parts[i] = p
            if (p?.suffix != null) {
                rowStatesCurrency = true
            } else if (columns.waluta >= 0 && isCurrencyCode(trimWs(cell(r, columns.waluta)))) {
                rowStatesCurrency = true
            }
        }

        val transactions = ArrayList<BankTransaction>()
        val unreadable = ArrayList<Int>()
        var rowNeedsCurrency = false

        for (i in data.indices) {
            val r = data[i]
            if (isBlankRecord(r)) continue // blank row
            val first = trimWs(r.cells.firstOrNull().orEmpty())
            val startLine = r.startLine

            val date = parseDate(cell(r, columns.date))
            if (r.cells.any {
                    val label = normLabel(it)
                    label == "saldo poczatkowe" || label == "saldo koncowe" || (date == null && label in summaries)
                }) continue
            if (date == null) {
                // A second table may have a different account, currency or order.
                if (mapColumns(r).ok) return ParseResult.Failure(ParseResult.Reason.MULTIPLE_TABLES)
                if (first.startsWith("#") || r.cells.all { it.isBlank() || normLabel(it) in FOOTERS }) continue
                unreadable.add(startLine)
                continue
            }
            val p = parts[i]
            if (p == null) {
                unreadable.add(startLine)
                continue
            }
            if (p.whole == 0L && p.fracValue == 0L) continue // zero amounts are skipped silently

            var currency = p.suffix
            if (columns.waluta >= 0) {
                val stated = trimWs(cell(r, columns.waluta))
                val valid = isCurrencyCode(stated)
                // Two different currencies, or one that makes no sense: do not pick one.
                if (if (currency == null) stated.isNotEmpty() && !valid else valid && !stated.equals(currency, ignoreCase = true)) {
                    unreadable.add(startLine)
                    continue
                }
                if (valid) currency = stated.uppercase(Locale.ROOT)
            }
            if (currency == null && preamble.currencies.size == 1) currency = preamble.currencies.first()
            if (currency == null) {
                rowNeedsCurrency = true
                unreadable.add(startLine)
                continue
            }
            val minor = finalizeAmount(p, currency)
            if (minor == null) {
                unreadable.add(startLine)
                continue
            }
            val description = buildDescription(r, columns)
            if (description.isEmpty()) {
                unreadable.add(startLine)
                continue
            }

            var account = ""
            if (columns.rachunek >= 0) account = last4Digits(cell(r, columns.rachunek))
            if (account.isEmpty()) account = preamble.account
            transactions.add(BankTransaction(date, description, Money(minor, currency), account))
        }

        // Rows that need a currency but no currency is stated anywhere: never assume PLN.
        if (rowNeedsCurrency && !rowStatesCurrency) return ParseResult.Failure(ParseResult.Reason.NO_CURRENCY)
        if (transactions.isEmpty()) return ParseResult.Failure(ParseResult.Reason.NO_TRANSACTIONS)
        return ParseResult.Success(transactions, unreadable)
    }

    // ------------------------------------------------------------- amounts

    private class AmountParts(
        val negative: Boolean,
        val whole: Long,
        val fracValue: Long,
        val fracDigits: Int,
        val suffix: String?,
    )

    /**
     * Splits an amount cell into sign, digits and an optional currency suffix. Accepts
     * `-1 234,56`, `1234.56`, `-23,99 PLN`, `+5,00`, space / NBSP / narrow NBSP thousands,
     * Unicode minus, `1.234,56` and `1,234.56` (last mark wins), `5,5`, `50`. A single '.' or
     * ',' followed by exactly three digits is ambiguous, 3+ decimals, trailing junk and suffixes
     * that are not three letters are rejected: the row becomes unreadable, never silently wrong.
     */
    private fun parseAmountParts(rawCell: String): AmountParts? {
        val s = trimWs(rawCell)
        if (s.isEmpty()) return null
        var i = 0
        var negative = false
        when (s[0]) {
            '+' -> i = 1
            '-' -> {
                negative = true
                i = 1
            }
            '\u2212' -> {
                negative = true
                i = 1
            }
        }
        while (i < s.length && isWs(s[i])) i++
        val numStart = i
        while (i < s.length) {
            val c = s[i]
            if (c in '0'..'9' || c == '.' || c == ',' || isWs(c)) i++ else break
        }
        val numEnd = i
        var suffix: String? = null
        var k = numEnd
        while (k < s.length && isWs(s[k])) k++
        if (k < s.length) {
            var e = k
            while (e < s.length && isAsciiLetter(s[e])) e++
            if (e != s.length) return null
            val code = s.substring(k, e)
            if (code.length != 3) return null
            suffix = code.uppercase(Locale.ROOT)
        }

        // Spaces group thousands. After the decimal mark they mean that something is wrong.
        val number = trimWs(s.substring(numStart, numEnd))
        val mark = number.indexOfLast { it == '.' || it == ',' }
        if (mark >= 0 && number.substring(mark).any(::isWs)) return null

        val sb = StringBuilder(numEnd - numStart)
        var anyDigit = false
        for (j in numStart until numEnd) {
            val c = s[j]
            if (isWs(c)) continue
            sb.append(c)
            if (c in '0'..'9') anyDigit = true
        }
        if (!anyDigit) return null
        val body = sb.toString()

        val lastDot = body.lastIndexOf('.')
        val lastComma = body.lastIndexOf(',')
        val intDigits: String
        val frac: String
        if (lastDot < 0 && lastComma < 0) {
            intDigits = body
            frac = ""
        } else if (lastDot >= 0 && lastComma >= 0) {
            // Both marks: the last one is the decimal mark, the others thousands separators.
            val cut = maxOf(lastDot, lastComma)
            frac = body.substring(cut + 1)
            if (frac.length > 2) return null
            intDigits = bareDigits(body.substring(0, cut)) ?: return null
        } else {
            val sepIdx = if (lastDot >= 0) lastDot else lastComma
            val sepChar = body[sepIdx]
            var count = 0
            for (c in body) if (c == sepChar) count++
            if (count >= 2) {
                intDigits = bareDigits(body) ?: return null
                frac = ""
            } else {
                frac = body.substring(sepIdx + 1)
                if (frac.length >= 3) return null // ambiguous "1.234" / "1,234", or 3+ decimals
                intDigits = body.substring(0, sepIdx)
            }
        }

        var whole = 0L
        for (c in intDigits) {
            if (c !in '0'..'9') return null
            val d = (c - '0').toLong()
            if (whole > (Long.MAX_VALUE - d) / 10) return null
            whole = whole * 10 + d
        }
        var fracValue = 0L
        for (c in frac) fracValue = fracValue * 10 + (c - '0').toLong()
        return AmountParts(negative, whole, fracValue, frac.length, suffix)
    }

    private val groupSplit = Pattern.compile("[.,]")

    /** "1.234.567" -> "1234567"; rejects broken grouping such as "1234.56.78". */
    private fun bareDigits(s: String): String? {
        if (s.isEmpty()) return ""
        val groups = groupSplit.split(s, -1)
        val sb = StringBuilder(s.length)
        for (gi in groups.indices) {
            val g = groups[gi]
            if (gi == 0) {
                if (g.isEmpty() || g.length > 3) return null
            } else if (g.length != 3) return null
            sb.append(g)
        }
        return sb.toString()
    }

    /** Whole minor units; integer arithmetic only, overflow rejects the row. */
    private fun finalizeAmount(p: AmountParts, currency: String): Long? {
        val scale = currencyScale(currency)
        if (p.fracValue != 0L && p.fracDigits > scale) return null // decimals on a 0-decimal currency
        var minor = p.whole
        var s = scale
        while (s > 0) {
            if (minor > (Long.MAX_VALUE - 9) / 10) return null
            minor *= 10
            s--
        }
        var frac = p.fracValue
        var fs = scale - p.fracDigits
        while (fs > 0) {
            frac *= 10
            fs--
        }
        if (minor > Long.MAX_VALUE - frac) return null
        val total = minor + frac
        return if (p.negative) -total else total
    }

    private val zeroMinorCodes = setOf("JPY", "KRW", "ISK", "CLP", "VND")

    /** 2 decimals by default; what java.util.Currency says wins, the list above is the fallback. */
    private fun currencyScale(code: String): Int {
        val digits = try {
            Currency.getInstance(code).defaultFractionDigits
        } catch (e: IllegalArgumentException) {
            -1
        }
        if (digits >= 0) return digits
        return if (code in zeroMinorCodes) 0 else 2
    }

    // ------------------------------------------------------------- dates

    /** `yyyy-MM-dd`, `dd.MM.yyyy`, `dd-MM-yyyy`, strictly valid calendar dates. */
    private fun parseDate(raw: String): LocalDate? {
        val s = trimWs(raw)
        if (s.length != 10) return null
        return try {
            when {
                s[4] == '-' && s[7] == '-' && digitsAt(s, 0, 4) && digitsAt(s, 5, 7) && digitsAt(s, 8, 10) ->
                    LocalDate.of(numberAt(s, 0, 4), numberAt(s, 5, 7), numberAt(s, 8, 10))
                s[2] == '.' && s[5] == '.' && digitsAt(s, 0, 2) && digitsAt(s, 3, 5) && digitsAt(s, 6, 10) ->
                    LocalDate.of(numberAt(s, 6, 10), numberAt(s, 3, 5), numberAt(s, 0, 2))
                s[2] == '-' && s[5] == '-' && digitsAt(s, 0, 2) && digitsAt(s, 3, 5) && digitsAt(s, 6, 10) ->
                    LocalDate.of(numberAt(s, 6, 10), numberAt(s, 3, 5), numberAt(s, 0, 2))
                else -> null
            }
        } catch (e: DateTimeException) {
            null
        }
    }

    private fun digitsAt(s: String, from: Int, until: Int): Boolean {
        for (i in from until until) if (s[i] !in '0'..'9') return false
        return true
    }

    private fun numberAt(s: String, from: Int, until: Int): Int {
        var v = 0
        for (i in from until until) v = v * 10 + (s[i] - '0')
        return v
    }

    // ------------------------------------------------------------- description

    /** Joins Opis operacji, Tytuł and Nadawca/Odbiorca with single spaces; never the account or category. */
    private val wsRun = Pattern.compile("[ \\t\\r\\n\\u000B\\u000C\\u00A0\\u202F\\uFEFF]+")

    private fun buildDescription(r: Rec, columns: Columns): String {
        val parts = ArrayList<String>(3)
        for (idx in intArrayOf(columns.opis, columns.tytul, columns.nadawca)) {
            if (idx < 0) continue
            val cleaned = trimWs(wsRun.matcher(cell(r, idx)).replaceAll(" "))
            if (cleaned.isEmpty()) continue
            var onlyQuoteMarks = true
            for (c in cleaned) {
                if (c != '"' && c != '\'') {
                    onlyQuoteMarks = false
                    break
                }
            }
            if (onlyQuoteMarks) continue // cells like '' or "
            parts.add(cleaned)
        }
        return parts.joinToString(" ")
    }

    // ------------------------------------------------------------- small helpers

    private fun cell(r: Rec, idx: Int): String = if (idx >= 0 && idx < r.cells.size) r.cells[idx] else ""

    private fun isWs(c: Char) =
        c == ' ' || c == '\t' || c == '\r' || c == '\n' || c == '\u000B' || c == '\u000C' ||
            c == '\u00A0' || c == '\u202F' || c == '\uFEFF'

    private fun trimWs(s: String): String {
        var a = 0
        var b = s.length
        while (a < b && isWs(s[a])) a++
        while (b > a && isWs(s[b - 1])) b--
        return if (a == 0 && b == s.length) s else s.substring(a, b)
    }

    private fun isBlankText(s: String): Boolean {
        for (c in s) if (!isWs(c)) return false
        return true
    }

    private fun isBlankRecord(r: Rec): Boolean {
        for (c in r.cells) if (!isBlankText(c)) return false
        return true
    }

    private fun digitsOf(raw: String): String {
        val sb = StringBuilder(raw.length)
        for (c in raw) if (c in '0'..'9') sb.append(c)
        return sb.toString()
    }

    /** Last four digit characters, e.g. "eKonto 1111 ... 1234" -> "1234". */
    private fun last4Digits(raw: String): String {
        val sb = StringBuilder(4)
        var i = raw.length - 1
        while (i >= 0) {
            val c = raw[i]
            if (c in '0'..'9') {
                sb.append(c)
                if (sb.length == 4) break
            }
            i--
        }
        return if (sb.length == 4) sb.reverse().toString() else ""
    }

    private fun isAsciiLetter(c: Char) = c in 'A'..'Z' || c in 'a'..'z'

    private fun isCurrencyCode(s: String): Boolean {
        if (s.length != 3) return false
        for (c in s) if (!isAsciiLetter(c)) return false
        return true
    }
}
