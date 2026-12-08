package com.example.financehome.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.example.financehome.data.model.Bill
import com.example.financehome.data.model.CategoryRule
import com.example.financehome.data.model.Debt
import com.example.financehome.data.model.MarketPrice
import com.example.financehome.data.model.Transaction

@Database(
    entities = [
        Transaction::class,
        Debt::class,
        MarketPrice::class,
        CategoryRule::class,
        Bill::class,
        com.example.financehome.data.model.PortfolioHolding::class,
        com.example.financehome.data.model.PortfolioTrade::class,
        com.example.financehome.data.model.ReceiptItem::class,
        com.example.financehome.data.model.BillOccurrenceEntity::class,
        com.example.financehome.data.model.MerchantBillRuleEntity::class,
        com.example.financehome.data.model.UnrecognizedNotification::class,
        com.example.financehome.data.model.TravelWeekEntity::class,
        com.example.financehome.data.model.RefundableExpenseEntity::class,
        com.example.financehome.data.model.TravelInfoRecordEntity::class,
        com.example.financehome.data.model.TimePunchEntity::class,
        com.example.financehome.data.model.PayPeriodWageEntity::class
    ],
    version = 19,
    exportSchema = false
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {

    abstract fun transactionDao(): TransactionDao
    abstract fun debtDao(): DebtDao
    abstract fun marketPriceDao(): MarketPriceDao
    abstract fun categoryRuleDao(): CategoryRuleDao
    abstract fun billDao(): BillDao
    abstract fun portfolioDao(): PortfolioDao
    abstract fun receiptDao(): ReceiptDao
    abstract fun billOccurrenceDao(): BillOccurrenceDao
    abstract fun merchantBillRuleDao(): MerchantBillRuleDao
    abstract fun unrecognizedNotificationDao(): UnrecognizedNotificationDao
    abstract fun travelDao(): TravelDao
    abstract fun wageDao(): WageDao

    companion object {
        const val DATABASE_NAME = "financehome.db"

        val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `category_rules` (
                        `id` TEXT NOT NULL,
                        `keyword` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `isDiscretionary` INTEGER NOT NULL,
                        `notes` TEXT,
                        PRIMARY KEY(`id`)
                    )
                """.trimIndent())
            }
        }

        val MIGRATION_2_3 = object : androidx.room.migration.Migration(2, 3) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `bills` (
                        `id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `amount` REAL NOT NULL,
                        `dueDayOfMonth` INTEGER NOT NULL,
                        `category` TEXT NOT NULL,
                        `isPaidThisMonth` INTEGER NOT NULL DEFAULT 0,
                        `lastPaidTimestampMillis` INTEGER,
                        `notes` TEXT,
                        `isSynced` INTEGER NOT NULL DEFAULT 0,
                        `recurrence` TEXT NOT NULL DEFAULT 'MONTHLY',
                        `nextDueDateEpochDay` INTEGER NOT NULL DEFAULT 0,
                        `lastSettledDateEpochDay` INTEGER,
                        PRIMARY KEY(`id`)
                    )
                """.trimIndent())
            }
        }

        val MIGRATION_3_4 = object : androidx.room.migration.Migration(3, 4) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE debts ADD COLUMN dueDayOfMonth INTEGER NOT NULL DEFAULT 15")
                db.execSQL("ALTER TABLE debts ADD COLUMN isPaidThisMonth INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE debts ADD COLUMN lastPaidTimestampMillis INTEGER")
            }
        }

        val MIGRATION_4_5 = object : androidx.room.migration.Migration(4, 5) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `portfolio_holdings` (
                        `ticker` TEXT NOT NULL,
                        `totalShares` REAL NOT NULL,
                        `totalCostBasis` REAL NOT NULL,
                        `averageBuyPrice` REAL NOT NULL,
                        `lastUpdatedMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`ticker`)
                    )
                """.trimIndent())
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `portfolio_trades` (
                        `id` TEXT NOT NULL,
                        `ticker` TEXT NOT NULL,
                        `action` TEXT NOT NULL,
                        `shares` REAL NOT NULL,
                        `pricePerShare` REAL NOT NULL,
                        `totalAmount` REAL NOT NULL,
                        `timestampMillis` INTEGER NOT NULL,
                        `source` TEXT NOT NULL,
                        `rawNotificationText` TEXT,
                        `notes` TEXT,
                        PRIMARY KEY(`id`)
                    )
                """.trimIndent())
            }
        }

        val MIGRATION_5_6 = object : androidx.room.migration.Migration(5, 6) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE transactions ADD COLUMN receiptImageUri TEXT")
                db.execSQL("ALTER TABLE transactions ADD COLUMN hasItemizedReceipt INTEGER NOT NULL DEFAULT 0")
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `receipt_items` (
                        `id` TEXT NOT NULL,
                        `transactionId` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `price` REAL NOT NULL,
                        `quantity` REAL NOT NULL,
                        `unitPrice` REAL,
                        `category` TEXT NOT NULL,
                        `notes` TEXT,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`transactionId`) REFERENCES `transactions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_receipt_items_transactionId` ON `receipt_items` (`transactionId`)")
            }
        }

        val MIGRATION_6_7 = object : androidx.room.migration.Migration(6, 7) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE transactions ADD COLUMN noReceiptNeeded INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_7_8 = object : androidx.room.migration.Migration(7, 8) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE transactions ADD COLUMN linkedBillId TEXT")
                db.execSQL("ALTER TABLE transactions ADD COLUMN linkedDebtId TEXT")
            }
        }

        val MIGRATION_8_9 = object : androidx.room.migration.Migration(8, 9) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE bills ADD COLUMN recurrence TEXT NOT NULL DEFAULT 'MONTHLY'")
                db.execSQL("ALTER TABLE bills ADD COLUMN nextDueDateEpochDay INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE bills ADD COLUMN lastSettledDateEpochDay INTEGER")
            }
        }

        val MIGRATION_9_10 = object : androidx.room.migration.Migration(9, 10) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `bill_occurrences` (
                        `billId` TEXT NOT NULL,
                        `dueDateEpochDay` INTEGER NOT NULL,
                        `isPaid` INTEGER NOT NULL,
                        `paidDateEpochDay` INTEGER,
                        `matchedTransactionId` TEXT,
                        `amount` REAL NOT NULL,
                        PRIMARY KEY(`billId`, `dueDateEpochDay`),
                        FOREIGN KEY(`billId`) REFERENCES `bills`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_bill_occurrences_billId` ON `bill_occurrences` (`billId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_bill_occurrences_dueDateEpochDay` ON `bill_occurrences` (`dueDateEpochDay`)")

                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `merchant_bill_rules` (
                        `normalizedMerchant` TEXT NOT NULL,
                        `billId` TEXT NOT NULL,
                        `isDebt` INTEGER NOT NULL,
                        `createdAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`normalizedMerchant`)
                    )
                """.trimIndent())
            }
        }

        val MIGRATION_10_11 = object : androidx.room.migration.Migration(10, 11) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE debts ADD COLUMN nextDueDateEpochDay INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE debts ADD COLUMN lastSettledDateEpochDay INTEGER")
            }
        }

        val MIGRATION_11_12 = object : androidx.room.migration.Migration(11, 12) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("DROP INDEX IF EXISTS `index_unrecognized_notifications_isResolved`")
                db.execSQL("DROP INDEX IF EXISTS `index_unrecognized_notifications_timestampMillis`")
                db.execSQL("DROP TABLE IF EXISTS `unrecognized_notifications`")
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `unrecognized_notifications` (
                        `id` TEXT NOT NULL,
                        `packageName` TEXT NOT NULL,
                        `title` TEXT,
                        `text` TEXT,
                        `bigText` TEXT,
                        `rawText` TEXT NOT NULL,
                        `timestampMillis` INTEGER NOT NULL,
                        `isResolved` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                """.trimIndent())
            }
        }

        val MIGRATION_12_13 = object : androidx.room.migration.Migration(12, 13) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("DROP INDEX IF EXISTS `index_unrecognized_notifications_isResolved`")
                db.execSQL("DROP INDEX IF EXISTS `index_unrecognized_notifications_timestampMillis`")
                db.execSQL("DROP TABLE IF EXISTS `unrecognized_notifications`")
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `unrecognized_notifications` (
                        `id` TEXT NOT NULL,
                        `packageName` TEXT NOT NULL,
                        `title` TEXT,
                        `text` TEXT,
                        `bigText` TEXT,
                        `rawText` TEXT NOT NULL,
                        `timestampMillis` INTEGER NOT NULL,
                        `isResolved` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                """.trimIndent())
            }
        }

        val MIGRATION_11_13 = object : androidx.room.migration.Migration(11, 13) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("DROP INDEX IF EXISTS `index_unrecognized_notifications_isResolved`")
                db.execSQL("DROP INDEX IF EXISTS `index_unrecognized_notifications_timestampMillis`")
                db.execSQL("DROP TABLE IF EXISTS `unrecognized_notifications`")
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `unrecognized_notifications` (
                        `id` TEXT NOT NULL,
                        `packageName` TEXT NOT NULL,
                        `title` TEXT,
                        `text` TEXT,
                        `bigText` TEXT,
                        `rawText` TEXT NOT NULL,
                        `timestampMillis` INTEGER NOT NULL,
                        `isResolved` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                """.trimIndent())
            }
        }

        val MIGRATION_13_14 = object : androidx.room.migration.Migration(13, 14) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE transactions ADD COLUMN isReimbursable INTEGER NOT NULL DEFAULT 0")
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `travel_weeks` (
                        `id` TEXT NOT NULL,
                        `weekStartEpochDay` INTEGER NOT NULL,
                        `weekLabel` TEXT NOT NULL,
                        `daysOut` INTEGER NOT NULL,
                        `perDiemDailyRate` REAL NOT NULL,
                        `weeklyBonusRate` REAL NOT NULL,
                        `bonusMode` TEXT NOT NULL,
                        `targetDaysForFullBonus` INTEGER NOT NULL,
                        `bonusOverrideAmount` REAL,
                        `isIncludedInPaycheck` INTEGER NOT NULL,
                        `isPaidOut` INTEGER NOT NULL,
                        `notes` TEXT,
                        `createdAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                """.trimIndent())
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `refundable_expenses` (
                        `id` TEXT NOT NULL,
                        `merchant` TEXT NOT NULL,
                        `amount` REAL NOT NULL,
                        `category` TEXT NOT NULL,
                        `tripName` TEXT NOT NULL,
                        `expenseDateMillis` INTEGER NOT NULL,
                        `status` TEXT NOT NULL,
                        `reimbursedAmount` REAL NOT NULL,
                        `reimbursedDateMillis` INTEGER,
                        `linkedTransactionId` TEXT,
                        `notes` TEXT,
                        `createdAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                """.trimIndent())
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `travel_info_records` (
                        `id` TEXT NOT NULL,
                        `recordType` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `providerName` TEXT NOT NULL,
                        `confirmationCode` TEXT NOT NULL,
                        `ticketNumber` TEXT NOT NULL,
                        `travelDateText` TEXT NOT NULL,
                        `secondaryDetails` TEXT NOT NULL,
                        `notes` TEXT,
                        `isPinned` INTEGER NOT NULL,
                        `createdAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                """.trimIndent())
            }
        }

        val MIGRATION_14_15 = object : androidx.room.migration.Migration(14, 15) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE transactions ADD COLUMN reimbursementStatus TEXT NOT NULL DEFAULT 'NONE'")
                db.execSQL("ALTER TABLE transactions ADD COLUMN linkedTravelExpenseId TEXT")
                db.execSQL("ALTER TABLE refundable_expenses ADD COLUMN receiptImageUri TEXT")
                db.execSQL("UPDATE transactions SET reimbursementStatus = 'PENDING' WHERE isReimbursable = 1 AND reimbursementStatus = 'NONE'")
                db.execSQL(
                    """
                    UPDATE transactions
                    SET linkedTravelExpenseId = (
                        SELECT r.id FROM refundable_expenses r
                        WHERE r.linkedTransactionId = transactions.id
                        LIMIT 1
                    ),
                    reimbursementStatus = COALESCE(
                        (
                            SELECT r.status FROM refundable_expenses r
                            WHERE r.linkedTransactionId = transactions.id
                            LIMIT 1
                        ),
                        reimbursementStatus
                    )
                    WHERE EXISTS (
                        SELECT 1 FROM refundable_expenses r
                        WHERE r.linkedTransactionId = transactions.id
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    UPDATE refundable_expenses
                    SET receiptImageUri = (
                        SELECT t.receiptImageUri FROM transactions t
                        WHERE t.id = refundable_expenses.linkedTransactionId
                        LIMIT 1
                    )
                    WHERE linkedTransactionId IS NOT NULL AND receiptImageUri IS NULL
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_15_16 = object : androidx.room.migration.Migration(15, 16) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `time_punches` (
                        `id` TEXT NOT NULL,
                        `shiftDate` TEXT NOT NULL,
                        `shiftDateEpochDay` INTEGER NOT NULL,
                        `clockInTime` INTEGER,
                        `lunchOutTime` INTEGER,
                        `lunchInTime` INTEGER,
                        `clockOutTime` INTEGER,
                        `status` TEXT NOT NULL,
                        `netWorkedMillis` INTEGER NOT NULL,
                        `notes` TEXT,
                        `updatedAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_time_punches_shiftDateEpochDay` ON `time_punches` (`shiftDateEpochDay`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_time_punches_status` ON `time_punches` (`status`)")
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `pay_period_wages` (
                        `id` TEXT NOT NULL,
                        `hourlyWage` REAL NOT NULL,
                        `overtimeMultiplier` REAL NOT NULL,
                        `estimatedDeductionPercent` REAL NOT NULL,
                        `standardWeeklyHours` REAL NOT NULL,
                        `week1Hours` REAL NOT NULL,
                        `week2Hours` REAL NOT NULL,
                        `week1HolidayHours` REAL NOT NULL,
                        `week2HolidayHours` REAL NOT NULL,
                        `holidayPayMultiplier` REAL NOT NULL,
                        `holidayPayRate` REAL,
                        `week1HolidayBonusAmount` REAL NOT NULL,
                        `week2HolidayBonusAmount` REAL NOT NULL,
                        `isPaycheckVerified` INTEGER NOT NULL,
                        `verifiedNetPay` REAL,
                        `lastVerifiedEpochDay` INTEGER,
                        `autoSyncPaycheckPlanner` INTEGER NOT NULL,
                        `updatedAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                """.trimIndent())
                db.execSQL("ALTER TABLE travel_weeks ADD COLUMN payPeriodStartEpochDay INTEGER")
            }
        }

        val MIGRATION_16_17 = object : androidx.room.migration.Migration(16, 17) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE transactions ADD COLUMN yardNumber TEXT")
                db.execSQL("ALTER TABLE refundable_expenses ADD COLUMN yardNumber TEXT")
                db.execSQL("ALTER TABLE travel_info_records ADD COLUMN tripName TEXT")
                db.execSQL("ALTER TABLE travel_info_records ADD COLUMN yardNumber TEXT")
            }
        }

        val MIGRATION_17_18 = object : androidx.room.migration.Migration(17, 18) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE travel_weeks ADD COLUMN isCatSupport INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE refundable_expenses ADD COLUMN confirmationCode TEXT")
                db.execSQL("ALTER TABLE refundable_expenses ADD COLUMN ticketNumber TEXT")
            }
        }

        val MIGRATION_18_19 = object : androidx.room.migration.Migration(18, 19) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE time_punches ADD COLUMN holidayHours REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE time_punches ADD COLUMN holidayPayAmount REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE time_punches ADD COLUMN sickHours REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE time_punches ADD COLUMN sickPayAmount REAL NOT NULL DEFAULT 0.0")
            }
        }

        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    DATABASE_NAME
                )
                    .addMigrations(
                        MIGRATION_1_2,
                        MIGRATION_2_3,
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6,
                        MIGRATION_6_7,
                        MIGRATION_7_8,
                        MIGRATION_8_9,
                        MIGRATION_9_10,
                        MIGRATION_10_11,
                        MIGRATION_11_12,
                        MIGRATION_12_13,
                        MIGRATION_11_13,
                        MIGRATION_13_14,
                        MIGRATION_14_15,
                        MIGRATION_15_16,
                        MIGRATION_16_17,
                        MIGRATION_17_18,
                        MIGRATION_18_19
                    )
                    .fallbackToDestructiveMigrationOnDowngrade(true)
                    .build()
                INSTANCE = instance
                instance
            }
        }

        internal fun resetInstanceForTesting() {
            synchronized(this) {
                try {
                    INSTANCE?.close()
                } catch (_: Exception) {
                }
                INSTANCE = null
            }
        }
    }
}
