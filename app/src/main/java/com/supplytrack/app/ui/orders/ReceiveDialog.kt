package com.supplytrack.app.ui.orders

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.supplytrack.app.data.ShipmentDetails
import com.supplytrack.app.domain.ReceiptRules
import com.supplytrack.app.ui.common.FormField

/** Asks how much of a purchase order just arrived. More than is still open is allowed, but pointed out. */
@Composable
fun ReceiveDialog(details: ShipmentDetails, onConfirm: (quantity: Int, note: String) -> Unit, onDismiss: () -> Unit) {
    val open = ReceiptRules.openQuantity(details.shipment.quantity, details.receivedQuantity)
    var text by rememberSaveable(details.shipment.id) { mutableStateOf(open.toString()) }
    var note by rememberSaveable(details.shipment.id) { mutableStateOf("") }
    val quantity = text.trim().toIntOrNull()?.takeIf { it > 0 }
    val invalid = text.isNotBlank() && quantity == null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Receive ${details.shipment.reference}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${details.productName}: $open ${details.productUnit} still to come")
                FormField(
                    value = text,
                    onValueChange = { text = it },
                    label = "Quantity received",
                    modifier = Modifier.testTag("receive_qty"),
                    keyboardType = KeyboardType.Number,
                    isError = invalid,
                    supportingText = when {
                        invalid -> "Enter a whole number above zero"
                        quantity != null && quantity > open -> "That's ${quantity - open} more than is still to come"
                        else -> null
                    },
                )
                FormField(value = note, onValueChange = { note = it }, label = "Note (optional)")
            }
        },
        confirmButton = {
            TextButton(
                onClick = { quantity?.let { onConfirm(it, note) } },
                enabled = quantity != null,
                modifier = Modifier.testTag("receive_confirm"),
            ) { Text("Receive") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
