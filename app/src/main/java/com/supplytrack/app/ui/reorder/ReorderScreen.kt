package com.supplytrack.app.ui.reorder

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.supplytrack.app.domain.CoveredProduct
import com.supplytrack.app.domain.Offer
import com.supplytrack.app.domain.OfferSource
import com.supplytrack.app.domain.OrderDraft
import com.supplytrack.app.domain.OrderFromQuote
import com.supplytrack.app.domain.OrderRules
import com.supplytrack.app.domain.ReorderRules
import com.supplytrack.app.domain.ReorderSuggestion
import com.supplytrack.app.ui.AppViewModelProvider
import com.supplytrack.app.ui.common.BackButton
import com.supplytrack.app.ui.common.EmptyState
import com.supplytrack.app.ui.common.FormField
import com.supplytrack.app.ui.common.SectionHeader
import com.supplytrack.app.ui.common.formatDate
import com.supplytrack.app.ui.common.formatMoney
import com.supplytrack.app.ui.common.formatUnitPrice
import kotlinx.coroutines.launch

/** What to buy now, and what is already on its way. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReorderScreen(
    onDone: () -> Unit,
    onOpenOrder: (Long) -> Unit,
    onProductClick: (Long) -> Unit,
    viewModel: ReorderViewModel = viewModel(factory = AppViewModelProvider.Factory),
) {
    val plan by viewModel.plan.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var orderingId by rememberSaveable { mutableStateOf<Long?>(null) }
    val ordering = plan?.suggestions?.firstOrNull { it.product.id == orderingId && it.offer != null }

    // Forgotten, so the dialog doesn't come back by itself if the product runs low again.
    LaunchedEffect(plan, orderingId) { if (plan != null && ordering == null) orderingId = null }
    // The snackbars are shown outside these effects, which restart as soon as their value is cleared.
    LaunchedEffect(viewModel.createdOrderId) {
        viewModel.createdOrderId?.let { id ->
            scope.launch {
                val result = snackbar.showSnackbar("Order created", actionLabel = "Open", duration = SnackbarDuration.Long)
                if (result == SnackbarResult.ActionPerformed) onOpenOrder(id)
            }
            viewModel.createdShown()
        }
    }
    LaunchedEffect(viewModel.message) {
        viewModel.message?.let {
            scope.launch { snackbar.showSnackbar(it) }
            viewModel.messageShown()
        }
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text("What to buy") }, navigationIcon = { BackButton(onDone) }) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val current = plan ?: return@Scaffold
        if (current.suggestions.isEmpty() && current.covered.isEmpty()) {
            EmptyState(
                icon = Icons.Filled.CheckCircle,
                title = "Nothing to buy",
                message = "Products show up here when they run low.",
                modifier = Modifier.padding(padding),
            )
            return@Scaffold
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(current.suggestions, key = { "s${it.product.id}" }) { suggestion ->
                SuggestionCard(
                    suggestion = suggestion,
                    onOrder = { orderingId = suggestion.product.id },
                    onChooseSupplier = { onProductClick(suggestion.product.id) },
                )
            }
            if (current.covered.isNotEmpty()) {
                item { SectionHeader("Already on order") }
                items(current.covered, key = { "c${it.product.id}" }) { covered ->
                    CoveredRow(covered, onClick = { onProductClick(covered.product.id) })
                }
            }
        }
    }

    ordering?.let { suggestion ->
        suggestion.offer?.let { offer ->
            OrderDialog(
                suggestion = suggestion,
                offer = offer,
                busy = viewModel.creating,
                onConfirm = { quantity ->
                    orderingId = null
                    viewModel.order(suggestion, quantity)
                },
                onDismiss = { orderingId = null },
            )
        }
    }
}

@Composable
private fun SuggestionCard(suggestion: ReorderSuggestion, onOrder: () -> Unit, onChooseSupplier: () -> Unit) {
    val product = suggestion.product
    val offer = suggestion.offer
    Card(Modifier.fillMaxWidth().testTag("suggestion_${product.sku}")) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(product.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                if (suggestion.urgent) UrgentBadge()
            }
            Text(buyText(suggestion), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            Text(ReorderRules.reason(suggestion), style = MaterialTheme.typography.bodyMedium)
            if (offer == null) {
                Text("No supplier known", style = MaterialTheme.typography.bodyMedium)
                OutlinedButton(onClick = onChooseSupplier) { Text("Choose a supplier") }
            } else {
                Text("${offer.supplier} · ${offer.source.label}", style = MaterialTheme.typography.bodyMedium)
                if (offer.unitPrice != null && offer.currency != null) {
                    Text(
                        "${formatUnitPrice(offer.unitPrice, offer.currency)} per ${product.unit}",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Button(onClick = onOrder, modifier = Modifier.testTag("order_${product.sku}")) { Text("Order") }
            }
        }
    }
}

private val OfferSource.label: String
    get() = when (this) {
        OfferSource.CHOSEN_QUOTE -> "Your chosen quote"
        OfferSource.CHEAPEST_QUOTE -> "Cheapest complete quote"
        OfferSource.LAST_ORDER -> "Your last order"
        OfferSource.USUAL_SUPPLIER -> "Usual supplier, no agreed price"
    }

@Composable
private fun CoveredRow(covered: CoveredProduct, onClick: () -> Unit) {
    val product = covered.product
    val position = covered.position
    Card(onClick = onClick) {
        ListItem(
            headlineContent = {
                Text("${product.name}: ${position.onHand} ${product.unit} on hand, ${position.onOrder} still to come")
            },
        )
    }
}

@Composable
private fun OrderDialog(
    suggestion: ReorderSuggestion,
    offer: Offer,
    busy: Boolean,
    onConfirm: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val product = suggestion.product
    var text by rememberSaveable(product.id) { mutableStateOf(suggestion.quantity.toString()) }
    val quantity = text.trim().toIntOrNull()
    val now = remember { System.currentTimeMillis() }
    val draft = quantity?.let { ReorderRules.draft(offer, it, now) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Order ${product.name}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FormField(
                    value = text,
                    onValueChange = { text = it },
                    label = "Quantity (${product.unit})",
                    modifier = Modifier.testTag("reorder_qty"),
                    keyboardType = KeyboardType.Number,
                    isError = draft !is OrderFromQuote.Ready,
                    supportingText = if (quantity == null) "Enter a whole number above zero" else null,
                )
                when (draft) {
                    is OrderFromQuote.Ready -> DraftSummary(draft.draft, offer, quantity, product.unit)
                    is OrderFromQuote.Refused -> Text(draft.message, color = MaterialTheme.colorScheme.error)
                    null -> {}
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { quantity?.let(onConfirm) },
                enabled = draft is OrderFromQuote.Ready && !busy,
                modifier = Modifier.testTag("reorder_confirm"),
            ) { Text("Create order") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun DraftSummary(draft: OrderDraft, offer: Offer, typed: Int?, unit: String) {
    val price = draft.unitPrice
    val currency = draft.currency
    val money = { amount: Double? ->
        if (amount != null && currency != null) formatMoney(amount, currency) else "Not agreed"
    }
    if (draft.quantity != typed) {
        Text("You'll order ${draft.quantity} $unit", fontWeight = FontWeight.SemiBold)
    }
    Text("Supplier: ${draft.supplier}")
    Text(
        "Price per $unit: " +
            if (price != null && currency != null) formatUnitPrice(price, currency) else "Not agreed"
    )
    val goods = price?.let { OrderRules.agreedTotal(draft.quantity, it, null, null).goods }
    Text("Goods total: ${money(goods)}")
    Text("Delivery: ${money(draft.deliveryCharge)}")
    Text("Other charges: ${money(draft.otherCharges)}")
    Text("Expected: ${draft.expectedAt?.let(::formatDate) ?: "Not stated"}")
    if (price != null && offer.source != OfferSource.CHOSEN_QUOTE) {
        Text(
            "Confirm this price with the supplier. Invoices are checked against it, and you can change it until the order ships.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}
