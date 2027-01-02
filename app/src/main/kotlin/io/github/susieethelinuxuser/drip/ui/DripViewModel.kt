package io.github.susieethelinuxuser.drip.ui

import android.content.ContentResolver
import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.susieethelinuxuser.drip.R
import io.github.susieethelinuxuser.drip.Reminders
import io.github.susieethelinuxuser.drip.core.FileLayout
import io.github.susieethelinuxuser.drip.core.ParseResult
import io.github.susieethelinuxuser.drip.core.Period
import io.github.susieethelinuxuser.drip.data.Backup
import io.github.susieethelinuxuser.drip.data.ImportResult
import io.github.susieethelinuxuser.drip.data.PaymentGroup
import io.github.susieethelinuxuser.drip.data.Repository
import io.github.susieethelinuxuser.drip.data.Status
import io.github.susieethelinuxuser.drip.data.SubscriptionRow
import io.github.susieethelinuxuser.drip.data.TransactionRow
import java.io.IOException
import java.io.InputStream
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val EARLY_DAYS = 3L

@Immutable
data class SubUi(
    val row: SubscriptionRow,
    val look: Look,
    /** Oldest first. */
    val charges: List<TransactionRow>,
    /** Cost per month in minor units, whatever the real period is. */
    val monthly: Long,
    val next: LocalDate,
) {
    val id get() = row.id
    val currency get() = row.currency

    /** Charges from the statement, then the ones the schedule expects. */
    fun chargesBetween(from: LocalDate, to: LocalDate): List<DayCharge> {
        val real = charges.filter { it.date in from..to }.map { DayCharge(it.date, this, -it.minor, false) }
        if (row.status != Status.ACTIVE || row.stopped) return real
        // A date set by hand can lie before charges that are already here. Those days are history, not a forecast.
        // The few extra days are for a charge the bank booked a little early.
        val start = charges.lastOrNull()?.let { maxOf(from, it.date.plusDays(EARLY_DAYS + 1)) } ?: from
        return real + row.schedule.expectedBetween(start, to).map { DayCharge(it, this, row.minor, true) }
    }
}

/** Everything in one currency. Different currencies are never added together. */
@Immutable
data class Wallet(
    val currency: String,
    val monthly: Long,
    val yearly: Long,
    val subs: List<SubUi>,
    /** Without the ones that are free right now. The totals count only these. */
    val paying: List<SubUi>,
)

@Immutable
data class DripState(
    val today: LocalDate,
    /** The currency with the most subscriptions comes first. */
    val wallets: List<Wallet> = emptyList(),
    val upcoming: List<SubUi> = emptyList(),
    val questions: List<SubUi> = emptyList(),
    val ended: List<SubUi> = emptyList(),
    val hasStatement: Boolean = false,
) {
    val active: List<SubUi> get() = wallets.flatMap { it.subs }
    val isEmpty get() = wallets.isEmpty() && questions.isEmpty() && ended.isEmpty()
    fun find(id: Long) = upcoming.find { it.id == id } ?: ended.find { it.id == id } ?: questions.find { it.id == id }
}

sealed interface ImportState {
    data object Working : ImportState
    data class Done(val result: ImportResult.Done) : ImportState
    /** A null reason means that Android could not open the file. */
    data class Failed(val reason: ParseResult.Reason?, val tooBig: Boolean = false, val layout: FileLayout? = null) : ImportState
}

sealed interface BackupState {
    data object Working : BackupState
    data object Saved : BackupState
    /** Read and waiting for a yes, because it replaces everything. */
    data class Ready(val backup: Backup) : BackupState
    data class Restored(val backup: Backup, val remindersBlocked: Boolean) : BackupState
    data class Failed(@param:StringRes val reason: Int) : BackupState
}

class DripViewModel(private val repository: Repository, private val reminders: Reminders) : ViewModel() {
    init { viewModelScope.launch { repository.refreshRules() } }

    suspend fun reminderExists(id: Long) = repository.find(id)?.let { it.status != Status.REJECTED } == true

    suspend fun payments(stopped: Boolean) = repository.payments(if (stopped) stoppedIds else null)
    fun link(group: PaymentGroup, row: SubscriptionRow) = launch { repository.link(group, row) }
    var stoppedIds: Set<Long> = emptySet()
    private val today = MutableStateFlow(LocalDate.now())

    /** Null until the first read from storage, so the app never flashes the empty screen. */
    val state: StateFlow<DripState?> =
        combine(repository.subscriptions, repository.charges, repository.transactionCount, today) { subs, charges, count, today ->
            build(subs, charges, count > 0, today)
        }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val importing = MutableStateFlow<ImportState?>(null)
    val import: StateFlow<ImportState?> = importing

    fun refreshDay() {
        today.value = LocalDate.now()
    }

