package cz.flos.pos.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface CatalogDao {
    @Query("SELECT * FROM categories ORDER BY sortOrder, name")
    fun categories(): Flow<List<CategoryEntity>>

    @Query("SELECT * FROM products WHERE active = 1 ORDER BY sortOrder, name")
    fun products(): Flow<List<ProductEntity>>

    @Upsert
    suspend fun upsertCategory(c: CategoryEntity): Long

    @Query("DELETE FROM categories WHERE id = :id")
    suspend fun deleteCategory(id: Long)

    @Query("UPDATE products SET categoryId = NULL WHERE categoryId = :categoryId")
    suspend fun clearCategory(categoryId: Long)

    @Upsert
    suspend fun upsertProduct(p: ProductEntity): Long

    /** Products are hidden rather than deleted so old receipts keep their history. */
    @Query("UPDATE products SET active = 0 WHERE id = :id")
    suspend fun deactivateProduct(id: Long)

    @Query("SELECT * FROM products WHERE remoteId = :remoteId LIMIT 1")
    suspend fun productByRemote(remoteId: Long): ProductEntity?

    @Query("SELECT * FROM categories WHERE remoteId = :remoteId LIMIT 1")
    suspend fun categoryByRemote(remoteId: Long): CategoryEntity?

    /** Every product, also hidden ones, so statistics can name the category of old sales. */
    @Query("SELECT * FROM products")
    suspend fun allProducts(): List<ProductEntity>

    @Query("SELECT COUNT(*) FROM products")
    suspend fun productCount(): Int

    /** Changed on this till, to send to the back office. */
    @Query("SELECT * FROM products WHERE dirty = 1")
    suspend fun dirtyProducts(): List<ProductEntity>

    @Query("SELECT * FROM categories WHERE dirty = 1")
    suspend fun dirtyCategories(): List<CategoryEntity>

    @Query("SELECT * FROM categories")
    suspend fun allCategories(): List<CategoryEntity>

    @Query("UPDATE products SET dirty = 0, remoteId = :remoteId WHERE id = :id AND updatedAt = :updatedAt")
    suspend fun productSent(id: Long, remoteId: Long, updatedAt: Long)

    @Query("UPDATE categories SET dirty = 0, remoteId = :remoteId WHERE id = :id AND updatedAt = :updatedAt")
    suspend fun categorySent(id: Long, remoteId: Long, updatedAt: Long)

    /** Every product made on this till that the back office does not have yet, to send it once. */
    @Query("UPDATE products SET dirty = 1, updatedAt = :now WHERE remoteId IS NULL")
    suspend fun markLocalProductsForUpload(now: Long)

    @Query("UPDATE categories SET dirty = 1, updatedAt = :now WHERE remoteId IS NULL")
    suspend fun markLocalCategoriesForUpload(now: Long)
}

@Dao
interface SalesDao {
    @Insert
    suspend fun insertSale(s: SaleEntity): Long

    @Insert
    suspend fun insertItems(items: List<SaleItemEntity>)

    @Transaction
    suspend fun insert(sale: SaleEntity, items: List<SaleItemEntity>): Long {
        val id = insertSale(sale)
        insertItems(items.map { it.copy(saleId = id) })
        return id
    }

    @Update
    suspend fun update(s: SaleEntity)

    /** Gives an open order its QR variable symbol, unless it already has one; nothing else on the order changes. */
    @Query("UPDATE sales SET variableSymbol = :vs WHERE id = :id AND variableSymbol IS NULL AND status = 'OPEN'")
    suspend fun setOpenSymbol(id: Long, vs: String)

    @Transaction
    @Query("SELECT * FROM sales ORDER BY createdAt DESC LIMIT :limit")
    fun recent(limit: Int = 300): Flow<List<SaleWithItems>>

    /** Paid (and stornoed) sales of a period, for reports. Open and cancelled orders are left out. */
    @Transaction
    @Query("SELECT * FROM sales WHERE status = 'PAID' AND createdAt >= :from AND createdAt < :to ORDER BY createdAt")
    suspend fun between(from: Long, to: Long): List<SaleWithItems>

