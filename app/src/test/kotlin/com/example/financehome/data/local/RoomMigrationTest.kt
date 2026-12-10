package com.example.financehome.data.local

import androidx.sqlite.db.SupportSQLiteDatabase
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

class RoomMigrationTest {

    private class RecordingDatabase : java.lang.reflect.InvocationHandler {
        val executedSql = mutableListOf<String>()

        override fun invoke(proxy: Any?, method: java.lang.reflect.Method, args: Array<out Any>?): Any? {
            if (method.name == "execSQL" && args != null && args.isNotEmpty()) {
                executedSql.add(args[0] as String)
            }
            return null
        }

        fun createProxy(): SupportSQLiteDatabase {
            return Proxy.newProxyInstance(
                SupportSQLiteDatabase::class.java.classLoader,
                arrayOf(SupportSQLiteDatabase::class.java),
                this
            ) as SupportSQLiteDatabase
        }
    }

    @Test
    fun testMigration11To12CreatesUnrecognizedNotificationsCleanly() {
        val recorder = RecordingDatabase()
        val db = recorder.createProxy()

        AppDatabase.MIGRATION_11_12.migrate(db)

        val statements = recorder.executedSql
        assertTrue("Must drop index isResolved if existed", statements.any { it.contains("DROP INDEX IF EXISTS `index_unrecognized_notifications_isResolved`") })
        assertTrue("Must drop index timestampMillis if existed", statements.any { it.contains("DROP INDEX IF EXISTS `index_unrecognized_notifications_timestampMillis`") })
        assertTrue("Must drop table unrecognized_notifications if existed", statements.any { it.contains("DROP TABLE IF EXISTS `unrecognized_notifications`") })

        val createStatement = statements.find { it.contains("CREATE TABLE IF NOT EXISTS `unrecognized_notifications`") }
        assertTrue("Must create table unrecognized_notifications", createStatement != null)
        assertTrue("id column must be NOT NULL", createStatement!!.contains("`id` TEXT NOT NULL"))
        assertTrue("packageName column must be NOT NULL", createStatement.contains("`packageName` TEXT NOT NULL"))
        assertTrue("title column nullable", createStatement.contains("`title` TEXT,"))
        assertTrue("text column nullable", createStatement.contains("`text` TEXT,"))
        assertTrue("bigText column nullable", createStatement.contains("`bigText` TEXT,"))
        assertTrue("rawText column must be NOT NULL", createStatement.contains("`rawText` TEXT NOT NULL"))
        assertTrue("timestampMillis column must be NOT NULL", createStatement.contains("`timestampMillis` INTEGER NOT NULL"))
        assertTrue("isResolved column must be NOT NULL without default clause", createStatement.contains("`isResolved` INTEGER NOT NULL,"))
        assertTrue("PRIMARY KEY must be id", createStatement.contains("PRIMARY KEY(`id`)"))
        assertTrue("Must NOT have DEFAULT 0 in DDL", !createStatement.contains("DEFAULT 0"))
    }

    @Test
    fun testMigration12To13CreatesUnrecognizedNotificationsCleanly() {
        val recorder = RecordingDatabase()
        val db = recorder.createProxy()

        AppDatabase.MIGRATION_12_13.migrate(db)

        val statements = recorder.executedSql
        assertTrue("Must drop index isResolved if existed", statements.any { it.contains("DROP INDEX IF EXISTS `index_unrecognized_notifications_isResolved`") })
        assertTrue("Must drop index timestampMillis if existed", statements.any { it.contains("DROP INDEX IF EXISTS `index_unrecognized_notifications_timestampMillis`") })
        assertTrue("Must drop table unrecognized_notifications if existed", statements.any { it.contains("DROP TABLE IF EXISTS `unrecognized_notifications`") })

        val createStatement = statements.find { it.contains("CREATE TABLE IF NOT EXISTS `unrecognized_notifications`") }
        assertTrue("Must create table unrecognized_notifications", createStatement != null)
        assertTrue("Must NOT have DEFAULT 0 in DDL", !createStatement!!.contains("DEFAULT 0"))
    }

