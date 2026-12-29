package com.supplytrack.app.domain

import com.supplytrack.app.data.ComparisonDetails
import com.supplytrack.app.data.Product
import com.supplytrack.app.data.Quote
import com.supplytrack.app.data.ShipmentDetails
import com.supplytrack.app.data.ShipmentStatus
import com.supplytrack.app.data.ShipmentType
import com.supplytrack.app.data.StockMovement
import com.supplytrack.app.data.Supplier
import java.util.concurrent.TimeUnit

/** Where a suggested supplier and price come from, best first. */
enum class OfferSource { CHOSEN_QUOTE, CHEAPEST_QUOTE, LAST_ORDER, USUAL_SUPPLIER }

/** Who to buy from, and on what terms. Null amounts are not known, which is different from zero. */
data class Offer(
    val source: OfferSource,
    val supplier: String,
    val unitPrice: Double?,
    val currency: String?,
    val minimumOrder: Int = 1,
    val unitsPerPack: Int = 1,
    val leadTimeDays: Int? = null,
    /** Whole-order charges, quoted for an order of exactly [chargesForQuantity] units. */
    val deliveryCharge: Double? = null,
    val otherCharges: Double? = null,
    val chargesForQuantity: Long? = null,
)

/** Units sold over a period long enough to estimate from. */
data class Usage(val units: Int, val days: Int) {
    val perDay: Double get() = units.toDouble() / days
}

data class StockPosition(
    val onHand: Int,
    /** Still to arrive on open purchase orders. */
    val onOrder: Int,
    /** Sold but not dispatched yet, so still counted in [onHand]. */
    val committed: Int,
) {
    val available: Int get() = (onHand.toLong() + onOrder - committed).toIntClamped()
}

data class ReorderSuggestion(
    val product: Product,
    val position: StockPosition,
    /** Null when there are too few sales to estimate from. */
    val usage: Usage?,
    val needed: Int,
    /** [needed], rounded up to the offer's minimum order and pack size. */
    val quantity: Int,
    /** Null when no supplier is known for the product. */
    val offer: Offer?,
    /** Likely to run out before a new order could arrive. */
    val urgent: Boolean,
)

/** Low in stock, but open orders already cover it. */
data class CoveredProduct(val product: Product, val position: StockPosition)

data class ReorderPlan(val suggestions: List<ReorderSuggestion>, val covered: List<CoveredProduct>)

/** Decides what to buy, how much and from whom. */
object ReorderRules {

    private const val USAGE_WINDOW_DAYS = 90
    private const val MIN_HISTORY_DAYS = 28
    private const val MIN_SALES = 3
    private const val COVER_DAYS = 30
    private val DAY = TimeUnit.DAYS.toMillis(1)

