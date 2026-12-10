/**
 * ============================================================================
 * PLAIN-ENGLISH OVERVIEW: AppDatabase.kt
 * ============================================================================
 * (a) What this file is:
 *     The central vault ("Room Database") for all data saved locally on the
 *     user's phone (`financehome.db`). It lists every `@Entity` spreadsheet
 *     table, hands out every `@Dao` librarian, and—most importantly—contains
 *     step-by-step "Migrations" (`MIGRATION_1_2` up to `MIGRATION_18_19`).
 *
 *     How do Migrations safely upgrade phone data without deleting user records?
 *     Imagine you already have version 5 of this app installed with 500 saved
 *     transactions, and you install an update to version 19. Without migrations,
 *     Android would either crash or wipe the old database clean! Instead, Room
 *     looks at the version number saved on the phone (e.g., 5) and runs every
 *     migration step in order (`5->6`, `6->7`, ..., `18->19`). Each migration
 *     uses SQL commands like `ALTER TABLE ... ADD COLUMN` or `CREATE TABLE IF
 *     NOT EXISTS` to gently add new columns/tables while keeping 100% of the
 *     user's existing rows intact.
 *
 * (b) How it connects to the rest of the app:
 *     Every ViewModel, background service, and backup tool calls
 *     `AppDatabase.getDatabase(context)` to get the single shared database
 *     connection, then asks for the DAO it needs (e.g., `db.transactionDao()`).
 *
 * (c) What is safe for a beginner to edit vs. leave alone:
 *     - Safe to edit: Comments only.
 *     - Leave alone: `version = 19`, `DATABASE_NAME`, the `entities` list,
 *       every `MIGRATION_X_Y` SQL statement, and `.addMigrations(...)`.
 *       Even a tiny typo in a migration SQL string or version number can
 *       prevent existing users from opening the app after an update!
 * ============================================================================
 */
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

