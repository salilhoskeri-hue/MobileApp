package com.supplytrack.app.ui.orders

import androidx.compose.runtime.Composable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import com.supplytrack.app.data.ShipmentDetails
import com.supplytrack.app.data.SupplyRepository
import com.supplytrack.app.ui.AppViewModelProvider

class OrderInvoicesViewModel(savedStateHandle: SavedStateHandle, private val repository: SupplyRepository) : ViewModel() {
    private val shipmentId: Long = savedStateHandle.get<Long>("shipmentId") ?: 0L
}

/** The invoices billed against a purchase order. Opens invoice 0 to add one. */
@Composable
fun InvoicesSection(
    details: ShipmentDetails,
    onOpenInvoice: (Long) -> Unit,
    viewModel: OrderInvoicesViewModel = viewModel(factory = AppViewModelProvider.Factory),
) {
}
