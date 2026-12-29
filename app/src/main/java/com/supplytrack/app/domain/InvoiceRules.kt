package com.supplytrack.app.domain

import com.supplytrack.app.data.Invoice
import com.supplytrack.app.data.InvoiceStatus
import com.supplytrack.app.data.ShipmentDetails
import com.supplytrack.app.data.ShipmentStatus

/** Declared from best to worst, so the worst of several findings decides the outcome. */
enum class MatchOutcome { MATCHED, AWAITING_DELIVERY, NEEDS_REVIEW, MISMATCH }

enum class InvoiceCharge(val label: String) {
    DELIVERY("delivery"),
    OTHER("other charges"),
}

/** One thing the check noticed. [outcome] is how bad it is; MATCHED means it is only worth knowing. */
sealed class Finding(val outcome: MatchOutcome) {
    data object OrderCancelled : Finding(MatchOutcome.MISMATCH)
    data class CurrencyDiffers(val agreed: String, val billed: String) : Finding(MatchOutcome.MISMATCH)
    data class NotReceived(val quantity: Int, val billedEarlier: Int, val unitPrice: Double, val amount: Double) :
        Finding(MatchOutcome.MISMATCH)
    data object AwaitingDelivery : Finding(MatchOutcome.AWAITING_DELIVERY)
    data class NotYetBilled(val quantity: Int) : Finding(MatchOutcome.MATCHED)
    data class NoAgreedPrice(val billed: Double) : Finding(MatchOutcome.NEEDS_REVIEW)
    data class PriceOver(val agreed: Double, val billed: Double, val amount: Double) : Finding(MatchOutcome.MISMATCH)
    data class PriceWithinTolerance(val agreed: Double, val billed: Double, val amount: Double) : Finding(MatchOutcome.MATCHED)
    data class PriceUnder(val agreed: Double, val billed: Double, val amount: Double) : Finding(MatchOutcome.MATCHED)
    data class ChargeNotAgreed(val charge: InvoiceCharge, val billed: Double) : Finding(MatchOutcome.NEEDS_REVIEW)
    data class ChargeOver(
        val charge: InvoiceCharge,
        val billed: Double,
        val agreed: Double,
        val billedEarlier: Double,
        val amount: Double,
    ) : Finding(MatchOutcome.MISMATCH)
}

/** What this invoice could bill. Null amounts were not agreed. */
data class ExpectedAmounts(
    /** Units received and not on an earlier invoice. */
    val quantity: Int,
    val unitPrice: Double?,
    val delivery: Double?,
    val otherCharges: Double?,
    /** What this invoice should come to. Null when there's no sound figure to compare with. */
    val total: Double?,
)

data class InvoiceCheck(
    val outcome: MatchOutcome,
    val findings: List<Finding>,
    val expected: ExpectedAmounts,
    val billedTotal: Double,
    val overcharge: Double,
)

data class InvoiceSummary(
    val unpaid: Int,
    val mismatched: Int,
    /** By currency code, because amounts in different currencies can't be added. */
    val overcharge: Map<String, Double>,
)

/** Checks a supplier's invoice against what was agreed and what has arrived. */
object InvoiceRules {
    private const val EPSILON = 1e-9
    private const val CENT = 0.01
    private const val PRICE_TOLERANCE = 0.005

    fun billedTotal(invoice: Invoice): Double =
        invoice.quantity * invoice.unitPrice + invoice.delivery + invoice.otherCharges

    fun isOverdue(invoice: Invoice, todayEpochDay: Long): Boolean =
        invoice.status != InvoiceStatus.PAID && invoice.dueEpochDay != null && invoice.dueEpochDay < todayEpochDay

