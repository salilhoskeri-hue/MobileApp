package com.supplytrack.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [Supplier::class, Product::class, Shipment::class, StockMovement::class, QuoteComparison::class, Quote::class],
    version = 2,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun supplierDao(): SupplierDao
    abstract fun productDao(): ProductDao
    abstract fun shipmentDao(): ShipmentDao
    abstract fun stockMovementDao(): StockMovementDao
    abstract fun quoteDao(): QuoteDao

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

        fun build(context: Context, name: String = "supplytrack.db"): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, name)
                .addMigrations(MIGRATION_1_2)
                .build()
    }
}
