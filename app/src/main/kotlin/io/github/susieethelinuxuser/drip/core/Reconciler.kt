package io.github.susieethelinuxuser.drip.core

/** What the app already knows about a subscription, or about something the user said is not one. */
data class Known(
    val id: Long,
    val merchantKey: String,
    val brandId: String?,
    val isStore: Boolean,
    val currency: String,
    val minor: Long,
    val rejected: Boolean,
    val chargeIds: Set<Long>,
)

/** Connects fresh guesses to stored subscriptions, so corrections survive every later import. */
object Reconciler {
    /** Returns the stored subscription each candidate belongs to, or null for a new one. */
    fun match(known: List<Known>, candidates: List<Candidate>): Map<Candidate, Known?> {
        val out = LinkedHashMap<Candidate, Known?>()
        val taken = HashSet<Long>()
        fun take(c: Candidate, k: Known?) {
            if (k == null) return
            out[c] = k
            if (!k.rejected || k.isStore) taken += k.id
        }
        // Shared charges are proof. The candidate with the most of them wins.
        val pairs = candidates.flatMap { c -> known.map { k -> Triple(c, k, c.charges.count { it.id in k.chargeIds }) } }
        for ((c, k, shared) in pairs.filter { it.third > 0 }.sortedByDescending { it.third }) {
            if (c !in out && k.id !in taken) take(c, k)
        }
        fun sameName(c: Candidate) = known.filter { k ->
            k.id !in taken && k.currency == c.currency && k.isStore == c.merchant.isStore &&
                (k.merchantKey == c.merchant.key || (c.merchant.brandId != null && k.brandId == c.merchant.brandId))
        }
        // Everyone with a matching amount goes first, so that a name alone cannot take their place.
        for (c in candidates) if (c !in out) {
            val near = sameName(c).filter { Detector.sameLevel(it.minor, c.latest.minor) }
            take(c, near.firstOrNull { !it.rejected } ?: near.firstOrNull())
        }
        // In a store the amount is the only thing that tells subscriptions apart. Elsewhere the name is enough.
        for (c in candidates) if (c !in out && !c.merchant.isStore) take(c, sameName(c).singleOrNull())
        for (c in candidates) out.putIfAbsent(c, null)
        return out
    }
}
