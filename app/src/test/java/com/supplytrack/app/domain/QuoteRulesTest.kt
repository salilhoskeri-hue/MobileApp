package com.supplytrack.app.domain

import com.supplytrack.app.data.ComparisonDetails
import com.supplytrack.app.data.Quote
import com.supplytrack.app.data.QuoteComparison
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuoteRulesTest {
    private val today = 20_000L

    private fun quote(
        id: Long,
        price: Double,
        moq: Int = 1,
        pack: Int = 1,
        delivery: Double? = 0.0,
        duty: Double? = 0.0,
        other: Double? = 0.0,
        currency: String = "EUR",
        rate: Double = 1.0,
        validUntil: Long? = null,
    ) = Quote(
        id = id, comparisonId = 1, supplier = "S$id", packPrice = price, unitsPerPack = pack, currency = currency,
        exchangeRate = rate, minimumOrder = moq, delivery = delivery, duty = duty, otherCharges = other,
        validUntilEpochDay = validUntil,
    )

    // The worked example from the plan: 500 units, 1 USD = 0.90 EUR.
    private val a = quote(1, 4.10, moq = 100, delivery = 120.0)
    private val b = quote(2, 3.60, moq = 800, delivery = 180.0)
    private val c = quote(3, 3.90, moq = 500, delivery = 260.0 / 0.9, duty = null, currency = "USD", rate = 0.9)

    @Test
    fun `worked example gives the full cost of each quote`() {
        val ranking = QuoteRules.rank(listOf(c, b, a), 500, today)
        assertEquals(listOf(1L, 2L, 3L), ranking.costs.map { it.quote.id })
        val (costA, costB, costC) = ranking.costs
        assertEquals(2170.0, costA.knownTotal, 0.001)
        assertEquals(4.34, costA.costPerUnitNeeded, 0.001)
        assertEquals(3060.0, costB.knownTotal, 0.001)
        assertEquals(300L, costB.unitsLeftOver)
        assertEquals(6.12, costB.costPerUnitNeeded, 0.001)
        assertEquals(3.51, costC.unitPrice, 0.001)
        assertEquals(2015.0, costC.knownTotal, 0.001)
    }

    @Test
    fun `incomplete quote is never cheapest and shows its headroom`() {
        val ranking = QuoteRules.rank(listOf(a, b, c), 500, today)
        assertEquals(setOf(1L), ranking.cheapestIds)
        val costC = ranking.costs.single { it.quote.id == 3L }
        assertEquals(listOf(Charge.DUTY), costC.missing)
        assertEquals(155.0, ranking.headroom(costC)!!, 0.001)
        assertNull(ranking.headroom(ranking.costs.first()))
    }

    @Test
    fun `no cheapest or headroom without a complete quote`() {
        val ranking = QuoteRules.rank(listOf(c), 500, today)
        assertTrue(ranking.cheapestIds.isEmpty())
        assertNull(ranking.headroom(ranking.costs.single()))
    }

    @Test
    fun `quantity rounds up to whole packs after the minimum order`() {
        assertEquals(500L, QuoteRules.unitsToBuy(500, 1, 1))
        assertEquals(504L, QuoteRules.unitsToBuy(500, 1, 12))
        assertEquals(804L, QuoteRules.unitsToBuy(500, 800, 12))
        assertEquals(10L, QuoteRules.unitsToBuy(10, 10, 10))
    }

    @Test
    fun `pack price is spread over its units`() {
        val cost = QuoteRules.cost(quote(1, 24.0, pack = 12), 30, today)
        assertEquals(2.0, cost.unitPrice, 0.001)
        assertEquals(36L, cost.unitsToBuy)
        assertEquals(72.0, cost.goods, 0.001)
    }

    @Test
    fun `expired quotes can't be cheapest and sort last`() {
        val expired = quote(1, 1.0, validUntil = today - 1)
        val lastDay = quote(2, 2.0, validUntil = today)
        val ranking = QuoteRules.rank(listOf(expired, lastDay), 10, today)
        assertEquals(listOf(2L, 1L), ranking.costs.map { it.quote.id })
        assertEquals(setOf(2L), ranking.cheapestIds)
        assertFalse(ranking.costs.first().isExpired)
    }

    @Test
    fun `ties are all marked cheapest`() {
        val ranking = QuoteRules.rank(listOf(quote(1, 0.3), quote(2, 0.1, delivery = 2.0)), 10, today)
        assertEquals(setOf(1L, 2L), ranking.cheapestIds)
    }

    @Test
    fun `amounts accept a decimal point or comma but not an ambiguous one`() {
        assertEquals(4.1, parseAmount("4.10")!!, 0.0)
        assertEquals(4.1, parseAmount(" 4,10 ")!!, 0.0)
        assertEquals(0.125, parseAmount("0,125")!!, 0.0)
        assertEquals(0.125, parseAmount("0.125")!!, 0.0)
        assertEquals(1250.5, parseAmount("1,250.50")!!, 0.0)
        assertEquals(1250.5, parseAmount("1.250,50")!!, 0.0)
        assertEquals(0.0, parseAmount("0")!!, 0.0)
        listOf("", "1,250", "1,2,3", "1.2.3", "12,34.5", "-1", "1e5", "NaN", "abc", ".").forEach {
            assertNull("\"$it\"", parseAmount(it))
        }
    }

    @Test
    fun `currency codes are checked`() {
        assertEquals("EUR", parseCurrency(" eur "))
        assertNull(parseCurrency("EURO"))
        assertNull(parseCurrency(""))
    }

    @Test
    fun `question lists only what the quote left out`() {
        val details = ComparisonDetails(
            QuoteComparison(id = 1, productId = 1, quantity = 500, currency = "EUR", createdAt = 0),
            "Brackets", "BR-1", "pcs", emptyList(),
        )
        val partial = c.copy(leadTimeDays = 30, paymentTerms = "30 days", validUntilEpochDay = today)
        val text = QuoteText.questionFor(QuoteRules.cost(partial, 500, today), details)!!
        assertTrue(text.contains("500 pcs"))
        assertTrue(text.contains("import duty"))
        assertFalse(text.contains("delivery cost"))
        assertFalse(text.contains("lead time"))
        assertNull(QuoteText.questionFor(QuoteRules.cost(partial.copy(duty = 0.0), 500, today), details))
    }
}
