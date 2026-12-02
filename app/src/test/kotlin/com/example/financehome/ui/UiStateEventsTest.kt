package com.example.financehome.ui

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.financehome.data.local.AppDatabase
import com.example.financehome.data.model.DebtType
import com.example.financehome.data.model.TransactionType
import com.example.financehome.data.repository.BillRepository
import com.example.financehome.data.repository.DebtRepository
import com.example.financehome.data.repository.ReceiptRepository
import com.example.financehome.data.repository.SpendingAlertRepository
import com.example.financehome.data.repository.TransactionRepository
import com.example.financehome.data.repository.TravelRepository
import com.example.financehome.data.repository.UnrecognizedNotificationRepository
import com.example.financehome.data.repository.WageRepository
import com.example.financehome.domain.TravelBonusMode
import com.example.financehome.domain.TravelInfoType
import com.example.financehome.service.SpendingAlertManager
import com.example.financehome.ui.debts.DebtsCashFlowUiEvent
import com.example.financehome.ui.debts.DebtsViewModel
import com.example.financehome.ui.transactions.TransactionsUiEvent
import com.example.financehome.ui.transactions.TransactionsViewModel
import com.example.financehome.ui.travel.TravelUiEvent
import com.example.financehome.ui.travel.TravelViewModel
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UiStateEventsTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private val mainDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setup() {
        Dispatchers.setMain(mainDispatcher)
        context = ApplicationProvider.getApplicationContext()
        clearAllTestPrefs()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
        clearAllTestPrefs()
        Dispatchers.resetMain()
    }

    private fun clearAllTestPrefs() {
        listOf(
            "finance_travel_prefs",
            "finance_paycheck_prefs",
            "finance_wage_prefs",
            "finance_spending_alert_prefs"
        ).forEach { name ->
            context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    @Test
    fun travelViewModel_singleUiState_updatesAcrossEvents() = runBlocking {
        val travelRepo = TravelRepository(db.travelDao(), db.transactionDao(), context)
        val vm = TravelViewModel(travelRepo)
        val collector = launch(mainDispatcher) { vm.uiState.collect {} }

        try {
            vm.onEvent(
                TravelUiEvent.UpdateDefaultConfig(
                    dailyPerDiemRate = 75.0,
                    weeklyBonusRate = 250.0,
                    bonusMode = TravelBonusMode.WEEKLY_PRORATED,
                    targetDaysForFullBonus = 5,
                    includeActiveInPaycheck = true
                )
            )

            vm.onEvent(
                TravelUiEvent.SaveTravelWeek(
                    weekStartDate = LocalDate.of(2026, 12, 7),
                    daysOut = 4,
                    perDiemDailyRate = 75.0,
                    weeklyBonusRate = 250.0,
                    bonusMode = TravelBonusMode.WEEKLY_PRORATED,
                    targetDaysForFullBonus = 5,
                    isIncludedInPaycheck = true
                )
            )

            vm.onEvent(
                TravelUiEvent.SaveTravelInfoRecord(
                    recordType = TravelInfoType.FLIGHT,
                    title = "Flight to Chicago",
                    providerName = "Delta Air Lines",
                    confirmationCode = "DL9988",
                    ticketNumber = "00699887766",
                    travelDateText = "Dec 7",
                    secondaryDetails = "Seat 14A",
                    isPinned = true
                )
            )

            val populated = withTimeout(5000) {
                vm.uiState.first {
                    it.travelPayConfig.dailyPerDiemRate == 75.0 &&
                        it.weekBreakdowns.size == 1 &&
                        it.filteredInfoRecords.size == 1
                }
            }
            assertEquals(4, populated.weekBreakdowns.first().week.daysOut)
            assertEquals(300.0, populated.weekBreakdowns.first().perDiemTotal, 0.01)
            assertEquals(200.0, populated.weekBreakdowns.first().weeklyBonusTotal, 0.01)

            vm.onEvent(TravelUiEvent.UpdateInfoSearchQuery("no-match-query"))
            val filteredOut = withTimeout(5000) {
                vm.uiState.first { it.infoSearchQuery == "no-match-query" && it.filteredInfoRecords.isEmpty() }
            }
            assertTrue(filteredOut.filteredInfoRecords.isEmpty())

            vm.onEvent(TravelUiEvent.DeleteTravelWeek(populated.weekBreakdowns.first().week))
            val afterDelete = withTimeout(5000) {
                vm.uiState.first { it.weekBreakdowns.isEmpty() }
            }
            assertEquals(0.0, afterDelete.summary.activeExtraIncomeTotal, 0.01)
        } finally {
            collector.cancel()
        }
    }

    @Test
    fun transactionsViewModel_singleUiState_handlesAddFilterToggleAndDelete() = runBlocking {
        val txRepo = TransactionRepository(db.transactionDao(), db.categoryRuleDao())
        val receiptRepo = ReceiptRepository(context, db.receiptDao(), db.transactionDao())
        val billRepo = BillRepository(
            db.billDao(),
            db.billOccurrenceDao(),
            db.merchantBillRuleDao(),
            db.transactionDao(),
            context
        )
        val debtRepo = DebtRepository(db.debtDao())
        val travelRepo = TravelRepository(db.travelDao(), db.transactionDao(), context)
        val vm = TransactionsViewModel(txRepo, receiptRepo, billRepo, debtRepo, travelRepo)
        val collector = launch(mainDispatcher) { vm.uiState.collect {} }

        try {
            vm.onEvent(
                TransactionsUiEvent.AddManualTransaction(
                    amount = 42.50,
                    merchant = "Trader Joe's",
                    category = "Groceries",
                    type = TransactionType.DEBIT,
                    notes = "Weekly snacks",
                    isDiscretionary = true
                )
            )

            val added = withTimeout(5000) {
                vm.uiState.first { it.transactions.size == 1 && it.filteredTransactions.size == 1 }
            }
            val tx = added.transactions.first()
            assertEquals(42.50, added.qualifiedSpendingTotal, 0.01)

            vm.onEvent(TransactionsUiEvent.SelectCategory("Entertainment"))
            val wrongCat = withTimeout(5000) {
                vm.uiState.first { it.selectedCategory == "Entertainment" && it.filteredTransactions.isEmpty() }
            }
            assertTrue(wrongCat.filteredTransactions.isEmpty())

            vm.onEvent(TransactionsUiEvent.SelectCategory(null))
            vm.onEvent(TransactionsUiEvent.ToggleReimbursable(tx, true))
            val reimb = withTimeout(5000) {
                vm.uiState.first {
                    it.filteredTransactions.firstOrNull()?.isReimbursable == true
                }
            }
            assertFalse(reimb.filteredTransactions.first().isDiscretionary)

            vm.onEvent(TransactionsUiEvent.DeleteTransaction(reimb.transactions.first()))
            val emptied = withTimeout(5000) {
                vm.uiState.first { it.transactions.isEmpty() }
            }
            assertTrue(emptied.filteredTransactions.isEmpty())
        } finally {
            collector.cancel()
        }
    }

    @Test
    fun debtsViewModel_singleUiState_synchronizesDebtsBillsHoursAndOptimizer() = runBlocking {
        val debtRepo = DebtRepository(db.debtDao())
        val billRepo = BillRepository(
            db.billDao(),
            db.billOccurrenceDao(),
            db.merchantBillRuleDao(),
            db.transactionDao(),
            context
        )
        val wageRepo = WageRepository(context)
        val txRepo = TransactionRepository(db.transactionDao(), db.categoryRuleDao())
        val alertRepo = SpendingAlertRepository(context)
        val alertManager = SpendingAlertManager(
            context,
            alertRepo,
            billRepo,
            db.billDao(),
            db.debtDao(),
            db.transactionDao(),
            wageRepo
        )
        val unrecRepo = UnrecognizedNotificationRepository(db.unrecognizedNotificationDao())
        val travelRepo = TravelRepository(db.travelDao(), db.transactionDao(), context)
        val vm = DebtsViewModel(
            debtRepo = debtRepo,
            billRepo = billRepo,
            wageRepo = wageRepo,
            transactionRepo = txRepo,
            spendingAlertRepo = alertRepo,
            spendingAlertManager = alertManager,
            unrecognizedNotificationRepo = unrecRepo,
            travelRepo = travelRepo
        )
        val collector = launch(mainDispatcher) { vm.uiState.collect {} }

        try {
            vm.onEvent(
                DebtsCashFlowUiEvent.AddDebt(
                    name = "Auto Loan",
                    balance = 4500.0,
                    aprPercent = 6.5,
                    minimumPayment = 250.0,
                    type = DebtType.LOAN,
                    dueDayOfMonth = 12
                )
            )
            vm.onEvent(DebtsCashFlowUiEvent.SetExtraMonthlyPayoffBudget(200.0))
            vm.onEvent(DebtsCashFlowUiEvent.SetHours(week1 = 44.0, week2 = 40.0))
            vm.onEvent(
                DebtsCashFlowUiEvent.AddBill(
                    name = "Internet",
                    amount = 80.0,
                    dueDayOfMonth = 15,
                    category = "Bills & Utilities"
                )
            )

            val updated = withTimeout(5000) {
                vm.uiState.first {
                    it.debts.size == 1 &&
                        it.bills.size == 1 &&
                        it.extraMonthlyPayoffBudget == 200.0 &&
                        it.wageConfig.week1Hours == 44.0
                }
            }
            assertEquals(4500.0, updated.totalDebt, 0.01)
            assertEquals(80.0, updated.totalMonthlyBills, 0.01)
            assertEquals(250.0, updated.totalMonthlyDebtMinimums, 0.01)
            assertEquals(330.0, updated.totalMonthlyFixedNut, 0.01)

            vm.onEvent(DebtsCashFlowUiEvent.DeleteDebt(updated.debts.first()))
            val deleted = withTimeout(5000) {
                vm.uiState.first { it.debts.isEmpty() }
            }
            assertEquals(0.0, deleted.totalDebt, 0.01)
        } finally {
            collector.cancel()
        }
    }
}
