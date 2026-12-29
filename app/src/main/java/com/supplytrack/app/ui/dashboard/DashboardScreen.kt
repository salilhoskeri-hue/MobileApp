package com.supplytrack.app.ui.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.supplytrack.app.data.ShipmentType
import com.supplytrack.app.domain.InvoiceSummary
import com.supplytrack.app.ui.AppViewModelProvider
import com.supplytrack.app.ui.common.KpiCard
import com.supplytrack.app.ui.common.ShipmentTypeIcon
import com.supplytrack.app.ui.common.StatusBadge
import com.supplytrack.app.ui.common.formatCurrency
import com.supplytrack.app.ui.common.formatDate
import com.supplytrack.app.ui.common.formatMoney
import com.supplytrack.app.ui.reorder.UrgentBadge
import com.supplytrack.app.ui.reorder.buyText

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    onProductClick: (Long) -> Unit,
    onOpenInventory: () -> Unit,
    onOpenShipments: () -> Unit,
    onOrderClick: (Long) -> Unit,
    onOpenInvoices: () -> Unit,
    onOpenReorder: () -> Unit,
    viewModel: DashboardViewModel = viewModel(factory = AppViewModelProvider.Factory),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    Scaffold(topBar = { TopAppBar(title = { Text("Supply overview") }) }) { padding ->
        if (state.loading) {
            Column(Modifier.fillMaxSize().padding(padding), horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(Modifier.padding(32.dp))
            }
            return@Scaffold
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    KpiCard(
                        label = "Products",
                        value = state.metrics.skuCount.toString(),
                        icon = Icons.Filled.Inventory2,
                        modifier = Modifier.weight(1f),
                        onClick = onOpenInventory,
                    )
                    KpiCard(
                        label = "Inventory value",
                        value = formatCurrency(state.metrics.totalValue),
                        icon = Icons.Filled.Payments,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    KpiCard(
                        label = "Low stock",
                        value = state.metrics.lowStockCount.toString(),
                        icon = Icons.Filled.Warning,
                        modifier = Modifier.weight(1f),
                        highlight = state.metrics.lowStockCount > 0,
                        onClick = onOpenInventory,
                    )
                    KpiCard(
                        label = "In transit · ${state.pendingCount} pending",
                        value = state.inTransitCount.toString(),
                        icon = Icons.Filled.LocalShipping,
                        modifier = Modifier.weight(1f),
                        onClick = onOpenShipments,
                    )
                }
            }

            item {
                SectionTitle(
                    "What to buy",
                    actionLabel = "See all",
                    onAction = onOpenReorder,
                    actionModifier = Modifier.testTag("open_reorder"),
                )
            }
            if (state.toBuy.isEmpty()) {
                item {
                    AllClearCard(
                        if (state.lowIsOnOrder) "Open orders cover everything that is low." else "Nothing to buy right now."
                    )
                }
            } else {
                items(state.toBuy, key = { "p${it.product.id}" }) { suggestion ->
                    Card(onClick = onOpenReorder) {
                        ListItem(
                            headlineContent = { Text(suggestion.product.name) },
                            supportingContent = {
                                val from = suggestion.offer?.let { " from ${it.supplier}" } ?: ""
                                Text(buyText(suggestion) + from)
                            },
                            trailingContent = if (suggestion.urgent) {
                                { UrgentBadge() }
                            } else {
                                null
                            },
                        )
                    }
                }
            }

            if (state.invoices.unpaid > 0) {
                item { SectionTitle("Invoices", actionLabel = "View all", onAction = onOpenInvoices) }
                item { InvoicesCard(state.invoices, onClick = onOpenInvoices) }
            }

            item { SectionTitle("Active shipments", actionLabel = "Shipments", onAction = onOpenShipments) }
            if (state.activeShipments.isEmpty()) {
                item { AllClearCard("No pending or in-transit shipments.") }
            } else {
                items(state.activeShipments, key = { "s${it.shipment.id}" }) { details ->
                    val s = details.shipment
                    val inbound = s.type == ShipmentType.INBOUND
                    Card(onClick = { if (inbound) onOrderClick(s.id) else onOpenShipments() }) {
                        ListItem(
                            leadingContent = {
                                ShipmentTypeIcon(s.type)
                            },
                            headlineContent = { Text("${s.reference} · ${details.productName}") },
                            supportingContent = {
                                val eta = s.expectedAt?.let { " · ETA ${formatDate(it)}" } ?: ""
                                val received = details.receivedQuantity
                                val quantity = if (inbound && received in 1 until s.quantity) {
                                    "$received of ${s.quantity} ${details.productUnit} received"
                                } else {
                                    "${s.quantity} ${details.productUnit}"
                                }
                                Text("$quantity · ${s.partner}$eta")
                            },
                            trailingContent = { StatusBadge(s.status) },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InvoicesCard(summary: InvoiceSummary, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                if (summary.unpaid == 1) "1 unpaid invoice" else "${summary.unpaid} unpaid invoices",
                style = MaterialTheme.typography.titleMedium,
            )
            if (summary.mismatched > 0) {
                Text(
                    if (summary.mismatched == 1) "1 doesn't match" else "${summary.mismatched} don't match",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            summary.overcharge.forEach { (currency, amount) ->
                Text("Overcharge found: ${formatMoney(amount, currency)}", style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun SectionTitle(title: String, actionLabel: String, onAction: () -> Unit, actionModifier: Modifier = Modifier) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        TextButton(onClick = onAction, modifier = actionModifier) { Text(actionLabel) }
    }
}

@Composable
private fun AllClearCard(message: String) {
    Card {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
            Spacer(Modifier.width(12.dp))
            Text(message, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
