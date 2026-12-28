package io.github.susieethelinuxuser.drip.core

import java.text.Normalizer
import java.util.Locale

/** Who a charge went to, after the bank's own wording and reference codes are removed. */
data class Merchant(
    /** Same for every charge from the same place. Empty when nothing useful was left. */
    val key: String,
    val name: String,
    val brandId: String? = null,
    /** An app store: one name can stand for several different subscriptions. */
    val isStore: Boolean = false,
    /** A bank transfer or a bank fee: regular ones are often rent or savings, so the app always asks. */
    val isTransfer: Boolean = false,
)

class Merchants(brands: List<Brand>) {
    private val byWord: Map<String, List<Pair<List<String>, Brand>>> =
        brands.flatMap { b -> b.aliases.map { it.split(' ') to b } }
            .sortedByDescending { (words, _) -> words.sumOf(String::length) }
            .groupBy { (words, _) -> words.first() }
    private val longAliases = brands
        .flatMap { b -> b.aliases.filter { ' ' !in it && it.length >= 7 }.map { it to b } }
        .sortedByDescending { it.first.length }

    fun read(description: String): Merchant {
        val folded = CARD_TYPE.replace(fold(description), "$1")
        val text = NOISE.replace(TRANSACTION_DATE.replace(folded, " "), " ").trim()
        if (NEVER.containsMatchIn(folded)) return Merchant("", text)
        val transfer = TRANSFER.containsMatchIn(folded)
        val words = WORD.findAll(text).map { it.value }.toList()

        val brand = brandIn(words)
        val store = if (brand == null || brand.id in STORES) storeIn(words, brand) else null
        if (brand != null && store == null) {
            return Merchant("brand:${brand.id}", brand.name, brand.id, isTransfer = transfer)
        }

        // The part after a slash is usually the city.
        val place = text.substringBefore(" /").ifBlank { text }
        val left = WORD.findAll(place).map { it.value }
            .filter { w -> w.none(Char::isDigit) && w.length > 1 && w !in FILLER }
            .filter { store == null || it !in STORE_WORDS }
            .take(4).toList()
        val name = left.joinToString(" ") { it.lowercase(Locale.ROOT).replaceFirstChar(Char::uppercase) }

        return when {
            store != null && left.isEmpty() -> Merchant("store:${store.first}", store.second, store.first, isStore = true, isTransfer = transfer)
            store != null -> Merchant("store:${store.first}:${left.joinToString(" ")}", name, isStore = true, isTransfer = transfer)
            else -> Merchant(left.joinToString(" "), name, isTransfer = transfer)
        }
    }

    private fun brandIn(words: List<String>): Brand? {
        var best: Pair<Int, Brand>? = null
        for (i in words.indices) {
            for ((alias, brand) in byWord[words[i]].orEmpty()) {
                val hit = i + alias.size <= words.size && alias.indices.all { words[i + it] == alias[it] }
                val length = alias.sumOf(String::length)
                // A service bought in a store beats the store itself.
                val weight = if (brand.id in STORES) 0 else length
                if (hit && (best == null || weight > best.first)) best = weight to brand
            }
        }
        if (best != null && best.second.id !in STORES) return best.second
        // Statements often glue words together: "YOUTUBEPREMIUM", "NETFLIXCOM".
        for (word in words) longAliases.firstOrNull { (a, b) -> b.id !in STORES && word.startsWith(a) }?.let { return it.second }
        return best?.second
    }

    private fun storeIn(words: List<String>, brand: Brand?): Pair<String, String>? = when {
        brand?.id == "googleplay" || words.firstOrNull() == "GOOGLE" -> "googleplay" to "Google Play"
        brand?.id == "apple" -> "apple" to "Apple"
        else -> null
    }

