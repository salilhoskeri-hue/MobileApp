package com.supplytrack.app.ui.invoices

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.supplytrack.app.data.Invoice
import com.supplytrack.app.data.InvoiceStatus
import com.supplytrack.app.data.ShipmentDetails
import com.supplytrack.app.data.SupplyException
import com.supplytrack.app.data.SupplyRepository
import com.supplytrack.app.domain.Finding
import com.supplytrack.app.domain.InvoiceCheck
import com.supplytrack.app.domain.InvoiceRules
import com.supplytrack.app.domain.InvoiceText
import com.supplytrack.app.domain.MatchOutcome
import com.supplytrack.app.domain.parseAmount
import com.supplytrack.app.domain.parseCurrency
import com.supplytrack.app.ui.AppViewModelProvider
import com.supplytrack.app.ui.common.BackButton
import com.supplytrack.app.ui.common.ConfirmDeleteDialog
import com.supplytrack.app.ui.common.FormField
import com.supplytrack.app.ui.common.SectionHeader
import com.supplytrack.app.ui.common.formatDate
import com.supplytrack.app.ui.common.formatEpochDay
import com.supplytrack.app.ui.common.formatMoney
import com.supplytrack.app.ui.common.formatUnitPrice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.text.NumberFormat
import java.time.LocalDate

data class InvoiceForm(
    val number: String = "",
    val quantity: String = "",
    val unitPrice: String = "",
    val delivery: String = "",
    val otherCharges: String = "",
    val currency: String = NumberFormat.getCurrencyInstance().currency?.currencyCode ?: "EUR",
    val dueDate: String = "",
) {
    val quantityValue get() = quantity.trim().toIntOrNull()?.takeIf { it >= 0 }
    val unitPriceValue get() = parseAmount(unitPrice)
    /** Blank means the invoice bills no such charge. */
    val deliveryValue get() = if (delivery.isBlank()) 0.0 else parseAmount(delivery)
    val otherValue get() = if (otherCharges.isBlank()) 0.0 else parseAmount(otherCharges)
    val dueDateValue: LocalDate? get() = runCatching { LocalDate.parse(dueDate.trim()) }.getOrNull()
    val isDueDateValid get() = dueDate.isBlank() || dueDateValue != null

    /** A quantity of 0 is only an invoice if it bills a charge. */
    val billsSomething get() = (quantityValue ?: 0) > 0 || (deliveryValue ?: 0.0) > 0 || (otherValue ?: 0.0) > 0

    /** [orderCurrency], when the order has one, replaces whatever is in [currency]. */
    fun currencyValue(orderCurrency: String?): String? = orderCurrency ?: parseCurrency(currency)

    fun isValid(orderCurrency: String?): Boolean =
        number.isNotBlank() && quantityValue != null && unitPriceValue != null && deliveryValue != null &&
            otherValue != null && billsSomething && currencyValue(orderCurrency) != null && isDueDateValid
}

sealed interface InvoiceUiState {
    data object Loading : InvoiceUiState

    /** The order, and its invoices with it, has been deleted. */
    data object Gone : InvoiceUiState

    /** [invoice] and [check] are null until a new invoice has been saved. */
    data class Ready(val details: ShipmentDetails, val invoice: Invoice?, val check: InvoiceCheck?) : InvoiceUiState
}

class InvoiceViewModel(savedStateHandle: SavedStateHandle, private val repository: SupplyRepository) : ViewModel() {
    private val shipmentId: Long = savedStateHandle.get<Long>("shipmentId") ?: 0L
    private val invoiceId = MutableStateFlow(savedStateHandle.get<Long>("invoiceId") ?: 0L)
    private var busy = false

    var form by mutableStateOf(InvoiceForm())
        private set
    var editing by mutableStateOf(invoiceId.value == 0L)
        private set
    var showErrors by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
        private set
    var finished by mutableStateOf(false)
        private set

    val uiState: StateFlow<InvoiceUiState> =
        combine(repository.shipment(shipmentId), repository.allInvoices, invoiceId) { details, invoices, id ->
            if (details == null) return@combine InvoiceUiState.Gone
            val ofOrder = invoices.filter { it.shipmentId == shipmentId }
            val invoice = ofOrder.firstOrNull { it.id == id }
            when {
                invoice != null -> InvoiceUiState.Ready(details, invoice, InvoiceRules.check(invoice, details, ofOrder))
                id == 0L -> InvoiceUiState.Ready(details, null, null)
                // Just saved and not listed yet.
                else -> InvoiceUiState.Loading
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), InvoiceUiState.Loading)

    fun update(transform: (InvoiceForm) -> InvoiceForm) {
        form = transform(form)
    }

