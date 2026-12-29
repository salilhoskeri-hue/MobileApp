package com.supplytrack.app

import android.graphics.Bitmap
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * End-to-end walkthrough of the app on a fresh install (with its sample data).
 * Checks the main flows and saves a screenshot after each step to
 * files/screenshots in the app's private storage, where CI collects them.
 */
@RunWith(AndroidJUnit4::class)
class AppWalkthroughTest {

    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private var shotCount = 0

    @Test
    fun walkThroughMainFlows() {
        // Dashboard: sample data is seeded in the background on first launch.
        waitForText("Hex nuts M8")
        compose.onNodeWithText("Buy 13 box from Acme Components").assertIsDisplayed()
        screenshot("dashboard")

        // Inventory list and search.
        compose.onNodeWithTag("nav_inventory").performClick()
        waitForText("Bubble wrap roll")
        screenshot("inventory")
        compose.onNodeWithTag("inventory_search").performTextInput("bolt")
        waitUntilGone("Bubble wrap roll")
        compose.onNodeWithText("Steel bolts M8").assertIsDisplayed()
        closeSoftKeyboard()
        screenshot("inventory_search")
        compose.onNodeWithTag("inventory_search").performTextClearance()
        closeSoftKeyboard()

        // Product detail: receiving stock updates the count and the history.
        waitForText("Controller board v2")
        compose.onNodeWithText("Controller board v2").performClick()
        waitForText("55 pcs")
        screenshot("product_detail")
        compose.onNodeWithText("Receive").performClick()
        compose.onNodeWithTag("adjust_qty").performTextInput("5")
        compose.onNodeWithTag("adjust_confirm").performClick()
        waitForText("60 pcs")
        compose.onNodeWithText("+5").assertExists()
        closeSoftKeyboard()
        screenshot("product_after_receiving")
        compose.onNodeWithContentDescription("Back").performClick()

        // Shipments: dispatching a sale removes stock, receiving a PO adds it.
        compose.onNodeWithTag("nav_shipments").performClick()
        waitForText("SO-00003")
        screenshot("shipments")
        compose.onNodeWithText("Dispatch").performClick()
        waitForText("SO-00003 dispatched", substring = true)
        screenshot("shipment_dispatched")
        compose.onNodeWithText("Receive").performClick()
        compose.onNodeWithTag("receive_qty").performTextReplacement("25")
        closeSoftKeyboard()
        screenshot("receive_part_of_order")
        compose.onNodeWithTag("receive_confirm").performClick()
        waitForText("PO-00001: 25 pcs added to stock, 15 still to come")

        // An invoice for the whole order doesn't match until the rest arrives.
        compose.onNodeWithText("PO-00001").performClick()
        waitForText("Received 25 of 40 pcs")
        compose.onNodeWithText("€1,870.00").assertExists()
        screenshot("order")
        compose.onNodeWithTag("add_invoice").performScrollTo().performClick()
        waitForText("New invoice")
        enterInvoice(number = "INV-100", quantity = "40", price = "46")
        compose.onNodeWithTag("invoice_delivery").performScrollTo().performTextInput("30")
        closeSoftKeyboard()
        screenshot("new_invoice_form")
        compose.onNodeWithTag("save_invoice").performScrollTo().performClick()
        waitForText("Doesn't match")
        compose.onNodeWithText("Billed 15 pcs not received, worth €690.00.").assertExists()
        screenshot("invoice_mismatch")
        compose.onNodeWithContentDescription("Back").performClick()
        waitForText("Received 25 of 40 pcs")
        compose.onNodeWithTag("receive_order").performScrollTo().performClick()
        compose.onNodeWithTag("receive_confirm").performClick()
        waitForText("Received 40 of 40 pcs")
        compose.onNodeWithText("Invoice INV-100").performScrollTo().performClick()
        waitForText("Everything agrees with the order and what arrived.")
        compose.onNodeWithTag("pay_invoice").performScrollTo().performClick()
        waitForText("Marked as paid", substring = true)
        screenshot("invoice_paid")
        compose.onNodeWithContentDescription("Back").performClick()
        waitForText("Received 40 of 40 pcs")
        compose.onNodeWithContentDescription("Back").performClick()
        waitForText("Shipments")

        // A sale larger than the stock on hand can be created but not dispatched.
        compose.onNodeWithTag("new_shipment").performClick()
        waitForText("New shipment")
        compose.onNodeWithTag("type_outbound").performClick()
        compose.onNodeWithTag("shipment_product").performClick()
        waitForText("Hex nuts M8 (HW-1002) · 18 box")
        compose.onNodeWithText("Hex nuts M8 (HW-1002) · 18 box", useUnmergedTree = true).performClick()
        compose.onNodeWithTag("shipment_quantity").performTextInput("50")
        compose.onNodeWithTag("shipment_partner").performTextInput("Test Retail Co")
        closeSoftKeyboard()
        screenshot("new_shipment_form")
        compose.onNodeWithText("Create sales shipment").performScrollTo().performClick()
        waitForText("To Test Retail Co", substring = true)
        compose.onNodeWithText("Dispatch").performClick()
        waitForText("Not enough stock", substring = true)
        screenshot("dispatch_blocked_low_stock")

        // Suppliers.
        compose.onNodeWithTag("nav_suppliers").performClick()
        waitForText("Acme Components")
        screenshot("suppliers")

        // Quotes: the lowest unit price isn't the cheapest order, and a missing charge is flagged.
        compose.onNodeWithTag("nav_quotes").performClick()
        waitForText("cheapest: Acme Components", substring = true)
        screenshot("quote_comparisons")
        compose.onNodeWithText("Hex nuts M8").performClick()
        waitForText("Side by side")
        compose.onNodeWithText("Not stated: import duty").assertExists()
        compose.onNodeWithText("You'd buy 80, 40 more than you need.").assertExists()
        screenshot("quote_comparison")
        compose.onNodeWithText("Side by side").performScrollTo()
        compose.onNodeWithText("Totals exclude VAT.").performScrollTo()
        screenshot("quote_side_by_side")

        // Adding a cheaper complete quote (40 × 5 + 10) changes the winner.
        compose.onNodeWithTag("add_quote").performClick()
        waitForText("New quote")
        compose.onNodeWithTag("quote_supplier").performTextInput("Test Fasteners Co")
        compose.onNodeWithTag("quote_price").performScrollTo().performTextInput("5")
        compose.onNodeWithTag("quote_delivery").performScrollTo().performTextInput("10")
        compose.onNodeWithTag("quote_duty").performScrollTo().performTextInput("0")
        compose.onNodeWithTag("quote_other").performScrollTo().performTextInput("0")
        closeSoftKeyboard()
        screenshot("new_quote_form")
        compose.onNodeWithTag("save_quote").performScrollTo().performClick()
        waitForText("€210.00")
        compose.onAllNodesWithText("Choose")[0].performScrollTo().performClick()
        compose.onNodeWithTag("choose_confirm").performClick()
        waitForText("Chosen")
        closeSoftKeyboard()
        screenshot("quote_chosen")

        // The chosen quote becomes an order at the agreed price, only once.
        compose.onNodeWithTag("create_order").performScrollTo().performClick()
        waitForText("40 box from Test Fasteners Co")
        compose.onNodeWithText("€210.00").assertExists()
        screenshot("order_from_quote")
        compose.onNodeWithTag("add_invoice").performScrollTo().performClick()
        waitForText("New invoice")
        enterInvoice(number = "INV-200", quantity = "40", price = "5.50")
        compose.onNodeWithTag("save_invoice").performScrollTo().performClick()
        waitForText("Doesn't match")
        compose.onNodeWithText("€20.00 too much.", substring = true).assertExists()
        compose.onNodeWithContentDescription("Back").performClick()
        waitForText("40 box from Test Fasteners Co")
        compose.onNodeWithContentDescription("Back").performClick()
        waitForText("Open order")
        compose.onNodeWithContentDescription("Back").performClick()
        waitForText("chose Test Fasteners Co", substring = true)

        // Only the unpaid invoice is left to pay.
        compose.onNodeWithTag("nav_shipments").performClick()
        compose.onNodeWithTag("open_invoices").performClick()
        waitForText("INV-200", substring = true)
        compose.onAllNodesWithText("INV-100", substring = true).assertCountEquals(0)
        screenshot("invoices")
        compose.onNodeWithContentDescription("Back").performClick()
        waitForText("Shipments")

        // Dashboard reflects everything above.
        compose.onNodeWithTag("nav_dashboard").performClick()
        waitForText("What to buy")
        screenshot("dashboard_after_changes")

        // 18 on hand and 40 ordered, but 50 are sold: 23 more clear the alert, at the chosen quote's price.
        compose.onNodeWithTag("open_reorder").performClick()
        waitForText("Buy 23 box")
        screenshot("what_to_buy")
        compose.onNodeWithTag("order_HW-1002").performClick()
        waitForText("Goods total: €115.00")
        closeSoftKeyboard()
        screenshot("order_suggestion")
        compose.onNodeWithTag("reorder_confirm").performClick()
        waitForText("Hex nuts M8: 18 box on hand, 63 still to come")
        screenshot("already_on_order")
    }

