package com.supplytrack.app.ui.orders

import androidx.compose.runtime.Composable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import com.supplytrack.app.data.ShipmentDetails
import com.supplytrack.app.data.SupplyRepository
import com.supplytrack.app.ui.AppViewModelProvider

class TermsViewModel(savedStateHandle: SavedStateHandle, private val repository: SupplyRepository) : ViewModel() {
    private val shipmentId: Long = savedStateHandle.get<Long>("shipmentId") ?: 0L
}

/** The price and charges agreed for a purchase order. */
@Composable
fun TermsSection(
    details: ShipmentDetails,
    showMessage: (String) -> Unit,
    viewModel: TermsViewModel = viewModel(factory = AppViewModelProvider.Factory),
) {
}
