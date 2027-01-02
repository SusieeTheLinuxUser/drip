package io.github.susieethelinuxuser.drip.core

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** A stored transaction as the detector sees it. */
data class Charge(val id: Long, val date: LocalDate, val minor: Long, val currency: String, val account: String, val merchant: Merchant)

/** Why the app thinks (or doubts) that something is a subscription. Shown to the user as plain sentences. */
enum class Reason {
    KNOWN_SERVICE, REGULAR, SAME_AMOUNT, SMALL_CHANGES, PRICE_CHANGED,
    ONE_CHARGE, FEW_CHARGES, UNEVEN_DATES, MISSED_CHARGE, SHARED_STORE, TRANSFER, OTHER_PURCHASES, WEEKLY_HABIT,
    /** The user said it was cancelled, and then it was charged again. */
    CHARGED_AGAIN, CHECK_PLAN,
}

data class Candidate(
    val merchant: Merchant,
    val currency: String,
    val period: Period,
    /** Oldest first, without refunded ones. Amounts are positive here. */
    val charges: List<Charge>,
    val billingDay: Int,
    val score: Int,
    val reasons: List<Reason>,
    /** The statement goes on well past the date of the next charge, but there was none. */
    val stopped: Boolean,
    /** The newest transaction of any kind on the same account. */
    val seenUntil: LocalDate? = null,
) {
    val sure get() = score >= Detector.SURE
    val latest get() = charges.last()

    /** The date the newest charge was meant for. The next ones are counted from here. */
    val anchor get() = period.dueDate(latest.date, billingDay)

    /** Like [stopped], for when the user knows the period better. */
    fun stoppedIf(period: Period) = seenUntil != null && Detector.isStopped(period, latest.date, billingDay, seenUntil)
}

/**
 * Finds subscriptions: same place, regular dates, similar amounts.
 * Every guess gets a score from 0 to 100. [SURE] and up is added, [MAYBE] and up is a question for the user,
 * and the rest is dropped.
 */
object Detector {
    const val SURE = 80
    const val MAYBE = 50

    /** Amounts this close (in percent) are the same price: exchange rates move a little every month. */
    private const val WOBBLE = 8
    /** A bigger jump than this (in percent of the smaller amount) is not a price change. */
    private const val PRICE_JUMP = 60
    private const val MAX_STREAMS = 12

    fun find(charges: List<Charge>, onRefunded: (Long) -> Unit = {}): List<Candidate> {
        val lastSeen = charges.groupingBy { it.account }.fold(LocalDate.MIN) { a, c -> maxOf(a, c.date) }
        return merchantGroups(charges)
            .flatMap { streams(withoutRefunds(it, onRefunded), lastSeen) }
            .filter { it.score >= MAYBE }
            .sortedWith(compareByDescending<Candidate> { it.score }.thenBy { it.merchant.key }.thenBy { it.latest.minor })
    }

    /** Payment search needs the same refund pairs, even for shops without a recurring pattern. */
    internal fun refundedIds(charges: List<Charge>): Set<Long> = buildSet {
        for (group in merchantGroups(charges)) {
            if (group.any { it.minor > 0 }) withoutRefunds(group) { add(it) }
        }
    }

    private fun merchantGroups(charges: List<Charge>) =
        charges.filter { it.merchant.key.isNotEmpty() }
            .groupBy { it.merchant.key to it.currency }.values

    /** Drops each refund together with the payment it gives back, and turns payments into positive amounts. */
    private fun withoutRefunds(group: List<Charge>, onRefunded: (Long) -> Unit): List<Charge> {
        val sorted = group.sortedWith(compareBy({ it.date }, { it.id }))
        val paid = sorted.filter { it.minor < 0 }.map { it.copy(minor = -it.minor) }.toMutableList()
        for (refund in sorted.filter { it.minor > 0 }) {
            val i = paid.indices.filter { sameAccount(paid[it], refund) && sameLevel(paid[it].minor, refund.minor) && paid[it].date <= refund.date && days(paid[it].date, refund.date) <= 60 }
                .minWithOrNull(compareBy({ abs(paid[it].minor - refund.minor) }, { -it })) ?: continue
            onRefunded(paid.removeAt(i).id)
        }
        return paid
    }

