package io.github.susieethelinuxuser.drip.core

sealed interface ParseResult {
    /** [unreadableRows] are line numbers, counted from 1, that looked like transactions but could not be read. */
    data class Success(
        val transactions: List<BankTransaction>,
        val unreadableRows: List<Int>,
    ) : ParseResult

    data class Failure(val reason: Reason) : ParseResult

    enum class Reason { EMPTY_FILE, PDF, ARCHIVE, MULTIPLE_TABLES, NOT_TEXT, NO_TABLE, MISSING_COLUMNS, NO_CURRENCY, NO_TRANSACTIONS }
}

/** Reads one bank's statement file. A new bank gets its own implementation. */
interface StatementParser {
    fun parse(bytes: ByteArray): ParseResult
}
