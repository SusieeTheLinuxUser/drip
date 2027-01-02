package io.github.susieethelinuxuser.drip.data

import android.content.SharedPreferences
import io.github.susieethelinuxuser.drip.core.DetectionReport
import io.github.susieethelinuxuser.drip.core.DetectionReport.Outcome
import androidx.room.withTransaction
import io.github.susieethelinuxuser.drip.core.BankTransaction
import io.github.susieethelinuxuser.drip.core.Candidate
import io.github.susieethelinuxuser.drip.core.Charge
import io.github.susieethelinuxuser.drip.core.Detector
import io.github.susieethelinuxuser.drip.core.Duplicates
import io.github.susieethelinuxuser.drip.core.Known
import io.github.susieethelinuxuser.drip.core.Merchant
import io.github.susieethelinuxuser.drip.core.Merchants
import io.github.susieethelinuxuser.drip.core.Money
import io.github.susieethelinuxuser.drip.core.ParseResult
import io.github.susieethelinuxuser.drip.core.Period
import io.github.susieethelinuxuser.drip.core.Reason
import io.github.susieethelinuxuser.drip.core.Reconciler
import io.github.susieethelinuxuser.drip.core.ReminderSettings
import io.github.susieethelinuxuser.drip.core.StatementParser
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

sealed interface ImportResult {
    data class Done(
        val newTransactions: Int,
        val alreadyKnown: Int,
        val unreadableRows: List<Int>,
        val added: Int,
        val questions: Int,
        val possibleOverlap: Boolean,
        val first: LocalDate,
        val last: LocalDate,
        val matched: Int,
        val stoppedIds: Set<Long>,
        val stoppedCount: Int,
        val report: DetectionReport,
    ) : ImportResult

    data class Failed(val reason: ParseResult.Reason) : ImportResult
}

