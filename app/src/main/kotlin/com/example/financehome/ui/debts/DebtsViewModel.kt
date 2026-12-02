package com.example.financehome.ui.debts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.financehome.data.model.Bill
import com.example.financehome.data.model.BillOccurrenceEntity
import com.example.financehome.data.model.Debt
import com.example.financehome.data.model.DebtType
import com.example.financehome.data.repository.BillRepository
import com.example.financehome.data.repository.DebtRepository
import com.example.financehome.data.repository.WageRepository
import com.example.financehome.domain.AmortizationRow
import com.example.financehome.domain.DebtCalculator
import com.example.financehome.domain.MultiDebtComparison
import com.example.financehome.domain.PaycheckBreakdown
import com.example.financehome.domain.PaycheckCalculator
import com.example.financehome.domain.PaycheckConfig
import com.example.financehome.domain.WageCalculator
import com.example.financehome.domain.WageConfig
import com.example.financehome.domain.WageEstimate
import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TransactionSource
import com.example.financehome.data.model.TransactionType
import com.example.financehome.data.repository.TransactionRepository
import com.example.financehome.data.repository.SpendingAlertRepository
import com.example.financehome.data.repository.TravelRepository
import com.example.financehome.domain.ObligationType
import com.example.financehome.domain.PayFrequency
import com.example.financehome.domain.SafeToSpendStatus
import com.example.financehome.domain.SpendingAlertConfig
import com.example.financehome.domain.TravelDashboardSummary
import com.example.financehome.service.SpendingAlertManager
import com.example.financehome.data.model.UnrecognizedNotification
import com.example.financehome.data.repository.UnrecognizedNotificationRepository
import com.example.financehome.domain.CycleFilterMode
import com.example.financehome.domain.CycleFilterState
import com.example.financehome.domain.CycleFinancialSummary
import com.example.financehome.domain.DateRangeHelper
import com.example.financehome.domain.isQualifiedSpending
import com.example.financehome.domain.isInternalTransfer
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.math.roundToInt
import java.time.ZoneId
import java.util.Locale
import java.util.UUID
import javax.inject.Inject

data class PayoffSimulation(
    val monthsToPayoff: Int,
    val payoffDateMillis: Long,
    val totalInterest: Double,
    val monthsSaved: Int,
    val interestSaved: Double,
    val amortizationRows: List<AmortizationRow>
)

data class ProjectedScenarioItem(
    val id: String,
    val name: String,
    val originalAmount: Double,
    val simulatedAmount: Double,
    val type: ObligationType,
    val dueDayOfMonth: Int,
    val isEnabled: Boolean = true,
    val isHypothetical: Boolean = false
) {
    val delta: Double get() = simulatedAmount - originalAmount
}

data class ProjectedSummary(
    val totalProjectedMonthlyNeed: Double,
    val totalActualMonthlyNeed: Double,
    val monthlyNeedDelta: Double,
    val projectedIncomePerPaycheck: Double,
    val payFrequency: PayFrequency,
    val neededPerPaycheck: Double,
    val savingsPerPaycheck: Double,
    val projectedMonthlySavings: Double,
    val projectedAnnualSavings: Double,
    val isSurplus: Boolean,
    val deficitPerPaycheck: Double,
    val fixedNutPercentageOfIncome: Double,
    val enabledItemsCount: Int,
    val totalItemsCount: Int,
    val isCustomized: Boolean
)

typealias CashFlowViewModel = DebtsViewModel

