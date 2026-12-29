package com.supplytrack.app.domain

import com.supplytrack.app.data.ComparisonDetails
import com.supplytrack.app.data.Product
import com.supplytrack.app.data.Quote
import com.supplytrack.app.data.QuoteComparison
import com.supplytrack.app.data.Shipment
import com.supplytrack.app.data.ShipmentDetails
import com.supplytrack.app.data.ShipmentStatus
import com.supplytrack.app.data.ShipmentType
import com.supplytrack.app.data.StockMovement
import com.supplytrack.app.data.Supplier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

class ReorderRulesTest {
    private val day = TimeUnit.DAYS.toMillis(1)
    private val now = 20_000 * day
    private val today = 20_000L

    private fun product(
        onHand: Int = 18,
        reorderPoint: Int = 30,
        id: Long = 1,
        name: String = "Hex nuts",
        supplierId: Long? = null,
    ) = Product(
        id = id, sku = "S$id", name = name, unit = "box", quantity = onHand, reorderPoint = reorderPoint,
        unitCost = 8.0, supplierId = supplierId,
    )

    private fun shipment(
        quantity: Int,
        type: ShipmentType = ShipmentType.INBOUND,
        status: ShipmentStatus = ShipmentStatus.PENDING,
        received: Int = 0,
        productId: Long = 1,
        id: Long = 1,
        partner: String = "Acme",
        price: Double? = null,
        currency: String? = null,
        createdDaysAgo: Long = 1,
    ) = ShipmentDetails(
        Shipment(
            id = id, reference = "PO-$id", type = type, productId = productId, quantity = quantity,
            partner = partner, status = status, createdAt = now - createdDaysAgo * day, unitPrice = price,
            currency = currency,
        ),
        "Hex nuts", "S1", "box", received,
    )

    private fun committed(quantity: Int) = shipment(quantity, type = ShipmentType.OUTBOUND, id = 50)

    private fun move(daysAgo: Long, delta: Int, reason: String = "Shipment SO-1", productId: Long = 1) =
        StockMovement(productId = productId, delta = delta, reason = reason, timestamp = now - daysAgo * day)

    /** 60 sold in three dispatches, over a history of [history] days. */
    private fun sixtySold(history: Long = 45, productId: Long = 1) = listOf(
        move(history, 100, "Opening stock", productId),
        move(20, -20, productId = productId),
        move(10, -20, productId = productId),
        move(5, -20, productId = productId),
    )

    private fun quote(
        id: Long = 1,
        price: Double = 8.0,
        moq: Int = 1,
        pack: Int = 1,
        delivery: Double? = 25.0,
        duty: Double? = 0.0,
        other: Double? = 0.0,
        validUntil: Long? = null,
        leadTime: Int? = 5,
        currency: String = "EUR",
        rate: Double = 1.0,
    ) = Quote(
        id = id, comparisonId = 1, supplier = "Quote $id", packPrice = price, unitsPerPack = pack,
        currency = currency, exchangeRate = rate, minimumOrder = moq, delivery = delivery, duty = duty,
        otherCharges = other, leadTimeDays = leadTime, validUntilEpochDay = validUntil,
    )

    private fun comparison(
        vararg quotes: Quote,
        chosen: Long? = null,
        quantity: Int = 40,
        id: Long = 1,
        createdDaysAgo: Long = 1,
    ) = ComparisonDetails(
        QuoteComparison(
            id = id, productId = 1, quantity = quantity, currency = "EUR",
            createdAt = now - createdDaysAgo * day, chosenQuoteId = chosen,
        ),
        "Hex nuts", "S1", "box", quotes.toList(),
    )

    private fun plan(
        product: Product = product(),
        shipments: List<ShipmentDetails> = emptyList(),
        movements: List<StockMovement> = emptyList(),
        comparisons: List<ComparisonDetails> = emptyList(),
        suppliers: List<Supplier> = emptyList(),
    ) = ReorderRules.plan(listOf(product), suppliers, shipments, movements, comparisons, now, today)

    private fun suggestion(
        product: Product = product(),
        shipments: List<ShipmentDetails> = emptyList(),
        movements: List<StockMovement> = emptyList(),
        comparisons: List<ComparisonDetails> = emptyList(),
        suppliers: List<Supplier> = emptyList(),
    ) = plan(product, shipments, movements, comparisons, suppliers).suggestions.single()

    private fun ready(offer: Offer, quantity: Int) =
        (ReorderRules.draft(offer, quantity, now) as OrderFromQuote.Ready).draft

    // --- Worked examples ---