    /** Files that do not name the account can belong to any of them. */
    private fun sameAccount(a: Charge, b: Charge) = a.account == b.account || a.account.isEmpty() || b.account.isEmpty()

    private class Chain(val period: Period, val items: List<Charge>, val missed: Int)

    private fun streams(all: List<Charge>, lastSeen: Map<String, LocalDate>): List<Candidate> {
        if (all.isEmpty()) return emptyList()
        val merchant = all.first().merchant
        val left = all.toMutableList()
        val chains = ArrayList<Chain>()
        while (left.size >= 2 && chains.size < MAX_STREAMS) {
            val best = bestChain(left, all) ?: break
            // The first pattern is the best one. If even that is noise, this is ordinary shopping.
            if (chains.isEmpty() && !merchant.isStore && merchant.brandId == null && score(best, all, null).first < MAYBE) return emptyList()
            chains += best
            left.removeAll(best.items.toSet())
        }
        val joined = if (merchant.isStore) chains else joinMoved(chains, left)
        val found = joined.map { judge(it, all, joined, lastSeen) }
        if (merchant.brandId == null || merchant.isStore) return found

        val last = all.last()
        val until = lastSeen.getValue(last.account)
        val quiet = days(last.date, until)
        val credible = found.filter { it.score >= MAYBE }
        if (credible.any { last in it.charges }) return found

        // A single replacement near the next billing day can be too expensive (or too
        // cheap) for follow(). Do not join simultaneous products or mid-cycle adjustments.
        val old = credible.singleOrNull()
        if (old != null && old.period == Period.MONTHLY && sameAccount(old.latest, last) &&
            abs(days(old.period.step(old.anchor, 1, old.billingDay), last.date)) <= old.period.slack &&
            jump(old.latest.minor, last.minor) > PRICE_JUMP
        ) {
            val annual = last.minor / old.latest.minor in 8L..14L
            val period = if (annual) Period.YEARLY else old.period
            val day = if (annual) last.date.dayOfMonth else old.billingDay
            return listOf(old.copy(
                period = period, billingDay = day, charges = old.charges + last,
                score = if (annual || last.date != old.period.step(old.anchor, 1, old.billingDay)) MAYBE else old.score,
                reasons = listOf(Reason.KNOWN_SERVICE, Reason.PRICE_CHANGED),
                stopped = isStopped(period, last.date, day, until), seenUntil = until,
            ))
        }

        // A recent, unmatched payment deserves a question even with older history.
        // Never attach that payment to a different active product without evidence.
        if (credible.none { !it.stopped } && (quiet <= 45 || all.size == 1 && quiet < 380)) {
            val period = if (quiet > 45) Period.YEARLY else Period.MONTHLY
            return credible + Candidate(
                last.merchant, last.currency, period, listOf(last), last.date.dayOfMonth, MAYBE,
                listOf(Reason.KNOWN_SERVICE, Reason.ONE_CHARGE), stopped = false, seenUntil = until,
            )
        }
        return found
    }

    private fun bestChain(left: List<Charge>, all: List<Charge>): Chain? {
        val epochDays = LongArray(left.size) { left[it].date.toEpochDay() }
        var best: Chain? = null
        var bestScore = 0
        for (period in Period.entries) {
            val used = HashSet<Long>()
            for (start in left.indices) {
                if (left[start].id in used) continue
                val chain = follow(left, epochDays, start, period) ?: continue
                chain.items.forEach { used += it.id }
                val score = score(chain, all, null).first * 100 + chain.items.size.coerceAtMost(99)
                if (score > bestScore) {
                    best = chain
                    bestScore = score
                }
            }
        }
        return best
    }

