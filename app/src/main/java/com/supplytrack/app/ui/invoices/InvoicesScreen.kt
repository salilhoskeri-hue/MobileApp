package com.supplytrack.app.ui.invoices

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.supplytrack.app.data.Invoice
import com.supplytrack.app.data.InvoiceStatus
import com.supplytrack.app.data.SupplyRepository
import com.supplytrack.app.domain.InvoiceCheck
import com.supplytrack.app.domain.InvoiceRules
import com.supplytrack.app.domain.MatchOutcome
import com.supplytrack.app.ui.AppViewModelProvider
import com.supplytrack.app.ui.common.BackButton
import com.supplytrack.app.ui.common.Badge
import com.supplytrack.app.ui.common.EmptyState
import com.supplytrack.app.ui.common.formatEpochDay
import com.supplytrack.app.ui.common.formatMoney
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate

enum class InvoiceFilter(val label: String) {
    TO_PAY("To pay"),
    ALL("All"),
}

data class InvoiceRow(val invoice: Invoice, val reference: String, val check: InvoiceCheck, val overdue: Boolean)

data class InvoicesUiState(
    val loading: Boolean = true,
    val filter: InvoiceFilter = InvoiceFilter.TO_PAY,
    val rows: List<InvoiceRow> = emptyList(),
    val totalCount: Int = 0,
)

class InvoicesViewModel(repository: SupplyRepository) : ViewModel() {
    private val filter = MutableStateFlow(InvoiceFilter.TO_PAY)

    val uiState: StateFlow<InvoicesUiState> =
        combine(repository.allInvoices, repository.allShipments, filter) { invoices, shipments, filter ->
            val orders = shipments.associateBy { it.shipment.id }
            val byOrder = invoices.groupBy { it.shipmentId }
            val today = LocalDate.now().toEpochDay()
            val shown = if (filter == InvoiceFilter.ALL) {
                invoices
            } else {
                invoices.filter { it.status != InvoiceStatus.PAID }.sortedBy { it.dueEpochDay ?: Long.MAX_VALUE }
            }
            InvoicesUiState(
                loading = false,
                filter = filter,
                rows = shown.mapNotNull { invoice ->
                    orders[invoice.shipmentId]?.let { order ->
                        InvoiceRow(
                            invoice = invoice,
                            reference = order.shipment.reference,
                            check = InvoiceRules.check(invoice, order, byOrder.getValue(invoice.shipmentId)),
                            overdue = InvoiceRules.isOverdue(invoice, today),
                        )
                    }
                },
                totalCount = invoices.size,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), InvoicesUiState())

    fun setFilter(value: InvoiceFilter) {
        filter.value = value
    }
}

/** Paid and disputed say more than the check does; otherwise the badge shows the check's outcome. */
@Composable
fun InvoiceBadge(status: InvoiceStatus, outcome: MatchOutcome) {
    val scheme = MaterialTheme.colorScheme
    when (status) {
        InvoiceStatus.PAID -> Badge("Paid", scheme.surfaceVariant, scheme.onSurfaceVariant)
        InvoiceStatus.DISPUTED -> Badge("Disputed", scheme.errorContainer, scheme.onErrorContainer)
        InvoiceStatus.OPEN -> OutcomeBadge(outcome)
    }
}

@Composable
fun OutcomeBadge(outcome: MatchOutcome) {
    val scheme = MaterialTheme.colorScheme
    when (outcome) {
        MatchOutcome.MATCHED -> Badge("Matches", scheme.tertiaryContainer, scheme.onTertiaryContainer)
        MatchOutcome.AWAITING_DELIVERY -> Badge("Waiting for delivery", scheme.secondaryContainer, scheme.onSecondaryContainer)
        MatchOutcome.NEEDS_REVIEW -> Badge("Needs a look", scheme.primaryContainer, scheme.onPrimaryContainer)
        MatchOutcome.MISMATCH -> Badge("Doesn't match", scheme.errorContainer, scheme.onErrorContainer)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InvoicesScreen(
    onDone: () -> Unit,
    onInvoiceClick: (shipmentId: Long, invoiceId: Long) -> Unit,
    viewModel: InvoicesViewModel = viewModel(factory = AppViewModelProvider.Factory),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    Scaffold(
        topBar = { TopAppBar(title = { Text("Invoices") }, navigationIcon = { BackButton(onDone) }) },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                InvoiceFilter.entries.forEach { f ->
                    FilterChip(selected = state.filter == f, onClick = { viewModel.setFilter(f) }, label = { Text(f.label) })
                }
            }
            if (!state.loading && state.rows.isEmpty()) {
                EmptyState(
                    icon = Icons.Filled.Payments,
                    title = if (state.totalCount == 0) "No invoices yet" else "Nothing to pay",
                    message = if (state.totalCount == 0) {
                        "Open a purchase order from Shipments and add the supplier's invoice there."
                    } else {
                        "Every invoice is marked as paid."
                    },
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(state.rows, key = { it.invoice.id }) { row ->
                        InvoiceCard(row, onClick = { onInvoiceClick(row.invoice.shipmentId, row.invoice.id) })
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun InvoiceCard(row: InvoiceRow, onClick: () -> Unit) {
    val invoice = row.invoice
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(invoice.supplier, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text(formatMoney(row.check.billedTotal, invoice.currency), style = MaterialTheme.typography.titleMedium)
            }
            Text("Invoice ${invoice.number} · ${row.reference}", style = MaterialTheme.typography.bodyMedium)
            invoice.dueEpochDay?.let {
                Text(
                    "Due ${formatEpochDay(it)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                InvoiceBadge(invoice.status, row.check.outcome)
                if (row.overdue) {
                    Badge("Overdue", MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
                }
            }
        }
    }
}