    /** [all] are the invoices of the same order; it may or may not contain [invoice]. */
    fun check(invoice: Invoice, details: ShipmentDetails, all: List<Invoice>): InvoiceCheck {
        val order = details.shipment
        val received = details.receivedQuantity
        // A disputed invoice is left out because its corrected version replaces it.
        val earlier = all.filter { it.status != InvoiceStatus.DISPUTED && it.id != invoice.id && comesBefore(it, invoice) }
        val billedEarlier = earlier.sumOf { it.quantity }
        val billable = maxOf(received - billedEarlier, 0)
        val cancelled = order.status == ShipmentStatus.CANCELLED
        val otherCurrency = order.currency != null && order.currency != invoice.currency

        val priceFinding = if (otherCurrency) null else checkPrice(invoice, order.unitPrice)
        val chargeFindings = mutableListOf<Finding>()
        fun checkCharge(charge: InvoiceCharge, agreed: Double?, amount: (Invoice) -> Double): Double? {
            val before = earlier.filter { it.currency == invoice.currency }.sumOf(amount)
            val remaining = agreed?.let { maxOf(it - before, 0.0) }
            val billed = amount(invoice)
            if (!otherCurrency && billed > 0) {
                if (agreed == null) {
                    chargeFindings += Finding.ChargeNotAgreed(charge, billed)
                } else if (billed - remaining!! > CENT + EPSILON) {
                    chargeFindings += Finding.ChargeOver(charge, billed, agreed, before, billed - remaining)
                }
            }
            return remaining
        }
        val delivery = checkCharge(InvoiceCharge.DELIVERY, order.deliveryCharge) { it.delivery }
        val other = checkCharge(InvoiceCharge.OTHER, order.otherCharges) { it.otherCharges }

        val priceOrChargeMismatch = otherCurrency ||
            (chargeFindings + listOfNotNull(priceFinding)).any { it.outcome == MatchOutcome.MISMATCH }
        val awaiting = received == 0 && invoice.quantity > 0 && !priceOrChargeMismatch &&
            (order.status == ShipmentStatus.PENDING || order.status == ShipmentStatus.IN_TRANSIT)
        val excess = invoice.quantity - billable

        val findings = buildList {
            if (cancelled) add(Finding.OrderCancelled)
            if (otherCurrency) add(Finding.CurrencyDiffers(order.currency!!, invoice.currency))
            when {
                awaiting -> add(Finding.AwaitingDelivery)
                excess > 0 -> add(Finding.NotReceived(excess, billedEarlier, invoice.unitPrice, excess * invoice.unitPrice))
                excess < 0 -> add(Finding.NotYetBilled(-excess))
            }
            priceFinding?.let(::add)
            addAll(chargeFindings)
        }

        val billedTotal = billedTotal(invoice)
        val comparable = !cancelled && !otherCurrency && !awaiting && order.unitPrice != null &&
            (order.deliveryCharge != null || invoice.delivery == 0.0) &&
            (order.otherCharges != null || invoice.otherCharges == 0.0)
        val total = if (!comparable) null else {
            order.unitPrice!! * minOf(invoice.quantity, billable) +
                minOf(invoice.delivery, delivery ?: 0.0) + minOf(invoice.otherCharges, other ?: 0.0)
        }
        return InvoiceCheck(
            outcome = findings.maxOfOrNull { it.outcome } ?: MatchOutcome.MATCHED,
            findings = findings,
            expected = ExpectedAmounts(billable, order.unitPrice, delivery, other, total),
            billedTotal = billedTotal,
            overcharge = if (cancelled && received == 0) billedTotal else overcharge(findings),
        )
    }

    /**
     * Paid invoices come first, in the order they were paid, then the rest as they were added. Otherwise a
     * disputed invoice reopened after its corrected version was paid would match, and could be paid as well.
     */
    private fun comesBefore(other: Invoice, invoice: Invoice): Boolean {
        val otherPaid = other.paidAt ?: Long.MAX_VALUE
        val paid = invoice.paidAt ?: Long.MAX_VALUE
        return if (otherPaid != paid) otherPaid < paid else invoice.id == 0L || other.id < invoice.id
    }