    fun plan(
        products: List<Product>,
        suppliers: List<Supplier>,
        shipments: List<ShipmentDetails>,
        movements: List<StockMovement>,
        comparisons: List<ComparisonDetails>,
        now: Long,
        todayEpochDay: Long,
    ): ReorderPlan {
        val shipmentsByProduct = shipments.groupBy { it.shipment.productId }
        val movementsByProduct = movements.groupBy { it.productId }
        val comparisonsByProduct = comparisons.groupBy { it.comparison.productId }
        val suggestions = mutableListOf<ReorderSuggestion>()
        val covered = mutableListOf<CoveredProduct>()
        for (product in products) {
            val orders = shipmentsByProduct[product.id].orEmpty()
            val position = position(product, orders)
            val usage = usage(movementsByProduct[product.id].orEmpty(), now)
            val needed = needed(product.reorderPoint, position, usage)
            if (position.available <= product.reorderPoint && needed >= 1) {
                val offer = offer(
                    product, needed, suppliers, orders, comparisonsByProduct[product.id].orEmpty(), todayEpochDay,
                )
                suggestions += ReorderSuggestion(
                    product = product,
                    position = position,
                    usage = usage,
                    needed = needed,
                    quantity = offer?.let { unitsToBuy(needed, it).coerceAtMost(Int.MAX_VALUE.toLong()).toInt() }
                        ?: needed,
                    offer = offer,
                    urgent = isUrgent(position.available, usage, offer?.leadTimeDays),
                )
            } else if (product.quantity <= product.reorderPoint && position.onOrder > 0) {
                covered += CoveredProduct(product, position)
            }
        }
        return ReorderPlan(
            suggestions = suggestions.sortedWith(
                compareByDescending<ReorderSuggestion> { it.urgent }
                    .thenBy { it.position.available.toDouble() / maxOf(it.product.reorderPoint, 1) }
                    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.product.name }
            ),
            covered = covered.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.product.name }),
        )
    }

    /** What an order for [quantity] would come to. Its quantity is rounded up to what the supplier sells. */
    fun draft(offer: Offer, quantity: Int, now: Long): OrderFromQuote {
        if (quantity <= 0) return OrderFromQuote.Refused("Enter a quantity above zero")
        val units = unitsToBuy(quantity, offer)
        if (units > Int.MAX_VALUE) {
            return OrderFromQuote.Refused(
                "This quantity is too large for one order. Check the quantity, minimum order and pack size."
            )
        }
        val chargesApply = units == offer.chargesForQuantity
        return OrderFromQuote.Ready(
            OrderDraft(
                quantity = units.toInt(),
                // OrderDraft can't say "no price". NaN, unlike 0, can't pass for a real one.
                unitPrice = offer.unitPrice ?: Double.NaN,
                currency = offer.currency.orEmpty(),
                deliveryCharge = offer.deliveryCharge.takeIf { chargesApply },
                otherCharges = offer.otherCharges.takeIf { chargesApply },
                supplier = offer.supplier,
                expectedAt = offer.leadTimeDays?.let { now + TimeUnit.DAYS.toMillis(it.toLong()) },
            )
        )
    }

    /** One plain sentence on why, with the figures behind it. */
    fun reason(suggestion: ReorderSuggestion): String {
        val position = suggestion.position
        val usage = suggestion.usage
        val unit = suggestion.product.unit
        val reorderPoint = suggestion.product.reorderPoint
        val stock = buildList {
            add("${position.onHand} $unit on hand")
            if (position.onOrder > 0) add("${position.onOrder} still to come")
            if (position.committed > 0) add("${position.committed} sold but not sent")
            if (usage == null && reorderPoint > 0) add("reorder point $reorderPoint")
        }.joinToString()
        val basis = when {
            usage != null -> "About ${expectedSales(usage)} $unit sell in $COVER_DAYS days, so this covers that" +
                if (reorderPoint > 0) " and the reorder point of $reorderPoint." else "."
            else -> "Too few sales yet to estimate use, so this is just enough " +
                if (reorderPoint > 0) "to clear the alert." else "for what's sold."
        }
        val rounded = if (suggestion.quantity > suggestion.needed) {
            " Rounded up from ${suggestion.needed} to the supplier's minimum or pack size."
        } else {
            ""
        }
        return "$stock. $basis$rounded"
    }

    private fun position(product: Product, shipments: List<ShipmentDetails>): StockPosition {
        val onOrder = shipments
            .filter { it.shipment.type == ShipmentType.INBOUND && ShipmentRules.isActive(it.shipment.status) }
            .sumOf { maxOf(it.shipment.quantity.toLong() - it.receivedQuantity, 0L) }
        val committed = shipments
            .filter { it.shipment.type == ShipmentType.OUTBOUND && it.shipment.status == ShipmentStatus.PENDING }
            .sumOf { it.shipment.quantity.toLong() }
        return StockPosition(product.quantity, onOrder.toIntClamped(), committed.toIntClamped())
    }

    private fun usage(movements: List<StockMovement>, now: Long): Usage? {
        val earliest = movements.minOfOrNull { it.timestamp } ?: return null
        val history = (now - earliest) / DAY
        val sales = movements.filter {
            it.delta < 0 && it.reason.startsWith("Shipment ") && it.timestamp >= now - USAGE_WINDOW_DAYS * DAY
        }
        if (sales.size < MIN_SALES || history < MIN_HISTORY_DAYS) return null
        val units = sales.sumOf { -it.delta.toLong() }
        return Usage(units.toIntClamped(), minOf(history, USAGE_WINDOW_DAYS.toLong()).toInt())
    }

    /** Rounded up in whole numbers, so that exactly 40 never becomes 41. */
    private fun expectedSales(usage: Usage): Long = (usage.units.toLong() * COVER_DAYS + usage.days - 1) / usage.days

    private fun needed(reorderPoint: Int, position: StockPosition, usage: Usage?): Int {
        // One above the reorder point, because a product at its reorder point still counts as low.
        val floor = if (reorderPoint > 0) reorderPoint + 1L else 0L
        val target = floor + (usage?.let { expectedSales(it) } ?: 0L)
        return (target - position.available).toIntClamped()
    }

    private fun isUrgent(available: Int, usage: Usage?, leadTimeDays: Int?): Boolean =
        available <= 0 ||
            (usage != null && leadTimeDays != null &&
                available.toLong() * usage.days < usage.units.toLong() * leadTimeDays)

    private fun offer(
        product: Product,
        needed: Int,
        suppliers: List<Supplier>,
        shipments: List<ShipmentDetails>,
        comparisons: List<ComparisonDetails>,
        todayEpochDay: Long,
    ): Offer? {
        val newestFirst = comparisons.sortedWith(
            compareByDescending<ComparisonDetails> { it.comparison.createdAt }.thenByDescending { it.comparison.id }
        )

        val chosen = newestFirst.firstNotNullOfOrNull { details ->
            details.quotes.find { it.id == details.comparison.chosenQuoteId }?.let { details to it }
        }
        if (chosen != null) {
            val (details, quote) = chosen
            if (!QuoteRules.cost(quote, needed, todayEpochDay).isExpired) {
                return quoteOffer(OfferSource.CHOSEN_QUOTE, quote, details.comparison.quantity)
            }
        }

        newestFirst.firstOrNull()?.let { details ->
            val ranking = QuoteRules.rank(details.quotes, needed, todayEpochDay)
            ranking.costs.firstOrNull { it.quote.id in ranking.cheapestIds }?.let {
                return quoteOffer(OfferSource.CHEAPEST_QUOTE, it.quote, details.comparison.quantity)
            }
        }

        val lastOrder = shipments.map { it.shipment }
            .filter { it.type == ShipmentType.INBOUND && it.status != ShipmentStatus.CANCELLED }
            .maxWithOrNull(compareBy({ it.createdAt }, { it.id }))
        if (lastOrder != null) {
            return Offer(
                source = OfferSource.LAST_ORDER,
                supplier = lastOrder.partner,
                unitPrice = lastOrder.unitPrice,
                currency = lastOrder.currency.takeIf { lastOrder.unitPrice != null },
                leadTimeDays = suppliers.find { it.name.equals(lastOrder.partner, ignoreCase = true) }?.leadTimeDays,
            )
        }

        return suppliers.find { it.id == product.supplierId }?.let {
            Offer(
                source = OfferSource.USUAL_SUPPLIER,
                supplier = it.name,
                unitPrice = null,
                currency = null,
                leadTimeDays = it.leadTimeDays,
            )
        }
    }

    private fun quoteOffer(source: OfferSource, quote: Quote, comparisonQuantity: Int) = Offer(
        source = source,
        supplier = quote.supplier,
        unitPrice = quote.packPrice / quote.unitsPerPack,
        currency = quote.currency,
        minimumOrder = quote.minimumOrder,
        unitsPerPack = quote.unitsPerPack,
        leadTimeDays = quote.leadTimeDays,
        deliveryCharge = quote.delivery,
        otherCharges = quote.otherCharges,
        chargesForQuantity = QuoteRules.unitsToBuy(comparisonQuantity, quote.minimumOrder, quote.unitsPerPack),
    )

    private fun unitsToBuy(quantity: Int, offer: Offer): Long =
        QuoteRules.unitsToBuy(quantity, offer.minimumOrder, offer.unitsPerPack)
}

private fun Long.toIntClamped(): Int = coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