    @Test
    fun testMigration11To13CreatesUnrecognizedNotificationsCleanly() {
        val recorder = RecordingDatabase()
        val db = recorder.createProxy()

        AppDatabase.MIGRATION_11_13.migrate(db)

        val statements = recorder.executedSql
        assertTrue("Must drop index isResolved if existed", statements.any { it.contains("DROP INDEX IF EXISTS `index_unrecognized_notifications_isResolved`") })
        assertTrue("Must drop index timestampMillis if existed", statements.any { it.contains("DROP INDEX IF EXISTS `index_unrecognized_notifications_timestampMillis`") })
        assertTrue("Must drop table unrecognized_notifications if existed", statements.any { it.contains("DROP TABLE IF EXISTS `unrecognized_notifications`") })

        val createStatement = statements.find { it.contains("CREATE TABLE IF NOT EXISTS `unrecognized_notifications`") }
        assertTrue("Must create table unrecognized_notifications", createStatement != null)
        assertTrue("Must NOT have DEFAULT 0 in DDL", !createStatement!!.contains("DEFAULT 0"))
    }

    @Test
    fun testMigration13To14AddsReimbursableColumnAndTravelTables() {
        val recorder = RecordingDatabase()
        val db = recorder.createProxy()

        AppDatabase.MIGRATION_13_14.migrate(db)

        val statements = recorder.executedSql
        assertTrue(
            "Must alter transactions to add isReimbursable column",
            statements.any { it.contains("ALTER TABLE transactions ADD COLUMN isReimbursable INTEGER NOT NULL DEFAULT 0") }
        )
        assertTrue(
            "Must create travel_weeks table",
            statements.any { it.contains("CREATE TABLE IF NOT EXISTS `travel_weeks`") && it.contains("`bonusOverrideAmount` REAL") }
        )
        assertTrue(
            "Must create refundable_expenses table",
            statements.any { it.contains("CREATE TABLE IF NOT EXISTS `refundable_expenses`") && it.contains("`linkedTransactionId` TEXT") }
        )
        assertTrue(
            "Must create travel_info_records table",
            statements.any { it.contains("CREATE TABLE IF NOT EXISTS `travel_info_records`") && it.contains("`ticketNumber` TEXT NOT NULL") }
        )
    }

    @Test
    fun testMigration14To15AddsReimbursementAndReceiptColumns() {
        val recorder = RecordingDatabase()
        val db = recorder.createProxy()

        AppDatabase.MIGRATION_14_15.migrate(db)

        val statements = recorder.executedSql
        assertTrue(
            "Must add reimbursementStatus column to transactions",
            statements.any { it.contains("ALTER TABLE transactions ADD COLUMN reimbursementStatus TEXT NOT NULL DEFAULT 'NONE'") }
        )
        assertTrue(
            "Must add linkedTravelExpenseId column to transactions",
            statements.any { it.contains("ALTER TABLE transactions ADD COLUMN linkedTravelExpenseId TEXT") }
        )
        assertTrue(
            "Must add receiptImageUri column to refundable_expenses",
            statements.any { it.contains("ALTER TABLE refundable_expenses ADD COLUMN receiptImageUri TEXT") }
        )
        assertTrue(
            "Must backfill existing reimbursable transactions to PENDING",
            statements.any { it.contains("UPDATE transactions SET reimbursementStatus = 'PENDING'") }
        )
    }

    @Test
    fun testMigration15To16CreatesTimePunchesAndWageTables() {
        val recorder = RecordingDatabase()
        val db = recorder.createProxy()

        AppDatabase.MIGRATION_15_16.migrate(db)

        val statements = recorder.executedSql
        assertTrue(
            "Must create time_punches table",
            statements.any { it.contains("CREATE TABLE IF NOT EXISTS `time_punches`") && it.contains("`status` TEXT NOT NULL") }
        )
        assertTrue(
            "Must create pay_period_wages table with holiday pay columns",
            statements.any {
                it.contains("CREATE TABLE IF NOT EXISTS `pay_period_wages`") &&
                    it.contains("`week1HolidayHours` REAL NOT NULL") &&
                    it.contains("`holidayPayRate` REAL")
            }
        )
        assertTrue(
            "Must add payPeriodStartEpochDay column to travel_weeks",
            statements.any { it.contains("ALTER TABLE travel_weeks ADD COLUMN payPeriodStartEpochDay INTEGER") }
        )
    }