    fun summary(invoices: List<Invoice>, orders: List<ShipmentDetails>): InvoiceSummary {
        val ordersById = orders.associateBy { it.shipment.id }
        val byOrder = invoices.groupBy { it.shipmentId }
        val checks = invoices.filter { it.status != InvoiceStatus.PAID }.mapNotNull { invoice ->
            ordersById[invoice.shipmentId]?.let { invoice to check(invoice, it, byOrder.getValue(invoice.shipmentId)) }
        }
        return InvoiceSummary(
            unpaid = checks.size,
            mismatched = checks.count { it.second.outcome == MatchOutcome.MISMATCH },
            overcharge = checks.filter { it.second.overcharge > 0 }
                .groupBy({ it.first.currency }, { it.second.overcharge })
                .mapValues { it.value.sum() },
        )
    }

    private fun checkPrice(invoice: Invoice, agreed: Double?): Finding? {
        val billed = invoice.unitPrice
        if (invoice.quantity == 0) return null
        if (agreed == null) return Finding.NoAgreedPrice(billed)
        val over = (billed - agreed) * invoice.quantity
        // Relative to the line, not per unit: a cent per unit is huge on a part costing half a cent.
        val tolerance = maxOf(CENT, PRICE_TOLERANCE * agreed * invoice.quantity)
        return when {
            over > tolerance + EPSILON -> Finding.PriceOver(agreed, billed, over)
            billed - agreed > EPSILON -> Finding.PriceWithinTolerance(agreed, billed, over)
            agreed - billed > EPSILON -> Finding.PriceUnder(agreed, billed, -over)
            else -> null
        }
    }

    private fun overcharge(findings: List<Finding>): Double {
        val notReceived = findings.filterIsInstance<Finding.NotReceived>().firstOrNull()
        val price = findings.filterIsInstance<Finding.PriceOver>().firstOrNull()
        // Units not received are counted at the billed price, which already holds their price excess.
        val countedTwice = if (notReceived != null && price != null) notReceived.quantity * (price.billed - price.agreed) else 0.0
        return (notReceived?.amount ?: 0.0) + (price?.amount ?: 0.0) - countedTwice +
            findings.filterIsInstance<Finding.ChargeOver>().sumOf { it.amount }
    }
}

/** Plain-text messages to a supplier about their invoice, for copying. */
object InvoiceText {

    /** Lists what is wrong with an invoice. Null unless it is a mismatch. */
    fun differences(
        invoice: Invoice,
        details: ShipmentDetails,
        check: InvoiceCheck,
        money: (Double) -> String,
        unitPrice: (Double) -> String,
    ): String? {
        if (check.outcome != MatchOutcome.MISMATCH) return null
        val unit = details.productUnit
        val lines = check.findings.mapNotNull { f ->
            when (f) {
                Finding.OrderCancelled -> "The order was cancelled, so we don't expect to be billed for it."
                is Finding.CurrencyDiffers -> "The invoice is in ${f.billed}, but the order was agreed in ${f.agreed}."
                is Finding.NotReceived ->
                    "It bills ${f.quantity} $unit that we have not received" +
                        (if (f.billedEarlier > 0) " (counting your earlier invoices)" else "") +
                        ": ${money(f.amount)}."
                is Finding.PriceOver ->
                    "The price is ${unitPrice(f.billed)} per unit, but we agreed ${unitPrice(f.agreed)}: ${money(f.amount)} more."
                is Finding.ChargeOver ->
                    "The charge for ${f.charge.label} is ${money(f.billed)}. We agreed ${money(f.agreed)}" +
                        (if (f.billedEarlier > 0) ", of which ${money(f.billedEarlier)} was already billed" else "") +
                        ": ${money(f.amount)} more."
                is Finding.ChargeNotAgreed -> "It bills ${money(f.billed)} for ${f.charge.label}, which we had not agreed."
                Finding.AwaitingDelivery,
                is Finding.NotYetBilled,
                is Finding.NoAgreedPrice,
                is Finding.PriceWithinTolerance,
                is Finding.PriceUnder -> null
            }
        }
        return buildString {
            appendLine("Hello,")
            appendLine()
            appendLine(
                "We checked your invoice ${invoice.number} for order ${details.shipment.reference} " +
                    "(${details.productName}) and found these differences:"
            )
            lines.forEach { appendLine("- $it") }
            appendLine()
            appendLine("Amounts exclude VAT. Could you please check and send a corrected invoice?")
            appendLine()
            append("Thank you.")
        }
    }
}
