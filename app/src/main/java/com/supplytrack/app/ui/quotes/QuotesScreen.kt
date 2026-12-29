package com.supplytrack.app.ui.quotes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.RequestQuote
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.supplytrack.app.ui.AppViewModelProvider
import com.supplytrack.app.ui.common.BackButton
import com.supplytrack.app.ui.common.DropdownField
import com.supplytrack.app.ui.common.EmptyState
import com.supplytrack.app.ui.common.FormField
import com.supplytrack.app.ui.common.formatMoney

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuotesScreen(
    onComparisonClick: (Long) -> Unit,
    onNewComparison: () -> Unit,
    viewModel: QuotesViewModel = viewModel(factory = AppViewModelProvider.Factory),
) {
    val comparisons by viewModel.comparisons.collectAsStateWithLifecycle()

    Scaffold(
        topBar = { TopAppBar(title = { Text("Quote comparisons") }) },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onNewComparison,
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("Comparison") },
                modifier = Modifier.testTag("new_comparison"),
            )
        },
    ) { padding ->
        val list = comparisons ?: return@Scaffold
        if (list.isEmpty()) {
            EmptyState(
                icon = Icons.Filled.RequestQuote,
                title = "No comparisons yet",
                message = "Compare what suppliers would really charge for the quantity you need.",
                modifier = Modifier.padding(padding),
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 88.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(list, key = { it.details.comparison.id }) { item ->
                    Card(onClick = { onComparisonClick(item.details.comparison.id) }) {
                        ListItem(
                            headlineContent = { Text(item.details.productName) },
                            supportingContent = { Text(item.outcome()) },
                            trailingContent = { Text("${item.details.comparison.quantity} ${item.details.productUnit}") },
                        )
                    }
                }
            }
        }
    }
}

private fun RankedComparison.outcome(): String {
    val count = details.quotes.size
    val quotes = if (count == 1) "1 quote" else "$count quotes"
    val chosen = details.quotes.firstOrNull { it.id == details.comparison.chosenQuoteId }
    val cheapest = ranking.costs.firstOrNull { it.quote.id in ranking.cheapestIds }
    return when {
        count == 0 -> "No quotes yet"
        chosen != null -> "$quotes · chose ${chosen.supplier}"
        cheapest != null -> "$quotes · cheapest: ${cheapest.quote.supplier}, ${formatMoney(cheapest.knownTotal, details.comparison.currency)}"
        else -> "$quotes · none complete and in date"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewComparisonScreen(
    onDone: () -> Unit,
    onCreated: (Long) -> Unit,
    viewModel: NewComparisonViewModel = viewModel(factory = AppViewModelProvider.Factory),
) {
    val products by viewModel.products.collectAsStateWithLifecycle()
    val f = viewModel.form
    val err = viewModel.showErrors

    LaunchedEffect(viewModel.createdId) { viewModel.createdId?.let(onCreated) }

    Scaffold(
        topBar = { TopAppBar(title = { Text("New comparison") }, navigationIcon = { BackButton(onDone) }) },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DropdownField(
                label = "Product *",
                options = products,
                selected = products.firstOrNull { it.id == f.productId },
                optionLabel = { "${it.name} (${it.sku})" },
                onSelect = { p -> viewModel.update { it.copy(productId = p.id) } },
                isError = err && f.productId == null,
            )
            FormField(
                f.quantity, { v -> viewModel.update { it.copy(quantity = v) } }, "Quantity needed *",
                keyboardType = KeyboardType.Number, isError = err && (f.quantityValue ?: 0) <= 0,
            )
            FormField(
                f.currency, { v -> viewModel.update { it.copy(currency = v) } }, "Your currency *",
                isError = err && f.currencyValue == null,
                supportingText = "Three-letter code, such as EUR. Every quote is converted to it.",
            )
            Button(onClick = viewModel::save, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Text("Create comparison")
            }
        }
    }
}
