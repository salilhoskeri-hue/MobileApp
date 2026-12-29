package com.supplytrack.app.domain

import com.supplytrack.app.data.Quote
import com.supplytrack.app.data.Shipment
import com.supplytrack.app.data.ShipmentStatus
import com.supplytrack.app.data.ShipmentType
import java.util.concurrent.TimeUnit

/** What a new purchase order says. Amounts are in [currency]. Null amounts are not agreed. */
data class OrderDraft(
    val quantity: Int,
    val unitPrice: Double?,
    val currency: String?,
    val deliveryCharge: Double?,
    val otherCharges: Double?,
    val supplier: String,
    val expectedAt: Long?,
)

sealed interface OrderFromQuote {
    data class Ready(val draft: OrderDraft) : OrderFromQuote
    data class Refused(val message: String) : OrderFromQuote
}

/** What an order's agreed terms add up to. [total] leaves out the charges listed in [missing]. */
data class AgreedTotal(val goods: Double, val total: Double, val missing: List<Charge>)

/** Turns a chosen quote into a purchase order, and says what was agreed on it. */
object OrderRules {

    fun fromQuote(quote: Quote, quantityNeeded: Int, todayEpochDay: Long, now: Long): OrderFromQuote {
        if (quote.validUntilEpochDay != null && quote.validUntilEpochDay < todayEpochDay) {
            return OrderFromQuote.Refused(
                "This quote has expired. Ask ${quote.supplier} for a new date, then update the quote."
            )
        }
        val units = QuoteRules.unitsToBuy(quantityNeeded, quote.minimumOrder, quote.unitsPerPack)
        if (units > Int.MAX_VALUE) {
            return OrderFromQuote.Refused(
                "This quantity is too large for one order. Check the quantity, minimum order and pack size."
            )
        }
        return OrderFromQuote.Ready(
            OrderDraft(
                quantity = units.toInt(),
                unitPrice = quote.packPrice / quote.unitsPerPack,
                currency = quote.currency,
                deliveryCharge = quote.delivery,
                otherCharges = quote.otherCharges,
                supplier = quote.supplier,
                expectedAt = quote.leadTimeDays?.let { now + TimeUnit.DAYS.toMillis(it.toLong()) },
            )
        )
    }

    /** Import duty is left out: it is normally not paid to the supplier. */
    fun agreedTotal(quantity: Int, unitPrice: Double, deliveryCharge: Double?, otherCharges: Double?): AgreedTotal {
        val goods = quantity * unitPrice
        return AgreedTotal(
            goods = goods,
            total = goods + (deliveryCharge ?: 0.0) + (otherCharges ?: 0.0),
            missing = buildList {
                if (deliveryCharge == null) add(Charge.DELIVERY)
                if (otherCharges == null) add(Charge.OTHER)
            },
        )
    }

    /** After dispatch, terms can only be filled in once, so older orders can still be completed. */
    fun canEditTerms(order: Shipment): Boolean = order.type == ShipmentType.INBOUND &&
        (order.status == ShipmentStatus.PENDING || (order.status != ShipmentStatus.CANCELLED && order.unitPrice == null))
}
