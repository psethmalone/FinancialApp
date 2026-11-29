package com.example.financehome.ui.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.financehome.data.local.CategoryTotal
import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TransactionType
import com.example.financehome.data.model.AppUpdateInfo
import com.example.financehome.data.model.DownloadState
import com.example.financehome.data.repository.AppUpdateRepository
import com.example.financehome.data.repository.DebtRepository
import com.example.financehome.data.repository.TransactionRepository
import com.example.financehome.domain.AnalyticsEngine
import com.example.financehome.domain.AnalyticsPeriod
import com.example.financehome.domain.AnalyticsReport
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import android.net.Uri
import com.example.financehome.data.model.ReceiptItem
import com.example.financehome.data.repository.ReceiptRepository
import com.example.financehome.data.model.Bill
import com.example.financehome.data.model.BillOccurrenceEntity
import com.example.financehome.data.model.Debt
import com.example.financehome.data.repository.BillRepository
import com.example.financehome.data.repository.SpendingAlertRepository
import com.example.financehome.data.repository.WageRepository
import com.example.financehome.domain.*
import com.example.financehome.service.SpendingAlertManager
import com.example.financehome.service.ParsedReceipt
import java.time.YearMonth
import java.time.ZoneId
import java.io.File
import javax.inject.Inject

@HiltViewModel
class DashboardViewModel @Inject constructor(
    private val transactionRepo: TransactionRepository,
    private val debtRepo: DebtRepository,
    private val appUpdateRepo: AppUpdateRepository,
    private val receiptRepo: ReceiptRepository,
    private val billRepo: BillRepository,
    private val wageRepo: WageRepository,
    private val spendingAlertRepo: SpendingAlertRepository,
    private val spendingAlertManager: SpendingAlertManager
) : ViewModel() {

    val isScanningReceipt = MutableStateFlow(false)
    val availableUpdate = MutableStateFlow<AppUpdateInfo?>(null)
    val downloadState = MutableStateFlow<DownloadState>(DownloadState.Idle)
    val showUpdateDialog = MutableStateFlow(false)

    val spendingAlertConfig = spendingAlertRepo.config

    val currentCashBalance: StateFlow<Double> = billRepo.currentCashBalance

    fun updateCurrentCashBalance(balance: Double) {
        billRepo.updateCurrentCashBalance(balance)
    }

    val bills: StateFlow<List<Bill>> =
        billRepo.getAllBills()
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = emptyList()
            )

    val debts: StateFlow<List<Debt>> =
        debtRepo.getAllDebts()
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = emptyList()
            )

    val safeToSpendStatus: StateFlow<SafeToSpendStatus> =
        combine(
            billRepo.paycheckConfig,
            billRepo.getAllBills(),
            debtRepo.getAllDebts(),
            wageRepo.wageConfig,
            spendingAlertRepo.config,
            transactionRepo.getAllTransactions(),
            billRepo.allOccurrences
        ) { args ->
            val paycheckConfig = args[0] as PaycheckConfig
            @Suppress("UNCHECKED_CAST")
            val bills = args[1] as List<Bill>
            @Suppress("UNCHECKED_CAST")
            val debts = args[2] as List<Debt>
            val wageConfig = args[3] as WageConfig
            val alertConfig = args[4] as SpendingAlertConfig
            @Suppress("UNCHECKED_CAST")
            val allTxs = args[5] as List<Transaction>
            @Suppress("UNCHECKED_CAST")
            val occurrences = args[6] as List<BillOccurrenceEntity>

            val currentDate = LocalDate.now()
            val wageEst = WageCalculator.calculateEstimate(wageConfig, paycheckConfig.frequency)
            val baseWageEst = WageCalculator.calculateBaselineEstimate(wageConfig, paycheckConfig.frequency)

            val currentTakeHome = if (wageConfig.autoSyncPaycheckPlanner) {
                wageEst.effectiveTakeHomePay
            } else {
                paycheckConfig.typicalTakeHomePay
            }
            val baselineTakeHome = if (wageConfig.autoSyncPaycheckPlanner) {
                baseWageEst.effectiveTakeHomePay
            } else {
                paycheckConfig.typicalTakeHomePay
            }

            val breakdown = PaycheckCalculator.calculateBreakdown(
                bills = bills,
                debts = debts,
                config = paycheckConfig,
                currentDate = currentDate,
                currentTakeHomePay = currentTakeHome,
                baselineTakeHomePay = baselineTakeHome,
                isCurrentPeriodOvertime = wageEst.overtimeHours > 0.0,
                currentPeriodOvertimeHours = wageEst.overtimeHours
            )

            val anchorPayDate = LocalDate.ofEpochDay(paycheckConfig.anchorPayDateEpochDay)
            val activeCycle = PaycheckCalculator.getActivePayCycle(
                anchorPayDate = anchorPayDate,
                frequency = paycheckConfig.frequency,
                currentDate = currentDate
            )
            val startMs = activeCycle.startDate.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val endMs = activeCycle.endDate.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

            val paidOccurrenceTxIds = occurrences.mapNotNull { it.matchedTransactionId }.toSet()

            // Strictly bounded to the active pay cycle window [startMs, endMs)
            val cycleTxs = allTxs.filter { it.timestampMillis in startMs until endMs }

            // Cleanly filter out fixed obligations (bills, rent, debts, non-discretionary)
            val discretionaryTxs = cycleTxs.filter { tx ->
                !PaycheckCalculator.isFixedObligationTransaction(
                    transaction = tx,
                    bills = bills,
                    debts = debts,
                    paidOccurrenceTxIds = paidOccurrenceTxIds
                )
            }

            // Net discretionary debits against discretionary credits/refunds
            val debits = discretionaryTxs.filter { it.type == TransactionType.DEBIT }.sumOf { it.amount }
            val credits = discretionaryTxs.filter { it.type == TransactionType.CREDIT }.sumOf { it.amount }
            val spentThisCycle = maxOf(0.0, debits - credits)

            PaycheckCalculator.calculateSafeToSpendStatus(
                breakdown = breakdown,
                config = paycheckConfig,
                spentThisCycle = spentThisCycle,
                alertConfig = alertConfig,
                currentDate = currentDate,
                cycleStartDate = activeCycle.startDate,
                nextPayDate = activeCycle.endDate
            )
        }.flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = SafeToSpendStatus.empty()
        )

    val selectedMonthOffset = MutableStateFlow(0)

    fun selectMonthOffset(offset: Int) {
        selectedMonthOffset.value = offset.coerceAtLeast(0)
    }

    private data class OutlookInput(
        val monthOffset: Int,
        val cashBalance: Double,
        val billsList: List<Bill>,
        val debtsList: List<Debt>
    )

    val monthlyOutlook: StateFlow<DashboardMonthlyOutlook> =
        combine(
            combine(selectedMonthOffset, billRepo.currentCashBalance, bills, debts) { offset, cashBalance, b, d ->
                OutlookInput(offset, cashBalance, b, d)
            },
            billRepo.paycheckConfig,
            wageRepo.wageConfig,
            billRepo.allOccurrences
        ) { input, pConfig, wConfig, occurrences ->
            val today = LocalDate.now()
            val wageEst = WageCalculator.calculateEstimate(wConfig, pConfig.frequency)
            val effectiveTakeHome = if (wConfig.autoSyncPaycheckPlanner) wageEst.effectiveTakeHomePay else pConfig.typicalTakeHomePay

            val paidEpochDays = occurrences.filter { it.isPaid }.map { it.dueDateEpochDay }.toSet()

            val outlookResult = PaycheckCalculator.calculateMultiMonthOutlook(
                currentBalance = input.cashBalance,
                bills = input.billsList,
                debts = input.debtsList,
                config = pConfig,
                takeHomePay = effectiveTakeHome,
                targetMonthOffset = input.monthOffset,
                currentDate = today,
                paidOccurrenceEpochDays = paidEpochDays
            )

            DashboardMonthlyOutlook(
                selectedYearMonth = outlookResult.targetYearMonth,
                monthOffset = outlookResult.monthOffset,
                currentAvailableBalance = outlookResult.startingBalance,
                expectedInflows = outlookResult.expectedInflows,
                remainingBills = outlookResult.remainingBills,
                projectedEndOfMonthBalance = outlookResult.projectedEndOfMonthBuffer,
                statusLevel = outlookResult.statusLevel,
                bufferCoverageRatio = outlookResult.bufferCoverageRatio,
                chronologicalEvents = outlookResult.chronologicalEvents,
                immediateNextEvent = outlookResult.immediateNextEvent
            )
        }.flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = DashboardMonthlyOutlook(
                selectedYearMonth = java.time.YearMonth.now(),
                monthOffset = 0,
                currentAvailableBalance = 0.0,
                expectedInflows = 0.0,
                remainingBills = 0.0,
                projectedEndOfMonthBalance = 0.0,
                statusLevel = OutlookStatusLevel.ON_TRACK,
                bufferCoverageRatio = 1.0f,
                chronologicalEvents = emptyList(),
                immediateNextEvent = null
            )
        )

    fun toggleBillPaid(bill: Bill) {
        viewModelScope.launch {
            billRepo.toggleBillPaid(bill)
        }
    }

    fun updateSpendingAlertConfig(config: SpendingAlertConfig) {
        spendingAlertRepo.updateConfig(config)
    }

    fun sendTestSpendingAlert() {
        spendingAlertManager.sendTestAlert()
    }

    // Analytics state
    private val _selectedPeriod = MutableStateFlow(AnalyticsPeriod.THIS_MONTH)
    val selectedPeriod: StateFlow<AnalyticsPeriod> = _selectedPeriod.asStateFlow()

    fun setAnalyticsPeriod(period: AnalyticsPeriod) {
        _selectedPeriod.value = period
    }

    val analyticsReport: StateFlow<AnalyticsReport> =
        combine(transactionRepo.getAllTransactions(), _selectedPeriod) { transactions, period ->
            AnalyticsEngine.generateReport(transactions, period)
        }.flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = AnalyticsEngine.generateReport(emptyList(), AnalyticsPeriod.THIS_MONTH)
        )

    init {
        checkUpdatesOnStartup()
    }

    fun checkUpdatesOnStartup() {
        if (!appUpdateRepo.isAutoCheckEnabled()) return
        viewModelScope.launch {
            val result = appUpdateRepo.checkForUpdate()
            result.onSuccess { info ->
                if (info != null && info.isNewer) {
                    availableUpdate.value = info
                }
            }
        }
    }

    fun openUpdateDialog() {
        val update = availableUpdate.value
        val cached = appUpdateRepo.getCachedApk(update?.versionName)
        if (cached != null) {
            downloadState.value = DownloadState.Success(cached)
        }
        showUpdateDialog.value = true
    }

    fun dismissUpdateDialog() {
        showUpdateDialog.value = false
    }

    fun dismissUpdateBanner() {
        availableUpdate.value = null
    }

    fun startDownload(downloadUrl: String) {
        viewModelScope.launch {
            appUpdateRepo.downloadApk(downloadUrl).collect { state ->
                downloadState.value = state
            }
        }
    }

    val uncategorizedCount: StateFlow<Int> =
        transactionRepo.getUncategorizedTransactions()
            .map { it.size }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = 0
            )

    // Transaction Search & Filter state
    val searchQuery = MutableStateFlow("")
    val selectedCategory = MutableStateFlow<String?>(null)

    val allTransactions: StateFlow<List<Transaction>> =
        transactionRepo.getAllTransactions()
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = emptyList()
            )

    val filteredTransactions: StateFlow<List<Transaction>> =
        combine(allTransactions, searchQuery, selectedCategory) { list, query, category ->
            list.filter { item ->
                val matchesQuery = query.isBlank() ||
                        item.merchant.contains(query, ignoreCase = true) ||
                        item.category.contains(query, ignoreCase = true) ||
                        (item.notes != null && item.notes.contains(query, ignoreCase = true))

                val matchesCategory = category == null || item.category.equals(category, ignoreCase = true)

                matchesQuery && matchesCategory
            }
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    fun onSearchQueryChange(query: String) {
        searchQuery.value = query
    }

    fun onCategorySelect(category: String?) {
        selectedCategory.value = if (selectedCategory.value == category) null else category
    }

    fun updateTransactionCategory(transaction: Transaction, newCategory: String) {
        viewModelScope.launch {
            transactionRepo.updateTransaction(transaction.copy(category = newCategory))
        }
    }

    fun toggleDiscretionary(transaction: Transaction, isDiscretionary: Boolean) {
        viewModelScope.launch {
            transactionRepo.updateTransaction(transaction.copy(isDiscretionary = isDiscretionary))
        }
    }

    fun deleteTransaction(transaction: Transaction) {
        viewModelScope.launch {
            transactionRepo.deleteTransaction(transaction)
        }
    }

    val recentTransactions: StateFlow<List<Transaction>> =
        transactionRepo.getAllTransactions()
            .map { list -> list.take(5) }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = emptyList()
            )

    val categoryTotals: StateFlow<List<CategoryTotal>> =
        transactionRepo.getSpendingTotalByCategory()
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = emptyList()
            )

    private val now = LocalDate.now()

    val monthlySpendTotal: StateFlow<Double> =
        combine(
            transactionRepo.getAllTransactions(),
            billRepo.allOccurrences,
            billRepo.getAllBills()
        ) { allTxs, occurrences, billsList ->
            val now = LocalDate.now()
            val startYm = YearMonth.of(now.year, now.monthValue)
            val startMs = startYm.atDay(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val endMs = startYm.atEndOfMonth().atTime(23, 59, 59).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

            val monthTxs = allTxs.filter { it.type == TransactionType.DEBIT && it.timestampMillis in startMs..endMs }
            val txSpend = monthTxs.sumOf { it.amount }

            val monthStartEpoch = startYm.atDay(1).toEpochDay()
            val monthEndEpoch = startYm.atEndOfMonth().toEpochDay()
            val txIds = monthTxs.map { it.id }.toSet()
            val linkedBillIds = monthTxs.mapNotNull { it.linkedBillId }.toSet()
            val billsMap = billsList.associateBy { it.id }

            // Deduplicate: sum paid bill occurrences that are NOT already accounted for in transactions
            val unlinkedPaidBillSpend = occurrences.filter {
                it.isPaid && it.dueDateEpochDay in monthStartEpoch..monthEndEpoch
            }.filter { occ ->
                val hasMatchingTx = occ.matchedTransactionId != null && txIds.contains(occ.matchedTransactionId)
                val isLinkedViaTx = linkedBillIds.contains(occ.billId)
                !hasMatchingTx && !isLinkedViaTx
            }.sumOf { occ ->
                if (occ.amount > 0.0) occ.amount else (billsMap[occ.billId]?.amount ?: 0.0)
            }

            txSpend + unlinkedPaidBillSpend
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = 0.0
        )

    val totalDebt: StateFlow<Double> =
        debtRepo.getAllDebts()
            .map { debts -> debts.sumOf { it.currentBalance } }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = 0.0
            )

    val showMissingReceiptsBanner = MutableStateFlow(true)

    val transactionsMissingReceipts: StateFlow<List<Transaction>> =
        transactionRepo.getTransactionsMissingReceipts(limit = 6)
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = emptyList()
            )

    fun dismissMissingReceiptsBanner(markAllAsNoReceipt: Boolean = false) {
        showMissingReceiptsBanner.value = false
        if (markAllAsNoReceipt) {
            viewModelScope.launch {
                transactionRepo.markAllMissingAsNoReceipt()
            }
        }
    }

    fun markNoReceiptNeeded(transactionId: String, noReceipt: Boolean = true) {
        viewModelScope.launch {
            transactionRepo.markNoReceiptNeeded(transactionId, noReceipt)
        }
    }

    val netPosition: StateFlow<Double> =
        combine(transactionRepo.getAllTransactions(), totalDebt) { transactions, debt ->
            val totalIncome = transactions.filter { it.type == TransactionType.CREDIT }.sumOf { it.amount }
            val totalExpense = transactions.filter { it.type == TransactionType.DEBIT }.sumOf { it.amount }
            (totalIncome - totalExpense) - debt
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = 0.0
        )

    fun getReceiptItems(transactionId: String): Flow<List<ReceiptItem>> =
        receiptRepo.getReceiptItems(transactionId)

    fun createReceiptCaptureFile(): Pair<File, Uri> =
        receiptRepo.createReceiptCaptureFile()

    suspend fun savePickedImageToInternalStorage(uri: Uri): String =
        receiptRepo.savePickedImageToInternalStorage(uri)

    fun attachReceipt(transactionId: String, imageUriString: String, onDone: ((Result<ParsedReceipt>) -> Unit)? = null) {
        viewModelScope.launch {
            isScanningReceipt.value = true
            try {
                val parsed = receiptRepo.processAndAttachReceipt(imageUriString, transactionId)
                onDone?.invoke(Result.success(parsed))
            } catch (e: Exception) {
                onDone?.invoke(Result.failure(e))
            } finally {
                isScanningReceipt.value = false
            }
        }
    }

    fun addReceiptItem(item: ReceiptItem) {
        viewModelScope.launch { receiptRepo.addReceiptItem(item) }
    }

    fun updateReceiptItem(item: ReceiptItem) {
        viewModelScope.launch { receiptRepo.updateReceiptItem(item) }
    }

    fun deleteReceiptItem(item: ReceiptItem) {
        viewModelScope.launch { receiptRepo.deleteReceiptItem(item) }
    }

    fun removeReceipt(transactionId: String) {
        viewModelScope.launch { receiptRepo.removeReceipt(transactionId) }
    }

    fun linkTransactionToBill(transactionId: String, billId: String) {
        viewModelScope.launch {
            transactionRepo.updateTransactionLinks(
                id = transactionId,
                billId = billId,
                debtId = null,
                isDiscretionary = false,
                noReceiptNeeded = true
            )
            billRepo.markBillPaid(billId, true)
        }
    }

    fun linkTransactionToDebt(transactionId: String, debtId: String, amount: Double) {
        viewModelScope.launch {
            transactionRepo.updateTransactionLinks(
                id = transactionId,
                billId = null,
                debtId = debtId,
                isDiscretionary = false,
                noReceiptNeeded = true
            )
            debtRepo.payDebt(debtId, amount)
        }
    }

    fun unlinkTransactionObligation(transactionId: String) {
        viewModelScope.launch {
            transactionRepo.updateTransactionLinks(
                id = transactionId,
                billId = null,
                debtId = null,
                isDiscretionary = true,
                noReceiptNeeded = false
            )
        }
    }

    fun toggleBillPaid(bill: Bill, targetDate: LocalDate? = null) {
        viewModelScope.launch {
            billRepo.toggleBillPaid(bill, targetDate)
        }
    }

    fun toggleDebtPaid(debt: Debt, targetDate: LocalDate? = null) {
        viewModelScope.launch {
            debtRepo.toggleDebtPaid(debt, targetDate)
        }
    }
}

data class DashboardMonthlyOutlook(
    val selectedYearMonth: java.time.YearMonth = java.time.YearMonth.now(),
    val monthOffset: Int = 0,
    val currentAvailableBalance: Double,
    val expectedInflows: Double,
    val remainingBills: Double,
    val projectedEndOfMonthBalance: Double,
    val statusLevel: OutlookStatusLevel,
    val bufferCoverageRatio: Float,
    val chronologicalEvents: List<MonthlyEventItem>,
    val immediateNextEvent: MonthlyEventItem?
)
