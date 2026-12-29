package com.supplytrack.app.ui.quotes

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.RequestQuote
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.supplytrack.app.domain.QuoteCost
import com.supplytrack.app.domain.QuoteText
import com.supplytrack.app.ui.AppViewModelProvider
import com.supplytrack.app.ui.common.BackButton
import com.supplytrack.app.ui.common.Badge
import com.supplytrack.app.ui.common.ConfirmDeleteDialog
import com.supplytrack.app.ui.common.EmptyState
import com.supplytrack.app.ui.common.FormField
import com.supplytrack.app.ui.common.SectionHeader
import com.supplytrack.app.ui.common.formatEpochDay
import com.supplytrack.app.ui.common.formatMoney
import com.supplytrack.app.ui.common.formatUnitPrice
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ComparisonScreen(
    onDone: () -> Unit,
    onEditQuote: (Long) -> Unit,
    onOpenOrder: (Long) -> Unit,
    viewModel: ComparisonViewModel = viewModel(factory = AppViewModelProvider.Factory),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val orderId by viewModel.orderId.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var editQuantity by rememberSaveable { mutableStateOf(false) }
    var choosingId by rememberSaveable { mutableStateOf<Long?>(null) }

    LaunchedEffect(state) { if (state == ComparisonUiState.Gone) onDone() }
    LaunchedEffect(viewModel.orderToOpen) {
        viewModel.orderToOpen?.let {
            viewModel.orderOpened()
            onOpenOrder(it)
        }
    }
    LaunchedEffect(viewModel.message) {
        viewModel.message?.let {
            // Outside this effect, which restarts as soon as the message is cleared.
            scope.launch { snackbar.showSnackbar(it) }
            viewModel.messageShown()
        }
    }
    val ranked = (state as? ComparisonUiState.Ready)?.value

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(ranked?.details?.productName ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { BackButton(onDone) },
                actions = {
                    if (ranked != null) {
                        if (ranked.details.quotes.isNotEmpty()) {
                            IconButton(onClick = { shareSummary(context, ranked) }) {
                                Icon(Icons.Filled.Share, contentDescription = "Share comparison")
                            }
                        }
                        IconButton(onClick = { confirmDelete = true }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Delete comparison")
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            if (ranked != null) {
                ExtendedFloatingActionButton(
                    onClick = { onEditQuote(0L) },
                    icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                    text = { Text("Quote") },
                    modifier = Modifier.testTag("add_quote"),
                )
            }
        },
    ) { padding ->
        if (ranked == null) return@Scaffold
        val details = ranked.details
        val costs = ranked.ranking.costs
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Buying ${details.comparison.quantity} ${details.productUnit}, compared in ${details.comparison.currency}",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { editQuantity = true }) { Text("Change") }
            }
            if (costs.isEmpty()) {
                EmptyState(
                    icon = Icons.Filled.RequestQuote,
                    title = "No quotes yet",
                    message = "Add each supplier's quote to see what the order would really cost.",
                )
            } else {
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(start = 16.dp, end = 16.dp, bottom = 88.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    costs.forEach { cost ->
                        val question = QuoteText.questionFor(cost, details)
                        QuoteCard(
                            cost = cost,
                            ranked = ranked,
                            onEdit = { onEditQuote(cost.quote.id) },
                            onChoose = { choosingId = cost.quote.id },
                            hasOrder = orderId != null,
                            onOrder = { orderId?.let(onOpenOrder) ?: viewModel.createOrder() },
                            onCopyQuestion = question?.let { text ->
                                {
                                    clipboard.setText(AnnotatedString(text))
                                    scope.launch { snackbar.showSnackbar("Message to ${cost.quote.supplier} copied") }
                                }
                            },
                        )
                    }
                    SectionHeader("Side by side")
                    CostTable(ranked)
                    Text(
                        "Totals exclude VAT.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    if (confirmDelete) {
        ConfirmDeleteDialog(
            title = "Delete comparison?",
            message = "This also removes its quotes.",
            onConfirm = {
                confirmDelete = false
                viewModel.delete()
            },
            onDismiss = { confirmDelete = false },
        )
    }
    if (editQuantity && ranked != null) {
        QuantityDialog(
            current = ranked.details.comparison.quantity,
            unit = ranked.details.productUnit,
            onConfirm = {
                viewModel.setQuantity(it)
                editQuantity = false
            },
            onDismiss = { editQuantity = false },
        )
    }
    ranked?.ranking?.costs?.firstOrNull { it.quote.id == choosingId }?.let { cost ->
        ChooseDialog(
            cost = cost,
            onConfirm = { reason ->
                viewModel.choose(cost.quote.id, reason)
                choosingId = null
            },
            onDismiss = { choosingId = null },
        )
    }
}

private fun shareSummary(context: Context, ranked: RankedComparison) {
    val text = QuoteText.summary(ranked.details, ranked.ranking) { formatMoney(it, ranked.details.comparison.currency) }
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    context.startActivity(Intent.createChooser(send, null))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuoteCard(
    cost: QuoteCost,
    ranked: RankedComparison,
    onEdit: () -> Unit,
    onChoose: () -> Unit,
    hasOrder: Boolean,
    onOrder: () -> Unit,
    onCopyQuestion: (() -> Unit)?,
) {
    val scheme = MaterialTheme.colorScheme
    val comparison = ranked.details.comparison
    val money = { amount: Double -> formatMoney(amount, comparison.currency) }
    val chosen = comparison.chosenQuoteId == cost.quote.id

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(cost.quote.supplier, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text(money(cost.knownTotal), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (chosen) Badge("Chosen", scheme.primaryContainer, scheme.onPrimaryContainer)
                if (cost.quote.id in ranked.ranking.cheapestIds) Badge("Cheapest", scheme.tertiaryContainer, scheme.onTertiaryContainer)
                if (!cost.isComplete) Badge("Incomplete", scheme.secondaryContainer, scheme.onSecondaryContainer)
                if (cost.isExpired) Badge("Expired", scheme.errorContainer, scheme.onErrorContainer)
            }
            if (!cost.isComplete) {
                Text("Not stated: ${cost.missing.joinToString { it.label }}", style = MaterialTheme.typography.bodyMedium)
                ranked.ranking.headroom(cost)?.let { room ->
                    Text(
                        if (room > 0) "Cheapest only if that adds less than ${money(room)}."
                        else "Already costs as much as the cheapest complete quote, or more.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            if (cost.unitsLeftOver > 0) {
                Text(
                    "You'd buy ${cost.unitsToBuy}, ${cost.unitsLeftOver} more than you need.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (chosen && comparison.chosenReason.isNotBlank()) {
                Text("Reason: ${comparison.chosenReason}", style = MaterialTheme.typography.bodyMedium)
            }
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                onCopyQuestion?.let { TextButton(onClick = it) { Text("Copy questions") } }
                TextButton(onClick = onEdit) { Text("Edit") }
                if (chosen) {
                    Button(onClick = onOrder, modifier = Modifier.testTag(if (hasOrder) "open_order" else "create_order")) {
                        Text(if (hasOrder) "Open order" else "Create order")
                    }
                } else {
                    FilledTonalButton(onClick = onChoose) { Text("Choose") }
                }
            }
        }
    }
}

private class TableRow(val label: String, val bold: Boolean = false, val value: (QuoteCost) -> String)

/** Every figure behind the totals: one column per quote, scrolling sideways. */
@Composable
private fun CostTable(ranked: RankedComparison) {
    val code = ranked.details.comparison.currency
    val notStated = "Not stated"
    val rows = listOf(
        TableRow("Price per unit") { formatUnitPrice(it.unitPrice, code) },
        TableRow("Exchange rate") { c ->
            if (c.quote.currency == code) "–"
            else "1 ${c.quote.currency} = ${c.quote.exchangeRate} $code" + (c.quote.rateEpochDay?.let { "\n${formatEpochDay(it)}" } ?: "")
        },
        TableRow("Units to buy") { it.unitsToBuy.toString() },
        TableRow("Goods") { formatMoney(it.goods, code) },
        TableRow("Delivery") { c -> c.delivery?.let { formatMoney(it, code) } ?: notStated },
        TableRow("Import duty") { c -> c.duty?.let { formatMoney(it, code) } ?: notStated },
        TableRow("Other charges") { c -> c.otherCharges?.let { formatMoney(it, code) } ?: notStated },
        TableRow("Total", bold = true) { formatMoney(it.knownTotal, code) + if (it.isComplete) "" else " + missing" },
        TableRow("Per unit needed", bold = true) { formatUnitPrice(it.costPerUnitNeeded, code) + if (it.isComplete) "" else " + missing" },
        TableRow("Lead time") { c -> c.quote.leadTimeDays?.let { "$it days" } ?: notStated },
        TableRow("Payment terms") { it.quote.paymentTerms.ifBlank { notStated } },
        TableRow("Valid until") { c -> c.quote.validUntilEpochDay?.let(::formatEpochDay) ?: notStated },
    )
    val costs = ranked.ranking.costs
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
            CostTableRow("", costs.map { it.quote.supplier }, bold = true)
            rows.forEach { row ->
                HorizontalDivider(Modifier.width(LABEL_WIDTH + COLUMN_WIDTH * costs.size))
                CostTableRow(row.label, costs.map(row.value), row.bold)
            }
        }
    }
}

private val LABEL_WIDTH = 116.dp
private val COLUMN_WIDTH = 132.dp

@Composable
private fun CostTableRow(label: String, values: List<String>, bold: Boolean) {
    val weight = if (bold) FontWeight.SemiBold else null
    Row(Modifier.padding(vertical = 8.dp)) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = weight,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(LABEL_WIDTH).padding(start = 16.dp),
        )
        values.forEach {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = weight,
                textAlign = TextAlign.End,
                modifier = Modifier.width(COLUMN_WIDTH).padding(end = 16.dp),
            )
        }
    }
}

@Composable
private fun QuantityDialog(current: Int, unit: String, onConfirm: (Int) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(current.toString()) }
    val value = text.trim().toIntOrNull()?.takeIf { it > 0 }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Quantity needed") },
        text = {
            FormField(text, { text = it }, "Quantity ($unit)", keyboardType = KeyboardType.Number, isError = value == null)
        },
        confirmButton = { TextButton(onClick = { value?.let(onConfirm) }, enabled = value != null) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun ChooseDialog(cost: QuoteCost, onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var reason by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Choose ${cost.quote.supplier}?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!cost.isComplete) Text("This quote doesn't state ${cost.missing.joinToString { it.label }}, so it may cost more.")
                if (cost.isExpired) Text("This quote has expired. Check that the supplier still honours it.")
                FormField(reason, { reason = it }, "Reason (optional)")
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(reason) }, modifier = Modifier.testTag("choose_confirm")) { Text("Choose") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