    /**
     * Paid sales that were opened or paid in [from, to): the day close puts each on the day it was opened
     * (a parked bill or an order paid on a later day still belongs to its own day).
     */
    @Transaction
    @Query("SELECT * FROM sales WHERE status = 'PAID' AND ((createdAt >= :from AND createdAt < :to) OR (openedAt >= :from AND openedAt < :to)) ORDER BY createdAt")
    suspend fun touching(from: Long, to: Long): List<SaleWithItems>

    /** Receipts cancelled (storno) in [from, to), whenever they were paid: the cash went back on that day. */
    @Transaction
    @Query("SELECT * FROM sales WHERE status = 'PAID' AND cancelled = 1 AND cancelledAt >= :from AND cancelledAt < :to")
    suspend fun cancelledBetween(from: Long, to: Long): List<SaleWithItems>

    /** Paid sales of the bills opened in [from, to), whenever they were paid: the same day as in the day close. */
    @Transaction
    @Query("SELECT * FROM sales WHERE status = 'PAID' AND COALESCE(openedAt, createdAt) >= :from AND COALESCE(openedAt, createdAt) < :to ORDER BY createdAt")
    suspend fun ofDays(from: Long, to: Long): List<SaleWithItems>

    /** When the first receipt in [from]..[to] was paid. */
    @Query("SELECT MIN(createdAt) FROM sales WHERE status = 'PAID' AND createdAt >= :from AND createdAt <= :to")
    suspend fun firstPaid(from: Long, to: Long): Long?

    /** The bill that carries this QR variable symbol, newest first. */
    @Query("SELECT * FROM sales WHERE variableSymbol = :vs ORDER BY createdAt DESC LIMIT 1")
    suspend fun bySymbol(vs: String): SaleEntity?

    /** A web order since [since] by its WEB number in the note ("WEB 57 · Rozvoz…"), newest first. */
    @Query("SELECT * FROM sales WHERE note LIKE 'WEB ' || :id || ' %' AND COALESCE(openedAt, createdAt) >= :since ORDER BY createdAt DESC LIMIT 1")
    suspend fun webOrder(id: String, since: Long): SaleEntity?

    /** Erases a bill and its items (only for parked bills that were never paid: no receipt, nothing in EET). */
    @Query("DELETE FROM sales WHERE id = :id AND status != 'PAID'")
    suspend fun deleteUnpaidSale(id: Long)

    @Query("SELECT status FROM sales WHERE id = :id")
    suspend fun statusOf(id: Long): String?

    @Transaction
    suspend fun eraseUnpaid(id: Long) {
        val status = statusOf(id) ?: return
        if (status == SaleStatus.PAID.name) return
        deleteItems(id)
        deleteUnpaidSale(id)
    }

    /** Every bill opened in a period (the day of the day close), newest first, for the history screen. Open orders are always included. */
    @Transaction
    @Query("SELECT * FROM sales WHERE (COALESCE(openedAt, createdAt) >= :from AND COALESCE(openedAt, createdAt) < :to) OR status = 'OPEN' ORDER BY createdAt DESC")
    fun history(from: Long, to: Long): Flow<List<SaleWithItems>>

    @Transaction
    @Query("SELECT * FROM sales WHERE status = 'OPEN' ORDER BY createdAt")
    fun openOrders(): Flow<List<SaleWithItems>>

    @Transaction
    @Query("SELECT * FROM sales WHERE status = 'OPEN' ORDER BY createdAt")
    suspend fun openOrderList(): List<SaleWithItems>

    /** Bills parked in [from, to) that were paid or cancelled since. */
    @Query("SELECT * FROM sales WHERE parkedNumber IS NOT NULL AND status != 'OPEN' AND COALESCE(openedAt, createdAt) >= :from AND COALESCE(openedAt, createdAt) < :to")
    suspend fun parkedBetween(from: Long, to: Long): List<SaleEntity>

    /** Parked bills cancelled since [from] (createdAt is the moment of cancelling), newest first, for T-Park. */
    @Transaction
    @Query("SELECT * FROM sales WHERE parkedNumber IS NOT NULL AND status = 'VOID' AND createdAt >= :from ORDER BY createdAt DESC")
    fun cancelledParkedSince(from: Long): Flow<List<SaleWithItems>>