@HiltViewModel
class DebtsViewModel @Inject constructor(
    private val debtRepo: DebtRepository,
    private val billRepo: BillRepository,
    private val wageRepo: WageRepository,
    private val transactionRepo: TransactionRepository,
    private val spendingAlertRepo: SpendingAlertRepository,
    private val spendingAlertManager: SpendingAlertManager,
    private val unrecognizedNotificationRepo: UnrecognizedNotificationRepository,
    private val travelRepo: TravelRepository
) : ViewModel() {

    val travelSummary: StateFlow<TravelDashboardSummary> =
        travelRepo.summary
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = TravelDashboardSummary()
            )

    val travelExtraIncomeIncluded: StateFlow<Double> =
        travelRepo.activeIncludedTravelExtraIncome
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = 0.0
            )

    // ── Debts ──────────────────────────────────────────────────────────────────

    val debts: StateFlow<List<Debt>> =
        debtRepo.getAllDebts()
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = emptyList()
            )

    val totalDebt: StateFlow<Double> =
        debts.map { list -> list.sumOf { it.currentBalance } }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = 0.0
            )

    // ── Multi-Debt Payoff Optimizer ──────────────────────────────────────────

    val extraMonthlyPayoffBudget = MutableStateFlow(100.0)

    val multiDebtComparison: StateFlow<MultiDebtComparison> =
        combine(debts, extraMonthlyPayoffBudget) { debtList, extra ->
            DebtCalculator.compareMultiDebtPayoff(debtList, extra)
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = DebtCalculator.compareMultiDebtPayoff(emptyList(), 100.0)
        )

    fun setExtraMonthlyPayoffBudget(amount: Double) {
        extraMonthlyPayoffBudget.value = maxOf(0.0, amount)
    }

    // ── Bills ──────────────────────────────────────────────────────────────────

    val bills: StateFlow<List<Bill>> =
        billRepo.getAllBills()
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = emptyList()
            )

    val occurrences: StateFlow<List<com.example.financehome.data.model.BillOccurrenceEntity>> =
        billRepo.allOccurrences
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = emptyList()
            )

    val totalMonthlyBills: StateFlow<Double> =
        bills.map { list -> list.sumOf { it.amount } }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = 0.0
            )

    val totalMonthlyDebtMinimums: StateFlow<Double> =
        debts.map { list -> list.sumOf { it.minimumPayment } }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = 0.0
            )

    val totalMonthlyFixedNut: StateFlow<Double> =
        combine(totalMonthlyBills, totalMonthlyDebtMinimums) { billsTotal, debtsMinTotal ->
            billsTotal + debtsMinTotal
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = 0.0
        )

    // ── Wage & Hours Worked Tracker ──────────────────────────────────────────

    val wageConfig: StateFlow<WageConfig> =
        wageRepo.wageConfig

    val paycheckConfig: StateFlow<PaycheckConfig> =
        billRepo.paycheckConfig

    val wageEstimate: StateFlow<WageEstimate> =
        combine(wageConfig, paycheckConfig) { wage, payConfig ->
            WageCalculator.calculateEstimate(wage, payConfig.frequency)
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = WageCalculator.calculateEstimate(WageConfig())
        )

    val baselineWageEstimate: StateFlow<WageEstimate> =
        combine(wageConfig, paycheckConfig) { wage, payConfig ->
            WageCalculator.calculateBaselineEstimate(wage, payConfig.frequency)
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = WageCalculator.calculateBaselineEstimate(WageConfig())
        )

    // ── Paycheck Cushion & Allocator ───────────────────────────────────────────

    val paycheckBreakdown: StateFlow<PaycheckBreakdown> =
        combine(
            bills,
            debts,
            paycheckConfig,
            wageEstimate,
            baselineWageEstimate,
            wageConfig,
            travelRepo.activeIncludedTravelExtraIncome
        ) { args ->
            @Suppress("UNCHECKED_CAST")
            val billList = args[0] as List<Bill>
            @Suppress("UNCHECKED_CAST")
            val debtList = args[1] as List<Debt>
            val config = args[2] as PaycheckConfig
            val wageEst = args[3] as WageEstimate
            val baseWageEst = args[4] as WageEstimate
            val wageCfg = args[5] as WageConfig
            val travelExtra = args[6] as Double

            val baseCurrentTakeHome = if (wageCfg.autoSyncPaycheckPlanner) {
                wageEst.effectiveTakeHomePay
            } else {
                config.typicalTakeHomePay
            }
            val currentTakeHome = baseCurrentTakeHome + travelExtra
            val baselineTakeHome = if (wageCfg.autoSyncPaycheckPlanner) {
                baseWageEst.effectiveTakeHomePay
            } else {
                config.typicalTakeHomePay
            }
            PaycheckCalculator.calculateBreakdown(
                bills = billList,
                debts = debtList,
                config = config,
                currentTakeHomePay = currentTakeHome,
                baselineTakeHomePay = baselineTakeHome,
                isCurrentPeriodOvertime = wageEst.overtimeHours > 0.0,
                currentPeriodOvertimeHours = wageEst.overtimeHours
            )
        }.flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = PaycheckCalculator.calculateBreakdown(emptyList(), emptyList(), PaycheckConfig())
        )

    // ── Debt Actions ───────────────────────────────────────────────────────────

    fun addDebt(
        name: String,
        balance: Double,
        aprPercent: Double,
        minimumPayment: Double,
        type: DebtType,
        dueDayOfMonth: Int = 15
    ) {
        viewModelScope.launch {
            val aprFraction = aprPercent / 100.0
            debtRepo.addDebt(
                name = name,
                balance = balance,
                apr = aprFraction,
                minimumPayment = minimumPayment,
                type = type,
                dueDayOfMonth = dueDayOfMonth
            )
        }
    }

    fun updateDebt(debt: Debt) {
        viewModelScope.launch {
            debtRepo.updateDebt(debt)
        }
    }

    fun deleteDebt(debt: Debt) {
        viewModelScope.launch {
            debtRepo.deleteDebt(debt)
        }
    }

    fun toggleDebtPaid(debt: Debt, targetDate: LocalDate? = null) {
        viewModelScope.launch {
            debtRepo.toggleDebtPaid(debt, targetDate)
        }
    }

    fun editDebt(
        id: String,
        name: String,
        currentBalance: Double,
        originalBalance: Double,
        aprPercent: Double,
        minimumPayment: Double,
        dueDayOfMonth: Int,
        type: DebtType
    ) {
        viewModelScope.launch {
            val existing = debts.value.find { it.id == id }
            val createdAt = existing?.createdAtMillis ?: System.currentTimeMillis()
            val isPaid = existing?.isPaidThisMonth ?: false
            val lastPaid = existing?.lastPaidTimestampMillis
            val updated = Debt(
                id = id,
                name = name.trim(),
                originalBalance = originalBalance,
                currentBalance = currentBalance,
                apr = aprPercent / 100.0,
                minimumPayment = minimumPayment,
                type = type,
                createdAtMillis = createdAt,
                dueDayOfMonth = dueDayOfMonth.coerceIn(1, 31),
                isPaidThisMonth = isPaid,
                lastPaidTimestampMillis = lastPaid,
                nextDueDateEpochDay = existing?.nextDueDateEpochDay ?: 0L,
                lastSettledDateEpochDay = existing?.lastSettledDateEpochDay,
                isSynced = false
            )
            debtRepo.updateDebt(updated)
        }
    }

    fun payDebt(debt: Debt, paymentAmount: Double) {
        viewModelScope.launch {
            debtRepo.payDebt(debt.id, paymentAmount)
            val isExtra = paymentAmount > debt.minimumPayment
            val extraFormatted = String.format(Locale.US, "%.2f", paymentAmount - debt.minimumPayment)
            val note = if (isExtra) "Debt Payment ($${extraFormatted} extra)" else "Debt Minimum Payment"
            val tx = Transaction(
                id = UUID.randomUUID().toString(),
                amount = paymentAmount,
                merchant = "${debt.name} Payment",
                category = "Debts",
                type = TransactionType.DEBIT,
                source = TransactionSource.MANUAL,
                timestampMillis = System.currentTimeMillis(),
                rawNotificationText = null,
                notes = note,
                isDiscretionary = false,
                isSynced = false,
                noReceiptNeeded = true,
                linkedDebtId = debt.id
            )
            transactionRepo.insertTransaction(tx)
        }
    }

    fun simulatePayoff(debt: Debt, extraMonthlyPayment: Double): PayoffSimulation {
        val effectivePayment = debt.minimumPayment + extraMonthlyPayment
        val months = DebtCalculator.monthsToPayoff(debt.currentBalance, debt.apr, effectivePayment)
        val payoffDate = DebtCalculator.payoffDateMillis(months)
        val totalInterest = DebtCalculator.totalInterestPaid(debt.currentBalance, debt.apr, effectivePayment)

        val monthsSaved = if (extraMonthlyPayment > 0.0) {
            DebtCalculator.monthsSavedWithExtraPayment(debt.currentBalance, debt.apr, debt.minimumPayment, extraMonthlyPayment)
        } else 0

        val interestSaved = if (extraMonthlyPayment > 0.0) {
            DebtCalculator.interestSavedWithExtraPayment(debt.currentBalance, debt.apr, debt.minimumPayment, extraMonthlyPayment)
        } else 0.0

        val schedule = DebtCalculator.amortizationSchedule(debt.currentBalance, debt.apr, effectivePayment)

        return PayoffSimulation(
            monthsToPayoff = if (months == Double.MAX_VALUE) -1 else months.roundToInt(),
            payoffDateMillis = payoffDate,
            totalInterest = if (totalInterest == Double.MAX_VALUE) 0.0 else totalInterest,
            monthsSaved = monthsSaved,
            interestSaved = interestSaved,
            amortizationRows = schedule
        )
    }

    // ── Bill Actions ───────────────────────────────────────────────────────────

    fun addBill(
        name: String,
        amount: Double,
        dueDayOfMonth: Int,
        category: String,
        isAutoPay: Boolean = false,
        notes: String? = null
    ) {
        viewModelScope.launch {
            billRepo.addBill(name, amount, dueDayOfMonth, category, isAutoPay, notes)
        }
    }

    fun updateBill(bill: Bill) {
        viewModelScope.launch {
            billRepo.updateBill(bill)
        }
    }

    fun deleteBill(bill: Bill) {
        viewModelScope.launch {
            billRepo.deleteBill(bill)
        }
    }

    fun toggleBillPaid(bill: Bill, targetDate: LocalDate? = null) {
        viewModelScope.launch {
            billRepo.toggleBillPaid(bill, targetDate)
        }
    }

    fun payBill(bill: Bill, targetDate: LocalDate? = null) {
        viewModelScope.launch {
            val txId = UUID.randomUUID().toString()
            val dueToSettle = targetDate ?: bill.getEffectiveNextDueDate()
            billRepo.markBillPaidForCycle(bill, dueToSettle = dueToSettle, matchedTxId = txId)
            val tx = Transaction(
                id = txId,
                amount = bill.amount,
                merchant = bill.name,
                category = bill.category.ifEmpty { "Bills" },
                type = TransactionType.DEBIT,
                source = TransactionSource.MANUAL,
                timestampMillis = System.currentTimeMillis(),
                rawNotificationText = null,
                notes = "Bill Payment: ${bill.name}",
                isDiscretionary = false,
                isSynced = false,
                noReceiptNeeded = true,
                linkedBillId = bill.id
            )
            transactionRepo.insertTransaction(tx)
        }
    }

    fun updatePaycheckConfig(config: PaycheckConfig) {
        billRepo.updatePaycheckConfig(config)
    }

    // ── Wage & Hours Actions ──────────────────────────────────────────────────

    fun updateWageConfig(config: WageConfig) {
        wageRepo.updateWageConfig(config)
    }

    fun setHours(week1: Double, week2: Double) {
        wageRepo.setHours(week1, week2)
    }

    fun adjustWeek1Hours(delta: Double) {
        val current = wageConfig.value
        val newH = maxOf(0.0, current.week1Hours + delta)
        wageRepo.setHours(newH, current.week2Hours)
    }

    fun adjustWeek2Hours(delta: Double) {
        val current = wageConfig.value
        val newH = maxOf(0.0, current.week2Hours + delta)
        wageRepo.setHours(current.week1Hours, newH)
    }

    fun verifyPaycheck(actualAmount: Double) {
        wageRepo.verifyPaycheck(actualAmount)
    }

    fun resetPayPeriodHours() {
        wageRepo.resetForNextPayPeriod()
    }

    // ── Safe-to-Spend Real-Time Burn & Alerts ────────────────────────────────────

    val spendingAlertConfig: StateFlow<SpendingAlertConfig> = spendingAlertRepo.config

    val safeToSpendStatus: StateFlow<SafeToSpendStatus> =
        combine(
            paycheckBreakdown,
            paycheckConfig,
            transactionRepo.getAllTransactions(),
            spendingAlertConfig,
            bills,
            debts,
            occurrences
        ) { args ->
            val breakdown = args[0] as PaycheckBreakdown
            val config = args[1] as PaycheckConfig
            @Suppress("UNCHECKED_CAST")
            val allTxs = args[2] as List<Transaction>
            val alertConfig = args[3] as SpendingAlertConfig
            @Suppress("UNCHECKED_CAST")
            val billList = args[4] as List<Bill>
            @Suppress("UNCHECKED_CAST")
            val debtList = args[5] as List<Debt>
            @Suppress("UNCHECKED_CAST")
            val occList = args[6] as List<BillOccurrenceEntity>

            val currentDate = LocalDate.now()
            val anchorPayDate = LocalDate.ofEpochDay(config.anchorPayDateEpochDay)
            val payPeriodRange = DateRangeHelper.getPayPeriodRange(
                anchorPayDate = anchorPayDate,
                frequency = config.frequency,
                currentDate = currentDate
            )

            val paidOccurrenceTxIds = occList.mapNotNull { it.matchedTransactionId }.toSet()

            // Strictly bounded to the active pay cycle window using DateRangeHelper
            val cycleTxs = allTxs.filter { payPeriodRange.containsMillis(it.timestampMillis) }

            // Cleanly filter out fixed obligations (bills, rent, debts, non-discretionary)
            val discretionaryTxs = cycleTxs.filter { tx ->
                !PaycheckCalculator.isFixedObligationTransaction(
                    transaction = tx,
                    bills = billList,
                    debts = debtList,
                    paidOccurrenceTxIds = paidOccurrenceTxIds
                )
            }

            // Net discretionary debits against discretionary credits/refunds using isQualifiedSpending()
            val debits = discretionaryTxs.filter { it.isQualifiedSpending() }.sumOf { it.amount }
            val credits = discretionaryTxs.filter { it.type == TransactionType.CREDIT && !it.isInternalTransfer() }.sumOf { it.amount }
            val spentThisCycle = maxOf(0.0, debits - credits)

            PaycheckCalculator.calculateSafeToSpendStatus(
                breakdown = breakdown,
                config = config,
                spentThisCycle = spentThisCycle,
                alertConfig = alertConfig,
                currentDate = currentDate,
                cycleStartDate = payPeriodRange.startDate,
                nextPayDate = payPeriodRange.endDate
            )
        }.flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = SafeToSpendStatus.empty()
        )

    // ── Granular Cycle Filtering & Financial Summary ───────────────────────────

    val cycleFilterState = MutableStateFlow(CycleFilterState())

    fun setCycleFilterMode(mode: CycleFilterMode) {
        cycleFilterState.value = cycleFilterState.value.copy(mode = mode)
    }

    fun setCustomRange(start: LocalDate, end: LocalDate) {
        cycleFilterState.value = cycleFilterState.value.copy(
            mode = CycleFilterMode.CUSTOM_RANGE,
            customStartDate = start,
            customEndDate = end
        )
    }

    val cycleFinancialSummary: StateFlow<CycleFinancialSummary> =
        combine(
            cycleFilterState,
            paycheckConfig,
            paycheckBreakdown,
            spendingAlertConfig,
            bills,
            debts,
            transactionRepo.getAllTransactions(),
            occurrences,
            wageEstimate
        ) { args ->
            val filterState = args[0] as CycleFilterState
            val config = args[1] as PaycheckConfig
            val breakdown = args[2] as PaycheckBreakdown
            val alertConfig = args[3] as SpendingAlertConfig
            @Suppress("UNCHECKED_CAST")
            val billList = args[4] as List<Bill>
            @Suppress("UNCHECKED_CAST")
            val debtList = args[5] as List<Debt>
            @Suppress("UNCHECKED_CAST")
            val allTxs = args[6] as List<Transaction>
            @Suppress("UNCHECKED_CAST")
            val occList = args[7] as List<BillOccurrenceEntity>
            val wageEst = args[8] as WageEstimate

            val paidOccurrenceTxIds = occList.mapNotNull { it.matchedTransactionId }.toSet()

            PaycheckCalculator.calculateCycleFinancialSummary(
                filterState = filterState,
                paycheckConfig = config,
                breakdown = breakdown,
                alertConfig = alertConfig,
                bills = billList,
                debts = debtList,
                transactions = allTxs,
                paidOccurrenceTxIds = paidOccurrenceTxIds,
                currentDate = LocalDate.now(),
                wageEstimate = wageEst
            )
        }.flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = CycleFinancialSummary.empty()
        )

    // ── Unrecognized Notifications Fallback Queue ──────────────────────────────

    val unrecognizedNotifications: StateFlow<List<UnrecognizedNotification>> =
        unrecognizedNotificationRepo.unresolvedNotifications
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = emptyList()
            )

    val unresolvedNotificationCount: StateFlow<Int> =
        unrecognizedNotificationRepo.unresolvedCount
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = 0
            )

    fun resolveUnrecognizedNotification(id: String) {
        viewModelScope.launch {
            unrecognizedNotificationRepo.markResolved(id)
        }
    }

    fun deleteUnrecognizedNotification(id: String) {
        viewModelScope.launch {
            unrecognizedNotificationRepo.delete(id)
        }
    }

    fun logUnrecognizedAsTransaction(
        notificationId: String,
        amount: Double,
        merchant: String,
        category: String,
        isDiscretionary: Boolean,
        notes: String? = null
    ) {
        viewModelScope.launch {
            transactionRepo.addManualTransaction(
                amount = amount,
                merchant = merchant,
                category = category,
                type = TransactionType.DEBIT,
                notes = notes,
                isDiscretionary = isDiscretionary
            )
            unrecognizedNotificationRepo.markResolved(notificationId)
        }
    }

    fun createRuleFromUnrecognized(
        merchantKeyword: String,
        category: String,
        isDiscretionary: Boolean,
        notificationId: String? = null
    ) {
        viewModelScope.launch {
            transactionRepo.insertRule(
                com.example.financehome.data.model.CategoryRule(
                    id = UUID.randomUUID().toString(),
                    keyword = merchantKeyword.trim(),
                    category = category.trim(),
                    isDiscretionary = isDiscretionary
                )
            )
            if (notificationId != null) {
                unrecognizedNotificationRepo.markResolved(notificationId)
            }
        }
    }

    fun updateSpendingAlertConfig(config: SpendingAlertConfig) {
        spendingAlertRepo.updateConfig(config)
    }

    fun sendTestSpendingAlert() {
        spendingAlertManager.sendTestAlert()
    }

    // ── Projection & What-If Scenario Sandbox ───────────────────────────────────

    private val customScenarioItems = MutableStateFlow<List<ProjectedScenarioItem>?>(null)
    private val customProjectedIncome = MutableStateFlow<Double?>(null)
    private val customProjectedFrequency = MutableStateFlow<PayFrequency?>(null)

    val projectedScenarioItems: StateFlow<List<ProjectedScenarioItem>> =
        combine(bills, debts, customScenarioItems) { billList, debtList, customItems ->
            customItems ?: buildDefaultScenarioItems(billList, debtList)
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    val projectedSummary: StateFlow<ProjectedSummary> =
        combine(
            projectedScenarioItems,
            paycheckConfig,
            wageEstimate,
            wageConfig,
            customProjectedIncome,
            customProjectedFrequency,
            bills,
            debts,
            customScenarioItems
        ) { args ->
            @Suppress("UNCHECKED_CAST")
            val items = args[0] as List<ProjectedScenarioItem>
            val config = args[1] as PaycheckConfig
            val wageEst = args[2] as WageEstimate
            val wageCfg = args[3] as WageConfig
            val customIncome = args[4] as? Double
            val customFreq = args[5] as? PayFrequency
            @Suppress("UNCHECKED_CAST")
            val billList = args[6] as List<Bill>
            @Suppress("UNCHECKED_CAST")
            val debtList = args[7] as List<Debt>
            @Suppress("UNCHECKED_CAST")
            val customItems = args[8] as? List<ProjectedScenarioItem>

            val defaultIncome = if (wageCfg.autoSyncPaycheckPlanner) {
                wageEst.effectiveTakeHomePay
            } else {
                config.typicalTakeHomePay
            }
            val activeIncome = customIncome ?: defaultIncome
            val activeFreq = customFreq ?: config.frequency

            val totalActualMonthlyNeed = billList.sumOf { it.amount } + debtList.sumOf { it.minimumPayment }
            val enabledItems = items.filter { it.isEnabled }
            val totalProjectedMonthlyNeed = enabledItems.sumOf { it.simulatedAmount }
            val monthlyNeedDelta = totalProjectedMonthlyNeed - totalActualMonthlyNeed

            val annualProjectedNeed = totalProjectedMonthlyNeed * 12.0
            val neededPerPaycheck = if (activeFreq.paychecksPerYear > 0) {
                annualProjectedNeed / activeFreq.paychecksPerYear
            } else {
                0.0
            }

            val savingsPerPaycheck = activeIncome - neededPerPaycheck
            val isSurplus = savingsPerPaycheck >= 0.0
            val deficitPerPaycheck = if (isSurplus) 0.0 else -savingsPerPaycheck

            val projectedMonthlySavings = (savingsPerPaycheck * activeFreq.paychecksPerYear) / 12.0
            val projectedAnnualSavings = savingsPerPaycheck * activeFreq.paychecksPerYear

            val monthlyIncome = (activeIncome * activeFreq.paychecksPerYear) / 12.0
            val fixedNutPercentageOfIncome = if (monthlyIncome > 0.0) {
                (totalProjectedMonthlyNeed / monthlyIncome) * 100.0
            } else {
                0.0
            }

            val isCustomized = customItems != null ||
                    customIncome != null ||
                    customFreq != null

            ProjectedSummary(
                totalProjectedMonthlyNeed = totalProjectedMonthlyNeed,
                totalActualMonthlyNeed = totalActualMonthlyNeed,
                monthlyNeedDelta = monthlyNeedDelta,
                projectedIncomePerPaycheck = activeIncome,
                payFrequency = activeFreq,
                neededPerPaycheck = neededPerPaycheck,
                savingsPerPaycheck = savingsPerPaycheck,
                projectedMonthlySavings = projectedMonthlySavings,
                projectedAnnualSavings = projectedAnnualSavings,
                isSurplus = isSurplus,
                deficitPerPaycheck = deficitPerPaycheck,
                fixedNutPercentageOfIncome = fixedNutPercentageOfIncome,
                enabledItemsCount = enabledItems.size,
                totalItemsCount = items.size,
                isCustomized = isCustomized
            )
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = ProjectedSummary(
                totalProjectedMonthlyNeed = 0.0,
                totalActualMonthlyNeed = 0.0,
                monthlyNeedDelta = 0.0,
                projectedIncomePerPaycheck = 0.0,
                payFrequency = PayFrequency.BI_WEEKLY,
                neededPerPaycheck = 0.0,
                savingsPerPaycheck = 0.0,
                projectedMonthlySavings = 0.0,
                projectedAnnualSavings = 0.0,
                isSurplus = true,
                deficitPerPaycheck = 0.0,
                fixedNutPercentageOfIncome = 0.0,
                enabledItemsCount = 0,
                totalItemsCount = 0,
                isCustomized = false
            )
        )

    private fun buildDefaultScenarioItems(
        billList: List<Bill>,
        debtList: List<Debt>
    ): List<ProjectedScenarioItem> {
        val billItems = billList.map { bill ->
            ProjectedScenarioItem(
                id = "bill_${bill.id}",
                name = bill.name,
                originalAmount = bill.amount,
                simulatedAmount = bill.amount,
                type = ObligationType.BILL,
                dueDayOfMonth = bill.dueDayOfMonth,
                isEnabled = true,
                isHypothetical = false
            )
        }
        val debtItems = debtList.map { debt ->
            ProjectedScenarioItem(
                id = "debt_${debt.id}",
                name = debt.name,
                originalAmount = debt.minimumPayment,
                simulatedAmount = debt.minimumPayment,
                type = ObligationType.DEBT,
                dueDayOfMonth = debt.dueDayOfMonth,
                isEnabled = true,
                isHypothetical = false
            )
        }
        return (billItems + debtItems).sortedWith(compareBy({ it.dueDayOfMonth }, { it.name }))
    }

    private fun ensureCustomScenarioItems(): MutableList<ProjectedScenarioItem> {
        val current = customScenarioItems.value
        return if (current != null) {
            current.toMutableList()
        } else {
            buildDefaultScenarioItems(bills.value, debts.value).toMutableList()
        }
    }

    fun updateProjectedIncome(newIncome: Double) {
        customProjectedIncome.value = maxOf(0.0, newIncome)
    }

    fun updateProjectedFrequency(freq: PayFrequency) {
        customProjectedFrequency.value = freq
    }

    fun updateScenarioItemAmount(id: String, newAmount: Double) {
        val list = ensureCustomScenarioItems()
        val index = list.indexOfFirst { it.id == id }
        if (index >= 0) {
            list[index] = list[index].copy(simulatedAmount = maxOf(0.0, newAmount))
            customScenarioItems.value = list
        }
    }

    fun toggleScenarioItemEnabled(id: String) {
        val list = ensureCustomScenarioItems()
        val index = list.indexOfFirst { it.id == id }
        if (index >= 0) {
            list[index] = list[index].copy(isEnabled = !list[index].isEnabled)
            customScenarioItems.value = list
        }
    }

    fun addHypotheticalItem(name: String, amount: Double, type: ObligationType, dueDay: Int = 1) {
        val list = ensureCustomScenarioItems()
        list.add(
            ProjectedScenarioItem(
                id = "hypo_${UUID.randomUUID()}",
                name = name.ifBlank { "Hypothetical Expense" },
                originalAmount = 0.0,
                simulatedAmount = maxOf(0.0, amount),
                type = type,
                dueDayOfMonth = dueDay.coerceIn(1, 31),
                isEnabled = true,
                isHypothetical = true
            )
        )
        customScenarioItems.value = list
    }

    fun removeHypotheticalItem(id: String) {
        val list = ensureCustomScenarioItems()
        val removed = list.removeAll { it.id == id }
        if (removed) {
            customScenarioItems.value = list
        }
    }

    fun resetScenarioToActuals() {
        customScenarioItems.value = null
        customProjectedIncome.value = null
        customProjectedFrequency.value = null
    }
}