    @Test
    fun `just enough to clear the reorder point when there is no usage`() {
        val s = suggestion()
        assertEquals(13, s.needed)
        assertEquals(13, s.quantity)
        assertNull(s.usage)
        assertNull(s.offer)
        assertEquals(
            "18 box on hand, reorder point 30. Too few sales yet to estimate use, so this is just enough to clear the alert.",
            ReorderRules.reason(s),
        )
    }

    @Test
    fun `thirty days of sales on top of the reorder point and what is committed`() {
        val s = suggestion(shipments = listOf(committed(10)), movements = sixtySold())
        assertEquals(8, s.position.available)
        assertEquals(Usage(60, 45), s.usage)
        assertEquals(63, s.needed)
    }

    @Test
    fun `goods still to come count and the supplier minimum raises the quantity`() {
        val s = suggestion(
            shipments = listOf(shipment(10)),
            comparisons = listOf(comparison(quote(moq = 10), chosen = 1)),
        )
        assertEquals(28, s.position.available)
        assertEquals(3, s.needed)
        assertEquals(10, s.quantity)
        assertTrue(ReorderRules.reason(s).endsWith("Rounded up from 3 to the supplier's minimum or pack size."))
    }

    @Test
    fun `committed stock is needed even with no reorder point`() {
        val s = suggestion(product(onHand = 0, reorderPoint = 0), shipments = listOf(committed(10)))
        assertEquals(10, s.needed)
        assertEquals(
            "0 box on hand, 10 sold but not sent. Too few sales yet to estimate use, so this is just enough for what's sold.",
            ReorderRules.reason(s),
        )
    }

    @Test
    fun `reason with every part and usage`() {
        val s = suggestion(shipments = listOf(shipment(10), committed(10)), movements = sixtySold())
        assertEquals(
            "18 box on hand, 10 still to come, 10 sold but not sent. " +
                "About 40 box sell in 30 days, so this covers that and the reorder point of 30.",
            ReorderRules.reason(s),
        )
    }

    // --- What is suggested ---

    @Test
    fun `a product at its reorder point is low and one above it is not`() {
        assertEquals(1, suggestion(product(onHand = 30)).needed)
        assertTrue(plan(product(onHand = 31), movements = sixtySold()).suggestions.isEmpty())
    }

    @Test
    fun `no reorder point and nothing sold or committed gives nothing`() {
        val result = plan(product(onHand = 0, reorderPoint = 0))
        assertTrue(result.suggestions.isEmpty())
        assertTrue(result.covered.isEmpty())
    }

    @Test
    fun `other products' orders and sales are ignored`() {
        val s = suggestion(shipments = listOf(shipment(100, productId = 2)), movements = sixtySold(productId = 2))
        assertEquals(13, s.needed)
        assertNull(s.usage)
    }

    // --- Position ---

    @Test
    fun `only open orders count and over-receipt never goes negative`() {
        val s = suggestion(
            product(onHand = 0),
            shipments = listOf(
                shipment(20, status = ShipmentStatus.IN_TRANSIT, received = 15, id = 1),
                shipment(10, status = ShipmentStatus.IN_TRANSIT, received = 14, id = 2),
                shipment(7, id = 3),
                shipment(100, status = ShipmentStatus.CANCELLED, id = 4),
                shipment(100, status = ShipmentStatus.DELIVERED, id = 5),
                shipment(3, type = ShipmentType.OUTBOUND, id = 6),
                shipment(100, type = ShipmentType.OUTBOUND, status = ShipmentStatus.IN_TRANSIT, id = 7),
                shipment(100, type = ShipmentType.OUTBOUND, status = ShipmentStatus.CANCELLED, id = 8),
            ),
        )
        assertEquals(StockPosition(onHand = 0, onOrder = 12, committed = 3), s.position)
        assertEquals(22, s.needed)
    }

    @Test
    fun `low products that open orders cover are listed as covered`() {
        val result = plan(shipments = listOf(shipment(40)))
        assertTrue(result.suggestions.isEmpty())
        assertEquals(40, result.covered.single().position.onOrder)
        assertTrue(plan(product(onHand = 31), shipments = listOf(shipment(40))).covered.isEmpty())
        // Still short despite the order: suggested, not covered.
        assertTrue(plan(shipments = listOf(shipment(5))).covered.isEmpty())
    }

    // --- Usage ---

    @Test
    fun `fewer than three sales is not enough`() {
        assertNull(suggestion(movements = sixtySold().dropLast(1)).usage)
    }

    @Test
    fun `history must be at least 28 days`() {
        assertNull(suggestion(movements = sixtySold(history = 27)).usage)
        assertEquals(Usage(60, 28), suggestion(movements = sixtySold(history = 28)).usage)
    }

