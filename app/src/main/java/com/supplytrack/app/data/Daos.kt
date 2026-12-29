package com.supplytrack.app.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface SupplierDao {
    @Query("SELECT * FROM suppliers ORDER BY name COLLATE NOCASE")
    fun observeAll(): Flow<List<Supplier>>

    @Query("SELECT * FROM suppliers WHERE id = :id")
    suspend fun get(id: Long): Supplier?

    @Query("SELECT COUNT(*) FROM suppliers")
    suspend fun count(): Int

    @Insert
    suspend fun insert(supplier: Supplier): Long

    @Update
    suspend fun update(supplier: Supplier)

    @Delete
    suspend fun delete(supplier: Supplier)
}

@Dao
interface ProductDao {
    @Query("SELECT * FROM products ORDER BY name COLLATE NOCASE")
    fun observeAll(): Flow<List<Product>>

    @Query("SELECT * FROM products WHERE id = :id")
    fun observe(id: Long): Flow<Product?>

    @Query("SELECT * FROM products WHERE id = :id")
    suspend fun get(id: Long): Product?

    @Query("SELECT COUNT(*) FROM products")
    suspend fun count(): Int

    @Insert
    suspend fun insert(product: Product): Long

    @Update
    suspend fun update(product: Product)

    @Delete
    suspend fun delete(product: Product)

    @Query("UPDATE products SET quantity = quantity + :delta WHERE id = :id")
    suspend fun adjustQuantity(id: Long, delta: Int)
}

@Dao
interface ShipmentDao {
    @Query(
        """
        SELECT s.*, p.name AS productName, p.sku AS productSku, p.unit AS productUnit,
            (SELECT IFNULL(SUM(r.quantity), 0) FROM shipment_receipts r WHERE r.shipmentId = s.id) AS receivedQuantity
        FROM shipments s INNER JOIN products p ON p.id = s.productId
        ORDER BY s.createdAt DESC
        """
    )
    fun observeAllDetails(): Flow<List<ShipmentDetails>>

    @Query(
        """
        SELECT s.*, p.name AS productName, p.sku AS productSku, p.unit AS productUnit,
            (SELECT IFNULL(SUM(r.quantity), 0) FROM shipment_receipts r WHERE r.shipmentId = s.id) AS receivedQuantity
        FROM shipments s INNER JOIN products p ON p.id = s.productId
        WHERE s.id = :id
        """
    )
    fun observeDetails(id: Long): Flow<ShipmentDetails?>

    /** The live order made from a quote, if there is one. */
    @Query("SELECT id FROM shipments WHERE quoteId = :quoteId AND status != 'CANCELLED' ORDER BY id LIMIT 1")
    suspend fun findOrderForQuote(quoteId: Long): Long?

    /** As [findOrderForQuote], for a comparison's chosen quote. Null while none is chosen or ordered. */
    @Query(
        """
        SELECT s.id FROM shipments s INNER JOIN quote_comparisons c ON c.chosenQuoteId = s.quoteId
        WHERE c.id = :comparisonId AND s.status != 'CANCELLED' ORDER BY s.id LIMIT 1
        """
    )
    fun observeOrderForComparison(comparisonId: Long): Flow<Long?>

    /** Units still to arrive on a product's open purchase orders. */
    @Query(
        """
        SELECT IFNULL(SUM(MAX(s.quantity - (SELECT IFNULL(SUM(r.quantity), 0) FROM shipment_receipts r WHERE r.shipmentId = s.id), 0)), 0)
        FROM shipments s
        WHERE s.productId = :productId AND s.type = 'INBOUND' AND s.status IN ('PENDING', 'IN_TRANSIT')
        """
    )
    suspend fun quantityOnOrder(productId: Long): Int

    @Query("SELECT * FROM shipments WHERE id = :id")
    suspend fun get(id: Long): Shipment?

    @Query("SELECT IFNULL(MAX(id), 0) + 1 FROM shipments")
    suspend fun nextId(): Long

    @Insert
    suspend fun insert(shipment: Shipment): Long

    @Update
    suspend fun update(shipment: Shipment)
}

@Dao
interface StockMovementDao {
    @Query("SELECT * FROM stock_movements WHERE productId = :productId ORDER BY timestamp DESC, id DESC")
    fun observeForProduct(productId: Long): Flow<List<StockMovement>>

    @Query("SELECT * FROM stock_movements ORDER BY timestamp")
    fun observeAll(): Flow<List<StockMovement>>

    @Insert
    suspend fun insert(movement: StockMovement): Long
}

@Dao
interface QuoteDao {
    @Transaction
    @Query(
        """
        SELECT c.*, p.name AS productName, p.sku AS productSku, p.unit AS productUnit
        FROM quote_comparisons c INNER JOIN products p ON p.id = c.productId
        ORDER BY c.createdAt DESC, c.id DESC
        """
    )
    fun observeAllDetails(): Flow<List<ComparisonDetails>>

    @Transaction
    @Query(
        """
        SELECT c.*, p.name AS productName, p.sku AS productSku, p.unit AS productUnit
        FROM quote_comparisons c INNER JOIN products p ON p.id = c.productId
        WHERE c.id = :id
        """
    )
    fun observeDetails(id: Long): Flow<ComparisonDetails?>

    @Query("SELECT * FROM quote_comparisons WHERE id = :id")
    suspend fun getComparison(id: Long): QuoteComparison?

    @Query("SELECT * FROM quotes WHERE id = :id")
    suspend fun getQuote(id: Long): Quote?

    @Insert
    suspend fun insertComparison(comparison: QuoteComparison): Long

    @Query("UPDATE quote_comparisons SET quantity = :quantity WHERE id = :id")
    suspend fun setQuantity(id: Long, quantity: Int)

    @Query("UPDATE quote_comparisons SET chosenQuoteId = :quoteId, chosenReason = :reason WHERE id = :id")
    suspend fun setChoice(id: Long, quoteId: Long?, reason: String)

    @Query("DELETE FROM quote_comparisons WHERE id = :id")
    suspend fun deleteComparison(id: Long)

    @Insert
    suspend fun insertQuote(quote: Quote): Long

    @Update
    suspend fun updateQuote(quote: Quote)

    @Delete
    suspend fun deleteQuote(quote: Quote)
}

@Dao
interface ReceiptDao {
    @Query("SELECT * FROM shipment_receipts WHERE shipmentId = :shipmentId ORDER BY receivedAt DESC, id DESC")
    fun observeForShipment(shipmentId: Long): Flow<List<ShipmentReceipt>>

    @Query("SELECT IFNULL(SUM(quantity), 0) FROM shipment_receipts WHERE shipmentId = :shipmentId")
    suspend fun totalReceived(shipmentId: Long): Int

    @Insert
    suspend fun insert(receipt: ShipmentReceipt): Long
}

@Dao
interface InvoiceDao {
    @Query("SELECT * FROM invoices ORDER BY createdAt DESC, id DESC")
    fun observeAll(): Flow<List<Invoice>>

    @Query("SELECT * FROM invoices WHERE id = :id")
    suspend fun get(id: Long): Invoice?

    @Query("SELECT * FROM invoices WHERE shipmentId = :shipmentId ORDER BY id")
    suspend fun forShipment(shipmentId: Long): List<Invoice>

    @Insert
    suspend fun insert(invoice: Invoice): Long

    @Update
    suspend fun update(invoice: Invoice)

    @Delete
    suspend fun delete(invoice: Invoice)
}
