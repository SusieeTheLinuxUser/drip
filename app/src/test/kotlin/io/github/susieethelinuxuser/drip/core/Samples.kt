package io.github.susieethelinuxuser.drip.core

import java.time.LocalDate

/** Helpers that build made-up bank histories. */
class Samples(brands: List<Brand> = testBrands) {
    val merchants = Merchants(brands)
    private var id = 0L

    fun charge(date: String, minor: Long, text: String, currency: String = "PLN", account: String = "1234") =
        Charge(++id, LocalDate.parse(date), minor, currency, account, merchants.read(text))

    /** Payments of [prices] on [dates]. Prices are positive here and stored as money going out. */
    fun paid(text: String, currency: String = "PLN", vararg pays: Pair<String, Long>) =
        pays.map { (date, minor) -> charge(date, -minor, text, currency) }

    fun monthly(text: String, first: String, count: Int, minor: Long, currency: String = "PLN"): List<Charge> {
        val start = LocalDate.parse(first)
        return List(count) { charge(Period.MONTHLY.step(start, it).toString(), -minor, text, currency) }
    }

    companion object {
        private fun brand(id: String, name: String, vararg aliases: String) = Brand(id, name, 0xFF000000, 0xFFFFFFFF, aliases.toList())
        val testBrands = listOf(
            brand("netflix", "Netflix", "NETFLIX", "NETFLIX COM"),
            brand("spotify", "Spotify", "SPOTIFY"),
            brand("youtube", "YouTube", "YOUTUBE", "YOUTUBEPREMIUM"),
            brand("googleplay", "Google Play", "GOOGLE PLAY"),
            brand("apple", "Apple", "APPLE COM BILL", "ITUNES COM"),
        )
    }
}