    @Test
    fun `manual issues and incoming stock are not sales`() {
        val movements = sixtySold() + move(3, -500, "Manual issue") + move(2, 500, "Shipment PO-1")
        assertEquals(Usage(60, 45), suggestion(movements = movements).usage)
        val manual = sixtySold().map { it.copy(reason = "Manual issue") }
        assertNull(suggestion(movements = manual).usage)
    }

    @Test
    fun `sales older than 90 days are dropped and days stop at 90`() {
        val movements = sixtySold(history = 400) + move(91, -500)
        assertEquals(Usage(60, 90), suggestion(movements = movements).usage)
        assertEquals(Usage(65, 90), suggestion(movements = movements + move(90, -5)).usage)
        val old = listOf(move(100, -5), move(95, -5), move(1, -5))
        assertNull(suggestion(movements = old).usage)
    }

    @Test
    fun `expected sales round up to whole units`() {
        // 61 in 45 days is 40.7 in 30 days.
        val s = suggestion(movements = sixtySold() + move(1, -1))
        assertEquals(31 + 41 - 18, s.needed)
    }

    // --- Offers ---

    private val acme = Supplier(id = 7, name = "Acme", leadTimeDays = 12)

    @Test
    fun `the newest chosen quote comes first, even over a cheaper one`() {
        val old = comparison(quote(9, price = 1.0), chosen = 9, id = 1, createdDaysAgo = 30)
        val chosen = comparison(
            quote(1, price = 12.0, pack = 4, moq = 50, delivery = 25.0, other = 3.0, currency = "USD", rate = 0.5),
            quote(2, price = 1.0),
            chosen = 1, id = 2, createdDaysAgo = 20,
        )
        val unchosen = comparison(quote(3, price = 0.5), id = 3, createdDaysAgo = 1)
        val offer = suggestion(comparisons = listOf(old, chosen, unchosen)).offer
        assertEquals(
            Offer(
                source = OfferSource.CHOSEN_QUOTE, supplier = "Quote 1", unitPrice = 3.0, currency = "USD",
                minimumOrder = 50, unitsPerPack = 4, leadTimeDays = 5, deliveryCharge = 25.0, otherCharges = 3.0,
                chargesForQuantity = 52,
            ),
            offer,
        )
    }

    @Test
    fun `a quote is good on its last day`() {
        val s = suggestion(comparisons = listOf(comparison(quote(validUntil = today), chosen = 1)))
        assertEquals(OfferSource.CHOSEN_QUOTE, s.offer?.source)
    }

    @Test
    fun `an expired chosen quote falls back to the cheapest usable quote of the latest comparison`() {
        val comparisons = listOf(
            comparison(
                quote(1, price = 1.0, validUntil = today - 1),
                quote(2, price = 2.0, delivery = null),
                quote(3, price = 9.0),
                quote(4, price = 8.0),
                chosen = 1,
            ),
        )
        val offer = suggestion(comparisons = comparisons).offer
        assertEquals(OfferSource.CHEAPEST_QUOTE, offer?.source)
        assertEquals("Quote 4", offer?.supplier)
    }

    @Test
    fun `cheapest is judged at the quantity needed`() {
        // For 13, the minimum of 100 makes the lower price the dearer order.
        val s = suggestion(
            comparisons = listOf(comparison(quote(1, price = 2.0, moq = 100), quote(2, price = 5.0), quantity = 500)),
        )
        assertEquals("Quote 2", s.offer?.supplier)
    }

    @Test
    fun `without a usable quote the last order that was not cancelled is used`() {
        val shipments = listOf(
            shipment(1, status = ShipmentStatus.DELIVERED, id = 1, createdDaysAgo = 30, price = 1.0, currency = "EUR"),
            shipment(1, status = ShipmentStatus.DELIVERED, id = 2, createdDaysAgo = 10, partner = "ACME", price = 7.5, currency = "GBP"),
            shipment(1, status = ShipmentStatus.CANCELLED, id = 3, createdDaysAgo = 1, partner = "Other"),
        )
        val unusable = listOf(comparison(quote(1, delivery = null), quote(2, validUntil = today - 1)))
        val offer = suggestion(shipments = shipments, comparisons = unusable, suppliers = listOf(acme)).offer
        assertEquals(Offer(OfferSource.LAST_ORDER, "ACME", 7.5, "GBP", leadTimeDays = 12), offer)
    }

    @Test
    fun `a last order with no agreed price or known supplier leaves them unknown`() {
        val offer = suggestion(shipments = listOf(shipment(1, status = ShipmentStatus.DELIVERED))).offer
        assertEquals(Offer(OfferSource.LAST_ORDER, "Acme", null, null), offer)
    }

