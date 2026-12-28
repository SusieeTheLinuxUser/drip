package io.github.susieethelinuxuser.drip.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AmountInputTest {
    @Test fun spacesCannotTurnCentsIntoWholeUnits() {
        assertNull(AmountInput.parse("19 99", "PLN"))
        assertNull(AmountInput.parse("1 23,45", "PLN"))
        assertNull(AmountInput.parse("19,9 9", "PLN"))
        assertEquals(123456789L, AmountInput.parse(" 1\u202f234 567,89 ", "PLN"))
    }

    @Test fun `what people type`() {
        for ((text, minor) in listOf("23,99" to 2399L, "23.99" to 2399L, "23,9" to 2390L, "23" to 2300L, "1 299,00" to 129900L, "0,01" to 1L)) {
            assertEquals(text, minor, AmountInput.parse(text, "PLN"))
        }
        assertEquals(1500L, AmountInput.parse("1500", "JPY"))
    }

    @Test fun `unclear amounts are refused`() {
        for (text in listOf("", " ", ",", "0", "-5", "1,234", "1.299,00", "abc", "12a", "1,2,3", "99999999999999")) assertNull(text, AmountInput.parse(text, "PLN"))
        assertNull(AmountInput.parse("15,5", "JPY"))
    }
}
