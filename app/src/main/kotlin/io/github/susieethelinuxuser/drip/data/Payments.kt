package io.github.susieethelinuxuser.drip.data

import io.github.susieethelinuxuser.drip.core.Merchants
import io.github.susieethelinuxuser.drip.core.Period
import java.time.temporal.ChronoUnit

private data class GroupKey(val name: String, val currency: String, val linked: Long?, val storePrice: Long?)

/** Built on a worker once per visit. Never mix currencies, existing links or anonymous store prices. */
class PaymentGroup(
    val draft: SubscriptionRow,
    val ids: Set<Long>,
    val linked: Long?,
    private val search: String,
) {
    fun matches(foldedQuery: String) = foldedQuery in search
}

internal fun groupPayments(rows: List<TransactionRow>, names: Merchants): List<PaymentGroup> {
    val parsed = rows.asSequence().filter { it.minor < 0 }.map { row ->
        val merchant = names.read(row.description)
        row to if (merchant.key.isEmpty()) merchant.copy(name = row.description.take(60)) else merchant
    }
    return parsed.groupBy { (row, m) ->
        GroupKey(m.key.ifEmpty { row.description }, row.currency, row.subscriptionId, if (m.isStore) row.minor else null)
    }.values.map { group ->
        val (last, m) = group.last()
        val prices = group.map { -it.first.minor }.sorted()
        val gaps = group.zipWithNext { a, b -> ChronoUnit.DAYS.between(a.first.date, b.first.date) }.sorted()
        val period = when (gaps.getOrNull(gaps.size / 2) ?: 0L) {
            in 5L..9L -> Period.WEEKLY
            in 80L..100L -> Period.QUARTERLY
            in 340L..390L -> Period.YEARLY
            else -> Period.MONTHLY
        }
        val draft = SubscriptionRow(
            name = m.name, brandId = m.brandId, merchantKey = m.key, isStore = m.isStore,
            minor = prices[prices.size / 2], currency = last.currency, period = period, periodByUser = true,
            anchor = last.date, billingDay = last.date.dayOfMonth, anchorPaid = true, status = Status.ACTIVE,
            boughtThrough = if (m.isStore) m.key.substringAfter(':').substringBefore(':') else "",
        )
        PaymentGroup(draft, group.mapTo(mutableSetOf()) { it.first.id }, last.subscriptionId,
            Merchants.fold(m.name + "\n" + group.joinToString("\n") { it.first.description }))
    }.sortedByDescending { it.draft.anchor }
}
