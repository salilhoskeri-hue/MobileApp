package com.supplytrack.app.ui.orders

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.supplytrack.app.data.Shipment
import com.supplytrack.app.data.ShipmentDetails
import com.supplytrack.app.data.ShipmentType
import com.supplytrack.app.data.SupplyException
import com.supplytrack.app.data.SupplyRepository
import com.supplytrack.app.domain.OrderRules
import com.supplytrack.app.domain.parseAmount
import com.supplytrack.app.domain.parseCurrency
import com.supplytrack.app.ui.AppViewModelProvider
import com.supplytrack.app.ui.common.FormField
import com.supplytrack.app.ui.common.SectionHeader
import com.supplytrack.app.ui.common.formatMoney
import com.supplytrack.app.ui.common.formatUnitPrice
import com.supplytrack.app.ui.quotes.NewComparisonForm
import kotlinx.coroutines.launch
import java.math.BigDecimal

data class TermsForm(
    val unitPrice: String,
    val currency: String,
    val delivery: String,
    val otherCharges: String,
) {
    val unitPriceValue get() = parseAmount(unitPrice)
    val currencyValue get() = parseCurrency(currency)

    /** False only for something typed that isn't an amount; blank means "not agreed". */
    fun isChargeValid(text: String) = text.isBlank() || parseAmount(text) != null

    val isValid: Boolean
        get() = (unitPriceValue ?: 0.0) > 0.0 && currencyValue != null &&
            isChargeValid(delivery) && isChargeValid(otherCharges)
}

class TermsViewModel(savedStateHandle: SavedStateHandle, private val repository: SupplyRepository) : ViewModel() {
    private val shipmentId: Long = savedStateHandle.get<Long>("shipmentId") ?: 0L
    private var saving = false

    /** Null while the dialog is closed. */
    var form by mutableStateOf<TermsForm?>(null)
        private set
    var showErrors by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
        private set

    fun edit(order: Shipment) {
        showErrors = false
        form = TermsForm(
            unitPrice = order.unitPrice?.toInput() ?: "",
            currency = order.currency ?: NewComparisonForm().currency,
            delivery = order.deliveryCharge?.toInput() ?: "",
            otherCharges = order.otherCharges?.toInput() ?: "",
        )
    }

    fun update(transform: (TermsForm) -> TermsForm) {
        form = form?.let(transform)
    }

    fun close() {
        form = null
    }

    fun save() {
        val f = form ?: return
        if (!f.isValid) {
            showErrors = true
            return
        }
        if (saving) return
        saving = true
        viewModelScope.launch {
            try {
                repository.setTerms(
                    shipmentId, f.unitPriceValue!!, f.currencyValue!!,
                    parseAmount(f.delivery), parseAmount(f.otherCharges),
                )
            } catch (e: SupplyException) {
                message = e.message
            } finally {
                // Closed on failure too, so that the message isn't hidden behind the dialog.
                form = null
                saving = false
            }
        }
    }

    fun messageShown() {
        message = null
    }
}

private fun Double.toInput(): String = BigDecimal.valueOf(this).stripTrailingZeros().toPlainString()

/** The price and charges agreed for a purchase order. */
@Composable
fun TermsSection(
    details: ShipmentDetails,
    showMessage: (String) -> Unit,
    viewModel: TermsViewModel = viewModel(factory = AppViewModelProvider.Factory),
) {
    val order = details.shipment
    if (order.type != ShipmentType.INBOUND) return

    LaunchedEffect(viewModel.message) {
        viewModel.message?.let {
            showMessage(it)
            viewModel.messageShown()
        }
    }

    SectionHeader("Agreed terms")
    TermsCard(order, onEdit = { viewModel.edit(order) })
    viewModel.form?.let { TermsDialog(it, viewModel) }
}

@Composable
private fun TermsCard(order: Shipment, onEdit: () -> Unit) {
    val price = order.unitPrice
    val code = order.currency
    val editable = OrderRules.canEditTerms(order)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (price == null || code == null) {
                Text(
                    if (editable) "Add the agreed price so the app can check invoices." else "No price was agreed.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            } else {
                val terms = OrderRules.agreedTotal(order.quantity, price, order.deliveryCharge, order.otherCharges)
                val charge = { amount: Double? -> amount?.let { formatMoney(it, code) } ?: "Not agreed" }
                TermsRow("Price per unit", formatUnitPrice(price, code))
                TermsRow("Goods", formatMoney(terms.goods, code))
                TermsRow("Delivery", charge(order.deliveryCharge))
                TermsRow("Other charges", charge(order.otherCharges))
                TermsRow(
                    "Total",
                    formatMoney(terms.total, code) + if (terms.missing.isEmpty()) "" else " + not agreed charges",
                    bold = true,
                )
            }
            if (editable) {
                TextButton(onClick = onEdit, modifier = Modifier.align(Alignment.End).testTag("edit_terms")) {
                    Text(if (price == null) "Add agreed price" else "Edit")
                }
            }
        }
    }
}

@Composable
private fun TermsRow(label: String, value: String, bold: Boolean = false) {
    val weight = if (bold) FontWeight.SemiBold else null
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = weight)
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = weight,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun TermsDialog(form: TermsForm, viewModel: TermsViewModel) {
    val err = viewModel.showErrors
    AlertDialog(
        onDismissRequest = viewModel::close,
        title = { Text("Price and charges") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FormField(
                    form.unitPrice, { v -> viewModel.update { it.copy(unitPrice = v) } }, "Price per unit *",
                    Modifier.testTag("terms_price"),
                    keyboardType = KeyboardType.Decimal, isError = err && (form.unitPriceValue ?: 0.0) <= 0.0,
                )
                FormField(
                    form.currency, { v -> viewModel.update { it.copy(currency = v) } }, "Currency *",
                    isError = err && form.currencyValue == null, supportingText = "Three-letter code",
                )
                Text(
                    "Charges are for the whole order. Leave blank if not agreed. Enter 0 if included or not charged.",
                    style = MaterialTheme.typography.bodySmall,
                )
                FormField(
                    form.delivery, { v -> viewModel.update { it.copy(delivery = v) } }, "Delivery",
                    keyboardType = KeyboardType.Decimal, isError = err && !form.isChargeValid(form.delivery),
                )
                FormField(
                    form.otherCharges, { v -> viewModel.update { it.copy(otherCharges = v) } }, "Other charges",
                    keyboardType = KeyboardType.Decimal, isError = err && !form.isChargeValid(form.otherCharges),
                )
                if (err && !form.isValid) {
                    Text(
                        "Check the fields marked in red. Write amounts without a thousands separator.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = viewModel::save, modifier = Modifier.testTag("terms_save")) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = viewModel::close) { Text("Cancel") } },
    )
}
