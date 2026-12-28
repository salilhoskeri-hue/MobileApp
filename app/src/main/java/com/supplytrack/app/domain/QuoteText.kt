package com.supplytrack.app.domain

import com.supplytrack.app.data.ComparisonDetails

/** Plain-text messages built from a comparison, for copying or sharing. */
object QuoteText {

    /** Asks a supplier for whatever their quote left out. Null if nothing is missing. */
    fun questionFor(cost: QuoteCost, details: ComparisonDetails): String? {
        val q = cost.quote
        val questions = buildList {
            if (Charge.DELIVERY in cost.missing) add("What is the delivery cost, or is it included?")
            if (Charge.DUTY in cost.missing) add("Will import duty apply, and if so, who pays it and how much?")
            if (Charge.OTHER in cost.missing) add("Are there any other charges, such as tooling, setup or packaging?")
            if (q.leadTimeDays == null) add("What is the lead time?")
            if (q.paymentTerms.isBlank()) add("What are the payment terms?")
            if (q.validUntilEpochDay == null) add("Until what date is the quote valid?")
        }
        if (questions.isEmpty()) return null
        return buildString {
            appendLine("Hello,")
            appendLine()
            appendLine("Thank you for your quote for ${details.productName}. We need ${details.comparison.quantity} ${details.productUnit}.")
            appendLine("Before we decide, could you please confirm:")
            questions.forEach { appendLine("- $it") }
            appendLine()
            append("Thank you.")
        }
    }

    fun summary(details: ComparisonDetails, ranking: QuoteRanking, money: (Double) -> String): String = buildString {
        val c = details.comparison
        appendLine("Quotes for ${c.quantity} ${details.productUnit} of ${details.productName} (${details.productSku})")
        ranking.costs.forEach { cost ->
            appendLine()
            append(cost.quote.supplier).append(": ").append(money(cost.knownTotal))
            if (!cost.isComplete) append(" plus ").append(cost.missing.joinToString { it.label }).append(" (not stated)")
            if (cost.quote.id in ranking.cheapestIds) append(" - cheapest complete quote")
            if (cost.isExpired) append(" - expired")
            appendLine()
            append("  Buys ${cost.unitsToBuy} ${details.productUnit}")
            if (cost.unitsLeftOver > 0) append(", ${cost.unitsLeftOver} more than needed")
            cost.quote.leadTimeDays?.let { append(", $it days lead time") }
            if (cost.quote.paymentTerms.isNotBlank()) append(", payment: ${cost.quote.paymentTerms}")
            appendLine()
        }
        ranking.costs.firstOrNull { it.quote.id == c.chosenQuoteId }?.let {
            appendLine()
            append("Chosen: ").append(it.quote.supplier)
            if (c.chosenReason.isNotBlank()) append(" - ").append(c.chosenReason)
            appendLine()
        }
        appendLine()
        append("Totals exclude VAT.")
    }
}
