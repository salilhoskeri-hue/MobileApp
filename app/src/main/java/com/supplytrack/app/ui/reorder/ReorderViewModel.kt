package com.supplytrack.app.ui.reorder

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.supplytrack.app.data.SupplyException
import com.supplytrack.app.data.SupplyRepository
import com.supplytrack.app.domain.ReorderPlan
import com.supplytrack.app.domain.ReorderSuggestion
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class ReorderViewModel(private val repository: SupplyRepository) : ViewModel() {
    /** Null while loading. */
    val plan: StateFlow<ReorderPlan?> =
        repository.reorderPlan.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    var creating by mutableStateOf(false)
        private set

    /** A newly created order that the screen still has to announce. */
    var createdOrderId by mutableStateOf<Long?>(null)
        private set
    var message by mutableStateOf<String?>(null)
        private set

    fun order(suggestion: ReorderSuggestion, quantity: Int) {
        if (creating) return
        creating = true
        viewModelScope.launch {
            try {
                createdOrderId = repository.orderSuggestion(suggestion, quantity)
            } catch (e: SupplyException) {
                message = e.message
            } finally {
                creating = false
            }
        }
    }

    fun createdShown() {
        createdOrderId = null
    }

    fun messageShown() {
        message = null
    }
}
