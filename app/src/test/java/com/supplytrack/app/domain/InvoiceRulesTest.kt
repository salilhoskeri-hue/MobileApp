package com.supplytrack.app.domain

import com.supplytrack.app.data.Invoice
import com.supplytrack.app.data.InvoiceStatus
import com.supplytrack.app.data.Shipment
import com.supplytrack.app.data.ShipmentDetails
import com.supplytrack.app.data.ShipmentStatus
import com.supplytrack.app.data.ShipmentType
import com.supplytrack.app.domain.MatchOutcome.AWAITING_DELIVERY
import com.supplytrack.app.domain.MatchOutcome.MATCHED
import com.supplytrack.app.domain.MatchOutcome.MISMATCH
import com.supplytrack.app.domain.MatchOutcome.NEEDS_REVIEW
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InvoiceRulesTest {

    private fun order(
        received: Int = 110,
        price: Double? = 4.50,
        delivery: Double? = 25.0,
        other: Double? = null,
        currency: String? = "EUR",
        status: ShipmentStatus = ShipmentStatus.DELIVERED,
    ) = ShipmentDetails(
        shipment = Shipment(
            id = 1, reference = "PO-00001", type = ShipmentType.INBOUND, productId = 1, quantity = 120,
            partner = "Acme", status = status, createdAt = 0, unitPrice = price, currency = currency,
            deliveryCharge = delivery, otherCharges = other,
        ),
        productName = "Bolts",
        productSku = "B-1",
        productUnit = "pcs",
        receivedQuantity = received,
    )

    private fun invoice(
        id: Long = 1,
        quantity: Int = 110,
        price: Double = 4.50,
        delivery: Double = 0.0,
        other: Double = 0.0,
        currency: String = "EUR",
        status: InvoiceStatus = InvoiceStatus.OPEN,
        due: Long? = null,
    ) = Invoice(
        id = id, shipmentId = 1, supplier = "Acme", number = "INV-$id", currency = currency, quantity = quantity,
        unitPrice = price, delivery = delivery, otherCharges = other, dueEpochDay = due, createdAt = 0, status = status,
    )

    private fun check(invoice: Invoice, details: ShipmentDetails = order(), vararg others: Invoice) =
        InvoiceRules.check(invoice, details, others.toList() + invoice)

    private inline fun <reified T : Finding> InvoiceCheck.finding(): T = findings.filterIsInstance<T>().single()

    @Test
    fun `billing the ordered quantity when less arrived is a mismatch`() {
        val result = check(invoice(quantity = 120, delivery = 25.0))
        assertEquals(MISMATCH, result.outcome)
        assertEquals(565.0, result.billedTotal, 1e-9)
        assertEquals(10, result.finding<Finding.NotReceived>().quantity)
        assertEquals(45.0, result.finding<Finding.NotReceived>().amount, 1e-9)
        assertEquals(45.0, result.overcharge, 1e-9)
        assertEquals(110, result.expected.quantity)
        assertEquals(520.0, result.expected.total!!, 1e-9)
    }

    @Test
    fun `an exact invoice matches with nothing to report`() {
        val result = check(invoice(delivery = 25.0))
        assertEquals(MATCHED, result.outcome)
        assertTrue(result.findings.isEmpty())
        assertEquals(0.0, result.overcharge, 0.0)
    }

    @Test
    fun `a price within half a percent matches and is shown`() {
        val result = check(invoice(price = 4.52))
        assertEquals(MATCHED, result.outcome)
        assertEquals(2.20, result.finding<Finding.PriceWithinTolerance>().amount, 1e-9)
        assertEquals(0.0, result.overcharge, 0.0)
    }

    @Test
    fun `a price beyond the tolerance is a mismatch`() {
        val result = check(invoice(price = 4.53))
        assertEquals(MISMATCH, result.outcome)
        assertEquals(3.30, result.finding<Finding.PriceOver>().amount, 1e-9)
        assertEquals(3.30, result.overcharge, 1e-9)
    }

    @Test
    fun `a cent on a small line is within tolerance`() {
        val result = check(invoice(quantity = 1, price = 1.01), order(received = 1, price = 1.0))
        assertEquals(MATCHED, result.outcome)
    }

    @Test
    fun `tiny unit prices are compared on the whole line`() {
        val result = check(invoice(quantity = 1000, price = 0.009), order(received = 1000, price = 0.005))
        assertEquals(MISMATCH, result.outcome)
        assertEquals(4.0, result.overcharge, 1e-9)
    }

    @Test
    fun `a lower price is only information`() {
        val result = check(invoice(price = 4.00))
        assertEquals(MATCHED, result.outcome)
        assertEquals(55.0, result.finding<Finding.PriceUnder>().amount, 1e-9)
    }

    @Test
    fun `units not received are not also counted in the price excess`() {
        val result = check(invoice(quantity = 120, price = 5.0))
        // Should pay 110 x 4.50 = 495 and was billed 600.
        assertEquals(105.0, result.overcharge, 1e-9)
    }

    @Test
    fun `the second of two invoices can only bill what the first left`() {
        val first = invoice(id = 1, quantity = 60)
        val second = invoice(id = 2, quantity = 60)
        val a = InvoiceRules.check(first, order(), listOf(first, second))
        val b = InvoiceRules.check(second, order(), listOf(first, second))
        assertEquals(MATCHED, a.outcome)
        assertEquals(50, a.finding<Finding.NotYetBilled>().quantity)
        assertEquals(MISMATCH, b.outcome)
        assertEquals(10, b.finding<Finding.NotReceived>().quantity)
        assertEquals(60, b.finding<Finding.NotReceived>().billedEarlier)
    }

    @Test
    fun `an unsaved invoice comes after all the others`() {
        val result = InvoiceRules.check(invoice(id = 0, quantity = 60), order(), listOf(invoice(id = 7, quantity = 60)))
        assertEquals(10, result.finding<Finding.NotReceived>().quantity)
    }

    @Test
    fun `disputed invoices are replaced by later ones`() {
        val disputed = invoice(id = 1, quantity = 120, delivery = 25.0, status = InvoiceStatus.DISPUTED)
        val result = check(invoice(id = 2, delivery = 25.0), order(), disputed)
        assertEquals(MATCHED, result.outcome)
    }

    @Test
    fun `waits for delivery when nothing has arrived`() {
        listOf(ShipmentStatus.PENDING, ShipmentStatus.IN_TRANSIT).forEach { status ->
            val result = check(invoice(quantity = 120, delivery = 25.0), order(received = 0, status = status))
            assertEquals(AWAITING_DELIVERY, result.outcome)
            assertEquals(listOf(Finding.AwaitingDelivery), result.findings)
            assertNull(result.expected.total)
            assertEquals(0.0, result.overcharge, 0.0)
        }
    }

    @Test
    fun `a delivered order with nothing received is a mismatch`() {
        assertEquals(MISMATCH, check(invoice(), order(received = 0)).outcome)
    }

    @Test
    fun `any invoice for a cancelled order is a mismatch`() {
        val result = check(invoice(quantity = 0, delivery = 25.0), order(received = 0, status = ShipmentStatus.CANCELLED))
        assertEquals(MISMATCH, result.outcome)
        assertTrue(Finding.OrderCancelled in result.findings)
        assertEquals(25.0, result.overcharge, 1e-9)
    }

    @Test
    fun `no agreed price needs review`() {
        val result = check(invoice(), order(price = null, currency = null, delivery = null))
        assertEquals(NEEDS_REVIEW, result.outcome)
        assertNull(result.expected.total)
    }

    @Test
    fun `review beats waiting and mismatch beats review`() {
        val waiting = order(received = 0, price = null, status = ShipmentStatus.PENDING)
        assertEquals(NEEDS_REVIEW, check(invoice(), waiting).outcome)
        assertEquals(MISMATCH, check(invoice(quantity = 120), order(price = null)).outcome)
    }

    @Test
    fun `a charge that was not agreed needs review`() {
        val result = check(invoice(other = 8.0))
        assertEquals(NEEDS_REVIEW, result.outcome)
        assertEquals(InvoiceCharge.OTHER, result.finding<Finding.ChargeNotAgreed>().charge)
        assertNull(result.expected.otherCharges)
        assertNull(result.expected.total)
    }

    @Test
    fun `a charge above what was agreed is a mismatch for the difference`() {
        val result = check(invoice(delivery = 30.0))
        assertEquals(MISMATCH, result.outcome)
        assertEquals(5.0, result.finding<Finding.ChargeOver>().amount, 1e-9)
        assertEquals(5.0, result.overcharge, 1e-9)
    }

    @Test
    fun `a charge a cent over is tolerated`() {
        assertEquals(MATCHED, check(invoice(delivery = 25.01)).outcome)
    }

    @Test
    fun `a charge billed twice is a mismatch`() {
        val first = invoice(id = 1, quantity = 60, delivery = 25.0)
        val result = check(invoice(id = 2, quantity = 50, delivery = 25.0), order(), first)
        assertEquals(MISMATCH, result.outcome)
        assertEquals(25.0, result.finding<Finding.ChargeOver>().amount, 1e-9)
        assertEquals(0.0, result.expected.delivery!!, 0.0)
    }

    @Test
    fun `amounts in another currency than the order are not compared`() {
        val result = check(invoice(currency = "USD", price = 9.0, delivery = 90.0))
        assertEquals(MISMATCH, result.outcome)
        assertEquals(listOf(Finding.CurrencyDiffers("EUR", "USD")), result.findings)
        assertEquals(0.0, result.overcharge, 0.0)
    }

    @Test
    fun `summary counts unpaid invoices and keeps currencies apart`() {
        val eur = invoice(id = 1, quantity = 120)
        val paid = invoice(id = 2, quantity = 50, status = InvoiceStatus.PAID)
        val usdOrder = order(currency = "USD").let { it.copy(shipment = it.shipment.copy(id = 2)) }
        val usd = invoice(id = 3, price = 5.0, currency = "USD").copy(shipmentId = 2)
        val summary = InvoiceRules.summary(listOf(eur, paid, usd), listOf(order(), usdOrder))
        assertEquals(2, summary.unpaid)
        assertEquals(2, summary.mismatched)
        assertEquals(45.0, summary.overcharge.getValue("EUR"), 1e-9)
        assertEquals(55.0, summary.overcharge.getValue("USD"), 1e-9)
    }

    @Test
    fun `overdue only while unpaid and past the due date`() {
        assertTrue(InvoiceRules.isOverdue(invoice(due = 9), 10))
        assertFalse(InvoiceRules.isOverdue(invoice(due = 10), 10))
        assertFalse(InvoiceRules.isOverdue(invoice(due = 9, status = InvoiceStatus.PAID), 10))
        assertFalse(InvoiceRules.isOverdue(invoice(), 10))
    }

    @Test
    fun `the message lists the differences and only for a mismatch`() {
        fun message(invoice: Invoice) = InvoiceText.differences(
            invoice, order(), check(invoice), money = { "%.2f".format(java.util.Locale.ROOT, it) }, unitPrice = { it.toString() },
        )
        assertNull(message(invoice()))
        val text = message(invoice(quantity = 120))!!
        assertTrue("invoice INV-1 for order PO-00001" in text)
        assertTrue("- It bills 10 pcs that we have not received: 45.00." in text)
    }

    @Test
    fun `a reopened invoice doesn't match once its corrected version is paid`() {
        val paidCorrection = invoice(id = 2, status = InvoiceStatus.PAID).copy(paidAt = 5)
        val reopened = check(invoice(id = 1), order(), paidCorrection)
        assertEquals(MISMATCH, reopened.outcome)
        assertEquals(110, reopened.finding<Finding.NotReceived>().quantity)
        assertEquals(MATCHED, check(paidCorrection, order(), invoice(id = 1)).outcome)
    }

    @Test
    fun `a wrong price before delivery counts only the price difference`() {
        val result = check(invoice(quantity = 40, price = 5.50), order(received = 0, price = 5.0, status = ShipmentStatus.PENDING))
        assertEquals(MISMATCH, result.outcome)
        assertEquals(20.0, result.overcharge, 1e-9)
        assertTrue(Finding.AwaitingDelivery in result.findings)
    }
}