    companion object {
        private val STORES = setOf("googleplay", "apple")
        private val WORD = Regex("[A-Z0-9]+")
        private val STORE_WORDS =
            setOf("GOOGLE", "PLAY", "APPLE", "ITUNES", "BILL", "HELPPAY", "HELP", "PAY", "CO", "PAYMENT", "AP", "APP", "APPS", "SERVICES")

        /** What the bank adds around the shop's name. */
        private val CARD_TYPE = Regex("""\b(KARTY|KARTA) KREDYTOW(?:EJ|A)\b""")
        private val TRANSACTION_DATE = Regex("""\bDATA TRANSAKCJI\s*:?\s*(?:\d{2,4}[-./]\d{2}[-./]\d{2,4})?""")
        private val NOISE = Regex(
            listOf(
                "ZAKUP PRZY UZYCIU KARTY( W KRAJU| ZA GRANICA)?", "PLATNOSC KARTA( INTERNETOWA)?", "TRANSAKCJA KARTA",
                "ZAKUP BLIK", "BLIK ZAKUP E-?COMMERCE", "BLIK P2P-WYCHODZACY", "ZAKUP E-?COMMERCE", "ZWROT ZA ZAKUP", "ZWROT TOWARU",
                "ZWROT", "POLECENIE ZAPLATY", "PRZELEW (ZEWNETRZNY|WEWNETRZNY|NATYCHMIASTOWY)( WYCHODZACY| PRZYCHODZACY)?",
                "PRZELEW WYCHODZACY", "PRZELEW MTRANSFER WYCHODZACY", "ZLECENIE STALE", "PRZELEW", "MTRANSFER", "KARTY", "KARTA",
                "PAYPAL ?\\*", "SUMUP ?\\*", "ZETTLE_? ?\\*", "PAYU ?\\*", "PRZELEWY24 ?\\*?", "DOTPAY ?\\*?", "TPAY ?\\*?", "PADDLE\\.NET ?\\*",
                "HTTPS?://", "WWW\\.",
            ).joinToString("|") { "(?<![A-Z0-9])(?:$it)" + if (it.last().isLetter() || it.endsWith(")?")) "(?![A-Z0-9])" else "" },
        )
        private val TRANSFER =
            Regex("(?<![A-Z0-9])(PRZELEW|MTRANSFER)(?![A-Z0-9])|ZLECENIE STALE|P2P|(?<![A-Z])(PROWIZJA|OPLATA ZA|CZYNSZ|SKLADKA|UBEZPIECZENI)")

        /** Moving your own money, cash and loans are never subscriptions. */
        private val NEVER =
            Regex("PRZELEW WLASNY|(?<![A-Z])(WYPLATA|WPLATA|BANKOMAT|ATM|KREDYT\\w*|POZYCZK\\w*|RATA|LOKAT\\w*|ODSETKI)(?![A-Z])|SPLATA KART")
        private val FILLER = setOf(
            "SP", "ZOO", "OO", "SA", "SPOLKA", "AKCYJNA", "LTD", "LIMITED", "INC", "LLC", "GMBH", "AB", "BV", "SARL", "SAS", "PLC", "AG",
            "COM", "NET", "ORG", "EU", "IO", "PL", "CO", "POLSKA", "POLAND", "ID", "NR", "REF", "FAKTURA", "FV", "INVOICE", "PLATNOSC",
            "ZA", "DO", "OD", "NA", "PAYMENT", "SUBSCRIPTION", "SUBSKRYPCJA", "RECURRING", "PLN", "EUR", "USD", "GBP",
            "STYCZEN", "LUTY", "MARZEC", "KWIECIEN", "MAJ", "CZERWIEC", "LIPIEC", "SIERPIEN", "WRZESIEN", "PAZDZIERNIK", "LISTOPAD", "GRUDZIEN",
        )
        private val MARKS = Regex("\\p{Mn}+")

        /** Upper case with accents removed, so that "Żabka" and "ZABKA" are the same. */
        fun fold(text: String): String =
            MARKS.replace(Normalizer.normalize(text.uppercase(Locale.ROOT).replace('Ł', 'L'), Normalizer.Form.NFD), "")
    }
}
