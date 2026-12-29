package com.supplytrack.app.domain

import com.supplytrack.app.data.ShipmentStatus
import com.supplytrack.app.data.ShipmentType
import java.util.Locale

/** How what arrived compares with what was ordered. */
sealed interface ReceiptOutcome {
    val text: String

    data class Open(val quantity: Int) : ReceiptOutcome {
        override val text get() = "$quantity still to come"
    }

    data class Short(val quantity: Int, val percent: Double) : ReceiptOutcome {
        override val text get() = "Short by $quantity (${formatPercent(percent)})"
    }

    data class Over(val quantity: Int, val percent: Double) : ReceiptOutcome {
        override val text get() = "Over by $quantity (${formatPercent(percent)})"
    }
}

private fun formatPercent(percent: Double): String = String.format(Locale.ROOT, "%.1f%%", percent)

/** Receiving a purchase order, which may arrive in several deliveries. */
object ReceiptRules {

    /** Why [quantity] can't be received, or null if it can. */
    fun receiveProblem(type: ShipmentType, status: ShipmentStatus, received: Int, quantity: Int): String? =
        stateProblem(type, status) ?: when {
            quantity <= 0 -> "Enter a quantity above zero"
            quantity > Int.MAX_VALUE - received -> "That quantity is too large"
            else -> null
        }

    /**
     * Why the order can't be closed with less than was ordered, or null if it can.
     * Nothing needs to have arrived: the goods may never come.
     */
    fun closeShortProblem(type: ShipmentType, status: ShipmentStatus): String? = stateProblem(type, status)

    private fun stateProblem(type: ShipmentType, status: ShipmentStatus): String? = when {
        type != ShipmentType.INBOUND -> "Only purchase orders can be received"
        status == ShipmentStatus.PENDING -> "Mark the order shipped first"
        status == ShipmentStatus.DELIVERED -> "This order is already delivered"
        status == ShipmentStatus.CANCELLED -> "This order was cancelled"
        else -> null
    }

    fun statusAfterReceiving(ordered: Int, totalReceived: Int): ShipmentStatus =
        if (totalReceived >= ordered) ShipmentStatus.DELIVERED else ShipmentStatus.IN_TRANSIT

    fun openQuantity(ordered: Int, received: Int): Int = maxOf(ordered - received, 0)

    /** Null when there is nothing to add: not shipped, cancelled, or delivered exactly as ordered. */
    fun outcome(status: ShipmentStatus, ordered: Int, received: Int): ReceiptOutcome? = when {
        status == ShipmentStatus.IN_TRANSIT -> ReceiptOutcome.Open(openQuantity(ordered, received))
        status != ShipmentStatus.DELIVERED -> null
        received < ordered -> ReceiptOutcome.Short(ordered - received, percentOf(ordered - received, ordered))
        received > ordered -> ReceiptOutcome.Over(received - ordered, percentOf(received - ordered, ordered))
        else -> null
    }

    private fun percentOf(part: Int, whole: Int): Double = part * 100.0 / whole

    /** What to tell the user after [quantity] arrived, bringing the order's total to [totalReceived]. */
    fun receivedMessage(reference: String, unit: String, ordered: Int, quantity: Int, totalReceived: Int): String =
        if (statusAfterReceiving(ordered, totalReceived) == ShipmentStatus.DELIVERED) {
            "$reference received · $quantity $unit added to stock"
        } else {
            "$reference: $quantity $unit added to stock, ${openQuantity(ordered, totalReceived)} still to come"
        }
}