    fun edit(invoice: Invoice) {
        form = InvoiceForm(
            number = invoice.number,
            quantity = invoice.quantity.toString(),
            unitPrice = invoice.unitPrice.toInput(),
            delivery = if (invoice.delivery == 0.0) "" else invoice.delivery.toInput(),
            otherCharges = if (invoice.otherCharges == 0.0) "" else invoice.otherCharges.toInput(),
            currency = invoice.currency,
            dueDate = invoice.dueEpochDay?.let { LocalDate.ofEpochDay(it).toString() } ?: "",
        )
        showErrors = false
        editing = true
    }

    fun save(orderCurrency: String?) {
        val f = form
        if (!f.isValid(orderCurrency)) {
            showErrors = true
            return
        }
        change {
            val id = repository.saveInvoice(
                Invoice(
                    id = invoiceId.value,
                    shipmentId = shipmentId,
                    supplier = "",
                    number = f.number,
                    currency = f.currencyValue(orderCurrency)!!,
                    quantity = f.quantityValue!!,
                    unitPrice = f.unitPriceValue!!,
                    delivery = f.deliveryValue!!,
                    otherCharges = f.otherValue!!,
                    dueEpochDay = f.dueDateValue?.toEpochDay(),
                    createdAt = 0,
                )
            )
            invoiceId.value = id
            editing = false
        }
    }

    fun pay(reason: String) = change { repository.payInvoice(invoiceId.value, reason) }

    fun dispute(reason: String) = change { repository.disputeInvoice(invoiceId.value, reason) }

    fun reopen() = change { repository.reopenInvoice(invoiceId.value) }

    fun delete() = change {
        repository.deleteInvoice(invoiceId.value)
        finished = true
    }

    fun messageShown() {
        message = null
    }

    fun showMessage(text: String) {
        message = text
    }

    /** One change at a time, so that a double tap can't record anything twice. */
    private fun change(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            try {
                block()
            } catch (e: SupplyException) {
                message = e.message
            } finally {
                busy = false
            }
        }
    }
}

private fun Double.toInput(): String = BigDecimal.valueOf(this).stripTrailingZeros().toPlainString()

private enum class ReasonFor { PAY, DISPUTE }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InvoiceScreen(
    onDone: () -> Unit,
    viewModel: InvoiceViewModel = viewModel(factory = AppViewModelProvider.Factory),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val clipboard = LocalClipboardManager.current
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var reasonFor by rememberSaveable { mutableStateOf<ReasonFor?>(null) }

    // Keyed on one flag, so that leaving can't pop two screens when the list updates after a delete.
    val leave = viewModel.finished || state == InvoiceUiState.Gone
    LaunchedEffect(leave) { if (leave) onDone() }
    LaunchedEffect(viewModel.message) {
        viewModel.message?.let {
            snackbar.showSnackbar(it)
            viewModel.messageShown()
        }
    }
    val ready = state as? InvoiceUiState.Ready
    val invoice = ready?.invoice

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        invoice?.let { "Invoice ${it.number}" } ?: if (ready != null) "New invoice" else "",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = { BackButton(onDone) },
                actions = {
                    if (invoice != null && invoice.status != InvoiceStatus.PAID) {
                        IconButton(onClick = { confirmDelete = true }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Delete invoice")
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        if (ready == null) return@Scaffold
        val details = ready.details
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                "Order ${details.shipment.reference} · ${details.productName} from ${details.shipment.partner}",
                style = MaterialTheme.typography.bodyMedium,
            )
            val check = ready.check
            if (viewModel.editing || invoice == null || check == null) {
                InvoiceFields(viewModel, details)
                Button(
                    onClick = { viewModel.save(details.shipment.currency) },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp).testTag("save_invoice"),
                ) {
                    Text(if (invoice == null) "Save and check" else "Save changes")
                }
            } else {
                ResultCard(invoice, details, check)
                ComparisonTable(invoice, details, check)
                Actions(
                    invoice = invoice,
                    onPay = {
                        if (check.outcome == MatchOutcome.MATCHED) viewModel.pay("") else reasonFor = ReasonFor.PAY
                    },
                    onDispute = { reasonFor = ReasonFor.DISPUTE },
                    onReopen = { viewModel.reopen() },
                    onEdit = { viewModel.edit(invoice) },
                    onCopy = InvoiceText.differences(
                        invoice, details, check,
                        money = { formatMoney(it, invoice.currency) },
                        unitPrice = { formatUnitPrice(it, invoice.currency) },
                    )?.let { text ->
                        {
                            clipboard.setText(AnnotatedString(text))
                            viewModel.showMessage("Message to ${invoice.supplier} copied")
                        }
                    },
                )
            }
        }
    }

    if (confirmDelete) {
        ConfirmDeleteDialog(
            title = "Delete invoice?",
            message = "It will be removed from this order.",
            onConfirm = {
                confirmDelete = false
                viewModel.delete()
            },
            onDismiss = { confirmDelete = false },
        )
    }
    reasonFor?.let { purpose ->
        ReasonDialog(
            purpose = purpose,
            onConfirm = { reason ->
                reasonFor = null
                if (purpose == ReasonFor.PAY) viewModel.pay(reason) else viewModel.dispute(reason)
            },
            onDismiss = { reasonFor = null },
        )
    }
}

