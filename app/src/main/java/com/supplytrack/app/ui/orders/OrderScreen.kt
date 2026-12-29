package com.supplytrack.app.ui.orders

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.supplytrack.app.data.ShipmentDetails
import com.supplytrack.app.data.SupplyRepository
import com.supplytrack.app.ui.AppViewModelProvider
import com.supplytrack.app.ui.common.BackButton
import com.supplytrack.app.ui.common.StatusBadge
import com.supplytrack.app.ui.common.formatDate
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface OrderUiState {
    data object Loading : OrderUiState

    /** The order's product, and the order with it, has been deleted. */
    data object Gone : OrderUiState
    data class Ready(val details: ShipmentDetails) : OrderUiState
}

class OrderViewModel(savedStateHandle: SavedStateHandle, repository: SupplyRepository) : ViewModel() {
    private val shipmentId: Long = savedStateHandle.get<Long>("shipmentId") ?: 0L

    val uiState: StateFlow<OrderUiState> =
        repository.shipment(shipmentId)
            .map { if (it == null) OrderUiState.Gone else OrderUiState.Ready(it) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), OrderUiState.Loading)
}

/** One purchase order from agreement to payment: what was agreed, what arrived, and what was billed. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OrderScreen(
    onDone: () -> Unit,
    onOpenInvoice: (Long) -> Unit,
    viewModel: OrderViewModel = viewModel(factory = AppViewModelProvider.Factory),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val showMessage: (String) -> Unit = { scope.launch { snackbar.showSnackbar(it) } }

    LaunchedEffect(state) { if (state == OrderUiState.Gone) onDone() }
    val details = (state as? OrderUiState.Ready)?.details

    Scaffold(
        topBar = {
            TopAppBar(title = { Text(details?.shipment?.reference ?: "") }, navigationIcon = { BackButton(onDone) })
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        if (details == null) return@Scaffold
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OrderSummary(details)
            TermsSection(details, showMessage)
            ReceiptsSection(details, showMessage)
            InvoicesSection(details, onOpenInvoice)
        }
    }
}

@Composable
private fun OrderSummary(details: ShipmentDetails) {
    val s = details.shipment
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(details.productName, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                StatusBadge(s.status)
            }
            Text("${s.quantity} ${details.productUnit} from ${s.partner}", style = MaterialTheme.typography.bodyMedium)
            s.expectedAt?.let {
                Text(
                    "Expected ${formatDate(it)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
