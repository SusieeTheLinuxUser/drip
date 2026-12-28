package io.github.susieethelinuxuser.drip.core

/** No source file, raw rows or filename are retained. Only individual opt-in words survive. */
class FileLayout private constructor(
    private val info: String,
    private val rows: List<List<Cell>>,
    val words: List<String>,
) {
    private class Cell(val masked: String, val choices: List<Int> = emptyList())

    fun preview(reveal: Set<Int> = emptySet()): String = buildString {
        append(info)
        var previous = ""
        var repeats = 0
        fun flush() {
            if (repeats > 0) append(" ×").append(repeats + 1)
            repeats = 0
        }
        for (row in rows) {
            val line = "(${row.size}) " + row.joinToString(" | ") { cell ->
                val shown = cell.choices.filter { it in reveal }
                if (shown.isEmpty()) cell.masked else cell.masked + " [" + shown.joinToString(" ") { words[it] } + "]"
            }
            if (line == previous) repeats++ else {
                flush()
                append('\n').append(line)
                previous = line
            }
        }
        flush()
    }

    companion object {
        private val columns = with(MbankCsv) {
            dates + amounts + descriptions + titles + parties + listOf(
                "rachunek", "kategoria", "numer konta", "waluta", "saldo", "saldo po operacji",
            )
        }.toSet()
        private val labels = columns + MbankCsv.summaries + setOf(
            "klient", "za okres", "rodzaj rachunku", "waluta rachunku", "numer rachunku", "dla rachunkow",
            "data kapitalizacji", "oprocentowanie", "limit kredytu", "oprocentowanie kredytu", "uznania", "obciazenia",
        )
        private val word = Regex("""\p{L}+""")
        private val date = Regex("""(?:\d{2}[-./]\d{2}[-./]\d{4}|\d{4}[-./]\d{2}[-./]\d{2})""")
        private val runs = Regex("""x+|9+| +""")

        private fun shape(raw: String): String {
            if (date.matches(raw)) return raw.map { if (it.isDigit()) '9' else it }.joinToString("")
            val mask = raw.take(96).map {
                when {
                    it.isDigit() -> '9'
                    it.isWhitespace() -> ' '
                    it in ".,/-+" -> it
                    else -> 'x'
                }
            }.joinToString("")
            return runs.replace(mask) { it.value.take(2) }.take(32)
        }

        fun from(bytes: ByteArray): FileLayout = try {
            val doc = MbankCsv.document(bytes)
            if (doc.failure != null && doc.text.isEmpty()) {
                FileLayout(doc.type, emptyList(), emptyList())
            } else {
                // Bound diagnostic work even on binary-looking text with no line breaks.
                val sample = MbankCsv.Document(doc.type, text = doc.text.take(128 * 1024))
                val (sep, records) = sample.separators.map { it to sample.records(it, 60) }.maxBy { (_, rows) ->
                    rows.sumOf { r -> r.cells.count { MbankCsv.normLabel(it) in columns } * 100 + (r.cells.size - 1).coerceAtMost(10) }
                }
                val delimiter = when {
                    sep == null -> "-"
                    records.none { it.cells.size > 1 } -> "?"
                    sep == '\t' -> "TAB"
                    else -> sep.toString()
                }
                val count = doc.text.count { it == '\n' } + if (doc.text.endsWith('\n')) 0 else 1
                val info = "${doc.type} · ${doc.encoding} · separator $delimiter · lines $count"
                val words = mutableListOf<String>()
                val rows = records.map { record ->
                    val names = record.cells.map(MbankCsv::normLabel)
                    val header = names.size >= 3 && names.none { value -> value.any(Char::isDigit) } &&
                        (names.any { it in columns } ||
                            record.cells.count { it.trimStart().startsWith('#') } >= 2)
                    names.mapIndexed { i, name ->
                        when {
                            name in labels -> Cell(name)
                            name.isEmpty() -> Cell("")
                            !header -> Cell(shape(name))
                            else -> {
                                val choices = mutableListOf<Int>()
                                if (name.length <= 64 && name.all { it.isLetter() || it in " /-" }) {
                                    for (match in word.findAll(record.cells[i])) {
                                        if (words.size >= 40) break
                                        choices.add(words.size)
                                        words.add(match.value)
                                    }
                                }
                                Cell("? " + shape(name), choices)
                            }
                        }
                    }
                }
                FileLayout(info, rows, words)
            }
        } catch (_: Exception) {
            FileLayout("?", emptyList(), emptyList())
        }
    }
}