    /** Cash received for sales paid after [since] (cash is rounded to whole crowns). */
    @Query("SELECT COALESCE(SUM(CASE WHEN paymentParts IS NULL THEN received + tip ELSE cashPart END), 0) FROM sales WHERE status = 'PAID' AND (payment = 'CASH' OR paymentParts IS NOT NULL) AND createdAt > :since")
    fun cashReceivedSince(since: Long): Flow<Long>

    /** Cash paid back for cash receipts voided after [since]. */
    @Query("SELECT COALESCE(SUM(CASE WHEN paymentParts IS NULL THEN received + tip ELSE cashPart END), 0) FROM sales WHERE status = 'PAID' AND (payment = 'CASH' OR paymentParts IS NOT NULL) AND cancelled = 1 AND cancelledAt > :since")
    fun cashRefundedSince(since: Long): Flow<Long>

    @Query("SELECT * FROM products WHERE active = 1 AND barcode = :code LIMIT 1")
    suspend fun productByBarcode(code: String): ProductEntity?

    @Query("DELETE FROM sale_items WHERE saleId = :saleId")
    suspend fun deleteItems(saleId: Long)

    /** Replaces the items of an open order after it was changed in the cart. */
    @Transaction
    suspend fun replace(sale: SaleEntity, items: List<SaleItemEntity>) {
        update(sale)
        deleteItems(sale.id)
        insertItems(items.map { it.copy(id = 0, saleId = sale.id) })
    }

    /** Paid sales for the back office: not yet sent, or recent enough that they may have changed (storno, EET). */
    @Transaction
    @Query("SELECT * FROM sales WHERE status = 'PAID' AND (uploaded = 0 OR createdAt > :recent) ORDER BY createdAt LIMIT 500")
    suspend fun toUpload(recent: Long): List<SaleWithItems>

    /** Receipts already sent, page by page, for the one-time correction in the back office. */
    @Transaction
    @Query("SELECT * FROM sales WHERE status = 'PAID' AND uploaded = 1 AND id > :after ORDER BY id LIMIT 300")
    suspend fun uploadedAfter(after: Long): List<SaleWithItems>

    @Query("UPDATE sales SET uploaded = 1 WHERE id IN (:ids)")
    suspend fun markUploaded(ids: List<Long>)

    /** Refunds already made for a receipt, so the same item cannot be returned twice. */
    @Transaction
    @Query("SELECT * FROM sales WHERE refundOf = :saleId AND cancelled = 0")
    suspend fun refundsOf(saleId: Long): List<SaleWithItems>

    @Transaction
    @Query("SELECT * FROM sales WHERE id = :id")
    suspend fun get(id: Long): SaleWithItems?

    /**
     * Finds receipts in a period by receipt or order number, amount (in haléře), variable symbol, item name,
     * note, table, cashier or customer. Newest first, at most [limit].
     */
    @Transaction
    @Query(
        """SELECT * FROM sales WHERE COALESCE(openedAt, createdAt) >= :from AND COALESCE(openedAt, createdAt) < :to AND (
            number LIKE '%' || :text || '%' OR stornoNumber LIKE '%' || :text || '%'
            OR CAST(orderNumber AS TEXT) = :text OR variableSymbol LIKE '%' || :text || '%'
            OR note LIKE '%' || :text || '%' OR cashier LIKE '%' || :text || '%' OR tableName LIKE '%' || :text || '%'
            OR (:amount IS NOT NULL AND (received = :amount OR total = :amount OR received = -:amount))
            OR id IN (SELECT saleId FROM sale_items WHERE name LIKE '%' || :text || '%')
            OR customerId IN (SELECT id FROM customers WHERE name LIKE '%' || :text || '%' OR phone LIKE '%' || :text || '%' OR cardCode = :text)
        ) ORDER BY createdAt DESC LIMIT :limit"""
    )
    fun search(text: String, amount: Long?, from: Long, to: Long, limit: Int = 500): Flow<List<SaleWithItems>>
}
