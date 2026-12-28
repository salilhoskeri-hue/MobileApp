package com.supplytrack.app.ui.quotes

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.supplytrack.app.ui.AppViewModelProvider
import com.supplytrack.app.ui.common.BackButton
import com.supplytrack.app.ui.common.ConfirmDeleteDialog
import com.supplytrack.app.ui.common.FormField
import com.supplytrack.app.ui.common.SectionHeader

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuoteEditScreen(
    onDone: () -> Unit,
    viewModel: QuoteEditViewModel = viewModel(factory = AppViewModelProvider.Factory),
) {
    var confirmDelete by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(viewModel.finished) { if (viewModel.finished) onDone() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (viewModel.isNew) "New quote" else "Quote") },
                navigationIcon = { BackButton(onDone) },
                actions = {
                    if (!viewModel.isNew) {
                        IconButton(onClick = { confirmDelete = true }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Delete quote")
                        }
                    }
                },
            )
        },
    ) { padding ->
        if (!viewModel.loaded) return@Scaffold
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            QuoteFields(viewModel)
            Button(
                onClick = viewModel::save,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp).testTag("save_quote"),
            ) {
                Text(if (viewModel.isNew) "Add quote" else "Save changes")
            }
        }
    }

    if (confirmDelete) {
        ConfirmDeleteDialog(
            title = "Delete quote?",
            message = "It will be removed from this comparison.",
            onConfirm = {
                confirmDelete = false
                viewModel.delete()
            },
            onDismiss = { confirmDelete = false },
        )
    }
}

@Composable
private fun QuoteFields(viewModel: QuoteEditViewModel) {
    val suppliers by viewModel.suppliers.collectAsStateWithLifecycle()
    val f = viewModel.form
    val err = viewModel.showErrors
    val home = viewModel.homeCurrency

    FormField(
        f.supplier, { v -> viewModel.update { it.copy(supplier = v) } }, "Supplier *",
        Modifier.testTag("quote_supplier"), isError = err && f.supplier.isBlank(),
    )
    if (suppliers.isNotEmpty()) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            suppliers.forEach { s ->
                AssistChip(onClick = { viewModel.useSupplier(s) }, label = { Text(s.name) })
            }
        }
    }

    SectionHeader("Price")
    FormField(
        f.currency, { v -> viewModel.update { it.copy(currency = v) } }, "Quote currency *",
        isError = err && f.currencyValue == null,
        supportingText = "Three-letter code. Enter every amount below in this currency.",
    )
    if (f.needsRate(home)) {
        FormField(
            f.exchangeRate, { v -> viewModel.update { it.copy(exchangeRate = v) } }, "1 ${f.currencyValue} in $home *",
            keyboardType = KeyboardType.Decimal, isError = err && (f.exchangeRateValue ?: 0.0) <= 0.0,
        )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FormField(
            f.packPrice, { v -> viewModel.update { it.copy(packPrice = v) } }, "Price per pack *",
            Modifier.weight(1f).testTag("quote_price"),
            keyboardType = KeyboardType.Decimal, isError = err && (f.packPriceValue ?: 0.0) <= 0.0,
        )
        FormField(
            f.unitsPerPack, { v -> viewModel.update { it.copy(unitsPerPack = v) } }, "Units per pack *", Modifier.weight(1f),
            keyboardType = KeyboardType.Number, isError = err && (f.unitsPerPackValue ?: 0) <= 0,
            supportingText = "1 if priced per unit",
        )
    }
    FormField(
        f.minimumOrder, { v -> viewModel.update { it.copy(minimumOrder = v) } }, "Minimum order (units) *",
        keyboardType = KeyboardType.Number, isError = err && (f.minimumOrderValue ?: 0) <= 0,
    )

    SectionHeader("Charges for the whole order")
    Text(
        "Enter 0 if a charge is included or doesn't apply. Leave it blank if the quote doesn't say, " +
            "and it will be flagged as missing. Leave out VAT.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    ChargeField(f.delivery, "Delivery", "quote_delivery", err && !f.isChargeValid(f.delivery)) { v -> viewModel.update { it.copy(delivery = v) } }
    ChargeField(f.duty, "Import duty", "quote_duty", err && !f.isChargeValid(f.duty)) { v -> viewModel.update { it.copy(duty = v) } }
    ChargeField(f.otherCharges, "Other charges (tooling, setup, packaging)", "quote_other", err && !f.isChargeValid(f.otherCharges)) { v ->
        viewModel.update { it.copy(otherCharges = v) }
    }

    SectionHeader("Terms")
    FormField(
        f.leadTimeDays, { v -> viewModel.update { it.copy(leadTimeDays = v) } }, "Lead time (days)",
        keyboardType = KeyboardType.Number, isError = err && !f.isLeadTimeValid,
    )
    FormField(f.paymentTerms, { v -> viewModel.update { it.copy(paymentTerms = v) } }, "Payment terms")
    FormField(
        f.validUntil, { v -> viewModel.update { it.copy(validUntil = v) } }, "Valid until",
        isError = err && !f.isValidUntilValid, supportingText = "Year-month-day, such as 2027-01-31",
    )
    if (err && !f.isValid(home)) {
        Text(
            "Check the fields marked in red. Write amounts without a thousands separator.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
    }
}

@Composable
private fun ChargeField(value: String, label: String, tag: String, isError: Boolean, onChange: (String) -> Unit) {
    FormField(value, onChange, label, Modifier.testTag(tag), keyboardType = KeyboardType.Decimal, isError = isError)
}
