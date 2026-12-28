package com.supplytrack.app.ui.quotes

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.supplytrack.app.data.SupplyRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface ComparisonUiState {
    data object Loading : ComparisonUiState

    /** The comparison, or the product it was for, has been deleted. */
    data object Gone : ComparisonUiState
    data class Ready(val value: RankedComparison) : ComparisonUiState
}

class ComparisonViewModel(
    savedStateHandle: SavedStateHandle,
    private val repository: SupplyRepository,
) : ViewModel() {
    private val comparisonId: Long = savedStateHandle.get<Long>("comparisonId") ?: 0L

    val uiState: StateFlow<ComparisonUiState> =
        repository.comparison(comparisonId)
            .map { if (it == null) ComparisonUiState.Gone else ComparisonUiState.Ready(it.ranked()) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ComparisonUiState.Loading)

    fun setQuantity(quantity: Int) {
        viewModelScope.launch { repository.setComparisonQuantity(comparisonId, quantity) }
    }

    fun choose(quoteId: Long, reason: String) {
        viewModelScope.launch { repository.chooseQuote(comparisonId, quoteId, reason.trim()) }
    }

    fun delete() {
        viewModelScope.launch { repository.deleteComparison(comparisonId) }
    }
}
