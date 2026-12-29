package com.supplytrack.app.ui.quotes

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.supplytrack.app.data.Quote
import com.supplytrack.app.data.Supplier
import com.supplytrack.app.data.SupplyRepository
import com.supplytrack.app.domain.parseAmount
import com.supplytrack.app.domain.parseCurrency
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.time.LocalDate

data class QuoteForm(
    val supplier: String = "",
    val currency: String = "",
    val exchangeRate: String = "",
    val packPrice: String = "",
    val unitsPerPack: String = "1",
    val minimumOrder: String = "1",
    val delivery: String = "",
    val duty: String = "",
    val otherCharges: String = "",
    val leadTimeDays: String = "",
    val paymentTerms: String = "",
    val validUntil: String = "",
) {
    val currencyValue get() = parseCurrency(currency)
    val exchangeRateValue get() = parseAmount(exchangeRate)
    val packPriceValue get() = parseAmount(packPrice)
    val unitsPerPackValue get() = unitsPerPack.trim().toIntOrNull()
    val minimumOrderValue get() = minimumOrder.trim().toIntOrNull()
    val leadTimeValue get() = leadTimeDays.trim().toIntOrNull()
    val validUntilValue: LocalDate? get() = runCatching { LocalDate.parse(validUntil.trim()) }.getOrNull()

    /** False only for something typed that isn't an amount; blank means "not stated". */
    fun isChargeValid(text: String) = text.isBlank() || parseAmount(text) != null
    val isLeadTimeValid get() = leadTimeDays.isBlank() || (leadTimeValue ?: -1) >= 0
    val isValidUntilValid get() = validUntil.isBlank() || validUntilValue != null

    fun needsRate(homeCurrency: String) = currencyValue != null && currencyValue != homeCurrency

    fun isValid(homeCurrency: String): Boolean =
        supplier.isNotBlank() && currencyValue != null &&
            (!needsRate(homeCurrency) || (exchangeRateValue ?: 0.0) > 0.0) &&
            (packPriceValue ?: 0.0) > 0.0 && (unitsPerPackValue ?: 0) > 0 && (minimumOrderValue ?: 0) > 0 &&
            isChargeValid(delivery) && isChargeValid(duty) && isChargeValid(otherCharges) &&
            isLeadTimeValid && isValidUntilValid
}

class QuoteEditViewModel(
    savedStateHandle: SavedStateHandle,
    private val repository: SupplyRepository,
) : ViewModel() {
    private val comparisonId: Long = savedStateHandle.get<Long>("comparisonId") ?: 0L
    private val quoteId: Long = savedStateHandle.get<Long>("quoteId") ?: 0L
    val isNew: Boolean get() = quoteId == 0L

    private var original: Quote? = null
    private var saving = false

    var homeCurrency by mutableStateOf("")
        private set
    var form by mutableStateOf(QuoteForm())
        private set
    var showErrors by mutableStateOf(false)
        private set
    var finished by mutableStateOf(false)
        private set
    var loaded by mutableStateOf(false)
        private set

    val suppliers: StateFlow<List<Supplier>> =
        repository.allSuppliers.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        viewModelScope.launch {
            val comparison = repository.getComparison(comparisonId)
            val quote = if (isNew) null else repository.getQuote(quoteId)
            if (comparison == null || (!isNew && quote == null)) {
                finished = true
            } else {
                original = quote
                homeCurrency = comparison.currency
                form = quote?.toForm(comparison.currency) ?: QuoteForm(currency = comparison.currency)
                loaded = true
            }
        }
    }

    fun update(transform: (QuoteForm) -> QuoteForm) {
        form = transform(form)
    }

    fun useSupplier(supplier: Supplier) {
        form = form.copy(supplier = supplier.name)
    }

    fun save() {
        val f = form
        if (!f.isValid(homeCurrency)) {
            showErrors = true
            return
        }
        if (saving) return
        saving = true
        val currency = f.currencyValue!!
        val rate = if (f.needsRate(homeCurrency)) f.exchangeRateValue!! else 1.0
        val old = original
        val rateDay = when {
            !f.needsRate(homeCurrency) -> null
            old != null && old.currency == currency && old.exchangeRate == rate -> old.rateEpochDay
            else -> LocalDate.now().toEpochDay()
        }
        viewModelScope.launch {
            repository.saveQuote(
                Quote(
                    id = quoteId,
                    comparisonId = comparisonId,
                    supplier = f.supplier.trim(),
                    packPrice = f.packPriceValue!!,
                    unitsPerPack = f.unitsPerPackValue!!,
                    currency = currency,
                    exchangeRate = rate,
                    rateEpochDay = rateDay,
                    minimumOrder = f.minimumOrderValue!!,
                    delivery = parseAmount(f.delivery),
                    duty = parseAmount(f.duty),
                    otherCharges = parseAmount(f.otherCharges),
                    leadTimeDays = f.leadTimeValue,
                    paymentTerms = f.paymentTerms.trim(),
                    validUntilEpochDay = f.validUntilValue?.toEpochDay(),
                )
            )
            finished = true
        }
    }

    fun delete() {
        viewModelScope.launch {
            original?.let { repository.deleteQuote(it) }
            finished = true
        }
    }
}

private fun Quote.toForm(homeCurrency: String) = QuoteForm(
    supplier = supplier,
    currency = currency,
    exchangeRate = if (currency == homeCurrency) "" else exchangeRate.toInput(),
    packPrice = packPrice.toInput(),
    unitsPerPack = unitsPerPack.toString(),
    minimumOrder = minimumOrder.toString(),
    delivery = delivery?.toInput() ?: "",
    duty = duty?.toInput() ?: "",
    otherCharges = otherCharges?.toInput() ?: "",
    leadTimeDays = leadTimeDays?.toString() ?: "",
    paymentTerms = paymentTerms,
    validUntil = validUntilEpochDay?.let { LocalDate.ofEpochDay(it).toString() } ?: "",
)

private fun Double.toInput(): String = BigDecimal.valueOf(this).stripTrailingZeros().toPlainString()