@Composable
private fun InvoiceFields(viewModel: InvoiceViewModel, details: ShipmentDetails) {
    val f = viewModel.form
    val err = viewModel.showErrors
    val orderCurrency = details.shipment.currency
    val currency = f.currencyValue(orderCurrency)

    Text(
        "Copy the figures from the supplier's invoice. All amounts exclude VAT.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    FormField(
        f.number, { v -> viewModel.update { it.copy(number = v) } }, "Invoice number *",
        Modifier.testTag("invoice_number"), isError = err && f.number.isBlank(),
    )
    FormField(
        orderCurrency ?: f.currency, { v -> viewModel.update { it.copy(currency = v) } }, "Currency *",
        isError = err && currency == null, enabled = orderCurrency == null,
        supportingText = if (orderCurrency == null) "Three-letter code" else "As agreed on the order",
    )
    FormField(
        f.quantity, { v -> viewModel.update { it.copy(quantity = v) } }, "Quantity billed (${details.productUnit}) *",
        Modifier.testTag("invoice_qty"), keyboardType = KeyboardType.Number,
        isError = err && (f.quantityValue == null || !f.billsSomething),
    )
    FormField(
        f.unitPrice, { v -> viewModel.update { it.copy(unitPrice = v) } }, "Price per unit *",
        Modifier.testTag("invoice_price"), keyboardType = KeyboardType.Decimal, isError = err && f.unitPriceValue == null,
    )
    FormField(
        f.delivery, { v -> viewModel.update { it.copy(delivery = v) } }, "Delivery",
        Modifier.testTag("invoice_delivery"), keyboardType = KeyboardType.Decimal, isError = err && f.deliveryValue == null,
        supportingText = "Leave blank if none is billed",
    )
    FormField(
        f.otherCharges, { v -> viewModel.update { it.copy(otherCharges = v) } }, "Other charges",
        Modifier.testTag("invoice_other"), keyboardType = KeyboardType.Decimal, isError = err && f.otherValue == null,
        supportingText = "Leave blank if none are billed",
    )
    FormField(
        f.dueDate, { v -> viewModel.update { it.copy(dueDate = v) } }, "Due date",
        isError = err && !f.isDueDateValid, supportingText = "Year-month-day, such as 2027-01-31",
    )
    if (err && !f.isValid(orderCurrency)) {
        Text(
            "Check the fields marked in red. Write amounts without a thousands separator.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
    }
}

@Composable
private fun ResultCard(invoice: Invoice, details: ShipmentDetails, check: InvoiceCheck) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutcomeBadge(check.outcome)
                if (invoice.status != InvoiceStatus.OPEN) InvoiceBadge(invoice.status, check.outcome)
            }
            Text(
                formatMoney(check.billedTotal, invoice.currency),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
            )
            if (check.findings.isEmpty()) {
                Text("Everything agrees with the order and what arrived.", style = MaterialTheme.typography.bodyMedium)
            }
            check.findings.forEach {
                Text(sentence(it, details, invoice.currency), style = MaterialTheme.typography.bodyMedium)
            }
            invoice.paidAt?.let { Text("Marked as paid ${formatDate(it)}", style = MaterialTheme.typography.bodyMedium) }
            invoice.dueEpochDay?.let { Text("Due ${formatEpochDay(it)}", style = MaterialTheme.typography.bodyMedium) }
            if (invoice.reason.isNotBlank()) Text("Reason: ${invoice.reason}", style = MaterialTheme.typography.bodyMedium)
        }
    }
}

