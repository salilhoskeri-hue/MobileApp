package com.supplytrack.app.domain

import com.supplytrack.app.data.Quote
import java.util.Currency
import kotlin.math.roundToLong

enum class Charge(val label: String) {
    DELIVERY("delivery"),
    DUTY("import duty"),
    OTHER("other charges"),
}

/** What a quote costs for the quantity needed. All amounts are in the comparison's currency. */
data class QuoteCost(
    val quote: Quote,
    val unitPrice: Double,
    val unitsToBuy: Long,
    /** Units bought beyond the quantity needed, because of the minimum order or pack size. */
    val unitsLeftOver: Long,
    val goods: Double,
    val delivery: Double?,
    val duty: Double?,
    val otherCharges: Double?,
    /** Goods plus every charge the supplier stated. Not the full cost unless [isComplete]. */
    val knownTotal: Double,
    val costPerUnitNeeded: Double,
    val missing: List<Charge>,
    val isExpired: Boolean,
) {
    val isComplete: Boolean get() = missing.isEmpty()
}

data class QuoteRanking(
    /** Usable quotes first (complete, then incomplete), expired ones last; cheapest first within each. */
    val costs: List<QuoteCost>,
    /** Quotes with the lowest full cost. More than one on a tie, none if no quote is complete and in date. */
    val cheapestIds: Set<Long>,
    private val cheapestTotal: Double?,
) {
    /**
     * For an incomplete quote: how much its missing charges can add before it costs more than the
     * cheapest complete quote. Zero or less means it can't win. Null if there's nothing to compare.
     */
    fun headroom(cost: QuoteCost): Double? =
        if (cost.isComplete || cost.isExpired || cheapestTotal == null) null else cheapestTotal - cost.knownTotal
}

/** Turns supplier quotes into comparable costs for the quantity actually needed. */
object QuoteRules {

    fun cost(quote: Quote, quantityNeeded: Int, todayEpochDay: Long): QuoteCost {
        val units = unitsToBuy(quantityNeeded, quote.minimumOrder, quote.unitsPerPack)
        val rate = quote.exchangeRate
        val goods = units / quote.unitsPerPack * quote.packPrice * rate
        val delivery = quote.delivery?.times(rate)
        val duty = quote.duty?.times(rate)
        val other = quote.otherCharges?.times(rate)
        val total = goods + (delivery ?: 0.0) + (duty ?: 0.0) + (other ?: 0.0)
        return QuoteCost(
            quote = quote,
            unitPrice = quote.packPrice / quote.unitsPerPack * rate,
            unitsToBuy = units,
            unitsLeftOver = units - quantityNeeded,
            goods = goods,
            delivery = delivery,
            duty = duty,
            otherCharges = other,
            knownTotal = total,
            costPerUnitNeeded = total / quantityNeeded,
            missing = buildList {
                if (delivery == null) add(Charge.DELIVERY)
                if (duty == null) add(Charge.DUTY)
                if (other == null) add(Charge.OTHER)
            },
            isExpired = quote.validUntilEpochDay != null && quote.validUntilEpochDay < todayEpochDay,
        )
    }

    fun rank(quotes: List<Quote>, quantityNeeded: Int, todayEpochDay: Long): QuoteRanking {
        val costs = quotes.map { cost(it, quantityNeeded, todayEpochDay) }
            .sortedWith(compareBy({ it.isExpired }, { !it.isComplete }, { it.knownTotal }))
        val usable = costs.filter { it.isComplete && !it.isExpired }
        val cheapest = usable.minOfOrNull { it.knownTotal }
        return QuoteRanking(
            costs = costs,
            cheapestIds = usable.filter { cents(it.knownTotal) == cents(cheapest!!) }.map { it.quote.id }.toSet(),
            cheapestTotal = cheapest,
        )
    }

    /** The smallest number of whole packs that covers both the need and the minimum order, in units. */
    fun unitsToBuy(quantityNeeded: Int, minimumOrder: Int, unitsPerPack: Int): Long {
        val atLeast = maxOf(quantityNeeded, minimumOrder).toLong()
        val packs = (atLeast + unitsPerPack - 1) / unitsPerPack
        return packs * unitsPerPack
    }

    private fun cents(amount: Double): Long = (amount * 100).roundToLong()
}

/**
 * Reads an amount typed with either a decimal point or a decimal comma. Returns null when it isn't
 * a number, or when it can't tell which was meant: "1,250" could be 1250 or 1.25.
 */
fun parseAmount(text: String): Double? {
    val t = text.trim()
    if (t.isEmpty() || t.any { it !in '0'..'9' && it != '.' && it != ',' }) return null
    val comma = t.lastIndexOf(',')
    val dot = t.lastIndexOf('.')
    val normalized = when {
        comma >= 0 && dot >= 0 -> {
            val (decimal, grouping) = if (comma > dot) ',' to '.' else '.' to ','
            val whole = t.substringBefore(decimal)
            if (!whole.matches(Regex("""\d{1,3}(\Q$grouping\E\d{3})+"""))) return null
            whole.replace(grouping.toString(), "") + "." + t.substringAfter(decimal)
        }
        comma >= 0 -> {
            val whole = t.substringBefore(',')
            if (t.length - comma - 1 == 3 && whole.any { it != '0' }) return null
            t.replace(',', '.')
        }
        else -> t
    }
    return normalized.toDoubleOrNull()
}

/** Upper-cased ISO 4217 code, or null if [text] isn't a known currency. */
fun parseCurrency(text: String): String? {
    val code = text.trim().uppercase()
    return runCatching { Currency.getInstance(code).currencyCode }.getOrNull()
}
