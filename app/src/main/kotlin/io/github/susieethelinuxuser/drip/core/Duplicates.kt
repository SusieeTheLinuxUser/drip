package io.github.susieethelinuxuser.drip.core

/** Finds which transactions of a new file are already stored, so overlapping files are safe to import. */
object Duplicates {
    /**
     * Two equal coffees on one day are two real purchases, so equal rows are counted instead of dropped:
     * if one file has two and three are found in the next, one is new.
     * Some layouts do not name the account. Such a row can match a row from any account, but only after the exact matches.
     */
    fun newOnes(stored: List<BankTransaction>, incoming: List<BankTransaction>, merchants: Merchants): List<BankTransaction> {
        fun key(t: BankTransaction) = Key(t.date.toEpochDay(), t.amount, identity(t.description, merchants))
        val dates = incoming.mapTo(HashSet()) { it.date }
        val accounts = HashMap<Key, MutableList<String>>()
        for (t in stored) if (t.date in dates) accounts.getOrPut(key(t)) { ArrayList() } += t.account
        val keys = incoming.map(::key)
        val known = BooleanArray(incoming.size) { i -> accounts[keys[i]]?.remove(incoming[i].account) == true }
        for (i in incoming.indices) {
            if (known[i]) continue
            val left = accounts[keys[i]] ?: continue
            val match = if (incoming[i].account.isEmpty()) left.indices.firstOrNull() else left.indexOf("").takeIf { it >= 0 }
            if (match != null) {
                left.removeAt(match)
                known[i] = true
            }
        }
        return incoming.filterIndexed { i, _ -> !known[i] }
    }

    /** Equal day and amount alone cannot distinguish a changed description from a second purchase. */
    fun possibleOverlap(stored: List<BankTransaction>, added: List<BankTransaction>): Boolean {
        if (added.isEmpty()) return false
        val days = added.mapTo(HashSet()) { it.date to it.amount }
        return stored.any { (it.date to it.amount) in days }
    }

    private data class Key(val day: Long, val amount: Money, val who: String)

    /** The bank words the same purchase differently in its different file layouts, so compare the shop, not the text. */
    private fun identity(description: String, merchants: Merchants) =
        merchants.read(description).key.ifEmpty { Merchants.fold(description).filter(Char::isLetterOrDigit) }
}
