package io.github.susieethelinuxuser.drip.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MerchantsTest {
    private val merchants = Merchants(Samples.testBrands)
    private fun key(s: String) = merchants.read(s).key

    @Test fun `known services are found inside bank wording`() {
        for (text in listOf(
            "ZAKUP PRZY UŻYCIU KARTY SPOTIFY P12AB34 /STOCKHOLM DATA TRANSAKCJI: 2026-01-02",
            "Spotify P99ZZ11 Stockholm ZAKUP PRZY UŻYCIU KARTY",
            "PAYPAL *SPOTIFY 35314369001",
            "SPOTIFYPL Warszawa",
        )) assertEquals(text, "brand:spotify", key(text))
    }

    @Test fun `reference codes, cities and company forms do not split a shop`() {
        val a = key("ZAKUP PRZY UŻYCIU KARTY FORMA GYM 0012 SP. Z O.O. /WARSZAWA")
        assertEquals("FORMA GYM", a)
        assertEquals(a, key("Forma Gym 0477 Sp. z o.o. /Kraków DATA TRANSAKCJI: 2026-03-04"))
    }

    @Test fun `accents do not matter`() = assertEquals(key("Siłownia Żółw"), key("SILOWNIA ZOLW"))

    @Test fun `a service bought through Google keeps its own name`() {
        assertEquals("brand:youtube", key("GOOGLE *YouTubePremium g.co/helppay"))
        assertEquals("store:googleplay:FANCY NOTES", key("GOOGLE *Fancy Notes g.co/helppay#"))
        assertTrue(merchants.read("GOOGLE *Google Play Ap g.co/helppay").isStore)
        assertEquals("store:googleplay", key("GOOGLE *Google Play Ap g.co/helppay"))
        assertEquals("store:apple", key("APPLE.COM/BILL ITUNES.COM"))
    }

    @Test fun `own transfers, cash and loans are never looked at`() {
        for (text in listOf("PRZELEW WŁASNY na wakacje", "WYPŁATA W BANKOMACIE EURONET", "SPŁATA KREDYTU 12/2026", "ATM WITHDRAWAL 123"))
            assertEquals(text, "", key(text))
    }

    @Test fun `transfers are marked`() {
        assertTrue(merchants.read("PRZELEW ZEWNĘTRZNY WYCHODZĄCY CZYNSZ JAN PRZYKŁADOWY").isTransfer)
    }

    @Test fun `every kind of transfer is marked, card payments are not`() {
        for (text in listOf("PRZELEW MTRANSFER WYCHODZACY FORMA GYM", "PRZELEW FORMA GYM", "PRZELEW ZEWNĘTRZNY WYCHODZĄCY GOOGLE PLAY"))
            assertTrue(text, merchants.read(text).isTransfer)
        for (text in listOf("PRZELEWY24 *FORMA GYM", "ZAKUP PRZY UŻYCIU KARTY FORMA GYM")) assertFalse(text, merchants.read(text).isTransfer)
    }

    @Test fun `a word that only contains a service name is not that service`() {
        assertEquals("SPOTTED COFFEE", key("SPOTTED COFFEE"))
    }
}
