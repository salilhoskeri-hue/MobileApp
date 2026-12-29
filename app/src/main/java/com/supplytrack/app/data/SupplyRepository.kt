package com.supplytrack.app.data

import android.database.sqlite.SQLiteConstraintException
import androidx.room.withTransaction
import com.supplytrack.app.domain.InvoiceRules
import com.supplytrack.app.domain.MatchOutcome
import com.supplytrack.app.domain.OrderFromQuote
import com.supplytrack.app.domain.OrderRules
import com.supplytrack.app.domain.ReceiptRules
import com.supplytrack.app.domain.ReorderPlan
import com.supplytrack.app.domain.ReorderRules
import com.supplytrack.app.domain.ReorderSuggestion
import com.supplytrack.app.domain.ShipmentRules
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.time.LocalDate

class SupplyException(message: String) : Exception(message)

class SupplyRepository(
    private val db: AppDatabase,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val suppliers = db.supplierDao()
    private val products = db.productDao()
    private val shipments = db.shipmentDao()
    private val movements = db.stockMovementDao()
    private val quotes = db.quoteDao()
    private val receipts = db.receiptDao()
    private val invoices = db.invoiceDao()

    val allSuppliers: Flow<List<Supplier>> = suppliers.observeAll()
    val allProducts: Flow<List<Product>> = products.observeAll()
    val allShipments: Flow<List<ShipmentDetails>> = shipments.observeAllDetails()
    val allComparisons: Flow<List<ComparisonDetails>> = quotes.observeAllDetails()
    val allInvoices: Flow<List<Invoice>> = invoices.observeAll()

    fun product(id: Long): Flow<Product?> = products.observe(id)
    fun movementsFor(productId: Long): Flow<List<StockMovement>> = movements.observeForProduct(productId)

    suspend fun getProduct(id: Long): Product? = products.get(id)
    suspend fun getSupplier(id: Long): Supplier? = suppliers.get(id)

    // --- Suppliers ---

    suspend fun saveSupplier(supplier: Supplier) {
        if (supplier.id == 0L) suppliers.insert(supplier) else suppliers.update(supplier)
    }

    suspend fun deleteSupplier(supplier: Supplier) = suppliers.delete(supplier)

    // --- Products ---

    /**
     * Inserts or updates a product. For a new product, [openingStock] is recorded as its
     * first stock movement. For an existing product the stored quantity is kept: stock only
     * changes through [adjustStock] or shipments so every change is logged.
     */
    suspend fun saveProduct(product: Product, openingStock: Int = 0) {
        try {
            db.withTransaction {
                if (product.id == 0L) {
                    val id = products.insert(product.copy(quantity = openingStock))
                    if (openingStock != 0) {
                        movements.insert(StockMovement(productId = id, delta = openingStock, reason = "Opening stock", timestamp = clock()))
                    }
                } else {
                    val current = products.get(product.id) ?: throw SupplyException("Product no longer exists")
                    products.update(product.copy(quantity = current.quantity))
                }
            }
        } catch (e: SQLiteConstraintException) {
            throw SupplyException("SKU \"${product.sku}\" is already in use")
        }
    }

    suspend fun deleteProduct(product: Product) = products.delete(product)

    suspend fun adjustStock(productId: Long, delta: Int, reason: String) {
        if (delta == 0) return
        db.withTransaction { applyStockChange(productId, delta, reason) }
    }

    private suspend fun applyStockChange(productId: Long, delta: Int, reason: String) {
        val product = products.get(productId) ?: throw SupplyException("Product no longer exists")
        if (product.quantity + delta < 0) {
            throw SupplyException("Not enough stock: ${product.quantity} ${product.unit} on hand")
        }
        products.adjustQuantity(productId, delta)
        movements.insert(StockMovement(productId = productId, delta = delta, reason = reason, timestamp = clock()))
    }

    // --- Shipments ---

    suspend fun createShipment(
        type: ShipmentType,
        productId: Long,
        quantity: Int,
        partner: String,
        expectedAt: Long?,
    ) {
        db.withTransaction {
            val prefix = if (type == ShipmentType.INBOUND) "PO" else "SO"
            val reference = "$prefix-%05d".format(shipments.nextId())
            val now = clock()
            shipments.insert(
                Shipment(
                    reference = reference,
                    type = type,
                    productId = productId,
                    quantity = quantity,
                    partner = partner,
                    createdAt = now,
                    expectedAt = expectedAt,
                )
            )
        }
    }

    /** Moves a shipment to [target], applying any stock change the transition implies. */
    suspend fun updateShipmentStatus(shipmentId: Long, target: ShipmentStatus) {
        db.withTransaction {
            val shipment = shipments.get(shipmentId) ?: throw SupplyException("Shipment no longer exists")
            if (!ShipmentRules.canTransition(shipment.status, target)) {
                throw SupplyException("Cannot move ${shipment.reference} from ${shipment.status} to $target")
            }
            if (shipment.type == ShipmentType.INBOUND && target == ShipmentStatus.DELIVERED) {
                throw SupplyException("Record what arrived to deliver ${shipment.reference}")
            }
            val delta = ShipmentRules.stockDelta(shipment.type, shipment.status, target, shipment.quantity)
            if (delta != 0) {
                applyStockChange(shipment.productId, delta, "Shipment ${shipment.reference}")
            }
            shipments.update(shipment.copy(status = target, updatedAt = clock()))
        }
    }

    // --- Purchase orders: agreed terms ---

    /** Returns the id of the order for the comparison's chosen quote, creating it if there is no live one. */
    suspend fun createOrderFromChosenQuote(comparisonId: Long): Long = db.withTransaction {
        val comparison = quotes.getComparison(comparisonId) ?: throw SupplyException("This comparison no longer exists")
        val quote = comparison.chosenQuoteId?.let { quotes.getQuote(it) }
            ?: throw SupplyException("Choose a quote before creating an order")
        shipments.findOrderForQuote(quote.id) ?: run {
            val now = clock()
            val result = OrderRules.fromQuote(quote, comparison.quantity, LocalDate.now().toEpochDay(), now)
            val draft = when (result) {
                is OrderFromQuote.Ready -> result.draft
                is OrderFromQuote.Refused -> throw SupplyException(result.message)
            }
            shipments.insert(
                Shipment(
                    reference = "PO-%05d".format(shipments.nextId()),
                    type = ShipmentType.INBOUND,
                    productId = comparison.productId,
                    quantity = draft.quantity,
                    partner = draft.supplier,
                    createdAt = now,
                    expectedAt = draft.expectedAt,
                    unitPrice = draft.unitPrice,
                    currency = draft.currency,
                    deliveryCharge = draft.deliveryCharge,
                    otherCharges = draft.otherCharges,
                    quoteId = quote.id,
                )
            )
        }
    }

    suspend fun setTerms(
        shipmentId: Long,
        unitPrice: Double,
        currency: String,
        deliveryCharge: Double?,
        otherCharges: Double?,
    ) {
        db.withTransaction {
            val order = shipments.get(shipmentId) ?: throw SupplyException("This order no longer exists")
            if (!OrderRules.canEditTerms(order)) {
                throw SupplyException("The terms of ${order.reference} can no longer be changed")
            }
            shipments.update(
                order.copy(
                    unitPrice = unitPrice,
                    currency = currency,
                    deliveryCharge = deliveryCharge,
                    otherCharges = otherCharges,
                    updatedAt = clock(),
                )
            )
        }
    }

    fun shipment(id: Long): Flow<ShipmentDetails?> = shipments.observeDetails(id)

    fun orderForComparison(comparisonId: Long): Flow<Long?> = shipments.observeOrderForComparison(comparisonId)

    // --- Reorder suggestions ---

    val reorderPlan: Flow<ReorderPlan> =
        combine(allProducts, allSuppliers, allShipments, movements.observeAll(), allComparisons) { p, s, sh, m, c ->
            ReorderRules.plan(p, s, sh, m, c, clock(), LocalDate.now().toEpochDay())
        }

    /** Turns a suggestion into a pending purchase order for [quantity] units and returns its id. */
    suspend fun orderSuggestion(suggestion: ReorderSuggestion, quantity: Int): Long = db.withTransaction {
        val product = products.get(suggestion.product.id) ?: throw SupplyException("Product no longer exists")
        if (shipments.quantityOnOrder(product.id) != suggestion.position.onOrder) {
            throw SupplyException("Orders for ${product.name} have changed. Check the suggestion again.")
        }
        val offer = suggestion.offer
            ?: throw SupplyException("No supplier is known for ${product.name}. Add one before ordering.")
        val now = clock()
        val draft = when (val result = ReorderRules.draft(offer, quantity, now)) {
            is OrderFromQuote.Ready -> result.draft
            is OrderFromQuote.Refused -> throw SupplyException(result.message)
        }
        shipments.insert(
            Shipment(
                reference = "PO-%05d".format(shipments.nextId()),
                type = ShipmentType.INBOUND,
                productId = product.id,
                quantity = draft.quantity,
                partner = draft.supplier,
                createdAt = now,
                expectedAt = draft.expectedAt,
                // From the offer, not the draft: an unknown price must be stored as null.
                unitPrice = offer.unitPrice,
                currency = offer.currency,
                deliveryCharge = draft.deliveryCharge,
                otherCharges = draft.otherCharges,
            )
        )
    }

    // --- Purchase orders: deliveries ---

    fun receiptsFor(shipmentId: Long): Flow<List<ShipmentReceipt>> = receipts.observeForShipment(shipmentId)

    /** Records one delivery against a purchase order and returns the total received so far. */
    suspend fun receiveDelivery(shipmentId: Long, quantity: Int, note: String): Int =
        db.withTransaction {
            val shipment = shipments.get(shipmentId) ?: throw SupplyException("Shipment no longer exists")
            val received = receipts.totalReceived(shipmentId)
            ReceiptRules.receiveProblem(shipment.type, shipment.status, received, quantity)
                ?.let { throw SupplyException(it) }
            val now = clock()
            receipts.insert(
                ShipmentReceipt(shipmentId = shipmentId, quantity = quantity, receivedAt = now, note = note.trim())
            )
            applyStockChange(shipment.productId, quantity, "Shipment ${shipment.reference}")
            val total = received + quantity
            val status = ReceiptRules.statusAfterReceiving(shipment.quantity, total)
            shipments.update(shipment.copy(status = status, updatedAt = now))
            total
        }

    /** Marks a purchase order delivered although not all of it arrived. Stock is unchanged. */
    suspend fun closeShort(shipmentId: Long) {
        db.withTransaction {
            val shipment = shipments.get(shipmentId) ?: throw SupplyException("Shipment no longer exists")
            ReceiptRules.closeShortProblem(shipment.type, shipment.status)?.let { throw SupplyException(it) }
            shipments.update(shipment.copy(status = ShipmentStatus.DELIVERED, updatedAt = clock()))
        }
    }

    // --- Invoices ---

    suspend fun getInvoice(id: Long): Invoice? = invoices.get(id)

    /** Adds the invoice (id 0) or changes it, and returns its id. */
    suspend fun saveInvoice(invoice: Invoice): Long {
        val number = invoice.number.trim()
        if (number.isEmpty()) throw SupplyException("Enter the invoice number")
        var supplier = ""
        try {
            return db.withTransaction {
                val order = shipments.get(invoice.shipmentId) ?: throw SupplyException("This order no longer exists")
                if (order.type != ShipmentType.INBOUND) {
                    throw SupplyException("Invoices can only be added to purchase orders")
                }
                if (order.currency != null && invoice.currency != order.currency) {
                    throw SupplyException("This order was agreed in ${order.currency}, so the invoice must be in ${order.currency}")
                }
                supplier = order.partner
                if (invoice.id == 0L) {
                    invoices.insert(
                        invoice.copy(
                            supplier = supplier,
                            number = number,
                            createdAt = clock(),
                            status = InvoiceStatus.OPEN,
                            reason = "",
                            paidAt = null,
                        )
                    )
                } else {
                    val current = unpaidInvoice(invoice.id, "A paid invoice can't be changed")
                    invoices.update(
                        current.copy(
                            supplier = supplier,
                            number = number,
                            currency = invoice.currency,
                            quantity = invoice.quantity,
                            unitPrice = invoice.unitPrice,
                            delivery = invoice.delivery,
                            otherCharges = invoice.otherCharges,
                            dueEpochDay = invoice.dueEpochDay,
                        )
                    )
                    current.id
                }
            }
        } catch (e: SQLiteConstraintException) {
            throw SupplyException("Invoice \"$number\" from $supplier is already recorded")
        }
    }

    suspend fun disputeInvoice(id: Long, reason: String) {
        if (reason.isBlank()) throw SupplyException("Say why you're disputing this invoice")
        db.withTransaction {
            val invoice = unpaidInvoice(id, "A paid invoice can't be disputed")
            invoices.update(invoice.copy(status = InvoiceStatus.DISPUTED, reason = reason.trim()))
        }
    }

    suspend fun reopenInvoice(id: Long) {
        db.withTransaction {
            val invoice = unpaidInvoice(id, "This invoice is already paid")
            if (invoice.status == InvoiceStatus.DISPUTED) {
                invoices.update(invoice.copy(status = InvoiceStatus.OPEN, reason = ""))
            }
        }
    }

    /** Records a payment made elsewhere. An invoice that doesn't match needs a [reason]. */
    suspend fun payInvoice(id: Long, reason: String) {
        db.withTransaction {
            val invoice = unpaidInvoice(id, "This invoice is already marked as paid")
            if (invoice.status == InvoiceStatus.DISPUTED) {
                throw SupplyException("Reopen this disputed invoice before marking it as paid")
            }
            val order = shipments.get(invoice.shipmentId) ?: throw SupplyException("This order no longer exists")
            val product = products.get(order.productId) ?: throw SupplyException("Product no longer exists")
            val details = ShipmentDetails(order, product.name, product.sku, product.unit, receipts.totalReceived(order.id))
            val matched =
                InvoiceRules.check(invoice, details, invoices.forShipment(order.id)).outcome == MatchOutcome.MATCHED
            if (!matched && reason.isBlank()) {
                throw SupplyException("This invoice doesn't match yet. Say why you're paying it.")
            }
            invoices.update(
                invoice.copy(status = InvoiceStatus.PAID, reason = if (matched) "" else reason.trim(), paidAt = clock())
            )
        }
    }

    suspend fun deleteInvoice(id: Long) {
        db.withTransaction {
            invoices.delete(unpaidInvoice(id, "A paid invoice can't be deleted"))
        }
    }

    private suspend fun unpaidInvoice(id: Long, paidMessage: String): Invoice {
        val invoice = invoices.get(id) ?: throw SupplyException("This invoice no longer exists")
        if (invoice.status == InvoiceStatus.PAID) throw SupplyException(paidMessage)
        return invoice
    }

    // --- Quote comparisons ---

    fun comparison(id: Long): Flow<ComparisonDetails?> = quotes.observeDetails(id)

    suspend fun getComparison(id: Long): QuoteComparison? = quotes.getComparison(id)
    suspend fun getQuote(id: Long): Quote? = quotes.getQuote(id)

    suspend fun createComparison(productId: Long, quantity: Int, currency: String): Long =
        quotes.insertComparison(
            QuoteComparison(productId = productId, quantity = quantity, currency = currency, createdAt = clock())
        )

    suspend fun setComparisonQuantity(id: Long, quantity: Int) = quotes.setQuantity(id, quantity)

    suspend fun deleteComparison(id: Long) = quotes.deleteComparison(id)

    suspend fun saveQuote(quote: Quote) {
        if (quote.id == 0L) quotes.insertQuote(quote) else quotes.updateQuote(quote)
    }

    /** Deletes a quote, and clears the comparison's choice if this was the chosen one. */
    suspend fun deleteQuote(quote: Quote) {
        db.withTransaction {
            if (quotes.getComparison(quote.comparisonId)?.chosenQuoteId == quote.id) {
                quotes.setChoice(quote.comparisonId, null, "")
            }
            quotes.deleteQuote(quote)
        }
    }

    suspend fun chooseQuote(comparisonId: Long, quoteId: Long, reason: String) =
        quotes.setChoice(comparisonId, quoteId, reason)

    // --- Sample data ---

    suspend fun seedIfEmpty() {
        if (products.count() > 0 || suppliers.count() > 0) return
        SampleData.seed(this, clock())
    }

    internal suspend fun insertSeedSupplier(supplier: Supplier): Long = suppliers.insert(supplier)
    internal suspend fun insertSeedProduct(product: Product): Long = products.insert(product)
    internal suspend fun insertSeedComparison(comparison: QuoteComparison): Long = quotes.insertComparison(comparison)
    internal suspend fun insertSeedQuote(quote: Quote): Long = quotes.insertQuote(quote)
    internal suspend fun insertSeedShipment(shipment: Shipment): Long = shipments.insert(shipment)
    internal suspend fun <R> inTransaction(block: suspend () -> R): R = db.withTransaction(block)
}
