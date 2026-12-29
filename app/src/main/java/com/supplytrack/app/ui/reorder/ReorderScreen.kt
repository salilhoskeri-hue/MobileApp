package com.supplytrack.app.ui.reorder

import androidx.compose.runtime.Composable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import com.supplytrack.app.data.SupplyRepository
import com.supplytrack.app.ui.AppViewModelProvider

class ReorderViewModel(private val repository: SupplyRepository) : ViewModel()

/** What to buy now, and what is already on its way. */
@Composable
fun ReorderScreen(
    onDone: () -> Unit,
    onOpenOrder: (Long) -> Unit,
    onProductClick: (Long) -> Unit,
    viewModel: ReorderViewModel = viewModel(factory = AppViewModelProvider.Factory),
) {
}