    fun import(resolver: ContentResolver, uri: Uri) {
        if (importing.value == ImportState.Working) return
        importing.value = ImportState.Working
        viewModelScope.launch {
            importing.value = try {
                val bytes = withContext(Dispatchers.IO) { resolver.openInputStream(uri)?.use { it.readUpTo(MAX_BYTES) } }
                when {
                    bytes == null -> ImportState.Failed(null)
                    bytes.size > MAX_BYTES -> ImportState.Failed(null, tooBig = true)
                    else -> when (val result = repository.import(bytes)) {
                        is ImportResult.Done -> ImportState.Done(result)
                        is ImportResult.Failed -> withContext(Dispatchers.Default) {
                            ImportState.Failed(result.reason, layout = FileLayout.from(bytes))
                        }
                    }
                }
            } catch (_: IOException) {
                ImportState.Failed(null)
            } catch (_: SecurityException) {
                ImportState.Failed(null)
            }
        }
    }

    fun closeImport() {
        importing.value = null
    }

    private val backingUp = MutableStateFlow<BackupState?>(null)
    val backup: StateFlow<BackupState?> = backingUp

    fun closeBackup() {
        if (backingUp.value != BackupState.Working) backingUp.value = null
    }

    fun saveBackup(resolver: ContentResolver, uri: Uri) = backupStep(R.string.backup_not_saved) {
        val bytes = reminders.backup().toBytes()
        withContext(Dispatchers.IO) {
            (resolver.openOutputStream(uri, "wt") ?: throw IOException()).use { it.write(bytes) }
        }
        BackupState.Saved
    }

    fun readBackup(resolver: ContentResolver, uri: Uri) = backupStep(R.string.failed_open) {
        val bytes = withContext(Dispatchers.IO) { (resolver.openInputStream(uri) ?: throw IOException()).use { it.readUpTo(MAX_BACKUP) } }
        when (val result = withContext(Dispatchers.Default) { if (bytes.size > MAX_BACKUP) Backup.Result.NotABackup else Backup.read(bytes) }) {
            is Backup.Result.Success -> BackupState.Ready(result.backup)
            Backup.Result.NotABackup -> BackupState.Failed(R.string.backup_unreadable)
            Backup.Result.TooNew -> BackupState.Failed(R.string.backup_too_new)
        }
    }

    fun restoreBackup(backup: Backup) = backupStep(R.string.backup_unreadable) {
        BackupState.Restored(backup, reminders.restore(backup))
    }

    /** Leaving the app must not stop a file or a restore half way. */
    private fun backupStep(@StringRes failure: Int, step: suspend () -> BackupState) {
        if (backingUp.value == BackupState.Working) return
        backingUp.value = BackupState.Working
        launch {
            backingUp.value = withContext(NonCancellable) {
                try {
                    step()
                } catch (_: IOException) {
                    BackupState.Failed(failure)
                } catch (_: SecurityException) {
                    BackupState.Failed(failure)
                }
            }
        }
    }

    fun confirm(id: Long, period: Period) = launch { repository.confirm(id, period) }
    fun reject(id: Long) = launch { repository.reject(id) }
    fun end(id: Long) = launch { repository.end(id) }
    fun save(row: SubscriptionRow) = launch { repository.save(row) }
    fun remove(id: Long) = launch { repository.remove(id) }

    private fun launch(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }

    companion object {
        /** Years of statements fit in far less. */
        private const val MAX_BYTES = 20 * 1024 * 1024
        /** Far more than any real backup, so one that was saved can always be read again. */
        private const val MAX_BACKUP = 64 * 1024 * 1024

        /** Reads one byte more than [limit] at most, so the caller can tell that the file is too big. */
        private fun InputStream.readUpTo(limit: Int): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            while (out.size() <= limit) {
                val n = read(buffer)
                if (n < 0) break
                out.write(buffer, 0, n)
            }
            return out.toByteArray()
        }

        internal fun build(rows: List<SubscriptionRow>, charges: List<TransactionRow>, hasStatement: Boolean, today: LocalDate): DripState {
            val bySub = charges.groupBy { it.subscriptionId }
            val all = rows.map { row ->
                SubUi(
                    row, Look.of(row.brandId, row.name), bySub[row.id].orEmpty(),
                    Period.monthlyFromYearly(row.period.yearly(row.minor)), row.schedule.next(today),
                )
            }
            val active = all.filter { it.row.status == Status.ACTIVE }
            val wallets = active.groupBy { it.currency }.map { (currency, subs) ->
                val sorted = subs.sortedByDescending { it.monthly }
                val paying = sorted.filter { !it.row.isFree(today) }
                val yearly = paying.sumOf { it.row.period.yearly(it.row.minor) }
                Wallet(currency, Period.monthlyFromYearly(yearly), yearly, sorted, paying)
            }.sortedWith(compareByDescending<Wallet> { it.subs.size }.thenBy { it.currency })
            return DripState(
                today = today,
                wallets = wallets,
                upcoming = active.sortedWith(compareBy({ it.next }, { -it.monthly })),
                questions = all.filter { it.row.status == Status.ASK || it.row.stopped && it.row.status == Status.ACTIVE },
                ended = all.filter { it.row.status == Status.ENDED },
                hasStatement = hasStatement,
            )
        }
    }
}