    private fun enterInvoice(number: String, quantity: String, price: String) {
        compose.onNodeWithTag("invoice_number").performTextInput(number)
        compose.onNodeWithTag("invoice_qty").performScrollTo().performTextInput(quantity)
        compose.onNodeWithTag("invoice_price").performScrollTo().performTextInput(price)
        closeSoftKeyboard()
    }

    private fun waitForText(text: String, substring: Boolean = false) {
        compose.waitUntil(TIMEOUT_MS) {
            compose.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun waitUntilGone(text: String) {
        compose.waitUntil(TIMEOUT_MS) {
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isEmpty()
        }
    }

    /**
     * Hides the on-screen keyboard through the window's insets controller.
     * (Espresso's closeSoftKeyboard needs window focus, which a slow emulator
     * can briefly lose to system dialogs.)
     */
    private fun closeSoftKeyboard() {
        compose.activityRule.scenario.onActivity { activity ->
            WindowCompat.getInsetsController(activity.window, activity.window.decorView)
                .hide(WindowInsetsCompat.Type.ime())
        }
        compose.waitForIdle()
    }

    private fun screenshot(name: String) {
        compose.waitForIdle()
        // Give the emulator's software renderer time to put the latest frame on screen.
        Thread.sleep(1_000)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val bitmap = instrumentation.uiAutomation.takeScreenshot() ?: return
        val dir = File(instrumentation.targetContext.filesDir, "screenshots").apply { mkdirs() }
        shotCount++
        File(dir, "%02d_%s.png".format(shotCount, name)).outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}
