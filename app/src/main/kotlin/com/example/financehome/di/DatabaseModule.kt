/**
 * PLAIN-ENGLISH OVERVIEW OF THIS FILE:
 * (a) What this file is:
 *     This is the "database supply closet" for Dagger/Hilt (Dependency Injection). Instead of
 *     every screen opening its own separate connection to the phone's database—which would waste
 *     memory and risk data conflicts—this file teaches Hilt how to build ONE shared AppDatabase
 *     and hand out its individual table-readers (DAOs) wherever they are requested.
 * (b) How it connects to the rest of the app:
 *     - Installed into "SingletonComponent", meaning the database lives for the entire time the
 *       app is running and is shared everywhere (ViewModels, Repositories, Workers, Services).
 *     - Calls AppDatabase.getDatabase(context) and exposes every DAO (TransactionDao, DebtDao,
 *       BillDao, TravelDao, etc.).
 * (c) What is safe for a beginner to edit vs. leave alone:
 *     - Leave this file alone unless you create a brand-new database table + DAO in AppDatabase.kt
 *       and need Hilt to hand it out to a repository.
 */
package com.example.financehome.di

import android.content.Context
import androidx.room.Room
import com.example.financehome.data.local.AppDatabase
import com.example.financehome.data.local.BillDao
import com.example.financehome.data.local.CategoryRuleDao
import com.example.financehome.data.local.DebtDao
import com.example.financehome.data.local.MarketPriceDao
import com.example.financehome.data.local.TransactionDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Hilt module that tells Dagger/Hilt how to create and share the single Room database and all
 * of its Data Access Objects (DAOs).
 *
 * "@InstallIn(SingletonComponent::class)" means anything marked "@Singleton" here is created
 * once per app launch and reused everywhere.
 */
@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    /**
     * Provides the single shared [AppDatabase] instance for the entire app.
     *
     * Marked "@Singleton" so every screen, background worker, and notification service reads and
     * writes to the exact same SQLite database file on disk instead of opening duplicates.
     *
     * @param context Application-wide Android context injected automatically by Hilt.
     */
    @Provides
    @Singleton
    fun provideAppDatabase(
        @ApplicationContext context: Context
    ): AppDatabase = AppDatabase.getDatabase(context)

    /** Provides the DAO for reading and saving bank/card transactions. */
    @Provides
    fun provideTransactionDao(db: AppDatabase): TransactionDao = db.transactionDao()

    /** Provides the DAO for reading and updating debts, loans, and balances. */
    @Provides
    fun provideDebtDao(db: AppDatabase): DebtDao = db.debtDao()

    /** Provides the DAO for cached stock/ETF market prices (like SPY). */
    @Provides
    fun provideMarketPriceDao(db: AppDatabase): MarketPriceDao = db.marketPriceDao()

    /** Provides the DAO for automatic merchant-to-category rules. */
    @Provides
    fun provideCategoryRuleDao(db: AppDatabase): CategoryRuleDao = db.categoryRuleDao()

    /** Provides the DAO for recurring monthly/weekly bills. */
    @Provides
    fun provideBillDao(db: AppDatabase): BillDao = db.billDao()

    /** Provides the DAO for investment portfolio holdings and snapshots. */
    @Provides
    fun providePortfolioDao(db: AppDatabase): com.example.financehome.data.local.PortfolioDao = db.portfolioDao()

    /** Provides the DAO for captured receipt photos and line items. */
    @Provides
    fun provideReceiptDao(db: AppDatabase): com.example.financehome.data.local.ReceiptDao = db.receiptDao()

    /** Provides the DAO for individual due-date occurrences generated from recurring bills. */
    @Provides
    fun provideBillOccurrenceDao(db: AppDatabase): com.example.financehome.data.local.BillOccurrenceDao = db.billOccurrenceDao()

    /** Provides the DAO for rules that auto-link merchants to recurring bills. */
    @Provides
    fun provideMerchantBillRuleDao(db: AppDatabase): com.example.financehome.data.local.MerchantBillRuleDao = db.merchantBillRuleDao()

    /** Provides the DAO for bank notifications that could not be parsed automatically yet. */
    @Provides
    fun provideUnrecognizedNotificationDao(db: AppDatabase): com.example.financehome.data.local.UnrecognizedNotificationDao = db.unrecognizedNotificationDao()

    /** Provides the DAO for work travel expenses and reimbursement records. */
    @Provides
    fun provideTravelDao(db: AppDatabase): com.example.financehome.data.local.TravelDao = db.travelDao()

    /** Provides the DAO for paycheck and wage records. */
    @Provides
    fun provideWageDao(db: AppDatabase): com.example.financehome.data.local.WageDao = db.wageDao()
}
