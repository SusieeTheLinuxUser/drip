package io.github.susieethelinuxuser.drip.core

/** Finds which transactions of a new file are already stored, so overlapping files are safe to import. */
object Duplicates {
    /**
     * Two equal coffees on one day are two real purchases, so equal rows are counted instead of dropped:
     * if one file has two and three are found in the next, one is new.
     */
    fun newOnes(stored: List<BankTransaction>, incoming: List<BankTransaction>, merchants: Merchants): List<BankTransaction> {
        fun key(t: BankTransaction) = Key(t.date.toEpochDay(), t.amount, t.account, identity(t.description, merchants))
        val dates = incoming.mapTo(HashSet()) { it.date }
        val seen = HashMap<Key, Int>()
        for (t in stored) if (t.date in dates) seen.merge(key(t), 1, Int::plus)
        return incoming.filter { t ->
            val key = key(t)
            val left = seen[key] ?: 0
            if (left > 0) seen[key] = left - 1
            left == 0
        }
    }

    private data class Key(val day: Long, val amount: Money, val account: String, val who: String)

    /** The bank words the same purchase differently in its different file layouts, so compare the shop, not the text. */
    private fun identity(description: String, merchants: Merchants) =
        merchants.read(description).key.ifEmpty { Merchants.fold(description).filter(Char::isLetterOrDigit) }
}
