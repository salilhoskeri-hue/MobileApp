package com.supplytrack.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        Supplier::class, Product::class, Shipment::class, StockMovement::class, QuoteComparison::class, Quote::class,
        ShipmentReceipt::class, Invoice::class,
    ],
    version = 3,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun supplierDao(): SupplierDao
    abstract fun productDao(): ProductDao
    abstract fun shipmentDao(): ShipmentDao
    abstract fun stockMovementDao(): StockMovementDao
    abstract fun quoteDao(): QuoteDao
    abstract fun receiptDao(): ReceiptDao
    abstract fun invoiceDao(): InvoiceDao

    companion object {
        /** Adds supplier quote comparison. Existing tables are left as they are. */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `quote_comparisons` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `productId` INTEGER NOT NULL,
                        `quantity` INTEGER NOT NULL,
                        `currency` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `chosenQuoteId` INTEGER,
                        `chosenReason` TEXT NOT NULL,
                        FOREIGN KEY(`productId`) REFERENCES `products`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_quote_comparisons_productId` ON `quote_comparisons` (`productId`)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `quotes` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `comparisonId` INTEGER NOT NULL,
                        `supplier` TEXT NOT NULL,
                        `packPrice` REAL NOT NULL,
                        `unitsPerPack` INTEGER NOT NULL,
                        `currency` TEXT NOT NULL,
                        `exchangeRate` REAL NOT NULL,
                        `rateEpochDay` INTEGER,
                        `minimumOrder` INTEGER NOT NULL,
                        `delivery` REAL,
                        `duty` REAL,
                        `otherCharges` REAL,
                        `leadTimeDays` INTEGER,
                        `paymentTerms` TEXT NOT NULL,
                        `validUntilEpochDay` INTEGER,
                        FOREIGN KEY(`comparisonId`) REFERENCES `quote_comparisons`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_quotes_comparisonId` ON `quotes` (`comparisonId`)")
            }
        }

        /** Adds agreed prices to orders, deliveries in parts, and supplier invoices. */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `shipments` ADD COLUMN `unitPrice` REAL")
                db.execSQL("ALTER TABLE `shipments` ADD COLUMN `currency` TEXT")
                db.execSQL("ALTER TABLE `shipments` ADD COLUMN `deliveryCharge` REAL")
                db.execSQL("ALTER TABLE `shipments` ADD COLUMN `otherCharges` REAL")
                db.execSQL("ALTER TABLE `shipments` ADD COLUMN `quoteId` INTEGER")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `shipment_receipts` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `shipmentId` INTEGER NOT NULL,
                        `quantity` INTEGER NOT NULL,
                        `receivedAt` INTEGER NOT NULL,
                        `note` TEXT NOT NULL,
                        FOREIGN KEY(`shipmentId`) REFERENCES `shipments`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_shipment_receipts_shipmentId` ON `shipment_receipts` (`shipmentId`)")
                // Orders already received arrived in full. Their stock was added at the time, so only the record is missing.
                db.execSQL(
                    """
                    INSERT INTO `shipment_receipts` (`shipmentId`, `quantity`, `receivedAt`, `note`)
                    SELECT `id`, `quantity`, `updatedAt`, '' FROM `shipments` WHERE `type` = 'INBOUND' AND `status` = 'DELIVERED'
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `invoices` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `shipmentId` INTEGER NOT NULL,
                        `supplier` TEXT NOT NULL COLLATE NOCASE,
                        `number` TEXT NOT NULL COLLATE NOCASE,
                        `currency` TEXT NOT NULL,
                        `quantity` INTEGER NOT NULL,
                        `unitPrice` REAL NOT NULL,
                        `delivery` REAL NOT NULL,
                        `otherCharges` REAL NOT NULL,
                        `dueEpochDay` INTEGER,
                        `createdAt` INTEGER NOT NULL,
                        `status` TEXT NOT NULL,
                        `reason` TEXT NOT NULL,
                        `paidAt` INTEGER,
                        FOREIGN KEY(`shipmentId`) REFERENCES `shipments`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_invoices_shipmentId` ON `invoices` (`shipmentId`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_invoices_supplier_number` ON `invoices` (`supplier`, `number`)")
            }
        }

        fun build(context: Context, name: String = "supplytrack.db"): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, name)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                .build()
    }
}
