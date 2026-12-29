package com.supplytrack.app.ui.orders

import androidx.compose.runtime.Composable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import com.supplytrack.app.data.ShipmentDetails
import com.supplytrack.app.data.SupplyRepository
import com.supplytrack.app.ui.AppViewModelProvider

class ReceiptsViewModel(savedStateHandle: SavedStateHandle, private val repository: SupplyRepository) : ViewModel() {
    private val shipmentId: Long = savedStateHandle.get<Long>("shipmentId") ?: 0L
}

/** What has arrived against a purchase order, and what is still to come. */
@Composable
fun ReceiptsSection(
    details: ShipmentDetails,
    showMessage: (String) -> Unit,
    viewModel: ReceiptsViewModel = viewModel(factory = AppViewModelProvider.Factory),
) {
}