    /** Starts at one charge and keeps picking the next one that fits the rhythm. */
    private fun follow(sorted: List<Charge>, epochDays: LongArray, start: Int, period: Period): Chain? {
        val items = arrayListOf(sorted[start])
        val isStore = sorted[start].merchant.isStore
        var missed = 0
        var at = start
        while (true) {
            val now = sorted[at]
            var next = -1
            for (skip in 1..if (period == Period.YEARLY) 1 else 2) {
                val due = period.step(now.date, skip).toEpochDay()
                val found = epochDays.binarySearch(due - period.slack).let { if (it < 0) -it - 1 else it }
                // binarySearch may land on any of several equal days, so go back to the first.
                var from = found
                while (from > at + 1 && epochDays[from - 1] >= due - period.slack) from--
                var bestCost = Int.MAX_VALUE
                for (i in maxOf(from, at + 1) until sorted.size) {
                    val c = sorted[i]
                    val off = (epochDays[i] - due).toInt()
                    if (off > period.slack) break
                    val percent = jump(now.minor, c.minor)
                    if (percent > if (isStore) WOBBLE else PRICE_JUMP) continue
                    val cost = percent * 10 + abs(off)
                    if (cost < bestCost) {
                        bestCost = cost
                        next = i
                    }
                }
                if (next >= 0) {
                    missed += skip - 1
                    break
                }
            }
            if (next < 0) break
            items += sorted[next]
            at = next
        }
        return if (items.size >= 2) Chain(period, items, missed) else null
    }

    /** The billing day can move after a failed card or a pause. For a normal service that is still one subscription. */
    private fun joinMoved(chains: List<Chain>, left: List<Charge>): List<Chain> {
        val out = ArrayList<Chain>()
        for (chain in chains.sortedBy { it.items.first().date }) {
            val first = chain.items.first()
            val i = out.indexOfLast {
                val last = it.items.last()
                val replacement = chains.size == 2 && first.merchant.brandId != null &&
                    chain.period == Period.MONTHLY && sameAccount(last, first) &&
                    abs(days(it.period.step(last.date, 1), first.date)) <= it.period.slack
                it.period == chain.period && last.date < first.date && (replacement || jump(last.minor, first.minor) <= PRICE_JUMP)
            }
            if (i < 0) out += chain else out[i] = Chain(chain.period, out[i].items + chain.items, out[i].missed + chain.missed)
        }
        val main = out.singleOrNull() ?: return out
        val end = main.items.last()
        val later = left.filter { it.date > end.date && days(end.date, it.date) >= 20 && jump(end.minor, it.minor) <= PRICE_JUMP }
        return if (later.size == 1 && main.period != Period.WEEKLY) listOf(Chain(main.period, main.items + later, main.missed)) else out
    }

    private fun judge(chain: Chain, all: List<Charge>, siblings: List<Chain>, lastSeen: Map<String, LocalDate>): Candidate {
        val (score, reasons) = score(chain, all, siblings)
        val last = chain.items.last()
        val day = chain.period.billingDay(chain.items.takeLast(6).map { it.date })
        return Candidate(
            last.merchant, last.currency, chain.period, chain.items, day, score, reasons,
            stopped = lastSeen[last.account]?.let { isStopped(chain.period, last.date, day, it) } ?: false,
            seenUntil = lastSeen[last.account],
        )
    }

    internal fun isStopped(period: Period, last: LocalDate, day: Int, seenUntil: LocalDate) =
        seenUntil > period.step(period.dueDate(last, day), 1, day).plusDays(if (period == Period.WEEKLY) 10L else 15L)

