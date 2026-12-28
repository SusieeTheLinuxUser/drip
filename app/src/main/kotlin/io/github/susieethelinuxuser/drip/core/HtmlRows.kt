package io.github.susieethelinuxuser.drip.core

/** Reads table text only. Never executes markup or resolves external resources. */
internal object HtmlRows {
    private val marker = Regex("""(?i)<(?:!doctype\s+html|html|table|tr)\b""")
    fun looksLikeHtml(text: String) = text.trimStart().startsWith('<') && marker.containsMatchIn(text)

    private val entity = Regex("""&(#x[\da-fA-F]{1,6}|#\d{1,7}|[a-zA-Z]{2,8});""")
    private fun decode(text: String) = entity.replace(text) { match ->
        val name = match.groupValues[1]
        when (name) {
            "nbsp" -> " "
            "amp" -> "&"
            "quot" -> "\""
            "apos" -> "'"
            "lt" -> "<"
            "gt" -> ">"
            "minus" -> "-"
            "oacute" -> "ó"
            else -> {
                val code = if (name.startsWith("#x")) name.drop(2).toIntOrNull(16) else name.drop(1).toIntOrNull()
                code?.takeIf(Character::isValidCodePoint)?.let { String(Character.toChars(it)) } ?: match.value
            }
        }
    }

    private val span = Regex("""(?i)\bcolspan\s*=\s*["']?(\d+)""")

    fun read(text: String, limit: Int): List<MbankCsv.Rec> {
        val rows = ArrayList<MbankCsv.Rec>()
        var row: MbankCsv.Rec? = null
        var cell: StringBuilder? = null
        var width = 1
        var line = 1
        var count = 0
        fun endCell() {
            val value = cell ?: return
            val cells = requireNotNull(row).cells
            require(width in 1..512 && cells.size + width <= 512 && count < 600_000)
            cells.add(decode(value.toString()).trim())
            repeat(width - 1) { cells.add("") }
            count += width
            cell = null
        }
        fun endRow() {
            endCell()
            row?.takeIf { it.cells.isNotEmpty() }?.let { rows.add(it) }
            row = null
        }
        var i = 0
        while (i < text.length && rows.size < limit) {
            require(rows.size < 100_000)
            if (text[i] != '<') {
                if (text[i] == '\n') line++
                cell?.append(text[i])
                i++
                continue
            }
            val comment = text.startsWith("<!--", i)
            val end = if (comment) text.indexOf("-->", i + 4) else text.indexOf('>', i + 1)
            if (end < 0) break
            val tag = text.substring(i + 1, end)
            if (!comment) when (tag.takeWhile { !it.isWhitespace() }.removeSuffix("/").lowercase()) {
                "tr" -> {
                    endRow()
                    row = MbankCsv.Rec(ArrayList(), line)
                }
                "/tr", "/table" -> endRow()
                "td", "th" -> if (row != null) {
                    endCell()
                    width = span.find(tag)?.groupValues?.get(1)?.toInt() ?: 1
                    cell = StringBuilder()
                }
                "/td", "/th" -> endCell()
                "br", "p", "div" -> cell?.append(' ')
            }
            line += tag.count { it == '\n' }
            i = end + if (comment) 3 else 1
        }
        endRow()
        return rows.take(limit)
    }
}
