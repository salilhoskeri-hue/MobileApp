package com.supplytrack.app.domain

import com.supplytrack.app.data.Quote
import com.supplytrack.app.data.Shipment
import com.supplytrack.app.data.ShipmentStatus
import com.supplytrack.app.data.ShipmentType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

class OrderRulesTest {
    private val today = 20_000L
    private val now = 1_000L

    private val quote = Quote(
        id = 1, comparisonId = 1, supplier = "Acme", packPrice = 54.0, unitsPerPack = 12, currency = "EUR",
        minimumOrder = 120, delivery = 25.0, leadTimeDays = 14,
    )

    private fun draft(quote: Quote, needed: Int = 100) =
        (OrderRules.fromQuote(quote, needed, today, now) as OrderFromQuote.Ready).draft

    private fun refusal(quote: Quote, needed: Int = 100) =
        (OrderRules.fromQuote(quote, needed, today, now) as OrderFromQuote.Refused).message

    @Test
    fun `order keeps the quote's price for the units that must be bought`() {
        val order = draft(quote)
        assertEquals(120, order.quantity)
        assertEquals(4.5, order.unitPrice!!, 1e-9)
        assertEquals("EUR", order.currency)
        assertEquals("Acme", order.supplier)
        assertEquals(now + TimeUnit.DAYS.toMillis(14), order.expectedAt)
        assertEquals(540.0, OrderRules.agreedTotal(order.quantity, order.unitPrice!!, null, null).goods, 1e-9)
    }

    @Test
    fun `price stays in the quote's currency`() {
        val order = draft(quote.copy(currency = "USD", exchangeRate = 0.9))
        assertEquals("USD", order.currency)
        assertEquals(4.5, order.unitPrice!!, 1e-9)
        assertEquals(25.0, order.deliveryCharge!!, 1e-9)
    }

    @Test
    fun `unstated charges and lead time stay unknown`() {
        val order = draft(quote.copy(delivery = null, otherCharges = null, leadTimeDays = null))
        assertNull(order.deliveryCharge)
        assertNull(order.otherCharges)
        assertNull(order.expectedAt)
    }

    @Test
    fun `expired quote is refused but the last valid day is not`() {
        assertTrue("new date" in refusal(quote.copy(validUntilEpochDay = today - 1)))
        assertEquals(120, draft(quote.copy(validUntilEpochDay = today)).quantity)
    }

    @Test
    fun `quantity beyond an order's limit is refused`() {
        assertTrue("too large" in refusal(quote, needed = Int.MAX_VALUE))
    }

    @Test
    fun `agreed total adds stated charges and lists the others`() {
        val full = OrderRules.agreedTotal(120, 4.5, 25.0, 0.0)
        assertEquals(565.0, full.total, 1e-9)
        assertEquals(emptyList<Charge>(), full.missing)

        val partial = OrderRules.agreedTotal(120, 4.5, null, null)
        assertEquals(540.0, partial.total, 1e-9)
        assertEquals(listOf(Charge.DELIVERY, Charge.OTHER), partial.missing)
    }

    @Test
    fun `terms can be changed while pending, and only filled in later`() {
        fun order(status: ShipmentStatus, price: Double?, type: ShipmentType = ShipmentType.INBOUND) = Shipment(
            reference = "PO-00001", type = type, productId = 1, quantity = 1, partner = "Acme",
            status = status, createdAt = now, unitPrice = price,
        )
        assertTrue(OrderRules.canEditTerms(order(ShipmentStatus.PENDING, 4.5)))
        for (status in listOf(ShipmentStatus.IN_TRANSIT, ShipmentStatus.DELIVERED)) {
            assertTrue(OrderRules.canEditTerms(order(status, null)))
            assertFalse(OrderRules.canEditTerms(order(status, 4.5)))
        }
        assertFalse(OrderRules.canEditTerms(order(ShipmentStatus.CANCELLED, null)))
        assertFalse(OrderRules.canEditTerms(order(ShipmentStatus.PENDING, null, ShipmentType.OUTBOUND)))
    }
}
