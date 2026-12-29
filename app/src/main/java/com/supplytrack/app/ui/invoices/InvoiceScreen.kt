package com.supplytrack.app.ui.invoices

import androidx.compose.runtime.Composable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import com.supplytrack.app.data.SupplyRepository
import com.supplytrack.app.ui.AppViewModelProvider

class InvoiceViewModel(savedStateHandle: SavedStateHandle, private val repository: SupplyRepository) : ViewModel()

@Composable
fun InvoiceScreen(
    onDone: () -> Unit,
    viewModel: InvoiceViewModel = viewModel(factory = AppViewModelProvider.Factory),
) {
}