    @Test
    fun testMigration16To17AddsYardNumberAndVaultTripName() {
        val recorder = RecordingDatabase()
        val db = recorder.createProxy()

        AppDatabase.MIGRATION_16_17.migrate(db)

        val statements = recorder.executedSql
        assertTrue(
            "Must add yardNumber to transactions",
            statements.any { it.contains("ALTER TABLE transactions ADD COLUMN yardNumber TEXT") }
        )
        assertTrue(
            "Must add yardNumber to refundable_expenses",
            statements.any { it.contains("ALTER TABLE refundable_expenses ADD COLUMN yardNumber TEXT") }
        )
        assertTrue(
            "Must add tripName to travel_info_records",
            statements.any { it.contains("ALTER TABLE travel_info_records ADD COLUMN tripName TEXT") }
        )
        assertTrue(
            "Must add yardNumber to travel_info_records",
            statements.any { it.contains("ALTER TABLE travel_info_records ADD COLUMN yardNumber TEXT") }
        )
    }

    @Test
    fun testMigration17To18AddsCatSupportAndExpenseCodes() {
        val recorder = RecordingDatabase()
        val db = recorder.createProxy()

        AppDatabase.MIGRATION_17_18.migrate(db)

        val statements = recorder.executedSql
        assertTrue(
            "Must add isCatSupport to travel_weeks",
            statements.any { it.contains("ALTER TABLE travel_weeks ADD COLUMN isCatSupport INTEGER NOT NULL DEFAULT 0") }
        )
        assertTrue(
            "Must add confirmationCode to refundable_expenses",
            statements.any { it.contains("ALTER TABLE refundable_expenses ADD COLUMN confirmationCode TEXT") }
        )
        assertTrue(
            "Must add ticketNumber to refundable_expenses",
            statements.any { it.contains("ALTER TABLE refundable_expenses ADD COLUMN ticketNumber TEXT") }
        )
    }

    @Test
    fun testMigration18To19AddsHolidayAndSickPayColumnsToTimePunches() {
        val recorder = RecordingDatabase()
        val db = recorder.createProxy()

        AppDatabase.MIGRATION_18_19.migrate(db)

        val statements = recorder.executedSql
        assertTrue(
            "Must add holidayHours to time_punches",
            statements.any { it.contains("ALTER TABLE time_punches ADD COLUMN holidayHours REAL NOT NULL DEFAULT 0.0") }
        )
        assertTrue(
            "Must add holidayPayAmount to time_punches",
            statements.any { it.contains("ALTER TABLE time_punches ADD COLUMN holidayPayAmount REAL NOT NULL DEFAULT 0.0") }
        )
        assertTrue(
            "Must add sickHours to time_punches",
            statements.any { it.contains("ALTER TABLE time_punches ADD COLUMN sickHours REAL NOT NULL DEFAULT 0.0") }
        )
        assertTrue(
            "Must add sickPayAmount to time_punches",
            statements.any { it.contains("ALTER TABLE time_punches ADD COLUMN sickPayAmount REAL NOT NULL DEFAULT 0.0") }
        )
    }

    @Test
    fun testMigration19To20AddsAutoIncrementColumnsToTravelWeeks() {
        val recorder = RecordingDatabase()
        val db = recorder.createProxy()

        AppDatabase.MIGRATION_19_20.migrate(db)

        val statements = recorder.executedSql
        assertTrue(
            "Must add autoIncrementDays to travel_weeks",
            statements.any { it.contains("ALTER TABLE travel_weeks ADD COLUMN autoIncrementDays INTEGER NOT NULL DEFAULT 0") }
        )
        assertTrue(
            "Must add tripStartEpochDay to travel_weeks",
            statements.any { it.contains("ALTER TABLE travel_weeks ADD COLUMN tripStartEpochDay INTEGER") }
        )
    }
}
