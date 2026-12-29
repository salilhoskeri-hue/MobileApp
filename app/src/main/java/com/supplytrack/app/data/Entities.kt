package com.supplytrack.app.data

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

enum class ShipmentType { INBOUND, OUTBOUND }

enum class ShipmentStatus { PENDING, IN_TRANSIT, DELIVERED, CANCELLED }

@Entity(tableName = "suppliers")
data class Supplier(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val contactName: String = "",
    val email: String = "",
    val phone: String = "",
    val leadTimeDays: Int = 7,
)

@Entity(
    tableName = "products",
    indices = [Index(value = ["sku"], unique = true), Index("supplierId")],
    foreignKeys = [
        ForeignKey(
            entity = Supplier::class,
            parentColumns = ["id"],
            childColumns = ["supplierId"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
)
data class Product(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sku: String,
    val name: String,
    val category: String = "",
    val unit: String = "pcs",
    val quantity: Int = 0,
    val reorderPoint: Int = 0,
    val unitCost: Double = 0.0,
    val location: String = "",
    val supplierId: Long? = null,
)

fun Product.isLowStock(): Boolean = quantity <= reorderPoint

@Entity(
    tableName = "shipments",
    indices = [Index("productId")],
    foreignKeys = [
        ForeignKey(
            entity = Product::class,
            parentColumns = ["id"],
            childColumns = ["productId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class Shipment(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val reference: String,
    val type: ShipmentType,
    val productId: Long,
    val quantity: Int,
    /** Supplier name for inbound shipments, customer name for outbound ones. */
    val partner: String,
    val status: ShipmentStatus = ShipmentStatus.PENDING,
    val createdAt: Long,
    val updatedAt: Long = createdAt,
    val expectedAt: Long? = null,
    /** Agreed price per unit, in [currency]. Null on outbound shipments and orders with no agreed price. */
    val unitPrice: Double? = null,
    /** ISO 4217 code of the agreed amounts. Set whenever [unitPrice] is. */
    val currency: String? = null,
    /** Agreed charges for the whole order. Null means not agreed, which is different from zero. */
    val deliveryCharge: Double? = null,
    val otherCharges: Double? = null,
    /** The quote this order was made from. The quote may since have been deleted. */
    val quoteId: Long? = null,
)

/** A shipment joined with the product it carries, for list screens. */
data class ShipmentDetails(
    @Embedded val shipment: Shipment,
    @ColumnInfo(name = "productName") val productName: String,
    @ColumnInfo(name = "productSku") val productSku: String,
    @ColumnInfo(name = "productUnit") val productUnit: String,
    /** Total of the shipment's receipts. Always zero for outbound shipments. */
    @ColumnInfo(name = "receivedQuantity") val receivedQuantity: Int,
)

/** Goods that arrived against a purchase order. An order can arrive in several deliveries. */
@Entity(
    tableName = "shipment_receipts",
    indices = [Index("shipmentId")],
    foreignKeys = [
        ForeignKey(
            entity = Shipment::class,
            parentColumns = ["id"],
            childColumns = ["shipmentId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class ShipmentReceipt(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val shipmentId: Long,
    val quantity: Int,
    val receivedAt: Long,
    val note: String = "",
)

enum class InvoiceStatus { OPEN, DISPUTED, PAID }

/** A supplier's invoice for one purchase order. Amounts are in [currency] and exclude VAT. */
@Entity(
    tableName = "invoices",
    indices = [Index("shipmentId"), Index(value = ["supplier", "number"], unique = true)],
    foreignKeys = [
        ForeignKey(
            entity = Shipment::class,
            parentColumns = ["id"],
            childColumns = ["shipmentId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class Invoice(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val shipmentId: Long,
    /** Copied from the order, so that one supplier can't bill the same invoice number twice. */
    @ColumnInfo(collate = ColumnInfo.NOCASE) val supplier: String,
    @ColumnInfo(collate = ColumnInfo.NOCASE) val number: String,
    val currency: String,
    val quantity: Int,
    val unitPrice: Double,
    /** Charges billed on this invoice. Zero when it has none. */
    val delivery: Double = 0.0,
    val otherCharges: Double = 0.0,
    val dueEpochDay: Long? = null,
    val createdAt: Long,
    val status: InvoiceStatus = InvoiceStatus.OPEN,
    /** Why it is disputed, or why it was paid although it didn't match. */
    val reason: String = "",
    val paidAt: Long? = null,
)

/** Audit log of every change to a product's on-hand quantity. */
@Entity(
    tableName = "stock_movements",
    indices = [Index("productId")],
    foreignKeys = [
        ForeignKey(
            entity = Product::class,
            parentColumns = ["id"],
            childColumns = ["productId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class StockMovement(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val productId: Long,
    val delta: Int,
    val reason: String,
    val timestamp: Long,
)

/** A need to buy [quantity] units of a product, for which suppliers have been asked to quote. */
@Entity(
    tableName = "quote_comparisons",
    indices = [Index("productId")],
    foreignKeys = [
        ForeignKey(
            entity = Product::class,
            parentColumns = ["id"],
            childColumns = ["productId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class QuoteComparison(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val productId: Long,
    val quantity: Int,
    /** ISO 4217 code that every quote is converted to. */
    val currency: String,
    val createdAt: Long,
    val chosenQuoteId: Long? = null,
    val chosenReason: String = "",
)

/**
 * One supplier's offer. Amounts are in the quote's own [currency]. A null charge means the
 * supplier didn't state it, which is different from zero (included, or not charged).
 */
@Entity(
    tableName = "quotes",
    indices = [Index("comparisonId")],
    foreignKeys = [
        ForeignKey(
            entity = QuoteComparison::class,
            parentColumns = ["id"],
            childColumns = ["comparisonId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class Quote(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val comparisonId: Long,
    val supplier: String,
    val packPrice: Double,
    val unitsPerPack: Int = 1,
    val currency: String,
    /** Value of one unit of [currency] in the comparison's currency. */
    val exchangeRate: Double = 1.0,
    val rateEpochDay: Long? = null,
    val minimumOrder: Int = 1,
    val delivery: Double? = null,
    val duty: Double? = null,
    val otherCharges: Double? = null,
    val leadTimeDays: Int? = null,
    val paymentTerms: String = "",
    val validUntilEpochDay: Long? = null,
)

/** A comparison with its product and all its quotes. */
data class ComparisonDetails(
    @Embedded val comparison: QuoteComparison,
    @ColumnInfo(name = "productName") val productName: String,
    @ColumnInfo(name = "productSku") val productSku: String,
    @ColumnInfo(name = "productUnit") val productUnit: String,
    @Relation(parentColumn = "id", entityColumn = "comparisonId") val quotes: List<Quote>,
)
