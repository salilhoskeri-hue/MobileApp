package com.supplytrack.app.ui.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.supplytrack.app.data.ShipmentDetails
import com.supplytrack.app.data.ShipmentStatus
import com.supplytrack.app.data.SupplyRepository
import com.supplytrack.app.domain.InventoryMetrics
import com.supplytrack.app.domain.InvoiceRules
import com.supplytrack.app.domain.InvoiceSummary
import com.supplytrack.app.domain.ReorderSuggestion
import com.supplytrack.app.domain.ShipmentRules
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class DashboardUiState(
    val loading: Boolean = true,
    val metrics: InventoryMetrics = InventoryMetrics.from(emptyList()),
    val toBuy: List<ReorderSuggestion> = emptyList(),
    val lowIsOnOrder: Boolean = false,
    val activeShipments: List<ShipmentDetails> = emptyList(),
    val inTransitCount: Int = 0,
    val pendingCount: Int = 0,
    val invoices: InvoiceSummary = InvoiceSummary(0, 0, emptyMap()),
)

class DashboardViewModel(repository: SupplyRepository) : ViewModel() {
    val uiState: StateFlow<DashboardUiState> =
        combine(
            repository.allProducts,
            repository.allShipments,
            repository.allInvoices,
            repository.reorderPlan,
        ) { products, shipments, invoices, plan ->
            val active = shipments.filter { ShipmentRules.isActive(it.shipment.status) }
            DashboardUiState(
                loading = false,
                metrics = InventoryMetrics.from(products),
                toBuy = plan.suggestions.take(3),
                lowIsOnOrder = plan.covered.isNotEmpty(),
                activeShipments = active.sortedBy { it.shipment.expectedAt ?: Long.MAX_VALUE },
                inTransitCount = active.count { it.shipment.status == ShipmentStatus.IN_TRANSIT },
                pendingCount = active.count { it.shipment.status == ShipmentStatus.PENDING },
                invoices = InvoiceRules.summary(invoices, shipments),
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DashboardUiState())
}
