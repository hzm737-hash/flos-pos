package cz.flos.pos.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/** A payment that arrived on the business bank account (from a notification e-mail, a statement or the bank API). */
@Entity(tableName = "bank_payments", indices = [Index(value = ["sourceId"], unique = true), Index("saleId")])
data class BankPaymentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Id from the source so a payment is never counted twice ("imap:<uidvalidity>:<uid>", "fio:<id>", "gpc:…", "camt:…"). */
    val sourceId: String,
    /** When Flos read it, epoch milliseconds. */
    val readAt: Long,
    /** When the bank booked it, if the source says. */
    val bookedAt: Long? = null,
    val amount: Long,
    /** Currency of [amount] (the account's currency). */
    val currency: String = "CZK",
    val variableSymbol: String? = null,
    val counterAccount: String? = null,
    val counterName: String? = null,
    val message: String? = null,
    /** The receipt it paid, or null while nobody assigned it. */
    val saleId: Long? = null,
    /** MATCHED, UNMATCHED or IGNORED (not a payment for a receipt, e.g. a refund from a supplier). */
    val status: String = BankPaymentStatus.UNMATCHED.name,
)

enum class BankPaymentStatus { MATCHED, UNMATCHED, IGNORED }

@Dao
interface BankDao {
    /** Returns -1 when the payment was read before. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(p: BankPaymentEntity): Long

    @Update
    suspend fun update(p: BankPaymentEntity)

    /** Payments of the same amount around the same time, to spot one payment reported by two sources. */
    @Query("SELECT * FROM bank_payments WHERE amount = :amount AND currency = :currency AND COALESCE(bookedAt, readAt) BETWEEN :from AND :to")
    suspend fun similar(amount: Long, currency: String, from: Long, to: Long): List<BankPaymentEntity>

    @Query("SELECT * FROM bank_payments WHERE status = 'UNMATCHED' ORDER BY readAt DESC")
    fun unmatched(): Flow<List<BankPaymentEntity>>

    /** Payments read since [from] that no receipt took yet (one may belong to a receipt made after the money came). */
    @Query("SELECT * FROM bank_payments WHERE status = 'UNMATCHED' AND readAt >= :from ORDER BY readAt")
    suspend fun unmatchedSince(from: Long): List<BankPaymentEntity>

    @Query("SELECT * FROM bank_payments WHERE sourceId = :sourceId")
    suspend fun bySource(sourceId: String): BankPaymentEntity?

    /** Payments already paired with a bill that is still open: the till stopped before it closed the bill. */
    @Query("SELECT p.* FROM bank_payments p JOIN sales s ON s.id = p.saleId WHERE p.status = 'MATCHED' AND s.status = 'OPEN' ORDER BY p.readAt")
    suspend fun matchedWithOpenBill(): List<BankPaymentEntity>

    /** The last payments paired with a bill, newest first. */
    @Query("SELECT * FROM bank_payments WHERE status = 'MATCHED' ORDER BY readAt DESC, id DESC LIMIT :limit")
    fun matched(limit: Int = 60): Flow<List<BankPaymentEntity>>

    /** Hides the payments nobody paired that were read before [before]. Returns how many. */
    @Query("UPDATE bank_payments SET status = 'IGNORED' WHERE status = 'UNMATCHED' AND readAt < :before")
    suspend fun ignoreOlder(before: Long): Int

    @Query("SELECT * FROM bank_payments ORDER BY readAt DESC LIMIT :limit")
    fun recent(limit: Int = 100): Flow<List<BankPaymentEntity>>

    @Query("SELECT * FROM bank_payments WHERE saleId = :saleId ORDER BY readAt")
    suspend fun forSale(saleId: Long): List<BankPaymentEntity>

    /** Receipts paid by QR code or transfer whose money has not (fully) arrived. */
    @Query("SELECT * FROM sales WHERE status = 'PAID' AND cancelled = 0 AND bankStatus IN ('WAITING', 'UNDERPAID') ORDER BY createdAt DESC")
    suspend fun waitingSales(): List<SaleEntity>

    @Query("SELECT * FROM sales WHERE status = 'PAID' AND cancelled = 0 AND bankStatus IN ('WAITING', 'UNDERPAID') ORDER BY createdAt DESC")
    fun waitingSalesFlow(): Flow<List<SaleEntity>>

    /** Transfers whose money arrived in a period (possibly for receipts of earlier days). */
    @Query("SELECT * FROM sales WHERE bankStatus = 'CONFIRMED' AND cancelled = 0 AND bankConfirmedAt >= :from AND bankConfirmedAt < :to")
    suspend fun confirmedBetween(from: Long, to: Long): List<SaleEntity>

    /** Tips and paid sales of a period, for the monthly tax-free tips limit. */
    @Query("SELECT COALESCE(SUM(tip), 0) FROM sales WHERE status = 'PAID' AND cancelled = 0 AND createdAt >= :from AND createdAt < :to")
    suspend fun tipsBetween(from: Long, to: Long): Long

    @Query("SELECT COALESCE(SUM(received), 0) FROM sales WHERE status = 'PAID' AND cancelled = 0 AND createdAt >= :from AND createdAt < :to")
    suspend fun revenueBetween(from: Long, to: Long): Long
}