    private fun score(chain: Chain, all: List<Charge>, siblings: List<Chain>?): Pair<Int, List<Reason>> {
        val items = chain.items
        val n = items.size
        val merchant = items.first().merchant
        val known = merchant.brandId != null && !merchant.isStore
        val reasons = ArrayList<Reason>()
        if (known) reasons += Reason.KNOWN_SERVICE

        // Amounts. A new price that stays is fine; a new price every time is ordinary shopping.
        var changes = 0
        var wobbles = 0
        for (i in 1 until n) {
            if (!sameLevel(items[i - 1].minor, items[i].minor)) changes++ else if (items[i - 1].minor != items[i].minor) wobbles++
        }
        if (changes * 3 > n) return 0 to reasons
        var points = when {
            changes > 0 -> 24 - 3 * (changes - 1).coerceAtMost(4)
            wobbles > 0 -> 24
            else -> 30
        }
        reasons += if (changes > 0) Reason.PRICE_CHANGED else if (wobbles > 0) Reason.SMALL_CHANGES else Reason.SAME_AMOUNT

        // Dates.
        val gaps = (1 until n).map { i ->
            val (a, b) = items[i - 1].date to items[i].date
            (1..2).minOf { abs(days(chain.period.step(a, it), b)) }.coerceAtMost(chain.period.slack + 1)
        }
        val offTenths = if (chain.period == Period.WEEKLY || chain.period == Period.YEARLY) {
            gaps.sum() * 10 / gaps.size
        } else {
            val day = chain.period.billingDay(items.map { it.date })
            items.sumOf { Period.distance(it.date, day).coerceAtMost(8) } * 10 / n
        }
        points += (40 - (offTenths - 10).coerceAtLeast(0)).coerceAtLeast(5)
        reasons += if (offTenths <= 20) Reason.REGULAR else Reason.UNEVEN_DATES
        if (chain.missed > 0) {
            points -= (chain.missed * 5).coerceAtMost(15)
            reasons += Reason.MISSED_CHARGE
        }

        // Repeats.
        val repeats = when (chain.period) {
            Period.WEEKLY -> intArrayOf(0, 0, 0, 4, 8, 12, 16, 20)
            Period.MONTHLY -> intArrayOf(0, 4, 14, 20)
            Period.QUARTERLY -> intArrayOf(0, 6, 16, 20)
            Period.YEARLY -> intArrayOf(0, 12, 20)
        }
        points += repeats[(n - 1).coerceAtMost(repeats.lastIndex)]
        if (n < 3) reasons += Reason.FEW_CHARGES
        if (known) points += 10

        // Other purchases at the same place make a pattern likely to be chance.
        // A subscription service is judged while it ran; for a shop every visit counts.
        val span = if (known) all.count { it.date in items.first().date..items.last().date } else all.size
        val share = n * 100 / span.coerceAtLeast(1)
        if (merchant.isStore) {
            reasons += Reason.SHARED_STORE
            if (merchant.key == "store:googleplay") points = points.coerceAtMost(SURE - 1)
            if (wobbles > 0) points = points.coerceAtMost(SURE - 1)
            val twin = siblings.orEmpty().any { it !== chain && it.overlaps(chain) && looksLike(it, chain) }
            if (twin || n < 3) points = points.coerceAtMost(SURE - 1)
        } else if (share < 80) {
            points = points * when {
                share >= 50 -> if (known) 90 else 75
                share >= 30 -> if (known) 80 else 50
                else -> if (known) 60 else 20
            } / 100
            reasons += Reason.OTHER_PURCHASES
        }

        // Things that repeat but are often something else: the user decides.
        if (items.any { it.merchant.isTransfer }) {
            points = points.coerceAtMost(SURE - 1)
            reasons += Reason.TRANSFER
        }
        if (chain.period == Period.WEEKLY && !known) {
            points = points.coerceAtMost(SURE - 1)
            reasons += Reason.WEEKLY_HABIT
        }
        // The same price twice, a month or a quarter apart, is usually chance.
        if (n == 2 && !known && chain.period != Period.YEARLY) points = points.coerceAtMost(MAYBE - 1)
        if (n == 2) points = points.coerceAtMost(SURE - 1)
        // Going somewhere often makes a weekly pattern by itself.
        if (chain.period == Period.WEEKLY && !known && share < 80) points = points.coerceAtMost(MAYBE - 1)
        if (chain.period == Period.WEEKLY && n < 4) points = points.coerceAtMost(MAYBE - 1)
        return points.coerceIn(0, 100) to reasons
    }

    private fun Chain.overlaps(other: Chain) =
        items.first().date <= other.items.last().date && other.items.first().date <= items.last().date

    private fun looksLike(a: Chain, b: Chain): Boolean {
        val (x, y) = a.items.last() to b.items.last()
        return sameLevel(x.minor, y.minor) && Period.distance(x.date, y.date.dayOfMonth) <= Period.MONTHLY.slack
    }

    /** Difference in percent of the smaller amount, rounded up so that a tiny change is not zero. */
    private fun jump(a: Long, b: Long): Int {
        val small = minOf(a, b).coerceAtLeast(1)
        val diff = abs(a - b)
        return if (diff > small * 10) 1000 else ((diff * 100 + small - 1) / small).toInt()
    }

    internal fun sameLevel(a: Long, b: Long) = jump(a, b) <= WOBBLE

    private fun days(from: LocalDate, to: LocalDate) = ChronoUnit.DAYS.between(from, to).toInt()
}