private fun sentence(finding: Finding, details: ShipmentDetails, currency: String): String {
    val money = { amount: Double -> formatMoney(amount, currency) }
    val price = { amount: Double -> formatUnitPrice(amount, currency) }
    val unit = details.productUnit
    return when (finding) {
        Finding.OrderCancelled -> "This order was cancelled, so nothing should be billed."
        is Finding.CurrencyDiffers ->
            "The invoice is in ${finding.billed} but the order was agreed in ${finding.agreed}, so amounts can't be compared."
        is Finding.NotReceived ->
            "Billed ${finding.quantity} $unit not received, worth ${money(finding.amount)}." +
                if (finding.billedEarlier > 0) " Earlier invoices already bill ${finding.billedEarlier} $unit." else ""
        Finding.AwaitingDelivery -> "Nothing has arrived yet. The result updates when you record the delivery."
        is Finding.NotYetBilled -> "${finding.quantity} $unit received and not billed yet."
        is Finding.NoAgreedPrice ->
            "No price was agreed for this order, so check ${price(finding.billed)} per unit yourself."
        is Finding.PriceOver ->
            "Price is ${price(finding.billed)} per unit, agreed ${price(finding.agreed)}: ${money(finding.amount)} too much."
        is Finding.PriceWithinTolerance ->
            "Price is ${price(finding.billed)} per unit, agreed ${price(finding.agreed)}: " +
                "${money(finding.amount)} more, small enough to accept."
        is Finding.PriceUnder ->
            "Price is ${price(finding.billed)} per unit, agreed ${price(finding.agreed)}: ${money(finding.amount)} less."
        is Finding.ChargeNotAgreed ->
            "${money(finding.billed)} billed for ${finding.charge.label}, but no amount was agreed."
        is Finding.ChargeOver ->
            "${money(finding.billed)} billed for ${finding.charge.label}, agreed ${money(finding.agreed)}" +
                (if (finding.billedEarlier > 0) " with ${money(finding.billedEarlier)} already billed" else "") +
                ": ${money(finding.amount)} too much."
    }
}

@Composable
private fun ComparisonTable(invoice: Invoice, details: ShipmentDetails, check: InvoiceCheck) {
    val expected = check.expected
    // The order's terms may have been changed to another currency since the invoice was entered.
    val agreedCurrency = details.shipment.currency ?: invoice.currency
    val agreed = { amount: Double? -> amount?.let { formatMoney(it, agreedCurrency) } ?: "Not agreed" }
    val billed = { amount: Double -> formatMoney(amount, invoice.currency) }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            TableRow("", "Agreed / received", "Billed", bold = true)
            HorizontalDivider()
            TableRow("Quantity", "${expected.quantity} ${details.productUnit}", "${invoice.quantity} ${details.productUnit}")
            TableRow(
                "Price per unit",
                expected.unitPrice?.let { formatUnitPrice(it, agreedCurrency) } ?: "Not agreed",
                formatUnitPrice(invoice.unitPrice, invoice.currency),
            )
            TableRow("Delivery", agreed(expected.delivery), billed(invoice.delivery))
            TableRow("Other charges", agreed(expected.otherCharges), billed(invoice.otherCharges))
            HorizontalDivider()
            TableRow("Total", expected.total?.let { agreed(it) } ?: "–", billed(check.billedTotal), bold = true)
        }
    }
    Text(
        "Amounts exclude VAT. Agreed and received leave out what earlier invoices already bill.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun TableRow(label: String, agreed: String, billed: String, bold: Boolean = false) {
    val weight = if (bold) FontWeight.SemiBold else null
    Row(Modifier.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = weight,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        listOf(agreed, billed).forEach {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = weight,
                textAlign = TextAlign.End,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Actions(
    invoice: Invoice,
    onPay: () -> Unit,
    onDispute: () -> Unit,
    onReopen: () -> Unit,
    onEdit: () -> Unit,
    onCopy: (() -> Unit)?,
) {
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        onCopy?.let { TextButton(onClick = it) { Text("Copy message") } }
        if (invoice.status != InvoiceStatus.PAID) TextButton(onClick = onEdit) { Text("Edit") }
        when (invoice.status) {
            InvoiceStatus.OPEN -> {
                FilledTonalButton(onClick = onDispute, modifier = Modifier.testTag("dispute_invoice")) { Text("Dispute") }
                Button(onClick = onPay, modifier = Modifier.testTag("pay_invoice")) { Text("Mark as paid") }
            }
            InvoiceStatus.DISPUTED -> FilledTonalButton(onClick = onReopen) { Text("Reopen") }
            InvoiceStatus.PAID -> Unit
        }
    }
}

@Composable
private fun ReasonDialog(purpose: ReasonFor, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var reason by rememberSaveable { mutableStateOf("") }
    val paying = purpose == ReasonFor.PAY
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (paying) "Pay although it doesn't match?" else "Dispute invoice") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (paying) "This only records the payment. The app moves no money."
                    else "A disputed invoice isn't counted against later ones from this order.",
                )
                FormField(reason, { reason = it }, "Reason *", Modifier.testTag("invoice_reason"))
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(reason) },
                enabled = reason.isNotBlank(),
                modifier = Modifier.testTag("invoice_reason_confirm"),
            ) {
                Text(if (paying) "Mark as paid" else "Dispute")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
