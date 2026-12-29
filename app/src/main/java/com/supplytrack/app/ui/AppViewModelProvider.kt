package com.supplytrack.app.ui

import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.supplytrack.app.SupplyTrackApp
import com.supplytrack.app.data.SupplyRepository
import com.supplytrack.app.ui.dashboard.DashboardViewModel
import com.supplytrack.app.ui.inventory.InventoryViewModel
import com.supplytrack.app.ui.inventory.ProductEditViewModel
import com.supplytrack.app.ui.invoices.InvoiceViewModel
import com.supplytrack.app.ui.invoices.InvoicesViewModel
import com.supplytrack.app.ui.orders.OrderInvoicesViewModel
import com.supplytrack.app.ui.orders.OrderViewModel
import com.supplytrack.app.ui.orders.ReceiptsViewModel
import com.supplytrack.app.ui.orders.TermsViewModel
import com.supplytrack.app.ui.quotes.ComparisonViewModel
import com.supplytrack.app.ui.quotes.NewComparisonViewModel
import com.supplytrack.app.ui.quotes.QuoteEditViewModel
import com.supplytrack.app.ui.quotes.QuotesViewModel
import com.supplytrack.app.ui.reorder.ReorderViewModel
import com.supplytrack.app.ui.shipments.ShipmentEditViewModel
import com.supplytrack.app.ui.shipments.ShipmentsViewModel
import com.supplytrack.app.ui.suppliers.SupplierEditViewModel
import com.supplytrack.app.ui.suppliers.SuppliersViewModel

object AppViewModelProvider {
    val Factory: ViewModelProvider.Factory = viewModelFactory {
        initializer { DashboardViewModel(repository()) }
        initializer { InventoryViewModel(repository()) }
        initializer { ProductEditViewModel(createSavedStateHandle(), repository()) }
        initializer { ShipmentsViewModel(repository()) }
        initializer { ShipmentEditViewModel(repository()) }
        initializer { OrderViewModel(createSavedStateHandle(), repository()) }
        initializer { TermsViewModel(createSavedStateHandle(), repository()) }
        initializer { ReceiptsViewModel(createSavedStateHandle(), repository()) }
        initializer { OrderInvoicesViewModel(createSavedStateHandle(), repository()) }
        initializer { InvoicesViewModel(repository()) }
        initializer { InvoiceViewModel(createSavedStateHandle(), repository()) }
        initializer { ReorderViewModel(repository()) }
        initializer { QuotesViewModel(repository()) }
        initializer { NewComparisonViewModel(repository()) }
        initializer { ComparisonViewModel(createSavedStateHandle(), repository()) }
        initializer { QuoteEditViewModel(createSavedStateHandle(), repository()) }
        initializer { SuppliersViewModel(repository()) }
        initializer { SupplierEditViewModel(createSavedStateHandle(), repository()) }
    }
}

private fun CreationExtras.repository(): SupplyRepository =
    (this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as SupplyTrackApp).repository
