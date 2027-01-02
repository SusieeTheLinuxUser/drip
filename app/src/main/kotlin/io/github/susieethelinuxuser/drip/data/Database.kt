package io.github.susieethelinuxuser.drip.data

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.Update
import io.github.susieethelinuxuser.drip.core.Period
import io.github.susieethelinuxuser.drip.core.Reason
import io.github.susieethelinuxuser.drip.core.Schedule
import java.time.LocalDate
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "transactions", indices = [Index("date"), Index("subscriptionId")])
data class TransactionRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val date: LocalDate,
    val description: String,
    /** Minor units, negative for money going out. */
    val minor: Long,
    val currency: String,
    val account: String,
    val subscriptionId: Long? = null,
)

/** Stored by name: do not rename the values. */
enum class Status {
    ACTIVE,
    /** The app is not sure and the user has not answered yet. */
    ASK,
    /** The user said that this is not a subscription. Kept, so the app never asks again. */
    REJECTED,
    /** The user confirmed that it was cancelled. */
    ENDED,
}

/** Where a subscription was bought, which is also where it has to be cancelled. */
enum class Seller(val id: String) { GOOGLE_PLAY("googleplay"), APPLE("apple"), WEBSITE("web"), APP("app") }

@Entity(tableName = "subscriptions")
data class SubscriptionRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val brandId: String?,
    /** Empty for subscriptions typed in by hand. */
    val merchantKey: String = "",
    val isStore: Boolean = false,
    val minor: Long,
    val currency: String,
    val period: Period,
    /** A period the user picked is never replaced by a guess. */
    val periodByUser: Boolean = false,
    val anchor: LocalDate,
    val billingDay: Int,
    val anchorPaid: Boolean,
    val status: Status,
    /** The statement goes on without it. The user is asked whether it was cancelled. */
    val stopped: Boolean = false,
    /** The [anchor] at which the user said "still paying", so the same silence is not asked about twice. */
    val keptAt: LocalDate? = null,
    val reasons: List<Reason> = emptyList(),
    val email: String = "",
    /** One of [Seller]'s ids, or empty when the user has not said. */
    val boughtThrough: String = "",
    val cancelLink: String? = null,
    val cancelNote: String? = null,
    /** What the service asks for in its own currency. Then [minor] is what the card was charged, which moves with the exchange rate. */
    val priceMinor: Long? = null,
    val priceCurrency: String? = null,
    /** The first payment after free or gifted months. */
    val freeUntil: LocalDate? = null,
    @ColumnInfo(defaultValue = "0") val freeMonths: Int = 0,
    @ColumnInfo(defaultValue = "0") val gifted: Boolean = false,
) {
    val schedule get() = Schedule(period, anchor, billingDay, anchorPaid)

    val freeFrom: LocalDate? get() = freeUntil?.let { Period.MONTHLY.step(it, -freeMonths, billingDay) }

    /** Nothing was paid since the free months were added. */
    val awaitsFirstPayment get() = freeUntil != null && freeUntil == anchor && !anchorPaid

    fun isFree(today: LocalDate) =
        status == Status.ACTIVE && awaitsFirstPayment && today >= freeFrom!! && today < freeUntil!!

    /** Dates the user picked. Free months start on [date] and push the first payment back. */
    fun startingOn(date: LocalDate, day: Int, free: FreeMonths?): SubscriptionRow {
        val first = if (free == null) date else Period.MONTHLY.step(date, free.count, day)
        return copy(
            anchor = first, billingDay = day, anchorPaid = false,
            freeUntil = first.takeIf { free != null }, freeMonths = free?.count ?: 0, gifted = free?.gifted == true,
            // Free months explain why the statement went quiet.
            stopped = stopped && free == null,
        )
    }
}

data class FreeMonths(val count: Int, val gifted: Boolean)

@Dao
interface DripDao {
    @Query("SELECT * FROM subscriptions WHERE status != 'REJECTED' ORDER BY id")
    fun watchSubscriptions(): Flow<List<SubscriptionRow>>

    @Query("SELECT * FROM transactions WHERE subscriptionId IS NOT NULL ORDER BY date, id")
    fun watchCharges(): Flow<List<TransactionRow>>

    @Query("SELECT COUNT(*) FROM transactions")
    fun watchTransactionCount(): Flow<Int>

    @Query("SELECT * FROM subscriptions ORDER BY id")
    suspend fun subscriptions(): List<SubscriptionRow>

    @Query("SELECT * FROM subscriptions WHERE id = :id")
    suspend fun subscription(id: Long): SubscriptionRow?

    @Query("SELECT * FROM transactions ORDER BY date, id")
    suspend fun transactions(): List<TransactionRow>

    @Insert suspend fun insert(rows: List<TransactionRow>)

    @Update suspend fun updateTransactions(rows: List<TransactionRow>)

    @Query("UPDATE transactions SET subscriptionId = NULL WHERE subscriptionId = :id")
    suspend fun unlinkPayments(id: Long)

    @Query("""
        UPDATE subscriptions SET anchorPaid = 0
        WHERE id = :id AND status = 'ACTIVE' AND anchorPaid = 1 AND anchor = :date
    """)
    suspend fun reopenRefundedDate(id: Long, date: LocalDate)

    @Insert suspend fun insert(row: SubscriptionRow): Long

    @Insert suspend fun insertSubscriptions(rows: List<SubscriptionRow>)

    @Query("DELETE FROM transactions")
    suspend fun clearTransactions()

    @Query("DELETE FROM subscriptions")
    suspend fun clearSubscriptions()

    @Update suspend fun update(row: SubscriptionRow)

    @Delete suspend fun delete(row: SubscriptionRow)
}

class Converters {
    @TypeConverter fun toDay(date: LocalDate?): Long? = date?.toEpochDay()

    @TypeConverter fun toDate(day: Long?): LocalDate? = day?.let(LocalDate::ofEpochDay)

    @TypeConverter fun toText(reasons: List<Reason>): String = reasons.joinToString(",") { it.name }

    @TypeConverter fun toReasons(text: String): List<Reason> = text.split(',').mapNotNull { t -> Reason.entries.find { it.name == t } }
}

@Database(entities = [TransactionRow::class, SubscriptionRow::class], version = 3,
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3)],
)
@TypeConverters(Converters::class)
abstract class DripDatabase : RoomDatabase() {
    abstract val dao: DripDao

    companion object {
        fun open(context: Context): DripDatabase = Room.databaseBuilder(context, DripDatabase::class.java, "drip.db").build()
    }
}
