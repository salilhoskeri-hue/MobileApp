package com.supplytrack.app.domain

import com.supplytrack.app.data.ComparisonDetails
import com.supplytrack.app.data.Product
import com.supplytrack.app.data.ShipmentDetails
import com.supplytrack.app.data.StockMovement
import com.supplytrack.app.data.Supplier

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
    val available: Int get() = onHand + onOrder - committed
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

    fun plan(
        products: List<Product>,
        suppliers: List<Supplier>,
        shipments: List<ShipmentDetails>,
        movements: List<StockMovement>,
        comparisons: List<ComparisonDetails>,
        now: Long,
        todayEpochDay: Long,
    ): ReorderPlan = ReorderPlan(emptyList(), emptyList())

    /** What an order for [quantity] would come to. Its quantity is rounded up to what the supplier sells. */
    fun draft(offer: Offer, quantity: Int, now: Long): OrderFromQuote = OrderFromQuote.Refused("")

    /** One plain sentence on why, with the figures behind it. */
    fun reason(suggestion: ReorderSuggestion): String = ""
}
