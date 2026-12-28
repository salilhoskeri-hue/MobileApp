package com.supplytrack.app.ui.quotes

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.supplytrack.app.data.ComparisonDetails
import com.supplytrack.app.data.Product
import com.supplytrack.app.data.SupplyRepository
import com.supplytrack.app.domain.QuoteRanking
import com.supplytrack.app.domain.QuoteRules
import com.supplytrack.app.domain.parseCurrency
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.time.LocalDate

/** A comparison together with its quotes ranked as of today. */
data class RankedComparison(val details: ComparisonDetails, val ranking: QuoteRanking)

fun ComparisonDetails.ranked(): RankedComparison =
    RankedComparison(this, QuoteRules.rank(quotes, comparison.quantity, LocalDate.now().toEpochDay()))

class QuotesViewModel(repository: SupplyRepository) : ViewModel() {
    /** Null until the first load completes. */
    val comparisons: StateFlow<List<RankedComparison>?> =
        repository.allComparisons.map<List<ComparisonDetails>, List<RankedComparison>?> { list -> list.map { it.ranked() } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

data class NewComparisonForm(
    val productId: Long? = null,
    val quantity: String = "",
    val currency: String = NumberFormat.getCurrencyInstance().currency?.currencyCode ?: "EUR",
) {
    val quantityValue get() = quantity.trim().toIntOrNull()
    val currencyValue get() = parseCurrency(currency)
    val isValid get() = productId != null && (quantityValue ?: 0) > 0 && currencyValue != null
}

class NewComparisonViewModel(private val repository: SupplyRepository) : ViewModel() {
    var form by mutableStateOf(NewComparisonForm())
        private set
    var showErrors by mutableStateOf(false)
        private set
    var createdId by mutableStateOf<Long?>(null)
        private set
    private var saving = false

    val products: StateFlow<List<Product>> =
        repository.allProducts.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun update(transform: (NewComparisonForm) -> NewComparisonForm) {
        form = transform(form)
    }

    fun save() {
        val f = form
        if (!f.isValid) {
            showErrors = true
            return
        }
        if (saving) return
        saving = true
        viewModelScope.launch {
            createdId = repository.createComparison(f.productId!!, f.quantityValue!!, f.currencyValue!!)
        }
    }
}
