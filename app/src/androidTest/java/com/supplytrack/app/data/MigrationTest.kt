package com.supplytrack.app.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Opens a database left behind by version 1 of the app. Room checks the upgraded tables as it opens. */
@RunWith(AndroidJUnit4::class)
class MigrationTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext

    @Before
    @After
    fun deleteDatabase() {
        context.deleteDatabase(NAME)
    }

    @Test
    fun upgradeFromVersion1KeepsDataAndAddsNewTables() = runBlocking {
        createVersion1()
        val db = AppDatabase.build(context, NAME)
        try {
            val product = db.productDao().observeAll().first().single()
            assertEquals("Old product", product.name)
            assertEquals(7, product.quantity)
            assertEquals("Old supplier", db.supplierDao().observeAll().first().single().name)

            val repository = SupplyRepository(db)
            val comparisonId = repository.createComparison(product.id, 10, "EUR")
            repository.saveQuote(Quote(comparisonId = comparisonId, supplier = "New supplier", packPrice = 2.5, currency = "EUR"))
            val quote = repository.allComparisons.first().single().quotes.single()
            assertEquals("New supplier", quote.supplier)

            // Version 1 counted a received order in full, so its receipt must not add stock again.
            val orders = repository.allShipments.first().associateBy { it.shipment.reference }
            assertEquals(5, orders.getValue("PO-00001").receivedQuantity)
            assertEquals(0, orders.getValue("PO-00002").receivedQuantity)
            assertEquals(0, orders.getValue("SO-00003").receivedQuantity)
            assertEquals(null, orders.getValue("PO-00001").shipment.unitPrice)

            // Deleting the chosen quote clears the choice.
            repository.chooseQuote(comparisonId, quote.id, "Cheapest")
            repository.deleteQuote(quote)
            assertEquals(null, repository.getComparison(comparisonId)?.chosenQuoteId)
        } finally {
            db.close()
        }
    }

    private fun createVersion1() {
        val path = context.getDatabasePath(NAME).apply { parentFile?.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(path, null).use { db ->
            VERSION_1.forEach(db::execSQL)
            db.execSQL("INSERT INTO suppliers VALUES (1, 'Old supplier', '', '', '', 7)")
            db.execSQL("INSERT INTO products VALUES (1, 'OLD-1', 'Old product', '', 'pcs', 7, 0, 1.5, '', 1)")
            db.execSQL("INSERT INTO shipments VALUES (1, 'PO-00001', 'INBOUND', 1, 5, 'Old supplier', 'DELIVERED', 1, 2, NULL)")
            db.execSQL("INSERT INTO shipments VALUES (2, 'PO-00002', 'INBOUND', 1, 8, 'Old supplier', 'IN_TRANSIT', 1, 2, NULL)")
            db.execSQL("INSERT INTO shipments VALUES (3, 'SO-00003', 'OUTBOUND', 1, 2, 'Customer', 'DELIVERED', 1, 2, NULL)")
            db.version = 1
        }
    }

    private companion object {
        const val NAME = "migration-test.db"

        val VERSION_1 = listOf(
            "CREATE TABLE `suppliers` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, " +
                "`contactName` TEXT NOT NULL, `email` TEXT NOT NULL, `phone` TEXT NOT NULL, `leadTimeDays` INTEGER NOT NULL)",
            "CREATE TABLE `products` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `sku` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                "`category` TEXT NOT NULL, `unit` TEXT NOT NULL, `quantity` INTEGER NOT NULL, `reorderPoint` INTEGER NOT NULL, " +
                "`unitCost` REAL NOT NULL, `location` TEXT NOT NULL, `supplierId` INTEGER, " +
                "FOREIGN KEY(`supplierId`) REFERENCES `suppliers`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL)",
            "CREATE UNIQUE INDEX `index_products_sku` ON `products` (`sku`)",
            "CREATE INDEX `index_products_supplierId` ON `products` (`supplierId`)",
            "CREATE TABLE `shipments` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `reference` TEXT NOT NULL, " +
                "`type` TEXT NOT NULL, `productId` INTEGER NOT NULL, `quantity` INTEGER NOT NULL, `partner` TEXT NOT NULL, " +
                "`status` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `expectedAt` INTEGER, " +
                "FOREIGN KEY(`productId`) REFERENCES `products`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)",
            "CREATE INDEX `index_shipments_productId` ON `shipments` (`productId`)",
            "CREATE TABLE `stock_movements` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `productId` INTEGER NOT NULL, " +
                "`delta` INTEGER NOT NULL, `reason` TEXT NOT NULL, `timestamp` INTEGER NOT NULL, " +
                "FOREIGN KEY(`productId`) REFERENCES `products`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)",
            "CREATE INDEX `index_stock_movements_productId` ON `stock_movements` (`productId`)",
        )
    }
}
