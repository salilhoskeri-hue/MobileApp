package com.supplytrack.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Follows an order from quote to payment through the real database. */
@RunWith(AndroidJUnit4::class)
class OrderFlowTest {
    private lateinit var db: AppDatabase
    private lateinit var repository: SupplyRepository

    @Before
    fun open() {
        val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        repository = SupplyRepository(db)
    }

    @After
    fun close() = db.close()

    private fun assertRefused(block: suspend () -> Unit) {
        assertThrows(SupplyException::class.java) { runBlocking { block() } }
    }

    private suspend fun orderFor120(): Long {
        repository.saveProduct(Product(sku = "B-1", name = "Bolts"), openingStock = 5)
        val product = repository.allProducts.first().single()
        val comparison = repository.createComparison(product.id, 100, "EUR")
        repository.saveQuote(
            Quote(
                comparisonId = comparison, supplier = "Acme", packPrice = 54.0, unitsPerPack = 12, minimumOrder = 120,
                currency = "EUR", delivery = 25.0, leadTimeDays = 14,
            )
        )
        assertRefused { repository.createOrderFromChosenQuote(comparison) }
        repository.chooseQuote(comparison, repository.allComparisons.first().single().quotes.single().id, "")
        val order = repository.createOrderFromChosenQuote(comparison)
        assertEquals("Asking twice must not order twice", order, repository.createOrderFromChosenQuote(comparison))
        assertEquals(1, repository.allShipments.first().size)
        return order
    }

    private fun invoice(order: Long, number: String, quantity: Int) = Invoice(
        shipmentId = order, supplier = "", number = number, currency = "EUR", quantity = quantity, unitPrice = 4.5, createdAt = 0,
    )

    @Test
    fun deliveriesInPartsAddStockOnceAndCanCloseShort() = runBlocking {
        val order = orderFor120()
        val created = repository.shipment(order).first()!!.shipment
        assertEquals(120, created.quantity)
        assertEquals(4.5, created.unitPrice!!, 1e-9)
        assertEquals(null, created.otherCharges)

        assertRefused { repository.receiveDelivery(order, 60, "") }
        repository.updateShipmentStatus(order, ShipmentStatus.IN_TRANSIT)
        assertRefused { repository.updateShipmentStatus(order, ShipmentStatus.DELIVERED) }
        assertRefused { repository.receiveDelivery(order, 0, "") }
        repository.receiveDelivery(order, 60, "First van")
        repository.receiveDelivery(order, 50, "")
        assertEquals(ShipmentStatus.IN_TRANSIT, repository.shipment(order).first()!!.shipment.status)
        repository.closeShort(order)

        val closed = repository.shipment(order).first()!!
        assertEquals(ShipmentStatus.DELIVERED, closed.shipment.status)
        assertEquals(110, closed.receivedQuantity)
        assertEquals(115, repository.allProducts.first().single().quantity)
        assertRefused { repository.receiveDelivery(order, 10, "") }
    }

    @Test
    fun aSuggestionIsOrderedOnlyOnce() = runBlocking {
        repository.saveSupplier(Supplier(name = "Acme", leadTimeDays = 5))
        val supplier = repository.allSuppliers.first().single()
        repository.saveProduct(Product(sku = "N-1", name = "Nuts", reorderPoint = 30, supplierId = supplier.id), openingStock = 18)
        val suggestion = repository.reorderPlan.first().suggestions.single()
        assertEquals(13, suggestion.quantity)

        val order = repository.shipment(repository.orderSuggestion(suggestion, 13)).first()!!.shipment
        assertEquals("Acme", order.partner)
        assertEquals("No price was agreed, so none is made up", null, order.unitPrice)
        assertRefused { repository.orderSuggestion(suggestion, 13) }

        val plan = repository.reorderPlan.first()
        assertEquals(0, plan.suggestions.size)
        assertEquals(13, plan.covered.single().position.onOrder)
    }

    @Test
    fun invoicesAreCheckedBeforePayment() = runBlocking {
        val order = orderFor120()
        repository.updateShipmentStatus(order, ShipmentStatus.IN_TRANSIT)
        repository.receiveDelivery(order, 110, "")

        val tooMany = repository.saveInvoice(invoice(order, "INV-1", 120))
        assertRefused { repository.payInvoice(tooMany, "") }
        assertRefused { repository.saveInvoice(invoice(order, " inv-1 ", 110)) }

        // The supplier corrects it. Once that is paid, the first one can't slip through as well.
        repository.disputeInvoice(tooMany, "10 not received")
        val corrected = repository.saveInvoice(invoice(order, "INV-2", 110))
        repository.payInvoice(corrected, "")
        assertEquals(InvoiceStatus.PAID, repository.getInvoice(corrected)!!.status)
        assertRefused { repository.deleteInvoice(corrected) }
        repository.reopenInvoice(tooMany)
        assertRefused { repository.payInvoice(tooMany, "") }
    }
}
