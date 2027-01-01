package cz.flos.pos.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/**
 * Money put into or taken out of the cash drawer outside of sales. A shift runs from one
 * CLOSE to the next; FLOAT is the change money left in the drawer at the start.
 */
@Entity(tableName = "cash_movements", indices = [Index("at")])
data class CashMovementEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Epoch milliseconds. */
    val at: Long,
    val kind: String,
    /** Haléře; for CLOSE the cash counted in the drawer. */
    val amount: Long,
    val note: String = "",
    val cashier: String = "",
    /** For CLOSE: the amount the till expected, so the difference can be shown later. */
    val expected: Long? = null,
) {
    /** For CLOSE: the cash left in the drawer for the next shift; kept in the note, so the database stays the same. */
    val leftForNext: Long get() = if (kind == CashKind.CLOSE.name && note.startsWith(LEFT)) note.removePrefix(LEFT).toLongOrNull() ?: 0L else 0L

    companion object {
        const val LEFT = "leave:"
    }

    val cashKind: CashKind get() = CashKind.entries.firstOrNull { it.name == kind } ?: CashKind.IN
}

enum class CashKind(val label: String) {
    FLOAT("Počáteční stav"),
    IN("Vklad"),
    OUT("Výběr"),
    CLOSE("Uzavření směny"),
}

@Dao
interface CashDao {
    @Insert
    suspend fun insert(m: CashMovementEntity): Long

    @Query("SELECT * FROM cash_movements WHERE at > :since AND kind != 'CLOSE' ORDER BY at")
    fun since(since: Long): Flow<List<CashMovementEntity>>

    @Query("SELECT * FROM cash_movements WHERE kind = 'CLOSE' ORDER BY at DESC LIMIT :limit")
    fun closes(limit: Int = 30): Flow<List<CashMovementEntity>>

    /** Every shift close, oldest first (the list of shifts and their reports). */
    @Query("SELECT * FROM cash_movements WHERE kind = 'CLOSE' ORDER BY at")
    suspend fun allCloses(): List<CashMovementEntity>

    /** Every movement in a period (Přehledy: Pokladní pohyby, Stavy pokladny), oldest first. */
    @Query("SELECT * FROM cash_movements WHERE at >= :from AND at < :to ORDER BY at")
    suspend fun between(from: Long, to: Long): List<CashMovementEntity>

    /** Change money put in at the start of a shift ("Otevřít směnu"), oldest first. */
    @Query("SELECT at FROM cash_movements WHERE kind = 'FLOAT' ORDER BY at")
    suspend fun openings(): List<Long>
}

/** Cash in the drawer during the current shift. All amounts in haléře. */
data class CashState(
    val since: Long,
    val float: Long,
    val sales: Long,
    val refunds: Long,
    val cashIn: Long,
    val cashOut: Long,
    /** Someone opened the cash box ("Otevřít pokladnu") after the last close. */
    val opened: Boolean = false,
    /** Cash the last close left in the drawer; offered as the change money of the next opening. */
    val left: Long = 0,
) {
    val expected: Long get() = float + sales - refunds + cashIn - cashOut

    /** What lies in the drawer now: while the cash box is closed, also the money the last close left there. */
    val inDrawer: Long get() = if (opened) expected else expected + left

    /** Open only after someone opened it: a close or a sale never opens a shift by itself. */
    val isOpen: Boolean get() = opened

    companion object {
        /** [moves] = everything since [close] (the last one, null = never closed). */
        fun of(close: CashMovementEntity?, moves: List<CashMovementEntity>, sales: Long, refunds: Long): CashState {
            fun sum(k: CashKind) = moves.filter { it.cashKind == k }.sumOf { it.amount }
            return CashState(close?.at ?: 0L, sum(CashKind.FLOAT), sales, refunds, sum(CashKind.IN), sum(CashKind.OUT),
                opened = moves.any { it.cashKind == CashKind.FLOAT }, left = close?.leftForNext ?: 0L)
        }
    }
}
