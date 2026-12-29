package com.supplytrack.app.ui.orders

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.supplytrack.app.data.ShipmentDetails
import com.supplytrack.app.data.ShipmentReceipt
import com.supplytrack.app.data.ShipmentStatus
import com.supplytrack.app.data.SupplyException
import com.supplytrack.app.data.SupplyRepository
import com.supplytrack.app.domain.ReceiptOutcome
import com.supplytrack.app.domain.ReceiptRules
import com.supplytrack.app.ui.AppViewModelProvider
import com.supplytrack.app.ui.common.Badge
import com.supplytrack.app.ui.common.SectionHeader
import com.supplytrack.app.ui.common.formatDate
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class ReceiptsViewModel(savedStateHandle: SavedStateHandle, private val repository: SupplyRepository) : ViewModel() {
    private val shipmentId: Long = savedStateHandle.get<Long>("shipmentId") ?: 0L

    val receipts: StateFlow<List<ShipmentReceipt>> =
        repository.receiptsFor(shipmentId)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    var message by mutableStateOf<String?>(null)
        private set

    private var saving = false

    fun markShipped(details: ShipmentDetails) = save {
        repository.updateShipmentStatus(shipmentId, ShipmentStatus.IN_TRANSIT)
        "${details.shipment.reference} marked shipped"
    }

    fun receive(details: ShipmentDetails, quantity: Int, note: String) = save {
        val total = repository.receiveDelivery(shipmentId, quantity, note)
        val s = details.shipment
        ReceiptRules.receivedMessage(s.reference, details.productUnit, s.quantity, quantity, total)
    }

    fun closeShort(details: ShipmentDetails) = save {
        repository.closeShort(shipmentId)
        "${details.shipment.reference} closed short"
    }

    private fun save(action: suspend () -> String) {
        if (saving) return
        saving = true
        viewModelScope.launch {
            try {
                message = action()
            } catch (e: SupplyException) {
                message = e.message
            } finally {
                saving = false
            }
        }
    }

    fun messageShown() {
        message = null
    }
}

/** What has arrived against a purchase order, and what is still to come. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReceiptsSection(
    details: ShipmentDetails,
    showMessage: (String) -> Unit,
    viewModel: ReceiptsViewModel = viewModel(factory = AppViewModelProvider.Factory),
) {
    val receipts by viewModel.receipts.collectAsStateWithLifecycle()
    var receiving by rememberSaveable { mutableStateOf(false) }
    var confirmClose by rememberSaveable { mutableStateOf(false) }
    val s = details.shipment
    val inTransit = s.status == ShipmentStatus.IN_TRANSIT

    LaunchedEffect(viewModel.message) {
        viewModel.message?.let {
            showMessage(it)
            viewModel.messageShown()
        }
    }

    SectionHeader("Deliveries")
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "Received ${details.receivedQuantity} of ${s.quantity} ${details.productUnit}",
                style = MaterialTheme.typography.titleMedium,
            )
            when (val outcome = ReceiptRules.outcome(s.status, s.quantity, details.receivedQuantity)) {
                null -> Unit
                is ReceiptOutcome.Open -> Text(outcome.text, style = MaterialTheme.typography.bodyMedium)
                else -> ReceiptOutcomeBadge(outcome)
            }
            if (s.status == ShipmentStatus.PENDING) {
                Text("Mark the order shipped before receiving it.", style = MaterialTheme.typography.bodyMedium)
                FilledTonalButton(
                    onClick = { viewModel.markShipped(details) },
                    modifier = Modifier.testTag("mark_shipped"),
                ) { Text("Mark shipped") }
            }
            if (inTransit) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { receiving = true }, modifier = Modifier.testTag("receive_order")) {
                        Text("Receive")
                    }
                    TextButton(onClick = { confirmClose = true }, modifier = Modifier.testTag("close_short")) {
                        Text("Close short")
                    }
                }
            }
            if (receipts.isNotEmpty()) {
                HorizontalDivider()
                receipts.forEach { ReceiptRow(it) }
            }
        }
    }

    if (receiving && inTransit) {
        ReceiveDialog(
            details,
            onConfirm = { quantity, note ->
                receiving = false
                viewModel.receive(details, quantity, note)
            },
            onDismiss = { receiving = false },
        )
    }
    if (confirmClose && inTransit) {
        val open = ReceiptRules.openQuantity(s.quantity, details.receivedQuantity)
        AlertDialog(
            onDismissRequest = { confirmClose = false },
            title = { Text("Close ${s.reference} short?") },
            text = {
                Text(
                    "$open ${details.productUnit} won't arrive. The order will be marked delivered and " +
                        "stock stays as it is. This can't be undone."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClose = false
                        viewModel.closeShort(details)
                    },
                    modifier = Modifier.testTag("close_short_confirm"),
                ) { Text("Close short") }
            },
            dismissButton = { TextButton(onClick = { confirmClose = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ReceiptRow(receipt: ShipmentReceipt) {
    Column {
        Row(Modifier.fillMaxWidth()) {
            Text(formatDate(receipt.receivedAt), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text("+${receipt.quantity}", style = MaterialTheme.typography.bodyMedium)
        }
        if (receipt.note.isNotBlank()) {
            Text(
                receipt.note,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** A short or over delivery, highlighted. */
@Composable
fun ReceiptOutcomeBadge(outcome: ReceiptOutcome) {
    val scheme = MaterialTheme.colorScheme
    if (outcome is ReceiptOutcome.Short) {
        Badge(outcome.text, scheme.errorContainer, scheme.onErrorContainer)
    } else {
        Badge(outcome.text, scheme.secondaryContainer, scheme.onSecondaryContainer)
    }
}
