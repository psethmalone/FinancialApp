package com.example.financehome.ui

import android.app.Notification
import android.content.Context
import android.os.Bundle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.financehome.data.local.AppDatabase
import com.example.financehome.data.model.BillRecurrence
import com.example.financehome.data.model.DebtType
import com.example.financehome.data.model.ShiftStatus
import com.example.financehome.data.model.TimePunchEntity
import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TransactionSource
import com.example.financehome.data.model.TransactionType
import com.example.financehome.data.remote.YahooChart
import com.example.financehome.data.remote.YahooFinanceApi
import com.example.financehome.data.remote.YahooFinanceResponse
import com.example.financehome.data.repository.AppUpdateRepository
import com.example.financehome.data.repository.BillRepository
import com.example.financehome.data.repository.CustomCategoryRepository
import com.example.financehome.data.repository.DebtRepository
import com.example.financehome.data.repository.HomeModulesRepository
import com.example.financehome.data.repository.MarketDataRepository
import com.example.financehome.data.repository.PortfolioRepository
import com.example.financehome.data.repository.ReceiptRepository
import com.example.financehome.data.repository.SpendingAlertRepository
import com.example.financehome.data.repository.TransactionRepository
import com.example.financehome.data.repository.TravelRepository
import com.example.financehome.data.repository.UnrecognizedNotificationRepository
import com.example.financehome.data.repository.PaydayDepositSyncHelper
import com.example.financehome.data.repository.WageRepository
import com.example.financehome.ui.dashboard.DashboardUiEvent
import com.example.financehome.ui.dashboard.DashboardViewModel
import okhttp3.OkHttpClient
import com.example.financehome.domain.AnalyticsEngine
import com.example.financehome.domain.AnalyticsPeriod
import com.example.financehome.domain.PayFrequency
import com.example.financehome.domain.PaycheckConfig
import com.example.financehome.domain.PayoffStrategy
import com.example.financehome.domain.RefundableStatus
import com.example.financehome.domain.TravelBonusMode
import com.example.financehome.domain.TravelInfoType
import com.example.financehome.service.FinanceNotificationListenerService
import com.example.financehome.service.SpendingAlertManager
import com.example.financehome.ui.categorize.SwipeCategorizeViewModel
import com.example.financehome.ui.csvimport.CsvImportViewModel
import com.example.financehome.ui.csvimport.CsvParsedRow
import com.example.financehome.ui.debts.DebtsCashFlowUiEvent
import com.example.financehome.ui.debts.DebtsViewModel
import com.example.financehome.ui.transactions.TransactionsUiEvent
import com.example.financehome.ui.transactions.TransactionsViewModel
import com.example.financehome.ui.travel.TravelUiEvent
import com.example.financehome.ui.travel.TravelViewModel
import com.example.financehome.util.CrashHandler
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
@Config(sdk = [34], qualifiers = "w411dp-h915dp")
class UiStateEventsTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private val mainDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setup() {
        Dispatchers.setMain(mainDispatcher)
        context = ApplicationProvider.getApplicationContext()
        CrashHandler.clearLastCrash(context)
        clearAllTestPrefs()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
        clearAllTestPrefs()
        CrashHandler.clearLastCrash(context)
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

