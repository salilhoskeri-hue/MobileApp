package com.supplytrack.app.domain

import com.supplytrack.app.data.ShipmentStatus.CANCELLED
import com.supplytrack.app.data.ShipmentStatus.DELIVERED
import com.supplytrack.app.data.ShipmentStatus.IN_TRANSIT
import com.supplytrack.app.data.ShipmentStatus.PENDING
import com.supplytrack.app.data.ShipmentType.INBOUND
import com.supplytrack.app.data.ShipmentType.OUTBOUND
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ReceiptRulesTest {

    @Test
    fun onlyAShippedPurchaseOrderCanBeReceived() {
        assertNull(ReceiptRules.receiveProblem(INBOUND, IN_TRANSIT, 0, 1))
        assertNotNull(ReceiptRules.receiveProblem(OUTBOUND, IN_TRANSIT, 0, 1))
        listOf(PENDING, DELIVERED, CANCELLED).forEach {
            assertNotNull(ReceiptRules.receiveProblem(INBOUND, it, 0, 1))
        }
    }

    @Test
    fun quantityMustBeAboveZero() {
        assertNotNull(ReceiptRules.receiveProblem(INBOUND, IN_TRANSIT, 0, 0))
        assertNotNull(ReceiptRules.receiveProblem(INBOUND, IN_TRANSIT, 0, -5))
    }

    @Test
    fun runningTotalCannotOverflow() {
        assertNull(ReceiptRules.receiveProblem(INBOUND, IN_TRANSIT, 1, Int.MAX_VALUE - 1))
        assertNotNull(ReceiptRules.receiveProblem(INBOUND, IN_TRANSIT, 1, Int.MAX_VALUE))
    }

    @Test
    fun closingShortNeedsAShippedPurchaseOrder() {
        assertNull(ReceiptRules.closeShortProblem(INBOUND, IN_TRANSIT))
        assertNotNull(ReceiptRules.closeShortProblem(OUTBOUND, IN_TRANSIT))
        listOf(PENDING, DELIVERED, CANCELLED).forEach {
            assertNotNull(ReceiptRules.closeShortProblem(INBOUND, it))
        }
    }

    @Test
    fun twoPartDeliveryThenClosedShort() {
        assertEquals(IN_TRANSIT, ReceiptRules.statusAfterReceiving(120, 60))
        assertEquals(ReceiptOutcome.Open(60), ReceiptRules.outcome(IN_TRANSIT, 120, 60))
        assertEquals(IN_TRANSIT, ReceiptRules.statusAfterReceiving(120, 110))
        assertEquals(ReceiptOutcome.Open(10), ReceiptRules.outcome(IN_TRANSIT, 120, 110))
        assertEquals("Short by 10 (8.3%)", ReceiptRules.outcome(DELIVERED, 120, 110)?.text)
    }

    @Test
    fun overDeliveryCompletesTheOrder() {
        assertNull(ReceiptRules.receiveProblem(INBOUND, IN_TRANSIT, 0, 130))
        assertEquals(DELIVERED, ReceiptRules.statusAfterReceiving(120, 130))
        assertEquals("Over by 10 (8.3%)", ReceiptRules.outcome(DELIVERED, 120, 130)?.text)
        assertEquals(0, ReceiptRules.openQuantity(120, 130))
    }

    @Test
    fun exactDeliveryAndUnshippedOrdersHaveNoOutcome() {
        assertEquals(DELIVERED, ReceiptRules.statusAfterReceiving(120, 120))
        assertNull(ReceiptRules.outcome(DELIVERED, 120, 120))
        assertNull(ReceiptRules.outcome(PENDING, 120, 0))
        assertNull(ReceiptRules.outcome(CANCELLED, 120, 0))
    }

    @Test
    fun messageSaysWhetherMoreIsToCome() {
        assertEquals(
            "PO-00001: 25 pcs added to stock, 15 still to come",
            ReceiptRules.receivedMessage("PO-00001", "pcs", ordered = 40, quantity = 25, totalReceived = 25),
        )
        assertEquals(
            "PO-00001 received · 40 pcs added to stock",
            ReceiptRules.receivedMessage("PO-00001", "pcs", ordered = 40, quantity = 40, totalReceived = 40),
        )
    }
}
