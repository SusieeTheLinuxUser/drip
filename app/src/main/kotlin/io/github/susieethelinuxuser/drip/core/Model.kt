package io.github.susieethelinuxuser.drip.core

import java.time.LocalDate

/** An amount in whole minor units (grosze, cents). Never a floating point number. */
data class Money(val minor: Long, val currency: String)

/** One line of a bank statement. Money going out is negative. */
data class BankTransaction(
    val date: LocalDate,
    /** Everything the bank wrote about it, joined with single spaces. */
    val description: String,
    val amount: Money,
    /** Last four digits of the user's own account, or "" when the file does not say. */
    val account: String = "",
)