    @Test
    fun `the usual supplier comes last and never takes the product's unit cost as a price`() {
        val s = suggestion(product(supplierId = 7), suppliers = listOf(acme))
        assertEquals(Offer(OfferSource.USUAL_SUPPLIER, "Acme", null, null, leadTimeDays = 12), s.offer)
    }

    // --- Draft ---

    private val packed = Offer(
        OfferSource.CHOSEN_QUOTE, "Acme", 2.0, "EUR", minimumOrder = 20, unitsPerPack = 12, leadTimeDays = 3,
        deliveryCharge = 25.0, otherCharges = 0.0, chargesForQuantity = 48,
    )

    @Test
    fun `draft rounds up to packs and keeps charges only for the quoted quantity`() {
        assertEquals(
            OrderDraft(48, 2.0, "EUR", 25.0, 0.0, "Acme", now + 3 * day),
            ready(packed, 37),
        )
        assertEquals(OrderDraft(24, 2.0, "EUR", null, null, "Acme", now + 3 * day), ready(packed, 1))
        assertEquals(60, ready(packed, 49).quantity)
        assertNull(ready(packed, 49).deliveryCharge)
    }

    @Test
    fun `draft of an offer with no price has no usable price`() {
        val draft = ready(Offer(OfferSource.USUAL_SUPPLIER, "Acme", null, null), 5)
        assertTrue(draft.unitPrice.isNaN())
        assertEquals("", draft.currency)
        assertNull(draft.deliveryCharge)
        assertNull(draft.expectedAt)
    }

    @Test
    fun `draft refuses nothing to buy and more than an order can hold`() {
        assertTrue(ReorderRules.draft(packed, 0, now) is OrderFromQuote.Refused)
        assertTrue(ReorderRules.draft(packed, -1, now) is OrderFromQuote.Refused)
        assertTrue(ReorderRules.draft(packed, Int.MAX_VALUE, now) is OrderFromQuote.Refused)
        assertEquals(Int.MAX_VALUE, ready(packed.copy(minimumOrder = 1, unitsPerPack = 1), Int.MAX_VALUE).quantity)
    }

    // --- Urgency and order ---

    @Test
    fun `urgent when nothing is available or it runs out within the lead time`() {
        assertTrue(suggestion(product(onHand = 0)).urgent)
        assertEquals(false, suggestion(product(onHand = 1)).urgent)
        // 60 in 45 days is 16 over a 12 day lead time.
        fun urgent(onHand: Int) = suggestion(
            product(onHand = onHand, supplierId = 7), movements = sixtySold(), suppliers = listOf(acme),
        ).urgent
        assertTrue(urgent(15))
        assertEquals(false, urgent(16))
        assertEquals(false, suggestion(product(onHand = 15), movements = sixtySold()).urgent)
    }

    @Test
    fun `urgent first, then the emptiest, then by name`() {
        val products = listOf(
            product(onHand = 5, reorderPoint = 10, id = 1, name = "zinc"),
            product(onHand = 5, reorderPoint = 10, id = 2, name = "Apples"),
            product(onHand = 2, reorderPoint = 10, id = 3, name = "Mops"),
            product(onHand = 0, reorderPoint = 10, id = 4, name = "Nails"),
        )
        val result = ReorderRules.plan(products, emptyList(), emptyList(), emptyList(), emptyList(), now, today)
        assertEquals(listOf("Nails", "Mops", "Apples", "zinc"), result.suggestions.map { it.product.name })
    }

    // --- Very large numbers ---

    @Test
    fun `huge quantities are capped instead of wrapping around`() {
        val huge = suggestion(
            product(onHand = 0, reorderPoint = Int.MAX_VALUE),
            shipments = listOf(committed(Int.MAX_VALUE), committed(Int.MAX_VALUE)),
            movements = listOf(move(30, -Int.MAX_VALUE), move(20, -Int.MAX_VALUE), move(10, -Int.MAX_VALUE)),
            comparisons = listOf(comparison(quote(pack = 12), chosen = 1)),
        )
        assertEquals(Int.MAX_VALUE, huge.position.committed)
        assertEquals(Int.MAX_VALUE, huge.usage?.units)
        assertEquals(Int.MAX_VALUE, huge.needed)
        assertEquals(Int.MAX_VALUE, huge.quantity)

        val incoming = plan(
            product(onHand = 10, reorderPoint = 30),
            shipments = listOf(shipment(Int.MAX_VALUE, id = 1), shipment(Int.MAX_VALUE, id = 2)),
        )
        assertTrue(incoming.suggestions.isEmpty())
        assertEquals(Int.MAX_VALUE, StockPosition(10, Int.MAX_VALUE, 0).available)
    }
}