class Repository(
    private val db: DripDatabase,
    private val parser: StatementParser,
    private val merchants: () -> Merchants,
    private val worker: CoroutineDispatcher = Dispatchers.Default,
    private val preferences: SharedPreferences? = null,
) {
    private val dao = db.dao
    val subscriptions = dao.watchSubscriptions()
    val subscriptionChanges get() = db.invalidationTracker.createFlow("subscriptions")
    suspend fun reminderRows() = dao.subscriptions()
    val charges = dao.watchCharges()
    val transactionCount = dao.watchTransactionCount()

    suspend fun refreshRules() = withContext(worker) {
        val prefs = preferences ?: return@withContext
        if (prefs.getInt("detection", 0) < RULES_VERSION) {
            db.withTransaction { detect(merchants()) }
            prefs.edit().putInt("detection", RULES_VERSION).apply()
        }
    }

    suspend fun payments(only: Set<Long>? = null) = withContext(worker) {
        val names = merchants()
        val rows = eligiblePayments(names)
        groupPayments(if (only == null) rows else rows.filter { it.id in only }, names)
    }

    private fun toCharges(rows: List<TransactionRow>, merchants: Merchants): List<Charge> {
        val names = HashMap<String, Merchant>()
        return rows.map { Charge(it.id, it.date, it.minor, it.currency, it.account, names.getOrPut(it.description) { merchants.read(it.description) }) }
    }

    private suspend fun eligiblePayments(names: Merchants): List<TransactionRow> {
        val tomorrow = LocalDate.now().plusDays(1)
        val rows = dao.transactions().filter { it.date <= tomorrow }
        val refunded = Detector.refundedIds(toCharges(rows, names))
        return rows.filter { it.minor < 0 && it.id !in refunded }
    }

    suspend fun link(group: PaymentGroup, row: SubscriptionRow) = db.withTransaction {
        // A refund can arrive between opening search and saving the selected group.
        val selected = eligiblePayments(merchants()).filter { it.id in group.ids }
        if (selected.isEmpty() || selected.size != group.ids.size ||
            selected.any { it.subscriptionId != null || it.currency != row.currency }
        ) return@withTransaction
        val id = if (row.id == 0L) dao.insert(row) else {
            val current = dao.subscription(row.id) ?: return@withTransaction
            if (current.status != Status.ACTIVE || current.currency != group.draft.currency) return@withTransaction
            val linked = current.copy(merchantKey = group.draft.merchantKey, isStore = group.draft.isStore)
            dao.update(linked.markPaidOn(selected.last().date))
            current.id
        }
        dao.updateTransactions(selected.map { it.copy(subscriptionId = id) })
    }

    /** A matching payment settles a manual due date without changing the chosen price or billing day. */
    private fun SubscriptionRow.markPaidOn(date: LocalDate): SubscriptionRow {
        if (anchorPaid) return this
        val due = schedule.next(date)
        return if (coversEarlyOrOnTime(date, due)) copy(anchor = due, anchorPaid = true) else this
    }

    private fun SubscriptionRow.coversEarlyOrOnTime(date: LocalDate, due: LocalDate): Boolean =
        date <= due && date >= due.minusDays(period.slack.toLong()) &&
            (period == Period.WEEKLY || period == Period.YEARLY || period.dueDate(date, billingDay) == due)

    private fun SubscriptionRow.coversAnchor(date: LocalDate): Boolean =
        period.dueDate(date, billingDay) == anchor || coversEarlyOrOnTime(date, anchor)

    private companion object { const val RULES_VERSION = 2 }

    suspend fun backup(reminders: ReminderSettings): Backup = db.withTransaction {
        Backup(LocalDate.now(), RULES_VERSION, dao.subscriptions(), dao.transactions(), reminders)
    }

    /** Replaces everything. Row ids stay the same, so links and muted reminders still fit. */
    suspend fun restore(backup: Backup) = withContext(worker) {
        db.withTransaction {
            dao.clearTransactions()
            dao.clearSubscriptions()
            dao.insertSubscriptions(backup.subscriptions)
            dao.insert(backup.payments)
            if (backup.rules < RULES_VERSION) detect(merchants())
        }
    }

    suspend fun import(bytes: ByteArray): ImportResult = withContext(worker) {
        when (val parsed = parser.parse(bytes)) {
            is ParseResult.Failure -> ImportResult.Failed(parsed.reason)
            is ParseResult.Success -> db.withTransaction { store(parsed) }
        }
    }

    private suspend fun store(parsed: ParseResult.Success): ImportResult.Done {
        val merchants = merchants()
        val stored = dao.transactions().map { BankTransaction(it.date, it.description, Money(it.minor, it.currency), it.account) }
        val new = Duplicates.newOnes(stored, parsed.transactions, merchants)
        dao.insert(new.map { TransactionRow(date = it.date, description = it.description, minor = it.amount.minor, currency = it.amount.currency, account = it.account) })
        val scan = detect(merchants)
        return ImportResult.Done(
            new.size, parsed.transactions.size - new.size, parsed.unreadableRows, scan.added, scan.questions,
            Duplicates.possibleOverlap(stored, new), parsed.transactions.minOf { it.date }, parsed.transactions.maxOf { it.date },
            scan.matched, scan.stopped, scan.stoppedCount, scan.report,
        )
    }

    private data class Scan(val added: Int, val questions: Int, val matched: Int, val stopped: Set<Long>, val stoppedCount: Int, val report: DetectionReport)

    private suspend fun detect(merchants: Merchants): Scan {
        val rows = dao.transactions()
        val byId = rows.associateBy { it.id }
        val charges = toCharges(rows, merchants)
        val decisions = mutableMapOf<Long, Outcome>()
        val tomorrow = LocalDate.now().plusDays(1)
        val refunded = mutableSetOf<Long>()
        val candidates = Detector.find(charges.filter {
            if (it.date > tomorrow) decisions[it.id] = Outcome.FUTURE
            it.date <= tomorrow
        }) { refunded += it }
        val subs = dao.subscriptions()
        val bySub = subs.associateBy { it.id }
        val links = HashMap<Long, Long?>()
        val lastKnown = mutableMapOf<Long, LocalDate>()
        val refundedAnchors = mutableMapOf<Long, LocalDate>()
        // A later file can refund a previously linked debit. Keep dismissed payments read-only.
        // Also release links left behind by manual deletions in older versions.
        for (row in rows) {
            val id = row.subscriptionId ?: continue
            val sub = bySub[id]
            // Rows are ordered by date. A reversal doesn't erase the date we last saw a charge.
            lastKnown[id] = row.date
            if (row.id in refunded && sub?.anchorPaid == true && sub.coversAnchor(row.date)) {
                refundedAnchors[id] = sub.anchor
            }
            if (sub == null || row.id in refunded && sub.status != Status.REJECTED) links[row.id] = null
        }
        val linked = rows.filter { it.subscriptionId != null && it.id !in links }.groupBy({ it.subscriptionId }, { it.id })
        val known = subs.map {
            Known(it.id, it.merchantKey, it.brandId, it.isStore, it.currency, it.minor, it.status == Status.REJECTED, linked[it.id].orEmpty().toSet())
        }
        val match = Reconciler.match(known, candidates)

        var added = 0
        var questions = 0
        var matched = 0
        val stopped = mutableSetOf<Long>()
        var stoppedCount = 0
        // Old questions that the newer data no longer supports go away.
        val stillThere = match.entries.filter { (c, k) -> k != null && !c.stopped }.mapTo(HashSet()) { it.value!!.id }
        for (sub in subs) if (sub.status == Status.ASK && sub.id !in stillThere) {
            if (Reason.CHECK_PLAN in sub.reasons) {
                dao.update(sub.copy(status = Status.ACTIVE, stopped = true, reasons = sub.reasons - Reason.CHECK_PLAN))
            } else if (Reason.CHARGED_AGAIN in sub.reasons) {
                // The user cancelled this one before. That answer is kept.
                dao.update(sub.copy(status = Status.ENDED, reasons = sub.reasons - Reason.CHARGED_AGAIN))
            } else {
                linked[sub.id].orEmpty().forEach { links[it] = null }
                dao.delete(sub)
            }
        }
        for ((c, k) in match) {
            val sub = k?.let { bySub.getValue(it.id) }
            if (c.stopped && (sub == null || sub.status == Status.ASK)) {
                stoppedCount++
                c.charges.forEach { stopped += it.id; decisions[it.id] = Outcome.ENDED }
                continue
            }
            var outcome = if (c.sure) Outcome.FOUND else Outcome.REVIEW
            val id = if (sub == null) {
                if (c.sure) added++ else questions++
                dao.insert(newRow(c))
            } else {
                // A refund and a retry may also arrive in separate statements.
                val previous = lastKnown[sub.id] ?: sub.anchor.takeIf { sub.status == Status.ENDED && sub.anchorPaid }
                val next = updated(sub, c, previous)
                if (next.anchorPaid && c.anchor == next.anchor) refundedAnchors.remove(sub.id)
                if (sub.status == Status.ASK && next.status == Status.ACTIVE) added++
                outcome = when {
                    next.status == Status.REJECTED -> Outcome.REJECTED
                    next.status == Status.ENDED -> Outcome.ENDED
                    next.status == Status.ASK || next.stopped -> { questions++; Outcome.REVIEW }
                    sub.status == Status.ASK -> Outcome.FOUND
                    else -> { matched++; Outcome.MATCHED }
                }
                if (next != sub) dao.update(next)
                sub.id
            }
            c.charges.forEach { links[it.id] = id; decisions[it.id] = outcome }
        }
        dao.updateTransactions(links.mapNotNull { (tx, sub) -> byId.getValue(tx).takeIf { it.subscriptionId != sub }?.copy(subscriptionId = sub) })
        // A retry can settle the same due date on a different bank booking day.
        if (refundedAnchors.isNotEmpty()) for (row in rows) {
            val id = links.getOrDefault(row.id, row.subscriptionId) ?: continue
            if (id !in refundedAnchors) continue
            val sub = bySub.getValue(id)
            if (row.minor < 0 && sub.coversAnchor(row.date)) refundedAnchors.remove(id)
        }
        for ((id, date) in refundedAnchors) dao.reopenRefundedDate(id, date)
        return Scan(added, questions, matched, stopped, stoppedCount, DetectionReport.create(charges, decisions, stoppedCount))
    }

    private fun newRow(c: Candidate) = SubscriptionRow(
        name = c.merchant.name, brandId = c.merchant.brandId, merchantKey = c.merchant.key, isStore = c.merchant.isStore,
        minor = c.latest.minor, currency = c.currency, period = c.period, anchor = c.anchor, billingDay = c.billingDay, anchorPaid = true,
        status = if (c.sure) Status.ACTIVE else Status.ASK, reasons = c.reasons,
        boughtThrough = if (c.merchant.isStore) c.merchant.key.split(":")[1] else "",
    )

    private fun updated(old: SubscriptionRow, c: Candidate, lastKnown: LocalDate?): SubscriptionRow {
        if (old.status == Status.REJECTED) return old
        // Banks can book the first payment after free months a little early or late.
        val firstPayment = old.awaitsFirstPayment && abs(ChronoUnit.DAYS.between(old.anchor, c.latest.date)) <= old.period.slack
        // After a refund, the reopened due date can outlive its last payment link.
        // Attach older history without moving that date or replacing the current plan.
        if (!firstPayment && old.status == Status.ACTIVE && !old.anchorPaid && (old.merchantKey.isNotEmpty() || old.awaitsFirstPayment) &&
            c.latest.date < old.anchor && c.anchor < old.anchor
        ) {
            // Silence is normal during free months. Ask only when the first payment never came.
            val missing = old.awaitsFirstPayment && c.seenUntil != null && c.seenUntil > old.anchor.plusDays(15)
            return if (missing) old.copy(stopped = old.keptAt != old.anchor) else old
        }
        // Without a newer charge, whatever the user typed stays.
        // The first file may already include both the monthly history and the annual replacement.
        val firstSwitch = old.status == Status.ACTIVE && old.merchantKey.isEmpty() &&
            old.period == Period.MONTHLY && c.period == Period.YEARLY && Reason.PRICE_CHANGED in c.reasons &&
            !c.sure && !c.stopped && c.latest.date >= old.anchor.minusDays(old.period.slack.toLong())
        val newer = lastKnown?.let { c.latest.date > it } ?: (old.merchantKey.isNotEmpty() || firstSwitch)
        val stopped = if (old.periodByUser) c.stoppedIf(old.period) else c.stopped
        var next = old.copy(
            merchantKey = c.merchant.key, isStore = c.merchant.isStore, brandId = old.brandId ?: c.merchant.brandId, reasons = c.reasons,
            stopped = stopped && old.keptAt != c.anchor,
        )
        if (newer) {
            // Keep a manual February choice, but let new leap-day evidence refine an estimate.
            val keepFebruary = (old.periodByUser || !old.anchorPaid) && old.period == Period.YEARLY && c.period == Period.YEARLY &&
                old.anchor.monthValue == 2 && c.anchor.monthValue == 2 &&
                old.billingDay in 28..29 && c.billingDay in 28..29
            next = next.copy(minor = c.latest.minor, anchor = c.anchor,
                billingDay = if (keepFebruary) old.billingDay else c.billingDay, anchorPaid = true)
        } else if (lastKnown == null && old.status == Status.ACTIVE && Detector.sameLevel(old.minor, c.latest.minor)) {
            next = next.markPaidOn(c.latest.date)
        }
        // Free months can move the billing day. Older payments must not move it back.
        if (firstPayment) next = next.copy(anchor = old.anchor, billingDay = old.billingDay, anchorPaid = true)
        if (!old.periodByUser) next = next.copy(period = c.period)
        return when (old.status) {
            // Only the user can bring back something they cancelled.
            Status.ASK if Reason.CHECK_PLAN in old.reasons -> next.copy(stopped = false, reasons = next.reasons + Reason.CHECK_PLAN)
            Status.ASK if Reason.CHARGED_AGAIN in old.reasons -> next.copy(reasons = next.reasons + Reason.CHARGED_AGAIN)
            Status.ASK -> next.copy(status = if (c.sure) Status.ACTIVE else Status.ASK)
            // Charged again after the user said it was cancelled: worth asking.
            Status.ENDED -> if (newer && lastKnown != null) next.copy(status = Status.ASK, reasons = next.reasons + Reason.CHARGED_AGAIN) else old
            Status.ACTIVE -> if (newer && !c.sure && !c.stopped && Reason.PRICE_CHANGED in c.reasons &&
                (!old.periodByUser || c.period == Period.YEARLY && old.period == Period.MONTHLY)
            ) {
                next.copy(status = Status.ASK, stopped = false, reasons = next.reasons + Reason.CHECK_PLAN)
            } else next
        }
    }

    /** The user says yes, maybe after correcting the period. */
    suspend fun confirm(id: Long, period: Period) = edit(id) {
        it.copy(
            status = Status.ACTIVE, reasons = it.reasons - Reason.CHECK_PLAN, stopped = false, keptAt = if (it.stopped) it.anchor else it.keptAt, period = period, periodByUser = it.periodByUser || period != it.period,
        )
    }

    suspend fun reject(id: Long) = edit(id) { it.copy(status = Status.REJECTED) }

    suspend fun end(id: Long) = edit(id) { it.copy(status = Status.ENDED, stopped = false) }

    suspend fun find(id: Long): SubscriptionRow? = dao.subscription(id)

    suspend fun save(row: SubscriptionRow): Long {
        if (row.id == 0L) return dao.insert(row)
        // An edited suggestion is no longer disposable. Plan and cancellation reviews need an explicit answer.
        val confirm = row.status == Status.ASK && Reason.CHECK_PLAN !in row.reasons && Reason.CHARGED_AGAIN !in row.reasons
        dao.update(if (confirm) row.copy(status = Status.ACTIVE) else row)
        return row.id
    }

    /** Removing something the app found also means "never add it again". */
    suspend fun remove(id: Long) = db.withTransaction {
        val row = dao.subscription(id) ?: return@withTransaction
        if (row.merchantKey.isEmpty()) {
            dao.unlinkPayments(id)
            dao.delete(row)
        } else dao.update(row.copy(status = Status.REJECTED))
    }

    private suspend fun edit(id: Long, change: (SubscriptionRow) -> SubscriptionRow) = db.withTransaction {
        dao.subscription(id)?.let { dao.update(change(it)) }
        Unit
    }
}