/**
 * Main Room database definition for FinanceHome.
 *
 * - `entities`: Complete list of all 16 database tables (`@Entity` classes) stored inside `financehome.db`.
 * - `version = 19`: Current schema version number; must be bumped by +1 whenever any table or column changes.
 * - `exportSchema = false`: Skips writing JSON schema history files during compilation.
 * - `@TypeConverters(Converters::class)`: Attaches [Converters] so enums and dates save cleanly as text.
 */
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
    version = 20,
    exportSchema = false
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {

    // ── DAO Accessors (Room generates the bodies of these automatically) ───────

    /** Returns the librarian for spending/income transactions. */
    abstract fun transactionDao(): TransactionDao

    /** Returns the librarian for credit cards, loans, and mortgages. */
    abstract fun debtDao(): DebtDao

    /** Returns the librarian for cached stock/ETF closing prices. */
    abstract fun marketPriceDao(): MarketPriceDao

    /** Returns the librarian for keyword auto-categorization rules. */
    abstract fun categoryRuleDao(): CategoryRuleDao

    /** Returns the librarian for recurring fixed bills. */
    abstract fun billDao(): BillDao

    /** Returns the librarian for stock/ETF holdings and trades. */
    abstract fun portfolioDao(): PortfolioDao

    /** Returns the librarian for itemized store receipt lines. */
    abstract fun receiptDao(): ReceiptDao

    /** Returns the librarian for individual scheduled bill due dates. */
    abstract fun billOccurrenceDao(): BillOccurrenceDao

    /** Returns the librarian for remembered merchant-to-bill pairings. */
    abstract fun merchantBillRuleDao(): MerchantBillRuleDao

    /** Returns the librarian for unmatched banking notifications awaiting review. */
    abstract fun unrecognizedNotificationDao(): UnrecognizedNotificationDao

    /** Returns the librarian for travel weeks, reimbursable expenses, and travel vault cards. */
    abstract fun travelDao(): TravelDao

    /** Returns the librarian for time-clock punches and pay-period wage settings. */
    abstract fun wageDao(): WageDao

    companion object {
        /** File name of the SQLite database stored inside the app's private phone folder. */
        const val DATABASE_NAME = "financehome.db"

        /**
         * v1 -> v2: Adds the `category_rules` table so users can save custom
         * keyword auto-categorization rules without losing existing transactions.
         */
        val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                // Create the new category_rules table only if it doesn't already exist.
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

        /**
         * v2 -> v3: Adds the `bills` table for recurring fixed bills.
         */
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

        /**
         * v3 -> v4: Adds monthly due-date and paid-status columns to existing `debts` rows.
         * `DEFAULT 15` and `DEFAULT 0` safely fill in values for already-saved debts.
         */
        val MIGRATION_3_4 = object : androidx.room.migration.Migration(3, 4) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE debts ADD COLUMN dueDayOfMonth INTEGER NOT NULL DEFAULT 15")
                db.execSQL("ALTER TABLE debts ADD COLUMN isPaidThisMonth INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE debts ADD COLUMN lastPaidTimestampMillis INTEGER")
            }
        }

        /**
         * v4 -> v5: Adds `portfolio_holdings` and `portfolio_trades` tables for investment tracking.
         */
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

        /**
         * v5 -> v6: Adds receipt photo/itemized columns to `transactions` and creates
         * the `receipt_items` table (linked to `transactions` with `ON DELETE CASCADE`
         * and a fast lookup index on `transactionId`).
         */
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

        /**
         * v6 -> v7: Adds `noReceiptNeeded` column to `transactions` so users can dismiss
         * missing-receipt reminders on small purchases.
         */
        val MIGRATION_6_7 = object : androidx.room.migration.Migration(6, 7) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE transactions ADD COLUMN noReceiptNeeded INTEGER NOT NULL DEFAULT 0")
            }
        }

        /**
         * v7 -> v8: Adds `linkedBillId` and `linkedDebtId` columns to `transactions`
         * so purchases can be linked directly to the bill or debt they paid.
         */
        val MIGRATION_7_8 = object : androidx.room.migration.Migration(7, 8) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE transactions ADD COLUMN linkedBillId TEXT")
                db.execSQL("ALTER TABLE transactions ADD COLUMN linkedDebtId TEXT")
            }
        }

        /**
         * v8 -> v9: Adds recurrence (`MONTHLY`, `WEEKLY`, etc.) and exact epoch-day
         * cycle tracking columns to `bills`.
         */
        val MIGRATION_8_9 = object : androidx.room.migration.Migration(8, 9) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE bills ADD COLUMN recurrence TEXT NOT NULL DEFAULT 'MONTHLY'")
                db.execSQL("ALTER TABLE bills ADD COLUMN nextDueDateEpochDay INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE bills ADD COLUMN lastSettledDateEpochDay INTEGER")
            }
        }

        /**
         * v9 -> v10: Creates `bill_occurrences` (per-date bill tracking) and
         * `merchant_bill_rules` (remembered merchant-to-bill matches).
         */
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

        /**
         * v10 -> v11: Adds exact cycle-tracking columns (`nextDueDateEpochDay`,
         * `lastSettledDateEpochDay`) to `debts`, matching how bills track cycles.
         */
        val MIGRATION_10_11 = object : androidx.room.migration.Migration(10, 11) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE debts ADD COLUMN nextDueDateEpochDay INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE debts ADD COLUMN lastSettledDateEpochDay INTEGER")
            }
        }

        /**
         * v11 -> v12: Rebuilds `unrecognized_notifications` cleanly without old
         * leftover indexes to match the updated [UnrecognizedNotification] entity.
         */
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

        /**
         * v12 -> v13: Ensures `unrecognized_notifications` has the exact expected
         * schema/indexes for users upgrading from v12.
         */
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

        /**
         * Direct v11 -> v13 shortcut migration performing the same clean rebuild
         * of `unrecognized_notifications` in a single step.
         */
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

        /**
         * v13 -> v14: Adds the Travel & Per-Diem feature (`travel_weeks`,
         * `refundable_expenses`, `travel_info_records`) and adds `isReimbursable`
         * to `transactions`.
         */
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

        /**
         * v14 -> v15: Connects `transactions` and `refundable_expenses` two ways
         * (`reimbursementStatus`, `linkedTravelExpenseId`, `receiptImageUri`) and
         * backfills existing linked rows so no data or receipt photos are lost.
         */
        val MIGRATION_14_15 = object : androidx.room.migration.Migration(14, 15) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                // 1) Add new tracking & receipt columns.
                db.execSQL("ALTER TABLE transactions ADD COLUMN reimbursementStatus TEXT NOT NULL DEFAULT 'NONE'")
                db.execSQL("ALTER TABLE transactions ADD COLUMN linkedTravelExpenseId TEXT")
                db.execSQL("ALTER TABLE refundable_expenses ADD COLUMN receiptImageUri TEXT")
                // 2) Upgrade older reimbursable transactions from 'NONE' to 'PENDING'.
                db.execSQL("UPDATE transactions SET reimbursementStatus = 'PENDING' WHERE isReimbursable = 1 AND reimbursementStatus = 'NONE'")
                // 3) Copy matching travel expense IDs and statuses onto their linked transactions.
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
                // 4) Copy receipt photo URIs from linked transactions over to refundable expenses if missing.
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

        /**
         * v15 -> v16: Adds the Time Clock & Paycheck Wage tables (`time_punches`,
         * `pay_period_wages`) and links `travel_weeks` to a pay period start date.
         */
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

        /**
         * v16 -> v17: Adds optional `yardNumber` and `tripName` fields across
         * transactions, refundable expenses, and travel vault records.
         */
        val MIGRATION_16_17 = object : androidx.room.migration.Migration(16, 17) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE transactions ADD COLUMN yardNumber TEXT")
                db.execSQL("ALTER TABLE refundable_expenses ADD COLUMN yardNumber TEXT")
                db.execSQL("ALTER TABLE travel_info_records ADD COLUMN tripName TEXT")
                db.execSQL("ALTER TABLE travel_info_records ADD COLUMN yardNumber TEXT")
            }
        }

        /**
         * v17 -> v18: Adds `isCatSupport` to `travel_weeks` and booking
         * confirmation/ticket fields to `refundable_expenses`.
         */
        val MIGRATION_17_18 = object : androidx.room.migration.Migration(17, 18) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE travel_weeks ADD COLUMN isCatSupport INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE refundable_expenses ADD COLUMN confirmationCode TEXT")
                db.execSQL("ALTER TABLE refundable_expenses ADD COLUMN ticketNumber TEXT")
            }
        }

        /**
         * v18 -> v19: Adds holiday and sick hour/pay columns to `time_punches`
         * with safe `0.0` defaults for all existing shift rows.
         */
        val MIGRATION_18_19 = object : androidx.room.migration.Migration(18, 19) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE time_punches ADD COLUMN holidayHours REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE time_punches ADD COLUMN holidayPayAmount REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE time_punches ADD COLUMN sickHours REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE time_punches ADD COLUMN sickPayAmount REAL NOT NULL DEFAULT 0.0")
            }
        }

        /**
         * v19 -> v20: Adds auto-incrementing travel trip day columns (`autoIncrementDays`,
         * `tripStartEpochDay`) to `travel_weeks` while keeping legacy rows unchanged (`0`).
         */
        val MIGRATION_19_20 = object : androidx.room.migration.Migration(19, 20) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE travel_weeks ADD COLUMN autoIncrementDays INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE travel_weeks ADD COLUMN tripStartEpochDay INTEGER")
            }
        }

        // Holds the single shared database instance for the entire running app.
        // @Volatile ensures every background thread immediately sees the latest value.
        @Volatile
        private var INSTANCE: AppDatabase? = null

        /**
         * Returns the single shared [AppDatabase] instance for the app, creating
         * it on first call and attaching all version migrations so existing user
         * data is preserved across app updates.
         */
        fun getDatabase(context: Context): AppDatabase {
            // Fast check: if already created, return it right away; otherwise lock (synchronized)
            // so two threads don't accidentally build two separate databases at the exact same instant.
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    DATABASE_NAME
                )
                    // Register every migration step from v1 up to v19 so user records survive upgrades.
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
                        MIGRATION_18_19,
                        MIGRATION_19_20
                    )
                    // Only wipes data if someone deliberately downgrades to an older app version.
                    .fallbackToDestructiveMigrationOnDowngrade(true)
                    .build()
                INSTANCE = instance
                instance
            }
        }

        /**
         * Test-only helper that closes and clears the cached [INSTANCE] so
         * automated tests can start with a fresh database (e.g., after restoring a backup).
         */
        internal fun resetInstanceForTesting() {
            synchronized(this) {
                // Close safely, ignoring any error if the database was already closed.
                try {
                    INSTANCE?.close()
                } catch (_: Exception) {
                }
                INSTANCE = null
            }
        }
    }
}
