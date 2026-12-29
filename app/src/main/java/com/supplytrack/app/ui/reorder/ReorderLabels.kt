package com.supplytrack.app.ui.reorder

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import com.supplytrack.app.domain.ReorderSuggestion
import com.supplytrack.app.ui.common.Badge

fun buyText(suggestion: ReorderSuggestion): String = "Buy ${suggestion.quantity} ${suggestion.product.unit}"

@Composable
fun UrgentBadge() {
    Badge("Urgent", MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
}