    private fun <T : ViewModel> ViewModelStore.obtain(modelClass: Class<T>, create: () -> T): T {
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <VM : ViewModel> create(cls: Class<VM>): VM = create() as VM
        }
        return ViewModelProvider(this, factory)[modelClass]
    }

    @Test
    fun travelViewModel_singleUiState_updatesAcrossEvents() = runBlocking {
        val travelRepo = TravelRepository(db.travelDao(), db.transactionDao(), context)
        val receiptRepo = ReceiptRepository(context, db.receiptDao(), db.transactionDao())
        val store = ViewModelStore()
        val vm = store.obtain(TravelViewModel::class.java) { TravelViewModel(travelRepo, receiptRepo) }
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
                    isPinned = true,
                    tripName = "Chicago Client",
                    yardNumber = "412"
                )
            )

            val populated = withTimeout(15000) {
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
            val filteredOut = withTimeout(15000) {
                vm.uiState.first { it.infoSearchQuery == "no-match-query" && it.filteredInfoRecords.isEmpty() }
            }
            assertTrue(filteredOut.filteredInfoRecords.isEmpty())
            vm.onEvent(TravelUiEvent.UpdateInfoSearchQuery(""))

            vm.onEvent(TravelUiEvent.DeleteTravelWeek(populated.weekBreakdowns.first().week))
            val afterDelete = withTimeout(15000) {
                vm.uiState.first { it.weekBreakdowns.isEmpty() }
            }
            assertEquals(0.0, afterDelete.summary.activeExtraIncomeTotal, 0.01)

            // Verify per-week Business vs CAT toggle only mutates the targeted week
            vm.onEvent(
                TravelUiEvent.UpdateDefaultConfig(
                    dailyPerDiemRate = 45.0,
                    weeklyBonusRate = 100.0,
                    bonusMode = TravelBonusMode.WEEKLY_PRORATED,
                    targetDaysForFullBonus = 7,
                    includeActiveInPaycheck = true,
                    catSupportWeeklyBonus = 250.0
                )
            )
            vm.onEvent(
                TravelUiEvent.SaveTravelWeek(
                    weekStartDate = LocalDate.of(2026, 12, 6),
                    daysOut = 2,
                    perDiemDailyRate = 45.0,
                    weeklyBonusRate = 100.0,
                    bonusMode = TravelBonusMode.WEEKLY_PRORATED,
                    targetDaysForFullBonus = 7,
                    isCatSupport = false
                )
            )
            vm.onEvent(
                TravelUiEvent.SaveTravelWeek(
                    weekStartDate = LocalDate.of(2026, 11, 29),
                    daysOut = 3,
                    perDiemDailyRate = 45.0,
                    weeklyBonusRate = 100.0,
                    bonusMode = TravelBonusMode.WEEKLY_PRORATED,
                    targetDaysForFullBonus = 7,
                    isCatSupport = false
                )
            )
            val twoWeeksState = withTimeout(15000) {
                vm.uiState.first { it.weekBreakdowns.size == 2 }
            }
            val dec6Week = twoWeeksState.weekBreakdowns.first { it.week.weekStartEpochDay == LocalDate.of(2026, 12, 6).toEpochDay() }.week
            vm.onEvent(TravelUiEvent.ToggleWeekCatSupport(dec6Week))
            val toggledState = withTimeout(15000) {
                vm.uiState.first { state ->
                    state.weekBreakdowns.firstOrNull { it.week.id == dec6Week.id }?.week?.isCatSupport == true
                }
            }
            val updatedDec6 = toggledState.weekBreakdowns.first { it.week.id == dec6Week.id }
            val untouchedNov29 = toggledState.weekBreakdowns.first { it.week.id != dec6Week.id }
            assertEquals(250.0, updatedDec6.week.weeklyBonusRate, 0.01)
            assertEquals(false, untouchedNov29.week.isCatSupport)
            assertEquals(100.0, untouchedNov29.week.weeklyBonusRate, 0.01)

            // Verify reimbursement workflow, receipt linking, and bidirectional transaction sync
            vm.onEvent(
                TravelUiEvent.AddRefundableExpense(
                    merchant = "United Airlines",
                    amount = 420.0,
                    category = "Airfare",
                    tripName = "Chicago Client",
                    notes = "Confirmation UA123",
                    alsoLogBankTransaction = true,
                    receiptImageUri = "file:///ua_receipt.jpg",
                    yardNumber = "412",
                    confirmationCode = "UA123Z",
                    ticketNumber = "016998877"
                )
            )
            val withExpense = withTimeout(15000) {
                vm.uiState.first {
                    it.refundableExpenses.size == 1 &&
                        it.linkedTransactionsByExpenseId.size == 1 &&
                        it.filteredInfoRecords.isNotEmpty()
                }
            }
            val createdExpense = withExpense.refundableExpenses.first()
            val linkedTx = withExpense.linkedTransactionsByExpenseId[createdExpense.id]!!
            assertEquals("PENDING", linkedTx.reimbursementStatus)
            assertEquals(createdExpense.id, linkedTx.linkedTravelExpenseId)
            assertEquals("412", createdExpense.yardNumber)
            assertEquals("UA123Z", createdExpense.confirmationCode)
            assertEquals("016998877", createdExpense.ticketNumber)
            assertEquals("412", linkedTx.yardNumber)
            val vaultRecordId = withExpense.filteredInfoRecords.first().id
            assertEquals(1, withExpense.vaultExpensesByRecordId[vaultRecordId]?.size)

            vm.onEvent(TravelUiEvent.UpdateRefundableStatus(createdExpense, "SUBMITTED"))
            val afterSubmit = withTimeout(15000) {
                vm.uiState.first {
                    it.refundableExpenses.firstOrNull()?.status == "SUBMITTED" &&
                        it.linkedTransactionsByExpenseId[createdExpense.id]?.reimbursementStatus == "SUBMITTED"
                }
            }
            assertEquals("SUBMITTED", afterSubmit.linkedTransactionsByExpenseId[createdExpense.id]?.reimbursementStatus)
        } finally {
            collector.cancel()
            store.clear()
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
        val customCategoryRepo = CustomCategoryRepository(context)
        val store = ViewModelStore()
        val vm = store.obtain(TransactionsViewModel::class.java) {
            TransactionsViewModel(txRepo, receiptRepo, billRepo, debtRepo, travelRepo, customCategoryRepo)
        }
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

            val added = withTimeout(15000) {
                vm.uiState.first { it.transactions.size == 1 && it.filteredTransactions.size == 1 }
            }
            val tx = added.transactions.first()
            assertEquals(42.50, added.qualifiedSpendingTotal, 0.01)

            vm.onEvent(TransactionsUiEvent.SelectCategory("Entertainment"))
            val wrongCat = withTimeout(15000) {
                vm.uiState.first { it.selectedCategory == "Entertainment" && it.filteredTransactions.isEmpty() }
            }
            assertTrue(wrongCat.filteredTransactions.isEmpty())

            vm.onEvent(TransactionsUiEvent.SelectCategory(null))
            vm.onEvent(TransactionsUiEvent.ToggleReimbursable(tx, true))
            val reimb = withTimeout(15000) {
                vm.uiState.first {
                    it.filteredTransactions.firstOrNull()?.isReimbursable == true
                }
            }
            assertFalse(reimb.filteredTransactions.first().isDiscretionary)

            vm.onEvent(TransactionsUiEvent.DeleteTransaction(reimb.transactions.first()))
            val emptied = withTimeout(15000) {
                vm.uiState.first { it.transactions.isEmpty() }
            }
            assertTrue(emptied.filteredTransactions.isEmpty())
        } finally {
            collector.cancel()
            store.clear()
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
        val wageRepo = WageRepository(context, db.wageDao())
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
        val store = ViewModelStore()
        val vm = store.obtain(DebtsViewModel::class.java) {
            DebtsViewModel(
                debtRepo = debtRepo,
                billRepo = billRepo,
                wageRepo = wageRepo,
                transactionRepo = txRepo,
                spendingAlertRepo = alertRepo,
                spendingAlertManager = alertManager,
                unrecognizedNotificationRepo = unrecRepo,
                travelRepo = travelRepo
            )
        }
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
            vm.onEvent(DebtsCashFlowUiEvent.SetWeekHolidayInputs(weekNumber = 1, holidayHours = 8.0, holidayBonusAmount = 50.0))
            vm.onEvent(DebtsCashFlowUiEvent.SetWeekPtoInputs(weekNumber = 2, holidayHours = 0.0, sickHours = 8.0))
            vm.onEvent(DebtsCashFlowUiEvent.AdvanceShiftPunch)
            vm.onEvent(
                DebtsCashFlowUiEvent.AddBill(
                    name = "Internet",
                    amount = 80.0,
                    dueDayOfMonth = 15,
                    category = "Bills & Utilities"
                )
            )

            val updated = withTimeout(15000) {
                vm.uiState.first {
                    it.debts.size == 1 &&
                        it.bills.size == 1 &&
                        it.extraMonthlyPayoffBudget == 200.0 &&
                        it.wageConfig.week1Hours == 44.0 &&
                        it.wageConfig.week1HolidayHours == 8.0 &&
                        it.wageConfig.week2SickHours == 8.0 &&
                        it.activeShift != null
                }
            }
            assertEquals(4500.0, updated.totalDebt, 0.01)
            assertEquals(80.0, updated.totalMonthlyBills, 0.01)
            assertEquals(250.0, updated.totalMonthlyDebtMinimums, 0.01)
            assertEquals(330.0, updated.totalMonthlyFixedNut, 0.01)
            assertEquals(350.0, updated.wageEstimate.holidayPay, 0.01)
            assertEquals(8.0, updated.wageEstimate.sickHours, 0.01)
            assertEquals(200.0, updated.wageEstimate.sickPay, 0.01)
            assertEquals(350.0, updated.paycheckBreakdown.holidayPayTotal, 0.01)

            vm.onEvent(DebtsCashFlowUiEvent.ResetActiveShift)
            vm.onEvent(DebtsCashFlowUiEvent.DeleteDebt(updated.debts.first()))
            val deleted = withTimeout(15000) {
                vm.uiState.first { it.debts.isEmpty() && it.activeShift == null }
            }
            assertEquals(0.0, deleted.totalDebt, 0.01)

            // Verify EditBill, variable PayBill amount + payment history, bi-weekly recurrence, and PayoffStrategy persistence
            val internetBill = updated.bills.first()
            vm.onEvent(
                DebtsCashFlowUiEvent.EditBill(
                    id = internetBill.id,
                    name = "Fiber Internet",
                    amount = 90.0,
                    dueDayOfMonth = 18,
                    category = "Phone/Internet",
                    isAutoPay = true,
                    notes = "Acct 4021",
                    recurrence = BillRecurrence.BI_WEEKLY,
                    nextDueDateEpochDay = LocalDate.of(2026, 12, 18).toEpochDay()
                )
            )
            val editedBillState = withTimeout(15000) {
                vm.uiState.first { state ->
                    state.bills.firstOrNull()?.let { b ->
                        b.name == "Fiber Internet" && b.recurrence == BillRecurrence.BI_WEEKLY && b.isAutoPay
                    } == true
                }
            }
            assertEquals("Acct 4021", editedBillState.bills.first().notes)
            // Bi-weekly $90 -> $90 * 26 / 12 = $195.00/mo
            assertEquals(195.0, editedBillState.totalMonthlyBills, 0.01)

            vm.onEvent(
                DebtsCashFlowUiEvent.PayBill(
                    bill = editedBillState.bills.first(),
                    targetDate = LocalDate.of(2026, 12, 18),
                    paymentAmount = 104.25,
                    updateRecurringAmount = false
                )
            )
            val afterPayBill = withTimeout(15000) {
                vm.uiState.first { state ->
                    state.billPaymentHistory[internetBill.id]?.isNotEmpty() == true
                }
            }
            assertEquals(104.25, afterPayBill.billPaymentHistory[internetBill.id]!!.first().amount, 0.01)
            assertEquals(90.0, afterPayBill.bills.first().amount, 0.01)

            vm.onEvent(DebtsCashFlowUiEvent.AddDebt("Small Card", 600.0, 8.0, 35.0, DebtType.CREDIT_CARD, 10))
            vm.onEvent(DebtsCashFlowUiEvent.AddDebt("High APR Card", 3000.0, 24.0, 90.0, DebtType.CREDIT_CARD, 20))
            vm.onEvent(DebtsCashFlowUiEvent.SetPayoffStrategy(PayoffStrategy.SNOWBALL))
            val snowballState = withTimeout(15000) {
                vm.uiState.first { state ->
                    state.selectedPayoffStrategy == PayoffStrategy.SNOWBALL && state.debtStatuses.size == 2
                }
            }
            val topTarget = snowballState.debtStatuses.first { it.isPriorityTarget }
            assertEquals("Small Card", topTarget.debt.name)
        } finally {
            collector.cancel()
            store.clear()
        }
    }

    @Test
    fun debtsViewModel_clockPunchesDriveClockedWeekHoursAndOvertime() = runBlocking {
        val debtRepo = DebtRepository(db.debtDao())
        val billRepo = BillRepository(
            db.billDao(),
            db.billOccurrenceDao(),
            db.merchantBillRuleDao(),
            db.transactionDao(),
            context
        )
        val today = LocalDate.now()
        // Anchor work period right on today so `today` falls inside Week 1 reliably regardless of test date.
        val pConfig = PaycheckConfig(
            frequency = PayFrequency.BI_WEEKLY,
            anchorPayDateEpochDay = today.plusDays(18).toEpochDay(),
            anchorWorkPeriodStartEpochDay = today.toEpochDay()
        )
        billRepo.updatePaycheckConfig(pConfig)
        val wageRepo = WageRepository(context, db.wageDao())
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
        val store = ViewModelStore()
        val vm = store.obtain(DebtsViewModel::class.java) {
            DebtsViewModel(
                debtRepo = debtRepo,
                billRepo = billRepo,
                wageRepo = wageRepo,
                transactionRepo = txRepo,
                spendingAlertRepo = alertRepo,
                spendingAlertManager = alertManager,
                unrecognizedNotificationRepo = unrecRepo,
                travelRepo = travelRepo
            )
        }
        val collector = launch(mainDispatcher) { vm.uiState.collect {} }

        try {
            // Even before any clock punch, clocked Week 1 & Week 2 hours start at 0.0 (not 40.0 defaults).
            val initial = withTimeout(15000) { vm.uiState.first { it.paycheckConfig.anchorWorkPeriodStartEpochDay == today.toEpochDay() } }
            assertEquals(0.0, initial.week1ClockedHours, 0.01)
            assertEquals(0.0, initial.week2ClockedHours, 0.01)

            // Save 45 hours in Week 1 across 5 days (4x10h + 1x5h) -> 40h regular + 5h overtime; Week 2 remains 0.0.
            for (offset in 0L until 4L) {
                val d = today.plusDays(offset)
                val dIn = d.atTime(8, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
                val dOut = d.atTime(18, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
                vm.onEvent(
                    DebtsCashFlowUiEvent.SaveManualShiftPunch(
                        TimePunchEntity(
                            shiftDate = d.toString(),
                            shiftDateEpochDay = d.toEpochDay(),
                            clockInTime = dIn,
                            clockOutTime = dOut,
                            status = ShiftStatus.CLOCKED_OUT.name,
                            netWorkedMillis = 10L * 3_600_000L
                        )
                    )
                )
            }
            val fifthDay = today.plusDays(4L)
            val fifthInMs = fifthDay.atTime(8, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
            val fifthOutMs = fifthDay.atTime(13, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
            vm.onEvent(
                DebtsCashFlowUiEvent.SaveManualShiftPunch(
                    TimePunchEntity(
                        shiftDate = fifthDay.toString(),
                        shiftDateEpochDay = fifthDay.toEpochDay(),
                        clockInTime = fifthInMs,
                        clockOutTime = fifthOutMs,
                        status = ShiftStatus.CLOCKED_OUT.name,
                        netWorkedMillis = 5L * 3_600_000L
                    )
                )
            )

            val afterOt = withTimeout(15000) {
                vm.uiState.first { it.week1ClockedHours >= 44.99 }
            }
            assertEquals(45.0, afterOt.week1ClockedHours, 0.01)
            assertEquals(0.0, afterOt.week2ClockedHours, 0.01)
            assertEquals(5.0, afterOt.wageEstimate.overtimeHours, 0.01)
        } finally {
            collector.cancel()
            store.clear()
        }
    }

    @Test
    fun transactionsAndTravel_snapTravelReceiptWithTripAndBatchReconcile_updatesLinkedState() = runBlocking {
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
        val customCategoryRepo = CustomCategoryRepository(context)
        val store = ViewModelStore()
        val txVm = store.obtain(TransactionsViewModel::class.java) {
            TransactionsViewModel(txRepo, receiptRepo, billRepo, debtRepo, travelRepo, customCategoryRepo)
        }
        val travelVm = store.obtain(TravelViewModel::class.java) {
            TravelViewModel(travelRepo, receiptRepo)
        }
        val txCollector = launch(mainDispatcher) { txVm.uiState.collect {} }
        val travelCollector = launch(mainDispatcher) { travelVm.uiState.collect {} }

        try {
            txVm.onEvent(
                TransactionsUiEvent.AddTransactionWithReceipt(
                    amount = 180.0,
                    merchant = "Marriott",
                    category = "Travel",
                    type = TransactionType.DEBIT,
                    notes = "Night 1",
                    isDiscretionary = true,
                    receiptImageUri = null,
                    receiptItems = emptyList(),
                    noReceiptNeeded = false,
                    isReimbursable = true,
                    tripName = "Chicago Conf"
                )
            )
            withTimeout(20000) {
                travelVm.uiState.first { state ->
                    state.refundableExpenses.size == 1 &&
                        state.linkedTransactionsByExpenseId.size == 1
                }
            }
            txVm.onEvent(
                TransactionsUiEvent.AddTransactionWithReceipt(
                    amount = 45.0,
                    merchant = "Uber",
                    category = "Travel",
                    type = TransactionType.DEBIT,
                    notes = "Airport ride",
                    isDiscretionary = true,
                    receiptImageUri = null,
                    receiptItems = emptyList(),
                    noReceiptNeeded = false,
                    isReimbursable = true,
                    tripName = "Chicago Conf"
                )
            )
            withTimeout(20000) {
                travelVm.uiState.first { state ->
                    state.refundableExpenses.size == 2 &&
                        state.linkedTransactionsByExpenseId.size == 2
                }
            }
            txVm.onEvent(
                TransactionsUiEvent.AddTransactionWithReceipt(
                    amount = 90.0,
                    merchant = "Hertz",
                    category = "Travel",
                    type = TransactionType.DEBIT,
                    notes = "Rental",
                    isDiscretionary = false,
                    receiptImageUri = null,
                    receiptItems = emptyList(),
                    noReceiptNeeded = false,
                    isReimbursable = true,
                    tripName = "Dallas Audit"
                )
            )

            val created = withTimeout(20000) {
                travelVm.uiState.first { state ->
                    state.refundableExpenses.size == 3 &&
                        state.linkedTransactionsByExpenseId.size == 3
                }
            }
            val chicagoExpenses = created.refundableExpenses.filter { it.tripName == "Chicago Conf" }
            assertEquals(2, chicagoExpenses.size)
            assertTrue(created.linkedTransactionsByExpenseId.values.all { !it.isDiscretionary && it.isReimbursable })

            travelVm.onEvent(
                TravelUiEvent.BatchUpdateTripStatus(
                    tripName = "Chicago Conf",
                    newStatus = RefundableStatus.SUBMITTED
                )
            )
            val afterSubmit = withTimeout(20000) {
                travelVm.uiState.first { state ->
                    state.refundableExpenses.count {
                        it.tripName == "Chicago Conf" && it.status == RefundableStatus.SUBMITTED
                    } == 2
                }
            }
            assertEquals(
                RefundableStatus.PENDING,
                afterSubmit.refundableExpenses.first { it.tripName == "Dallas Audit" }.status
            )

            travelVm.onEvent(
                TravelUiEvent.BatchUpdateTripStatus(
                    tripName = "Chicago Conf",
                    newStatus = RefundableStatus.REIMBURSED,
                    alsoLogReimbursementCredit = true
                )
            )
            val afterReimburse = withTimeout(20000) {
                travelVm.uiState.first { state ->
                    state.refundableExpenses.count {
                        it.tripName == "Chicago Conf" && it.status == RefundableStatus.REIMBURSED
                    } == 2
                }
            }
            assertEquals(
                RefundableStatus.PENDING,
                afterReimburse.refundableExpenses.first { it.tripName == "Dallas Audit" }.status
            )
            val updatedTxs = withTimeout(20000) {
                txVm.uiState.first { state ->
                    state.transactions.count { it.type == TransactionType.CREDIT } == 2 &&
                        state.transactions.count { it.reimbursementStatus == RefundableStatus.REIMBURSED } == 4
                }
            }
            assertEquals(225.0, updatedTxs.transactions.filter { it.type == TransactionType.CREDIT }.sumOf { it.amount }, 0.01)
        } finally {
            txCollector.cancel()
            travelCollector.cancel()
            store.clear()
        }
    }

    @Test
    fun receiptEditing_syncsChangesBidirectionallyBetweenTravelAndTransactions() = runBlocking {
        val travelRepo = TravelRepository(db.travelDao(), db.transactionDao(), context)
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
        val customCategoryRepo = CustomCategoryRepository(context)

        val store = ViewModelStore()
        val txVm = store.obtain(TransactionsViewModel::class.java) {
            TransactionsViewModel(txRepo, receiptRepo, billRepo, debtRepo, travelRepo, customCategoryRepo)
        }
        val travelVm = store.obtain(TravelViewModel::class.java) {
            TravelViewModel(travelRepo, receiptRepo)
        }
        val txCollector = launch(mainDispatcher) { txVm.uiState.collect {} }
        val travelCollector = launch(mainDispatcher) { travelVm.uiState.collect {} }

        try {
            travelVm.onEvent(
                TravelUiEvent.AddRefundableExpense(
                    merchant = "Shell Typos",
                    amount = 42.50,
                    category = "Gas",
                    tripName = "Nashville CAT",
                    notes = "Initial typo",
                    alsoLogBankTransaction = true,
                    yardNumber = "102",
                    confirmationCode = "CONF1"
                )
            )
            val createdState = withTimeout(20000) {
                travelVm.uiState.first { state ->
                    state.refundableExpenses.size == 1 && state.linkedTransactionsByExpenseId.size == 1
                }
            }
            val expense = createdState.refundableExpenses.first()
            val updatedDateMillis = expense.expenseDateMillis - 86_400_000L

            // 1. Edit travel receipt (merchant, amount, category, date, yard #, confirmation #, ticket #, notes)
            travelVm.onEvent(
                TravelUiEvent.UpdateRefundableExpenseDetails(
                    expense = expense,
                    tripName = "Nashville CAT Updated",
                    yardNumber = "412",
                    notes = "Corrected diesel fill",
                    confirmationCode = "CONF99",
                    ticketNumber = "TKT888",
                    merchant = "Shell Station #412",
                    amount = 68.75,
                    category = "Airfare",
                    expenseDateMillis = updatedDateMillis
                )
            )
            val afterTravelEdit = withTimeout(20000) {
                travelVm.uiState.first { state ->
                    val exp = state.refundableExpenses.firstOrNull()
                    val tx = exp?.let { state.linkedTransactionsByExpenseId[it.id] }
                    exp?.merchant == "Shell Station #412" &&
                        exp.amount == 68.75 &&
                        tx?.merchant == "Shell Station #412" &&
                        tx.amount == 68.75 &&
                        tx.yardNumber == "412"
                }
            }
            val syncedExpense = afterTravelEdit.refundableExpenses.first()
            val syncedTx = afterTravelEdit.linkedTransactionsByExpenseId.getValue(syncedExpense.id)
            assertEquals("Airfare", syncedExpense.category)
            assertEquals("Airfare", syncedTx.category)
            assertEquals("CONF99", syncedExpense.confirmationCode)
            assertEquals("TKT888", syncedExpense.ticketNumber)
            assertEquals(updatedDateMillis, syncedTx.timestampMillis)

            // 2. Edit via Transactions screen detail sheet and confirm linked Travel expense updates too
            txVm.onEvent(
                TransactionsUiEvent.UpdateTransactionDetails(
                    syncedTx.copy(
                        merchant = "Delta Air Lines",
                        amount = 312.40,
                        category = "Airfare",
                        yardNumber = "905",
                        notes = "Fixed airfare amount"
                    )
                )
            )
            val afterTxEdit = withTimeout(20000) {
                travelVm.uiState.first { state ->
                    val exp = state.refundableExpenses.firstOrNull()
                    val tx = exp?.let { state.linkedTransactionsByExpenseId[it.id] }
                    exp?.merchant == "Delta Air Lines" &&
                        exp.amount == 312.40 &&
                        exp.yardNumber == "905" &&
                        tx?.amount == 312.40
                }
            }
            assertEquals("Fixed airfare amount", afterTxEdit.refundableExpenses.first().notes)

            // 3. Deleting refundable expense keeps linked bank transaction receipt & items intact!
            val linkedTxId = afterTxEdit.refundableExpenses.first().linkedTransactionId!!
            txVm.onEvent(
                TransactionsUiEvent.AddReceiptItem(
                    com.example.financehome.data.model.ReceiptItem(
                        id = "ri-keep",
                        transactionId = linkedTxId,
                        name = "Checked Bag Fee",
                        price = 35.0
                    )
                )
            )
            travelVm.onEvent(TravelUiEvent.DeleteRefundableExpense(afterTxEdit.refundableExpenses.first()))
            withTimeout(20000) {
                travelVm.uiState.first { it.refundableExpenses.isEmpty() }
            }
            val survivingItems = withTimeout(20000) {
                txVm.getReceiptItems(linkedTxId).first { it.any { item -> item.id == "ri-keep" } }
            }
            assertEquals(1, survivingItems.size)
        } finally {
            txCollector.cancel()
            travelCollector.cancel()
            store.clear()
        }
    }

    @Test
    fun transactionsViewModel_deleteDebtPaymentTransaction_revertsDebtBalance() = runBlocking {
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
        val wageRepo = WageRepository(context, db.wageDao())
        val alertRepo = SpendingAlertRepository(context)
        val alertManager = SpendingAlertManager(context, alertRepo, billRepo, db.billDao(), db.debtDao(), db.transactionDao(), wageRepo)
        val unrecRepo = UnrecognizedNotificationRepository(db.unrecognizedNotificationDao())
        val customCategoryRepo = CustomCategoryRepository(context)

        val store = ViewModelStore()
        val txVm = store.obtain(TransactionsViewModel::class.java) {
            TransactionsViewModel(txRepo, receiptRepo, billRepo, debtRepo, travelRepo, customCategoryRepo)
        }
        val debtsVm = store.obtain(DebtsViewModel::class.java) {
            DebtsViewModel(debtRepo, billRepo, wageRepo, txRepo, alertRepo, alertManager, unrecRepo, travelRepo)
        }
        val txCollector = launch(mainDispatcher) { txVm.uiState.collect {} }
        val debtsCollector = launch(mainDispatcher) { debtsVm.uiState.collect {} }

        try {
            debtRepo.addDebt("Visa", 1000.0, 0.18, 50.0, DebtType.CREDIT_CARD, 15)
            val debt = withTimeout(20000) {
                debtsVm.uiState.first { state ->
                    state.debts.any { it.name == "Visa" }
                }.debts.first { it.name == "Visa" }
            }
            debtsVm.onEvent(DebtsCashFlowUiEvent.PayDebt(debt, 200.0, LocalDate.of(2026, 12, 15)))
            val paidTxState = withTimeout(20000) {
                txVm.uiState.first { state ->
                    state.transactions.any { it.linkedDebtId == debt.id && it.amount == 200.0 }
                }
            }
            withTimeout(20000) {
                debtsVm.uiState.first { state ->
                    state.debts.firstOrNull { it.id == debt.id }?.currentBalance == 800.0
                }
            }
            val paymentTx = paidTxState.transactions.first { it.linkedDebtId == debt.id }
            txVm.onEvent(TransactionsUiEvent.DeleteTransaction(paymentTx))
            val revertedDebtState = withTimeout(20000) {
                debtsVm.uiState.first { state ->
                    state.debts.firstOrNull { it.id == debt.id }?.currentBalance == 1000.0
                }
            }
            assertEquals(1000.0, revertedDebtState.debts.first { it.id == debt.id }.currentBalance, 0.01)
        } finally {
            txCollector.cancel()
            debtsCollector.cancel()
            store.clear()
        }
    }

    @Test
    fun travelAutoIncrementAndCustomCategories_workEndToEndAcrossViewModels() = runBlocking {
        val travelRepo = TravelRepository(db.travelDao(), db.transactionDao(), context)
        val receiptRepo = ReceiptRepository(context, db.receiptDao(), db.transactionDao())
        val txRepo = TransactionRepository(db.transactionDao(), db.categoryRuleDao())
        val billRepo = BillRepository(
            db.billDao(),
            db.billOccurrenceDao(),
            db.merchantBillRuleDao(),
            db.transactionDao(),
            context
        )
        val debtRepo = DebtRepository(db.debtDao())
        val customCategoryRepo = CustomCategoryRepository(context)
        customCategoryRepo.resetToDefaults()

        val store = ViewModelStore()
        val travelVm = store.obtain(TravelViewModel::class.java) { TravelViewModel(travelRepo, receiptRepo) }
        val txVm = store.obtain(TransactionsViewModel::class.java) {
            TransactionsViewModel(txRepo, receiptRepo, billRepo, debtRepo, travelRepo, customCategoryRepo)
        }
        val travelCollector = launch(mainDispatcher) { travelVm.uiState.collect {} }
        val txCollector = launch(mainDispatcher) { txVm.uiState.collect {} }

        try {
            val today = LocalDate.now()
            travelVm.onEvent(
                TravelUiEvent.SaveTravelWeek(
                    weekStartDate = today,
                    daysOut = 1,
                    perDiemDailyRate = 45.0,
                    weeklyBonusRate = 100.0,
                    bonusMode = TravelBonusMode.WEEKLY_PRORATED,
                    targetDaysForFullBonus = 7,
                    autoIncrementDays = true,
                    tripStartDate = today
                )
            )
            val day1State = withTimeout(15000) {
                travelVm.uiState.first { it.weekBreakdowns.size == 1 }
            }
            val day1Breakdown = day1State.weekBreakdowns.first()
            assertEquals(1, day1Breakdown.clampedDaysOut)
            assertEquals(45.0, day1Breakdown.perDiemTotal, 0.01)
            assertEquals(100.0 / 7.0, day1Breakdown.weeklyBonusTotal, 0.05)

            // Backdate tripStartDate by 2 days -> auto-increments to 3 days out for both per diem and bonus.
            travelVm.onEvent(
                TravelUiEvent.SaveTravelWeek(
                    id = day1Breakdown.week.id,
                    weekStartDate = today.minusDays(2),
                    daysOut = 1,
                    perDiemDailyRate = 45.0,
                    weeklyBonusRate = 100.0,
                    bonusMode = TravelBonusMode.WEEKLY_PRORATED,
                    targetDaysForFullBonus = 7,
                    autoIncrementDays = true,
                    tripStartDate = today.minusDays(2)
                )
            )
            val day3State = withTimeout(15000) {
                travelVm.uiState.first { it.weekBreakdowns.firstOrNull()?.clampedDaysOut == 3 }
            }
            val day3Breakdown = day3State.weekBreakdowns.first()
            assertEquals(135.0, day3Breakdown.perDiemTotal, 0.01)
            assertEquals(300.0 / 7.0, day3Breakdown.weeklyBonusTotal, 0.05)

            // Stepping +1 via AdjustWeekDaysOut steps from 3 -> 4 and pauses auto-increment.
            travelVm.onEvent(TravelUiEvent.AdjustWeekDaysOut(day3Breakdown.week, +1))
            val manualState = withTimeout(15000) {
                travelVm.uiState.first { it.weekBreakdowns.firstOrNull()?.clampedDaysOut == 4 }
            }
            assertFalse(manualState.weekBreakdowns.first().week.autoIncrementDays)

            // Custom category add + delete flows into TransactionsUiState.
            txVm.onEvent(TransactionsUiEvent.AddCustomCategory("Side Hustle", "💼", true))
            val withCat = withTimeout(15000) {
                txVm.uiState.first { it.availableCategories.contains("Side Hustle") }
            }
            assertTrue(withCat.customCategories.any { it.name == "Side Hustle" && it.icon == "💼" })

            txVm.onEvent(TransactionsUiEvent.DeleteCustomCategory("Side Hustle"))
            val afterCatDelete = withTimeout(15000) {
                txVm.uiState.first { state -> state.customCategories.none { it.name == "Side Hustle" } }
            }
            assertFalse(afterCatDelete.availableCategories.contains("Side Hustle"))
        } finally {
            travelCollector.cancel()
            txCollector.cancel()
            store.clear()
        }
    }

    @Test
    fun debtsAndTransactions_paymentWithFee_deductsPrincipalFromDebtAndLogsFeeCategory() = runBlocking {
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
        val wageRepo = WageRepository(context, db.wageDao())
        val alertRepo = SpendingAlertRepository(context)
        val alertManager = SpendingAlertManager(context, alertRepo, billRepo, db.billDao(), db.debtDao(), db.transactionDao(), wageRepo)
        val unrecRepo = UnrecognizedNotificationRepository(db.unrecognizedNotificationDao())
        val customCategoryRepo = CustomCategoryRepository(context)

        val store = ViewModelStore()
        val txVm = store.obtain(TransactionsViewModel::class.java) {
            TransactionsViewModel(txRepo, receiptRepo, billRepo, debtRepo, travelRepo, customCategoryRepo)
        }
        val debtsVm = store.obtain(DebtsViewModel::class.java) {
            DebtsViewModel(debtRepo, billRepo, wageRepo, txRepo, alertRepo, alertManager, unrecRepo, travelRepo)
        }
        val txCollector = launch(mainDispatcher) { txVm.uiState.collect {} }
        val debtsCollector = launch(mainDispatcher) { debtsVm.uiState.collect {} }

        try {
            debtRepo.addDebt("Restitution", 2000.0, 0.0, 500.0, DebtType.OTHER, 15)
            val debt = withTimeout(20000) {
                debtsVm.uiState.first { state ->
                    state.debts.any { it.name == "Restitution" }
                }.debts.first { it.name == "Restitution" }
            }

            val today = LocalDate.now()
            debtsVm.onEvent(
                DebtsCashFlowUiEvent.PayDebt(
                    debt = debt,
                    paymentAmount = 500.0,
                    targetDate = today,
                    feeAmount = 17.50
                )
            )
            // Only $500 principal reduces the debt ($2000 -> $1500), while $17.50 is logged separately in "Fees".
            val afterPayState = withTimeout(20000) {
                debtsVm.uiState.first { state ->
                    state.debts.firstOrNull { it.id == debt.id }?.currentBalance == 1500.0
                }
            }
            assertEquals(1500.0, afterPayState.debts.first { it.id == debt.id }.currentBalance, 0.01)

            val txState = withTimeout(20000) {
                txVm.uiState.first { state ->
                    state.transactions.any { it.linkedDebtId == debt.id && it.amount == 500.0 } &&
                        state.transactions.any { it.category == "Fees" && it.amount == 17.50 }
                }
            }
            val report = AnalyticsEngine.generateReport(
                transactions = txState.transactions,
                period = AnalyticsPeriod.THIS_MONTH,
                today = today,
                debts = afterPayState.debts
            )
            assertEquals(517.50, report.cashFlow.totalExpense, 0.01)
            assertEquals(500.0, report.categorySlices.first { it.category == "Debts" }.amount, 0.01)
            assertEquals(17.50, report.categorySlices.first { it.category == "Fees" }.amount, 0.01)

            // Linking a bank transaction of $317.50 with an included $17.50 fee deducts only $300 principal.
            val insertedBankTx = txRepo.addManualTransaction(
                amount = 317.50,
                merchant = "Court Portal",
                category = "Shopping",
                type = TransactionType.DEBIT,
                isDiscretionary = true
            )
            val latestDebt = afterPayState.debts.first { it.id == debt.id }
            txVm.onEvent(
                TransactionsUiEvent.LinkTransactionToDebt(
                    transactionId = insertedBankTx.id,
                    debtId = latestDebt.id,
                    amount = insertedBankTx.amount,
                    feeAmount = 17.50
                )
            )

            val afterLinkState = withTimeout(20000) {
                debtsVm.uiState.first { state ->
                    state.debts.firstOrNull { it.id == debt.id }?.currentBalance == 1200.0
                }
            }
            assertEquals(1200.0, afterLinkState.debts.first { it.id == debt.id }.currentBalance, 0.01)

            // Toggling a bill paid updates Balance (income - obligations - spending) and toggling back restores it.
            billRepo.updateCurrentCashBalance(2000.0, anchorTimestampMillis = System.currentTimeMillis())
            kotlinx.coroutines.delay(15L)
            billRepo.addBill("Electric", 150.0, 15, "Utilities")
            val addedBill = withTimeout(20000) {
                debtsVm.uiState.first { state -> state.bills.any { it.name == "Electric" } }
                    .bills.first { it.name == "Electric" }
            }
            debtsVm.onEvent(DebtsCashFlowUiEvent.ToggleBillPaid(addedBill, today))
            val afterBillPaid = withTimeout(20000) {
                txVm.uiState.first { state ->
                    state.transactions.any { it.linkedBillId == addedBill.id && it.amount == 150.0 }
                }
            }
            assertTrue(afterBillPaid.transactions.any { it.linkedBillId == addedBill.id })
            val paidBuffer = billRepo.getLiveCashBufferStateSync()
            assertEquals(1850.0, paidBuffer.liveBalance, 0.01)
            assertEquals(150.0, paidBuffer.postAnchorObligations, 0.01)

            debtsVm.onEvent(DebtsCashFlowUiEvent.ToggleBillPaid(addedBill, today))
            withTimeout(20000) {
                txVm.uiState.first { state ->
                    state.transactions.none { it.linkedBillId == addedBill.id }
                }
            }
            val restoredBuffer = billRepo.getLiveCashBufferStateSync()
            assertEquals(2000.0, restoredBuffer.liveBalance, 0.01)
        } finally {
            txCollector.cancel()
            debtsCollector.cancel()
            store.clear()
        }
    }

    @Test
    fun paydayAutoDepositAndMessagingStyleSmsExtraction_workWithoutDuplicates() = runBlocking {
        val txRepo = TransactionRepository(db.transactionDao(), db.categoryRuleDao())
        val billRepo = BillRepository(
            db.billDao(),
            db.billOccurrenceDao(),
            db.merchantBillRuleDao(),
            db.transactionDao(),
            context
        )
        val wageRepo = WageRepository(context, db.wageDao())
        val travelRepo = TravelRepository(db.travelDao(), db.transactionDao(), context)

        // 1. MessagingStyle SMS extraction pulls the newest incoming message bubble.
        val olderMsg = Bundle().apply {
            putCharSequence("sender", "89422")
            putCharSequence("text", "Your verification code is 991822.")
        }
        val latestMsg = Bundle().apply {
            putCharSequence("sender", "89422")
            putCharSequence("text", "Direct deposit of $1,642.50 has posted to acct 1234.")
        }
        val extras = Bundle().apply {
            putCharSequence(Notification.EXTRA_TITLE, "Chase SMS")
            putCharSequence(Notification.EXTRA_TEXT, "2 new messages")
            putParcelableArray(Notification.EXTRA_MESSAGES, arrayOf(olderMsg, latestMsg))
        }
        val extracted = FinanceNotificationListenerService.extractNotificationFields(extras)
        assertEquals("Direct deposit of $1,642.50 has posted to acct 1234.", extracted.text)

        // 2. Auto payday deposit adds expected paycheck when missing on payday and never duplicates.
        // Use a known non-holiday weekday (Friday Dec 11, 2026) so bank-holiday weekend adjustment never shifts the date.
        val payday = LocalDate.of(2026, 12, 11)
        val anchorBeforePaydayMs = payday.minusDays(1).atTime(12, 0)
            .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        billRepo.updateCurrentCashBalance(500.0, anchorTimestampMillis = anchorBeforePaydayMs)
        wageRepo.saveWageConfig(
            wageRepo.wageConfig.value.copy(
                hourlyWage = 25.0,
                estimatedDeductionPercent = 20.0,
                standardWeeklyHours = 40.0,
                autoSyncPaycheckPlanner = true
            ),
            refreshWidgets = false
        )
        billRepo.updatePaycheckConfig(
            PaycheckConfig(
                frequency = PayFrequency.BI_WEEKLY,
                typicalTakeHomePay = 1600.0,
                anchorPayDateEpochDay = payday.toEpochDay(),
                anchorWorkPeriodStartEpochDay = payday.minusDays(18).toEpochDay()
            )
        )

        val firstRun = PaydayDepositSyncHelper.syncDuePaydayDeposits(
            billRepo = billRepo,
            wageRepo = wageRepo,
            travelRepo = travelRepo,
            transactionRepo = txRepo,
            currentDate = payday
        )
        assertEquals(1, firstRun.size)
        assertEquals(1600.0, firstRun.first().amount, 0.01)
        assertEquals("Income", firstRun.first().category)
        assertEquals(2100.0, billRepo.getLiveCashBufferStateSync().liveBalance, 0.01)

        // Second sync on same day must be a no-op (no double counting).
        val secondRun = PaydayDepositSyncHelper.syncDuePaydayDeposits(
            billRepo = billRepo,
            wageRepo = wageRepo,
            travelRepo = travelRepo,
            transactionRepo = txRepo,
            currentDate = payday
        )
        assertTrue(secondRun.isEmpty())
        assertEquals(2100.0, billRepo.getLiveCashBufferStateSync().liveBalance, 0.01)
    }

    @Test
    fun paydayDepositSync_keepsPerDiemTaxFreeWhileTaxingBonus() = runBlocking {
        val txRepo = TransactionRepository(db.transactionDao(), db.categoryRuleDao())
        val wageRepo = WageRepository(context, db.wageDao())
        val billRepo = BillRepository(
            db.billDao(),
            db.billOccurrenceDao(),
            db.merchantBillRuleDao(),
            db.transactionDao(),
            context
        )
        val travelRepo = TravelRepository(db.travelDao(), db.transactionDao(), context)

        val payday = LocalDate.of(2026, 12, 11)
        val workStart = payday.minusDays(18) // Nov 23..Dec 6 work period -> paid Dec 11
        billRepo.updateCurrentCashBalance(
            500.0,
            anchorTimestampMillis = payday.minusDays(1).atTime(12, 0)
                .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        )
        // 80h @ $25/hr = $2000 gross; 20% deduction -> $1600 net wages
        wageRepo.saveWageConfig(
            wageRepo.wageConfig.value.copy(
                hourlyWage = 25.0,
                estimatedDeductionPercent = 20.0,
                standardWeeklyHours = 40.0,
                autoSyncPaycheckPlanner = true
            ),
            refreshWidgets = false
        )
        billRepo.updatePaycheckConfig(
            PaycheckConfig(
                frequency = PayFrequency.BI_WEEKLY,
                typicalTakeHomePay = 1600.0,
                anchorPayDateEpochDay = payday.toEpochDay(),
                anchorWorkPeriodStartEpochDay = workStart.toEpochDay()
            )
        )
        // Travel week inside Nov 23..Dec 6: 7 days * $45 = $315 (0% tax) + $250 bonus * 0.80 = $200 net
        db.travelDao().upsertTravelWeek(
            com.example.financehome.data.model.TravelWeekEntity(
                id = "tw-sync-tax",
                weekStartEpochDay = workStart.toEpochDay(),
                weekLabel = "Work Week",
                daysOut = 7,
                perDiemDailyRate = 45.0,
                weeklyBonusRate = 250.0,
                bonusMode = TravelBonusMode.FLAT_WHEN_OUT.name,
                targetDaysForFullBonus = 7,
                autoIncrementDays = false,
                isIncludedInPaycheck = true,
                isPaidOut = true
            )
        )

        val inserted = PaydayDepositSyncHelper.syncDuePaydayDeposits(
            billRepo = billRepo,
            wageRepo = wageRepo,
            travelRepo = travelRepo,
            transactionRepo = txRepo,
            currentDate = payday
        )
        assertEquals(1, inserted.size)
        // Expected deposit = $1600 net wages + $315 tax-free per diem + $200 net bonus = $2115.00
        assertEquals(2115.0, inserted.first().amount, 0.01)
    }

    @Test
    fun unrecognizedCreditLoggingAndResolveAll_workWithoutErrors() = runBlocking {
        val travelRepo = TravelRepository(db.travelDao(), db.transactionDao(), context)
        val txRepo = TransactionRepository(db.transactionDao(), db.categoryRuleDao())
        val billRepo = BillRepository(
            db.billDao(),
            db.billOccurrenceDao(),
            db.merchantBillRuleDao(),
            db.transactionDao(),
            context
        )
        val debtRepo = DebtRepository(db.debtDao())
        val wageRepo = WageRepository(context, db.wageDao())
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
        val store = ViewModelStore()
        val vm = store.obtain(DebtsViewModel::class.java) {
            DebtsViewModel(debtRepo, billRepo, wageRepo, txRepo, alertRepo, alertManager, unrecRepo, travelRepo)
        }
        val collector = launch(mainDispatcher) { vm.uiState.collect {} }

        try {
            unrecRepo.saveUnrecognized(
                com.example.financehome.data.model.UnrecognizedNotification(
                    id = "unrec_1",
                    packageName = "com.chase.sig.android",
                    title = "Chase",
                    text = "Direct deposit received",
                    rawText = "Direct deposit of $450.00",
                    timestampMillis = 1_700_000_000_000L
                )
            )
            unrecRepo.saveUnrecognized(
                com.example.financehome.data.model.UnrecognizedNotification(
                    id = "unrec_2",
                    packageName = "com.chase.sig.android",
                    title = "Chase",
                    text = "Alert two",
                    rawText = "Alert two",
                    timestampMillis = 1_700_000_005_000L
                )
            )

            // Log alert 1 as CREDIT (Income)
            vm.onEvent(
                DebtsCashFlowUiEvent.LogUnrecognizedAsTransaction(
                    notificationId = "unrec_1",
                    amount = 450.0,
                    merchant = "Payroll",
                    category = "Income",
                    isDiscretionary = false,
                    type = TransactionType.CREDIT
                )
            )
            val txAfterCredit = withTimeout(10000) {
                var match: com.example.financehome.data.model.Transaction? = null
                while (match == null) {
                    match = txRepo.getAllTransactions().first().firstOrNull { it.merchant == "Payroll" }
                }
                match
            }
            assertEquals(TransactionType.CREDIT, txAfterCredit.type)
            assertEquals("Income", txAfterCredit.category)

            // Resolve remaining unrecognized alerts at once
            vm.onEvent(DebtsCashFlowUiEvent.ResolveAllUnrecognizedNotifications)
            withTimeout(10000) {
                while (unrecRepo.unresolvedNotifications.first().isNotEmpty()) {
                    kotlinx.coroutines.yield()
                }
            }
            assertTrue(unrecRepo.unresolvedNotifications.first().isEmpty())
        } finally {
            collector.cancel()
            store.clear()
        }
    }

    @Test
    fun transactionsCustomTimestampAndDrillDownAndSwipeSkipUndo_workCorrectly() = runBlocking {
        val travelRepo = TravelRepository(db.travelDao(), db.transactionDao(), context)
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
        val customCatRepo = CustomCategoryRepository(context)
        val store = ViewModelStore()
        val txVm = store.obtain(TransactionsViewModel::class.java) {
            TransactionsViewModel(txRepo, receiptRepo, billRepo, debtRepo, travelRepo, customCatRepo)
        }
        val swipeVm = store.obtain(SwipeCategorizeViewModel::class.java) {
            SwipeCategorizeViewModel(txRepo, receiptRepo, customCatRepo)
        }
        val collector1 = launch(mainDispatcher) { txVm.uiState.collect {} }
        val collector2 = launch(mainDispatcher) { swipeVm.uncategorizedTransactions.collect {} }

        try {
            val customTs = 1_760_000_000_000L
            txVm.onEvent(
                TransactionsUiEvent.AddTransactionWithReceipt(
                    amount = 33.50,
                    merchant = "Corner Coffee",
                    category = "Uncategorized",
                    type = TransactionType.DEBIT,
                    notes = null,
                    isDiscretionary = true,
                    receiptImageUri = null,
                    receiptItems = emptyList(),
                    noReceiptNeeded = true,
                    timestampMillis = customTs
                )
            )
            val saved = withTimeout(10000) {
                var found: com.example.financehome.data.model.Transaction? = null
                while (found == null) {
                    found = txRepo.getAllTransactions().first().firstOrNull { it.merchant == "Corner Coffee" }
                }
                found
            }
            assertEquals(customTs, saved.timestampMillis)

            // Apply drill-down filter deterministically twice (must not toggle off like SelectCategory), then ClearAllFilters
            txVm.onEvent(TransactionsUiEvent.ApplyDrillDownFilter(category = "Uncategorized", searchQuery = "Corner"))
            txVm.onEvent(TransactionsUiEvent.ApplyDrillDownFilter(category = "Uncategorized", searchQuery = "Corner"))
            val filteredState = withTimeout(10000) {
                txVm.uiState.first { it.selectedCategory == "Uncategorized" && it.searchQuery == "Corner" }
            }
            assertEquals("Uncategorized", filteredState.selectedCategory)
            assertEquals("Corner", filteredState.searchQuery)

            txVm.onEvent(TransactionsUiEvent.ClearAllFilters)
            val clearedState = withTimeout(10000) {
                txVm.uiState.first { it.selectedCategory == null && it.searchQuery.isEmpty() }
            }
            assertEquals(null, clearedState.selectedCategory)
            assertEquals("", clearedState.searchQuery)

            // Add a second uncategorized transaction so skipping one advances to the next without wrapping immediately
            txVm.onEvent(
                TransactionsUiEvent.AddTransactionWithReceipt(
                    amount = 14.00,
                    merchant = "Second Uncat",
                    category = "Uncategorized",
                    type = TransactionType.DEBIT,
                    notes = null,
                    isDiscretionary = true,
                    receiptImageUri = null,
                    receiptItems = emptyList(),
                    noReceiptNeeded = true
                )
            )
            withTimeout(10000) {
                swipeVm.uncategorizedTransactions.first { list -> list.size >= 2 }
            }

            // Swipe skip & categorize + undo
            swipeVm.skipTransaction(saved.id)
            assertTrue(swipeVm.skippedIds.value.contains(saved.id))

            swipeVm.categorizeTransaction(
                transaction = saved,
                category = "Dining",
                isDiscretionary = true,
                rememberRule = true
            )
            withTimeout(10000) {
                while (!swipeVm.canUndo.value || txRepo.getAllRules().first().isEmpty()) {
                    kotlinx.coroutines.yield()
                }
            }
            assertEquals("Dining", txRepo.getTransactionById(saved.id)?.category)

            swipeVm.undoLastCategorization()
            withTimeout(10000) {
                while (swipeVm.canUndo.value || txRepo.getTransactionById(saved.id)?.category != "Uncategorized") {
                    kotlinx.coroutines.yield()
                }
            }
            assertEquals("Uncategorized", txRepo.getTransactionById(saved.id)?.category)
            assertTrue(txRepo.getAllRules().first().isEmpty())
        } finally {
            collector1.cancel()
            collector2.cancel()
            store.clear()
        }
    }

    @Test
    fun csvSelectiveImportAndTravelUnfilteredAllInfoRecords_workCorrectly() = runBlocking {
        val travelRepo = TravelRepository(db.travelDao(), db.transactionDao(), context)
        val txRepo = TransactionRepository(db.transactionDao(), db.categoryRuleDao())
        val receiptRepo = ReceiptRepository(context, db.receiptDao(), db.transactionDao())
        val store = ViewModelStore()
        val csvVm = CsvImportViewModel(txRepo)
        val travelVm = store.obtain(TravelViewModel::class.java) { TravelViewModel(travelRepo, receiptRepo) }
        val collector = launch(mainDispatcher) { travelVm.uiState.collect {} }

        try {
            csvVm.parsedRows.value = listOf(
                CsvParsedRow("Store One", 12.0, TransactionType.DEBIT, "2026-12-01", 1_764_590_400_000L, "Groceries", false),
                CsvParsedRow("Store Two", 45.0, TransactionType.DEBIT, "2026-12-02", 1_764_676_800_000L, "Dining", true)
            )
            csvVm.selectAllRows()
            csvVm.toggleRowSelection(0) // Deselect row 0; only row 1 remains selected
            csvVm.confirmImport()

            val imported = withTimeout(10000) {
                while (txRepo.getAllTransactions().first().isEmpty()) {
                    kotlinx.coroutines.yield()
                }
                txRepo.getAllTransactions().first()
            }
            assertEquals(1, imported.size)
            assertEquals("Store Two", imported.first().merchant)

            // Travel unfiltered allInfoRecords stays populated even when search filters filteredInfoRecords
            travelVm.onEvent(
                TravelUiEvent.SaveTravelInfoRecord(
                    recordType = TravelInfoType.HOTEL,
                    title = "Marriott Dallas",
                    providerName = "Marriott",
                    confirmationCode = "CONF99",
                    ticketNumber = "",
                    travelDateText = "Dec 12",
                    secondaryDetails = "King Suite",
                    tripName = "Dallas Trip",
                    yardNumber = "42"
                )
            )
            withTimeout(10000) {
                travelVm.uiState.first { it.allInfoRecords.size == 1 }
            }
            travelVm.onEvent(TravelUiEvent.UpdateInfoSearchQuery("NON_MATCHING_XYZ"))
            val afterFilter = withTimeout(10000) {
                travelVm.uiState.first { it.allInfoRecords.size == 1 && it.filteredInfoRecords.isEmpty() }
            }
            assertEquals(1, afterFilter.allInfoRecords.size)
            assertEquals(0, afterFilter.filteredInfoRecords.size)
        } finally {
            collector.cancel()
            store.clear()
        }
    }

    @Test
    fun reimbursableTravelMetadata_updatesYardAndTripAcrossDashboardAndTransactions() = runBlocking {
        val txRepo = TransactionRepository(db.transactionDao(), db.categoryRuleDao())
        val debtRepo = DebtRepository(db.debtDao())
        val receiptRepo = ReceiptRepository(context, db.receiptDao(), db.transactionDao())
        val billRepo = BillRepository(
            db.billDao(),
            db.billOccurrenceDao(),
            db.merchantBillRuleDao(),
            db.transactionDao(),
            context
        )
        val wageRepo = WageRepository(context, db.wageDao())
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
        val homeModulesRepo = HomeModulesRepository(context)
        val offlineClient = OkHttpClient.Builder()
            .addInterceptor { throw java.io.IOException("offline test") }
            .build()
        val appUpdateRepo = AppUpdateRepository(context, offlineClient).apply {
            setAutoCheckEnabled(false)
        }
        val fakeApi = object : YahooFinanceApi {
            override suspend fun getHistoricalData(
                symbol: String,
                interval: String,
                periodStart: Long,
                periodEnd: Long
            ) = YahooFinanceResponse(YahooChart(result = null, error = null))

            override suspend fun getChart(
                symbol: String,
                range: String,
                interval: String
            ) = YahooFinanceResponse(YahooChart(result = null, error = null))
        }
        val marketDataRepo = MarketDataRepository(fakeApi, db.marketPriceDao())
        val portfolioRepo = PortfolioRepository(db.portfolioDao(), marketDataRepo)
        val travelRepo = TravelRepository(db.travelDao(), db.transactionDao(), context)
        val customCategoryRepo = CustomCategoryRepository(context)

        val now = System.currentTimeMillis()
        val tx1 = Transaction(
            id = "tx-reimb-dash-1",
            amount = 48.25,
            merchant = "Shell",
            category = "Gas",
            type = TransactionType.DEBIT,
            source = TransactionSource.NOTIFICATION,
            timestampMillis = now,
            rawNotificationText = "Card spent \$48.25 at Shell",
            notes = null,
            isDiscretionary = true
        )
        val tx2 = Transaction(
            id = "tx-reimb-txs-2",
            amount = 112.40,
            merchant = "Delta",
            category = "Airfare",
            type = TransactionType.DEBIT,
            source = TransactionSource.NOTIFICATION,
            timestampMillis = now - 60_000L,
            rawNotificationText = "Card spent \$112.40 at Delta",
            notes = null,
            isDiscretionary = true
        )
        txRepo.insertTransaction(tx1)
        txRepo.insertTransaction(tx2)

        val store = ViewModelStore()
        val dashboardVm = store.obtain(DashboardViewModel::class.java) {
            DashboardViewModel(
                txRepo,
                debtRepo,
                appUpdateRepo,
                receiptRepo,
                billRepo,
                wageRepo,
                alertRepo,
                alertManager,
                homeModulesRepo,
                portfolioRepo,
                marketDataRepo,
                travelRepo
            )
        }
        val txVm = store.obtain(TransactionsViewModel::class.java) {
            TransactionsViewModel(txRepo, receiptRepo, billRepo, debtRepo, travelRepo, customCategoryRepo)
        }

        val dashCollector = launch(mainDispatcher) { dashboardVm.uiState.collect {} }
        val txCollector = launch(mainDispatcher) { txVm.uiState.collect {} }

        try {
            // 1. Toggle reimbursable ON from Home/Dashboard and attach receipt + travel metadata
            dashboardVm.onEvent(DashboardUiEvent.ToggleReimbursable(tx1, true))
            val latestTx1WithReceipt = db.transactionDao().getTransactionById(tx1.id)!!.copy(
                receiptImageUri = "file:///cache/receipt_shell.jpg"
            )
            txRepo.insertTransaction(latestTx1WithReceipt)
            // Deliberately pass stale `tx1` snapshot to verify latest Room fields (receipt URI) are preserved
            dashboardVm.onEvent(
                DashboardUiEvent.UpdateTransactionTravelMetadata(
                    transaction = tx1,
                    tripName = "Dallas CAT",
                    yardNumber = "412"
                )
            )

            val dashUpdated = withTimeout(15000) {
                dashboardVm.uiState.first { state ->
                    val row = state.allTransactions.firstOrNull { it.id == tx1.id }
                    row?.isReimbursable == true &&
                        row.yardNumber == "412" &&
                        state.tripNameByTransactionId[tx1.id] == "Dallas CAT" &&
                        "Dallas CAT" in state.availableTripNames &&
                        "412" in state.availableYardNumbers
                }
            }
            val savedDashTx1 = dashUpdated.allTransactions.first { it.id == tx1.id }
            assertEquals("412", savedDashTx1.yardNumber)
            assertEquals("file:///cache/receipt_shell.jpg", savedDashTx1.receiptImageUri)
            val refund1 = db.travelDao().getRefundableByTransactionId(tx1.id)!!
            assertEquals("Dallas CAT", refund1.tripName)
            assertEquals("412", refund1.yardNumber)
            assertEquals("file:///cache/receipt_shell.jpg", refund1.receiptImageUri)

            // 2. Toggle reimbursable ON via TransactionsViewModel and attach yard + trip
            txVm.onEvent(TransactionsUiEvent.ToggleReimbursable(tx2, true))
            txVm.onEvent(
                TransactionsUiEvent.UpdateTransactionTravelMetadata(
                    transaction = tx2,
                    tripName = "Houston Audit",
                    yardNumber = "905"
                )
            )

            val txUpdated = withTimeout(15000) {
                txVm.uiState.first { state ->
                    val row = state.transactions.firstOrNull { it.id == tx2.id }
                    row?.isReimbursable == true &&
                        row.yardNumber == "905" &&
                        state.tripNameByTransactionId[tx2.id] == "Houston Audit" &&
                        "Houston Audit" in state.availableTripNames &&
                        "905" in state.availableYardNumbers
                }
            }
            assertEquals("905", txUpdated.transactions.first { it.id == tx2.id }.yardNumber)
            val refund2 = db.travelDao().getRefundableByTransactionId(tx2.id)!!
            assertEquals("Houston Audit", refund2.tripName)
            assertEquals("905", refund2.yardNumber)
        } finally {
            dashCollector.cancel()
            txCollector.cancel()
            store.clear()
            context.getSharedPreferences("finance_home_modules_prefs", Context.MODE_PRIVATE).edit().clear().commit()
            context.getSharedPreferences("app_update_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    @Test
    fun balanceLedgerSync_handlesBackdatedOptInDebtToggleVerifyPaydayAndReimbursementCredit() = runBlocking {
        val txRepo = TransactionRepository(db.transactionDao(), db.categoryRuleDao())
        val debtRepo = DebtRepository(db.debtDao())
        val billRepo = BillRepository(
            db.billDao(),
            db.billOccurrenceDao(),
            db.merchantBillRuleDao(),
            db.transactionDao(),
            context
        )
        val wageRepo = WageRepository(context, db.wageDao())
        val travelRepo = TravelRepository(db.travelDao(), db.transactionDao(), context)
        val alertRepo = SpendingAlertRepository(context)
        val alertManager = SpendingAlertManager(
            context, alertRepo, billRepo, db.billDao(), db.debtDao(), db.transactionDao(), wageRepo
        )

        val anchorMs = System.currentTimeMillis() - 10_000L
        billRepo.updateCurrentCashBalance(1000.0, anchorTimestampMillis = anchorMs)

        // 1. Backdated opt-in adjusts liveBalance, and reconciling clears the opt-in set.
        val backdatedTx = Transaction(
            id = "tx-backdated-optin",
            amount = 50.0,
            merchant = "Yesterday Cafe",
            category = "Dining",
            type = TransactionType.DEBIT,
            source = TransactionSource.MANUAL,
            timestampMillis = anchorMs - 86_400_000L,
            rawNotificationText = null,
            notes = null,
            isDiscretionary = true
        )
        txRepo.insertTransaction(backdatedTx)
        assertEquals(1000.0, billRepo.getLiveCashBufferStateSync().liveBalance, 0.01)
        billRepo.addBalanceIncludedTransactionId(backdatedTx.id)
        assertEquals(950.0, billRepo.getLiveCashBufferStateSync().liveBalance, 0.01)
        billRepo.updateCurrentCashBalance(1000.0, anchorTimestampMillis = anchorMs)
        assertEquals(1000.0, billRepo.getLiveCashBufferStateSync().liveBalance, 0.01)

        // 2. Quick-toggling a debt paid deducts from liveBalance; unmarking restores both debt & cash balance.
        val today = LocalDate.now()
        debtRepo.addDebt(
            name = "Auto Loan",
            balance = 5000.0,
            apr = 0.05,
            minimumPayment = 300.0,
            type = DebtType.LOAN,
            dueDayOfMonth = today.dayOfMonth
        )
        val debt = debtRepo.getAllDebts().first().first { it.name == "Auto Loan" }
        com.example.financehome.data.repository.ObligationTransactionSyncHelper.toggleDebtPaidWithLedger(
            debt = debt,
            targetDate = today,
            debtRepo = debtRepo,
            transactionRepo = txRepo,
            currentDate = today
        )
        assertEquals(700.0, billRepo.getLiveCashBufferStateSync().liveBalance, 0.01)
        val paidDebt = debtRepo.getAllDebts().first().first { it.id == debt.id }
        assertEquals(4700.0, paidDebt.currentBalance, 0.01)

        com.example.financehome.data.repository.ObligationTransactionSyncHelper.toggleDebtPaidWithLedger(
            debt = paidDebt,
            targetDate = today,
            debtRepo = debtRepo,
            transactionRepo = txRepo,
            currentDate = today
        )
        assertEquals(1000.0, billRepo.getLiveCashBufferStateSync().liveBalance, 0.01)
        assertEquals(5000.0, debtRepo.getAllDebts().first().first { it.id == debt.id }.currentBalance, 0.01)

        // 3. Reimbursing a work expense credits liveBalance exactly once (no duplicates).
        val workTx = Transaction(
            id = "tx-work-reimb",
            amount = 125.0,
            merchant = "Hilton",
            category = "Hotel",
            type = TransactionType.DEBIT,
            source = TransactionSource.MANUAL,
            timestampMillis = anchorMs + 1_000L,
            rawNotificationText = null,
            notes = null,
            isDiscretionary = false,
            isReimbursable = true,
            reimbursementStatus = RefundableStatus.PENDING
        )
        txRepo.insertTransaction(workTx)
        assertEquals(875.0, billRepo.getLiveCashBufferStateSync().liveBalance, 0.01)
        travelRepo.setTransactionReimbursementStatus(workTx, RefundableStatus.REIMBURSED, alsoLogReimbursementCredit = true)
        assertEquals(1000.0, billRepo.getLiveCashBufferStateSync().liveBalance, 0.01)
        val linkedExp = db.travelDao().getRefundableByTransactionId(workTx.id)!!
        travelRepo.updateRefundableStatus(linkedExp, RefundableStatus.REIMBURSED, alsoLogReimbursementCredit = true)
        assertEquals(1000.0, billRepo.getLiveCashBufferStateSync().liveBalance, 0.01)

        // 4. VerifyPaycheck posts a verified deposit credit and updates liveBalance.
        billRepo.updatePaycheckConfig(
            PaycheckConfig(
                frequency = PayFrequency.BI_WEEKLY,
                typicalTakeHomePay = 1600.0,
                anchorPayDateEpochDay = today.toEpochDay(),
                anchorWorkPeriodStartEpochDay = today.minusDays(18).toEpochDay()
            )
        )
        val store = ViewModelStore()
        val debtsVm = store.obtain(DebtsViewModel::class.java) {
            DebtsViewModel(
                debtRepo = debtRepo,
                billRepo = billRepo,
                wageRepo = wageRepo,
                transactionRepo = txRepo,
                spendingAlertRepo = alertRepo,
                spendingAlertManager = alertManager,
                unrecognizedNotificationRepo = UnrecognizedNotificationRepository(db.unrecognizedNotificationDao()),
                travelRepo = travelRepo
            )
        }
        try {
            debtsVm.onEvent(DebtsCashFlowUiEvent.VerifyPaycheck(1850.0))
            withTimeout(10000) {
                txRepo.getAllTransactions().first { list ->
                    list.any { it.merchant == "Verified Paycheck Deposit" && it.amount == 1850.0 }
                }
            }
            assertEquals(2850.0, billRepo.getLiveCashBufferStateSync().liveBalance, 0.01)
        } finally {
            store.clear()
        }
    }

    @Test
    fun linkTransactionToDebt_updatesPaidStatusForLateMonthDueAndUnlinkRevertsIt() = runBlocking {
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
        val wageRepo = WageRepository(context, db.wageDao())
        val alertRepo = SpendingAlertRepository(context)
        val alertManager = SpendingAlertManager(context, alertRepo, billRepo, db.billDao(), db.debtDao(), db.transactionDao(), wageRepo)
        val unrecRepo = UnrecognizedNotificationRepository(db.unrecognizedNotificationDao())
        val customCategoryRepo = CustomCategoryRepository(context)

        val store = ViewModelStore()
        val txVm = store.obtain(TransactionsViewModel::class.java) {
            TransactionsViewModel(txRepo, receiptRepo, billRepo, debtRepo, travelRepo, customCategoryRepo)
        }
        val debtsVm = store.obtain(DebtsViewModel::class.java) {
            DebtsViewModel(debtRepo, billRepo, wageRepo, txRepo, alertRepo, alertManager, unrecRepo, travelRepo)
        }
        val txCollector = launch(mainDispatcher) { txVm.uiState.collect {} }
        val debtsCollector = launch(mainDispatcher) { debtsVm.uiState.collect {} }

        try {
            // 1. Deterministic check: Dec 24 payment linked to a 1st-of-month debt marks Dec 1 paid, then unlink reverts.
            debtRepo.addDebt("Card Due 1st", 1500.0, 0.20, 100.0, DebtType.CREDIT_CARD, 1)
            val debt1st = debtRepo.getAllDebts().first().first { it.name == "Card Due 1st" }
            val dec24 = LocalDate.of(2026, 12, 24)
            val dec24Ms = dec24.atTime(12, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
            val dec24Tx = Transaction(
                id = "tx-dec24-card",
                amount = 100.0,
                merchant = "Card Portal",
                category = "Shopping",
                type = TransactionType.DEBIT,
                source = TransactionSource.MANUAL,
                timestampMillis = dec24Ms,
                rawNotificationText = null,
                notes = null,
                isDiscretionary = true
            )
            txRepo.insertTransaction(dec24Tx)

            com.example.financehome.data.repository.ObligationTransactionSyncHelper.linkTransactionToDebt(
                transactionId = dec24Tx.id,
                debtId = debt1st.id,
                amount = 100.0,
                transactionRepo = txRepo,
                billRepo = billRepo,
                debtRepo = debtRepo,
                currentDate = dec24
            )
            val afterDec24Link = debtRepo.getAllDebts().first().first { it.id == debt1st.id }
            assertEquals(1400.0, afterDec24Link.currentBalance, 0.01)
            assertEquals(LocalDate.of(2026, 12, 1).toEpochDay(), afterDec24Link.lastSettledDateEpochDay)
            assertTrue(
                com.example.financehome.domain.ObligationInsightsCalculator.evaluateDebtStatus(
                    debt = afterDec24Link,
                    priorityRankMap = emptyMap(),
                    nextPaydayBoundary = LocalDate.of(2027, 1, 8),
                    currentDate = dec24
                ).isPaidThisCycle
            )

            com.example.financehome.data.repository.ObligationTransactionSyncHelper.unlinkTransactionObligation(
                transactionId = dec24Tx.id,
                transactionRepo = txRepo,
                billRepo = billRepo,
                debtRepo = debtRepo,
                currentDate = dec24
            )
            val afterDec24Unlink = debtRepo.getAllDebts().first().first { it.id == debt1st.id }
            assertEquals(1500.0, afterDec24Unlink.currentBalance, 0.01)
            assertFalse(
                com.example.financehome.domain.ObligationInsightsCalculator.evaluateDebtStatus(
                    debt = afterDec24Unlink,
                    priorityRankMap = emptyMap(),
                    nextPaydayBoundary = LocalDate.of(2027, 1, 8),
                    currentDate = dec24
                ).isPaidThisCycle
            )

            // 2. End-to-end ViewModel flow: LinkTransactionToDebt updates DebtsViewModel debtStatuses.isPaidThisCycle
            //    and UnlinkTransactionObligation restores balance and flips isPaidThisCycle back to false.
            val bankTx = txRepo.addManualTransaction(
                amount = 100.0,
                merchant = "Card Portal Live",
                category = "Shopping",
                type = TransactionType.DEBIT,
                isDiscretionary = true
            )
            txVm.onEvent(TransactionsUiEvent.LinkTransactionToDebt(bankTx.id, debt1st.id, 100.0))
            val linkedState = withTimeout(20000) {
                debtsVm.uiState.first { state ->
                    val status = state.debtStatuses.firstOrNull { it.debt.id == debt1st.id }
                    status != null && status.isPaidThisCycle && status.debt.currentBalance == 1400.0
                }
            }
            assertTrue(linkedState.debtStatuses.first { it.debt.id == debt1st.id }.isPaidThisCycle)
            assertEquals(1400.0, linkedState.debtStatuses.first { it.debt.id == debt1st.id }.debt.currentBalance, 0.01)

            txVm.onEvent(TransactionsUiEvent.UnlinkTransactionObligation(bankTx.id))
            val unlinkedState = withTimeout(20000) {
                debtsVm.uiState.first { state ->
                    val status = state.debtStatuses.firstOrNull { it.debt.id == debt1st.id }
                    status != null && !status.isPaidThisCycle && status.debt.currentBalance == 1500.0
                }
            }
            assertFalse(unlinkedState.debtStatuses.first { it.debt.id == debt1st.id }.isPaidThisCycle)
            assertEquals(1500.0, unlinkedState.debtStatuses.first { it.debt.id == debt1st.id }.debt.currentBalance, 0.01)
        } finally {
            txCollector.cancel()
            debtsCollector.cancel()
            store.clear()
        }
    }
}
