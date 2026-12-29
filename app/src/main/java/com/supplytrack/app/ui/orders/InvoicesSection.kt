package com.supplytrack.app.ui.orders

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.supplytrack.app.data.Invoice
import com.supplytrack.app.data.ShipmentDetails
import com.supplytrack.app.data.SupplyRepository
import com.supplytrack.app.domain.InvoiceCheck
import com.supplytrack.app.domain.InvoiceRules
import com.supplytrack.app.ui.AppViewModelProvider
import com.supplytrack.app.ui.common.SectionHeader
import com.supplytrack.app.ui.common.formatMoney
import com.supplytrack.app.ui.invoices.InvoiceBadge
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.stateIn

class OrderInvoicesViewModel(savedStateHandle: SavedStateHandle, repository: SupplyRepository) : ViewModel() {
    private val shipmentId: Long = savedStateHandle.get<Long>("shipmentId") ?: 0L

    val invoices: StateFlow<List<Pair<Invoice, InvoiceCheck>>> =
        combine(repository.shipment(shipmentId).filterNotNull(), repository.allInvoices) { details, all ->
            val ofOrder = all.filter { it.shipmentId == shipmentId }.sortedBy { it.id }
            ofOrder.map { it to InvoiceRules.check(it, details, ofOrder) }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
}

/** The invoices billed against a purchase order. Opens invoice 0 to add one. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InvoicesSection(
    details: ShipmentDetails,
    onOpenInvoice: (Long) -> Unit,
    viewModel: OrderInvoicesViewModel = viewModel(factory = AppViewModelProvider.Factory),
) {
    val invoices by viewModel.invoices.collectAsStateWithLifecycle()

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeader("Invoices")
        if (invoices.isEmpty()) {
            Text(
                "Add the invoice from ${details.shipment.partner} to check it before paying.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        invoices.forEach { (invoice, check) ->
            Card(onClick = { onOpenInvoice(invoice.id) }, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Invoice ${invoice.number}", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        Text(formatMoney(check.billedTotal, invoice.currency), style = MaterialTheme.typography.titleSmall)
                    }
                    InvoiceBadge(invoice.status, check.outcome)
                }
            }
        }
        FilledTonalButton(onClick = { onOpenInvoice(0L) }, modifier = Modifier.testTag("add_invoice")) {
            Text("Add invoice")
        }
    }
}
