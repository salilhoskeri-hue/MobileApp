package com.supplytrack.app.ui.invoices

import androidx.compose.runtime.Composable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import com.supplytrack.app.data.SupplyRepository
import com.supplytrack.app.ui.AppViewModelProvider

class InvoicesViewModel(private val repository: SupplyRepository) : ViewModel()

@Composable
fun InvoicesScreen(
    onDone: () -> Unit,
    onInvoiceClick: (shipmentId: Long, invoiceId: Long) -> Unit,
    viewModel: InvoicesViewModel = viewModel(factory = AppViewModelProvider.Factory),
) {
}
