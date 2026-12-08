package com.example.financehome.ui.debts

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.financehome.data.model.Bill
import com.example.financehome.data.model.BillOccurrenceEntity
import com.example.financehome.data.model.BillRecurrence
import com.example.financehome.data.model.CategoryRule
import com.example.financehome.data.model.Debt
import com.example.financehome.data.model.ShiftStatus
import com.example.financehome.data.model.TimePunchEntity
import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TransactionSource
import com.example.financehome.data.model.TransactionType
import com.example.financehome.data.model.UnrecognizedNotification
import com.example.financehome.data.repository.BillRepository
import com.example.financehome.data.repository.DebtRepository
import com.example.financehome.data.repository.SpendingAlertRepository
import com.example.financehome.data.repository.TransactionRepository
import com.example.financehome.data.repository.TravelRepository
import com.example.financehome.data.repository.UnrecognizedNotificationRepository
import com.example.financehome.data.repository.WageRepository
import com.example.financehome.domain.AmortizationRow
import com.example.financehome.domain.CycleFilterMode
import com.example.financehome.domain.CycleFilterState
import com.example.financehome.domain.CycleFinancialSummary
import com.example.financehome.domain.DateRangeHelper
import com.example.financehome.domain.DebtCalculator
import com.example.financehome.domain.MultiDebtComparison
import com.example.financehome.domain.ObligationInsightsCalculator
import com.example.financehome.domain.ObligationType
import com.example.financehome.domain.PayFrequency
import com.example.financehome.domain.PayPeriodTravelCompensation
import com.example.financehome.domain.PaycheckBreakdown
import com.example.financehome.domain.PaycheckCalculator
import com.example.financehome.domain.PaycheckConfig
import com.example.financehome.domain.PayoffStrategy
import com.example.financehome.domain.SafeToSpendStatus
import com.example.financehome.domain.SpendingAlertConfig
import com.example.financehome.domain.TravelCalculator
import com.example.financehome.domain.TravelDashboardSummary
import com.example.financehome.domain.WageCalculator
import com.example.financehome.domain.WageConfig
import com.example.financehome.domain.WageEstimate
import com.example.financehome.domain.isInternalTransfer
import com.example.financehome.domain.isQualifiedSpending
import com.example.financehome.service.SpendingAlertManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import kotlin.math.roundToInt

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

    private val cycleFilterState = MutableStateFlow(CycleFilterState())
    private val customScenarioItems = MutableStateFlow<List<ProjectedScenarioItem>?>(null)
    private val customProjectedIncome = MutableStateFlow<Double?>(null)
    private val customProjectedFrequency = MutableStateFlow<PayFrequency?>(null)

    private val obligationsGroupFlow = combine(
        billRepo.getAllBills(),
        debtRepo.getAllDebts(),
        billRepo.allOccurrences,
        billRepo.extraPayoffBudget,
        billRepo.preferredPayoffStrategy
    ) { bills, debts, occurrences, extraBudget, payoffStrategy ->
        val totalDebt = debts.sumOf { it.currentBalance }
        val totalMonthlyBills = bills.sumOf { it.monthlyEquivalentAmount() }
        val totalMonthlyDebtMins = debts.filter { it.currentBalance > 0.01 }.sumOf { it.minimumPayment }
        ObligationsGroupSnapshot(
            bills = bills,
            debts = debts,
            occurrences = occurrences,
            totalDebt = totalDebt,
            totalMonthlyBills = totalMonthlyBills,
            totalMonthlyDebtMinimums = totalMonthlyDebtMins,
            totalMonthlyFixedNut = totalMonthlyBills + totalMonthlyDebtMins,
            extraMonthlyPayoffBudget = extraBudget,
            selectedPayoffStrategy = payoffStrategy,
            multiDebtComparison = DebtCalculator.compareMultiDebtPayoff(debts, extraBudget)
        )
    }

    private val payGroupFlow = combine(
        combine(billRepo.paycheckConfig, billRepo.currentCashBalance) { cfg, bal -> cfg to bal },
        combine(wageRepo.wageConfig, wageRepo.allTimePunches) { wCfg, punches -> wCfg to punches },
        combine(travelRepo.travelWeeks, travelRepo.travelPayConfig) { w, c -> w to c },
        travelRepo.summary,
        spendingAlertRepo.config
    ) { payPair, wagePair, travelPair, travelSum, alertCfg ->
        val (pConfig, cashBalance) = payPair
        val (wConfig, punches) = wagePair
        val currentDate = LocalDate.now()
        val nowMillis = System.currentTimeMillis()
        val workPeriod = PaycheckCalculator.getActiveWorkPeriod(pConfig, currentDate)
        val travelComp = TravelCalculator.calculatePayPeriodCompensation(
            weeks = travelPair.first,
            config = travelPair.second,
            cycleStartDate = workPeriod.startDate,
            cycleEndDate = workPeriod.endDate
        )
        val activeShift = punches.firstOrNull { ShiftStatus.fromString(it.status) != ShiftStatus.CLOCKED_OUT }
        val todayEpoch = currentDate.toEpochDay()
        val todayWorkedHours = (punches.filter { it.shiftDateEpochDay == todayEpoch }
            .sumOf { wageRepo.computeNetWorkedMillis(it, nowMillis) } / 3_600_000.0 * 100.0).roundToInt() / 100.0
        val cycleStartEpoch = workPeriod.startDate.toEpochDay()
        val cycleEndEpoch = workPeriod.endDate.toEpochDay()
        val cycleWorkedHours = (punches.filter { it.shiftDateEpochDay in cycleStartEpoch until cycleEndEpoch }
            .sumOf { wageRepo.computeNetWorkedMillis(it, nowMillis) } / 3_600_000.0 * 100.0).roundToInt() / 100.0
        val shiftHistoryGroups = WageCalculator.partitionPunchesByPayPeriod(
            punches = punches,
            paycheckConfig = pConfig,
            wageConfig = wConfig,
            currentDate = currentDate,
            computeNetWorkedMillis = { wageRepo.computeNetWorkedMillis(it, nowMillis) }
        )
        PayGroupSnapshot(
            paycheckConfig = pConfig,
            currentCashBalance = cashBalance,
            wageConfig = wConfig,
            wageEstimate = WageCalculator.calculateEstimate(wConfig, pConfig.frequency),
            baselineWageEstimate = WageCalculator.calculateBaselineEstimate(wConfig, pConfig.frequency),
            travelCompensation = travelComp,
            travelExtraIncomeIncluded = travelComp.totalExtraIncome,
            travelSummary = travelSum,
            spendingAlertConfig = alertCfg,
            timePunches = punches,
            shiftHistoryGroups = shiftHistoryGroups,
            activeShift = activeShift,
            todayWorkedHours = todayWorkedHours,
            cycleWorkedHours = cycleWorkedHours
        )
    }

    private val notificationsGroupFlow = combine(
        unrecognizedNotificationRepo.unresolvedNotifications,
        unrecognizedNotificationRepo.unresolvedCount
    ) { list, count ->
        list to count
    }

    private val scenarioControlsFlow = combine(
        customScenarioItems,
        customProjectedIncome,
        customProjectedFrequency
    ) { items, income, freq ->
        Triple(items, income, freq)
    }

    val uiState: StateFlow<DebtsCashFlowUiState> =
        combine(
            obligationsGroupFlow,
            payGroupFlow,
            transactionRepo.getAllTransactions(),
            cycleFilterState,
            notificationsGroupFlow,
            scenarioControlsFlow
        ) { args ->
            val ob = args[0] as ObligationsGroupSnapshot
            val pay = args[1] as PayGroupSnapshot
            @Suppress("UNCHECKED_CAST")
            val allTxs = args[2] as List<Transaction>
            val filterState = args[3] as CycleFilterState
            @Suppress("UNCHECKED_CAST")
            val notifPair = args[4] as Pair<List<UnrecognizedNotification>, Int>
            @Suppress("UNCHECKED_CAST")
            val scenCtrl = args[5] as Triple<List<ProjectedScenarioItem>?, Double?, PayFrequency?>

            val currentDate = LocalDate.now()
            val pConfig = pay.paycheckConfig
            val wConfig = pay.wageConfig
            val wageEst = pay.wageEstimate
            val baseWageEst = pay.baselineWageEstimate

            val baseCurrentTakeHome = if (wConfig.autoSyncPaycheckPlanner) {
                wageEst.effectiveTakeHomePay
            } else {
                pConfig.typicalTakeHomePay
            }
            val currentTakeHome = baseCurrentTakeHome + pay.travelExtraIncomeIncluded
            val baselineTakeHome = if (wConfig.autoSyncPaycheckPlanner) {
                baseWageEst.effectiveTakeHomePay
            } else {
                pConfig.typicalTakeHomePay
            }

            val bufferCushion = (pay.currentCashBalance - pay.spendingAlertConfig.lowCushionThreshold)
                .coerceAtLeast(0.0)
            val breakdown = PaycheckCalculator.calculateBreakdown(
                bills = ob.bills,
                debts = ob.debts,
                config = pConfig,
                currentDate = currentDate,
                currentTakeHomePay = currentTakeHome,
                baselineTakeHomePay = baselineTakeHome,
                isCurrentPeriodOvertime = wageEst.overtimeHours > 0.0,
                currentPeriodOvertimeHours = wageEst.overtimeHours,
                availableCashBuffer = bufferCushion,
                occurrences = ob.occurrences,
                wageEstimate = if (wConfig.autoSyncPaycheckPlanner) wageEst else null,
                travelCompensation = pay.travelCompensation
            )

            val anchorPayDate = LocalDate.ofEpochDay(pConfig.anchorPayDateEpochDay)
            val payPeriodRange = DateRangeHelper.getPayPeriodRange(
                anchorPayDate = anchorPayDate,
                frequency = pConfig.frequency,
                currentDate = currentDate
            )
            val cycleStartMs = payPeriodRange.startDate.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val cycleEndMs = payPeriodRange.endDate.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val paidOccurrenceTxIds = ob.occurrences.mapNotNull { it.matchedTransactionId }.toSet()

            val cycleTxs = allTxs.filter { it.timestampMillis in cycleStartMs until cycleEndMs }
            val discretionaryTxs = cycleTxs.filter { tx ->
                !PaycheckCalculator.isFixedObligationTransaction(tx, ob.bills, ob.debts, paidOccurrenceTxIds)
            }
            val debits = discretionaryTxs.filter { it.isQualifiedSpending() }.sumOf { it.amount }
            val credits = discretionaryTxs.filter { it.type == TransactionType.CREDIT && !it.isInternalTransfer() }.sumOf { it.amount }
            val spentThisCycle = maxOf(0.0, debits - credits)

            val safeToSpend = PaycheckCalculator.calculateSafeToSpendStatus(
                breakdown = breakdown,
                config = pConfig,
                spentThisCycle = spentThisCycle,
                alertConfig = pay.spendingAlertConfig,
                currentDate = currentDate,
                cycleStartDate = payPeriodRange.startDate,
                nextPayDate = payPeriodRange.endDate,
                currentCashBalance = pay.currentCashBalance,
                availableBufferCushion = bufferCushion
            )

            val cycleSummary = PaycheckCalculator.calculateCycleFinancialSummary(
                filterState = filterState,
                paycheckConfig = pConfig,
                breakdown = breakdown,
                alertConfig = pay.spendingAlertConfig,
                bills = ob.bills,
                debts = ob.debts,
                transactions = allTxs,
                paidOccurrenceTxIds = paidOccurrenceTxIds,
                currentDate = currentDate,
                wageEstimate = wageEst,
                occurrences = ob.occurrences,
                availableBufferCushion = bufferCushion
            )

            val scenarioItems = scenCtrl.first ?: buildDefaultScenarioItems(ob.bills, ob.debts)
            val activeIncome = scenCtrl.second ?: baseCurrentTakeHome
            val activeFreq = scenCtrl.third ?: pConfig.frequency
            val enabledItems = scenarioItems.filter { it.isEnabled }
            val totalProjectedMonthlyNeed = enabledItems.sumOf { it.simulatedAmount }
            val totalActualMonthlyNeed = ob.totalMonthlyFixedNut
            val neededPerPaycheck = if (activeFreq.paychecksPerYear > 0) {
                (totalProjectedMonthlyNeed * 12.0) / activeFreq.paychecksPerYear
            } else 0.0
            val savingsPerPaycheck = activeIncome - neededPerPaycheck
            val isSurplus = savingsPerPaycheck >= 0.0
            val monthlyIncome = (activeIncome * activeFreq.paychecksPerYear) / 12.0

            val projectedSummary = ProjectedSummary(
                totalProjectedMonthlyNeed = totalProjectedMonthlyNeed,
                totalActualMonthlyNeed = totalActualMonthlyNeed,
                monthlyNeedDelta = totalProjectedMonthlyNeed - totalActualMonthlyNeed,
                projectedIncomePerPaycheck = activeIncome,
                payFrequency = activeFreq,
                neededPerPaycheck = neededPerPaycheck,
                savingsPerPaycheck = savingsPerPaycheck,
                projectedMonthlySavings = (savingsPerPaycheck * activeFreq.paychecksPerYear) / 12.0,
                projectedAnnualSavings = savingsPerPaycheck * activeFreq.paychecksPerYear,
                isSurplus = isSurplus,
                deficitPerPaycheck = if (isSurplus) 0.0 else -savingsPerPaycheck,
                fixedNutPercentageOfIncome = if (monthlyIncome > 0.0) (totalProjectedMonthlyNeed / monthlyIncome) * 100.0 else 0.0,
                enabledItemsCount = enabledItems.size,
                totalItemsCount = scenarioItems.size,
                isCustomized = scenCtrl.first != null || scenCtrl.second != null || scenCtrl.third != null
            )

            val (billStatuses, debtStatuses, obligationsSummary) = ObligationInsightsCalculator.computeAllInsights(
                bills = ob.bills,
                debts = ob.debts,
                occurrences = ob.occurrences,
                paycheckConfig = pConfig,
                paycheckBreakdown = breakdown,
                strategy = ob.selectedPayoffStrategy,
                currentDate = currentDate
            )
            val billPaymentHistory = ObligationInsightsCalculator.buildBillPaymentHistory(
                bills = ob.bills,
                occurrences = ob.occurrences,
                transactions = allTxs
            )
            val debtPaymentHistory = ObligationInsightsCalculator.buildDebtPaymentHistory(
                debts = ob.debts,
                transactions = allTxs
            )

            DebtsCashFlowUiState(
                debts = ob.debts,
                totalDebt = ob.totalDebt,
                extraMonthlyPayoffBudget = ob.extraMonthlyPayoffBudget,
                selectedPayoffStrategy = ob.selectedPayoffStrategy,
                multiDebtComparison = ob.multiDebtComparison,
                bills = ob.bills,
                occurrences = ob.occurrences,
                billStatuses = billStatuses,
                debtStatuses = debtStatuses,
                obligationsSummary = obligationsSummary,
                billPaymentHistory = billPaymentHistory,
                debtPaymentHistory = debtPaymentHistory,
                totalMonthlyBills = ob.totalMonthlyBills,
                totalMonthlyDebtMinimums = ob.totalMonthlyDebtMinimums,
                totalMonthlyFixedNut = ob.totalMonthlyFixedNut,
                paycheckConfig = pConfig,
                wageConfig = wConfig,
                wageEstimate = wageEst,
                baselineWageEstimate = baseWageEst,
                paycheckBreakdown = breakdown,
                spendingAlertConfig = pay.spendingAlertConfig,
                safeToSpendStatus = safeToSpend,
                cycleFilterState = filterState,
                cycleFinancialSummary = cycleSummary,
                travelSummary = pay.travelSummary,
                travelCompensation = pay.travelCompensation,
                travelExtraIncomeIncluded = pay.travelExtraIncomeIncluded,
                timePunches = pay.timePunches,
                shiftHistoryGroups = pay.shiftHistoryGroups,
                activeShift = pay.activeShift,
                todayWorkedHours = pay.todayWorkedHours,
                cycleWorkedHours = pay.cycleWorkedHours,
                unrecognizedNotifications = notifPair.first,
                unresolvedNotificationCount = notifPair.second,
                projectedScenarioItems = scenarioItems,
                projectedSummary = projectedSummary
            )
        }
            .flowOn(Dispatchers.Default)
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = DebtsCashFlowUiState()
            )

    fun onEvent(event: DebtsCashFlowUiEvent) {
        when (event) {
            is DebtsCashFlowUiEvent.SetExtraMonthlyPayoffBudget -> {
                billRepo.updateExtraPayoffBudget(maxOf(0.0, event.amount))
            }
            is DebtsCashFlowUiEvent.SetPayoffStrategy -> {
                billRepo.updatePayoffStrategy(event.strategy)
            }
            is DebtsCashFlowUiEvent.AddDebt -> viewModelScope.launch {
                debtRepo.addDebt(
                    name = event.name,
                    balance = event.balance,
                    apr = event.aprPercent / 100.0,
                    minimumPayment = event.minimumPayment,
                    type = event.type,
                    dueDayOfMonth = event.dueDayOfMonth
                )
            }
            is DebtsCashFlowUiEvent.UpdateDebt -> viewModelScope.launch { debtRepo.updateDebt(event.debt) }
            is DebtsCashFlowUiEvent.DeleteDebt -> viewModelScope.launch { debtRepo.deleteDebt(event.debt) }
            is DebtsCashFlowUiEvent.ToggleDebtPaid -> viewModelScope.launch { debtRepo.toggleDebtPaid(event.debt, event.targetDate) }
            is DebtsCashFlowUiEvent.EditDebt -> editDebtInternal(event)
            is DebtsCashFlowUiEvent.PayDebt -> payDebtInternal(event.debt, event.paymentAmount, event.targetDate)
            is DebtsCashFlowUiEvent.AddBill -> viewModelScope.launch {
                billRepo.addBill(
                    name = event.name,
                    amount = event.amount,
                    dueDayOfMonth = event.dueDayOfMonth,
                    category = event.category,
                    isAutoPay = event.isAutoPay,
                    notes = event.notes,
                    recurrence = event.recurrence,
                    nextDueDateEpochDay = event.nextDueDateEpochDay
                )
            }
            is DebtsCashFlowUiEvent.EditBill -> editBillInternal(event)
            is DebtsCashFlowUiEvent.UpdateBill -> viewModelScope.launch { billRepo.updateBill(event.bill) }
            is DebtsCashFlowUiEvent.DeleteBill -> viewModelScope.launch { billRepo.deleteBill(event.bill) }
            is DebtsCashFlowUiEvent.ToggleBillPaid -> viewModelScope.launch { billRepo.toggleBillPaid(event.bill, event.targetDate) }
            is DebtsCashFlowUiEvent.PayBill -> payBillInternal(
                bill = event.bill,
                targetDate = event.targetDate,
                paymentAmount = event.paymentAmount,
                updateRecurringAmount = event.updateRecurringAmount
            )
            is DebtsCashFlowUiEvent.UpdatePaycheckConfig -> {
                val previous = billRepo.paycheckConfig.value
                billRepo.updatePaycheckConfig(event.config)
                viewModelScope.launch {
                    wageRepo.resyncAfterPayScheduleChange(previous, event.config)
                }
            }
            is DebtsCashFlowUiEvent.UpdateWageConfig -> viewModelScope.launch { wageRepo.saveWageConfig(event.config) }
            is DebtsCashFlowUiEvent.SetHours -> {
                wageRepo.setHours(event.week1, event.week2)
                viewModelScope.launch { wageRepo.persistActiveWageSnapshot() }
            }
            is DebtsCashFlowUiEvent.AdjustWeek1Hours -> {
                val cfg = wageRepo.wageConfig.value
                wageRepo.setHours(cfg.week1Hours + event.delta, cfg.week2Hours)
                viewModelScope.launch { wageRepo.persistActiveWageSnapshot() }
            }
            is DebtsCashFlowUiEvent.AdjustWeek2Hours -> {
                val cfg = wageRepo.wageConfig.value
                wageRepo.setHours(cfg.week1Hours, cfg.week2Hours + event.delta)
                viewModelScope.launch { wageRepo.persistActiveWageSnapshot() }
            }
            is DebtsCashFlowUiEvent.SetWeekHoursDirect -> {
                val cfg = wageRepo.wageConfig.value
                val clamped = maxOf(0.0, event.workedHours)
                if (event.weekNumber == 1) {
                    wageRepo.setHours(clamped, cfg.week2Hours)
                } else {
                    wageRepo.setHours(cfg.week1Hours, clamped)
                }
                viewModelScope.launch { wageRepo.persistActiveWageSnapshot() }
            }
            is DebtsCashFlowUiEvent.SetWeekHolidayInputs -> {
                if (event.weekNumber == 1) {
                    wageRepo.setHolidayInputs(
                        week1HolidayHours = event.holidayHours,
                        week1HolidayBonusAmount = event.holidayBonusAmount
                    )
                } else {
                    wageRepo.setHolidayInputs(
                        week2HolidayHours = event.holidayHours,
                        week2HolidayBonusAmount = event.holidayBonusAmount
                    )
                }
                viewModelScope.launch { wageRepo.persistActiveWageSnapshot() }
            }
            DebtsCashFlowUiEvent.AdvanceShiftPunch -> viewModelScope.launch {
                wageRepo.advanceShiftPunch(billRepo.paycheckConfig.value)
            }
            is DebtsCashFlowUiEvent.SaveManualShiftPunch -> viewModelScope.launch {
                wageRepo.saveManualTimePunch(
                    punch = event.punch,
                    paycheckConfig = billRepo.paycheckConfig.value,
                    activePeriodReferenceDate = LocalDate.now()
                )
            }
            is DebtsCashFlowUiEvent.DeleteShiftPunch -> viewModelScope.launch {
                wageRepo.deleteTimePunch(
                    punch = event.punch,
                    paycheckConfig = billRepo.paycheckConfig.value,
                    activePeriodReferenceDate = LocalDate.now()
                )
            }
            is DebtsCashFlowUiEvent.SavePreviousPayPeriodHours -> viewModelScope.launch {
                wageRepo.savePreviousPayPeriodHours(
                    period = event.period,
                    week1Hours = event.week1Hours,
                    week2Hours = event.week2Hours,
                    paycheckConfig = billRepo.paycheckConfig.value,
                    notes = event.notes,
                    week1HolidayHours = event.week1HolidayHours,
                    week1HolidayPayAmount = event.week1HolidayPayAmount,
                    week1SickHours = event.week1SickHours,
                    week1SickPayAmount = event.week1SickPayAmount,
                    week2HolidayHours = event.week2HolidayHours,
                    week2HolidayPayAmount = event.week2HolidayPayAmount,
                    week2SickHours = event.week2SickHours,
                    week2SickPayAmount = event.week2SickPayAmount
                )
            }
            DebtsCashFlowUiEvent.ResetActiveShift -> viewModelScope.launch {
                wageRepo.resetActiveShift()
            }
            is DebtsCashFlowUiEvent.VerifyPaycheck -> {
                wageRepo.verifyPaycheck(event.actualAmount)
            }
            DebtsCashFlowUiEvent.ResetPayPeriodHours -> wageRepo.resetForNextPayPeriod()
            is DebtsCashFlowUiEvent.SetCycleFilterMode -> {
                cycleFilterState.value = cycleFilterState.value.copy(mode = event.mode)
            }
            is DebtsCashFlowUiEvent.SetCustomCycleRange -> {
                cycleFilterState.value = cycleFilterState.value.copy(
                    mode = CycleFilterMode.CUSTOM_RANGE,
                    customStartDate = event.start,
                    customEndDate = event.end
                )
            }
            is DebtsCashFlowUiEvent.ResolveUnrecognizedNotification -> viewModelScope.launch {
                unrecognizedNotificationRepo.markResolved(event.id)
            }
            is DebtsCashFlowUiEvent.DeleteUnrecognizedNotification -> viewModelScope.launch {
                unrecognizedNotificationRepo.delete(event.id)
            }
            is DebtsCashFlowUiEvent.LogUnrecognizedAsTransaction -> viewModelScope.launch {
                transactionRepo.addManualTransaction(
                    amount = event.amount,
                    merchant = event.merchant,
                    category = event.category,
                    type = TransactionType.DEBIT,
                    notes = event.notes,
                    isDiscretionary = event.isDiscretionary
                )
                unrecognizedNotificationRepo.markResolved(event.notificationId)
            }
            is DebtsCashFlowUiEvent.CreateRuleFromUnrecognized -> viewModelScope.launch {
                transactionRepo.insertRule(
                    CategoryRule(
                        id = UUID.randomUUID().toString(),
                        keyword = event.merchantKeyword.trim(),
                        category = event.category.trim(),
                        isDiscretionary = event.isDiscretionary
                    )
                )
                if (event.notificationId != null) {
                    unrecognizedNotificationRepo.markResolved(event.notificationId)
                }
            }
            is DebtsCashFlowUiEvent.UpdateSpendingAlertConfig -> spendingAlertRepo.updateConfig(event.config)
            DebtsCashFlowUiEvent.SendTestSpendingAlert -> spendingAlertManager.sendTestAlert()
            is DebtsCashFlowUiEvent.UpdateProjectedIncome -> customProjectedIncome.value = maxOf(0.0, event.newIncome)
            is DebtsCashFlowUiEvent.UpdateProjectedFrequency -> customProjectedFrequency.value = event.frequency
            is DebtsCashFlowUiEvent.UpdateScenarioItemAmount -> {
                val list = ensureCustomScenarioItems()
                val index = list.indexOfFirst { it.id == event.id }
                if (index >= 0) {
                    list[index] = list[index].copy(simulatedAmount = maxOf(0.0, event.newAmount))
                    customScenarioItems.value = list
                }
            }
            is DebtsCashFlowUiEvent.ToggleScenarioItemEnabled -> {
                val list = ensureCustomScenarioItems()
                val index = list.indexOfFirst { it.id == event.id }
                if (index >= 0) {
                    list[index] = list[index].copy(isEnabled = !list[index].isEnabled)
                    customScenarioItems.value = list
                }
            }
            is DebtsCashFlowUiEvent.AddHypotheticalItem -> {
                val list = ensureCustomScenarioItems()
                list.add(
                    ProjectedScenarioItem(
                        id = "hypo_${UUID.randomUUID()}",
                        name = event.name.ifBlank { "Hypothetical Expense" },
                        originalAmount = 0.0,
                        simulatedAmount = maxOf(0.0, event.amount),
                        type = event.type,
                        dueDayOfMonth = event.dueDay.coerceIn(1, 31),
                        isEnabled = true,
                        isHypothetical = true
                    )
                )
                customScenarioItems.value = list
            }
            is DebtsCashFlowUiEvent.RemoveHypotheticalItem -> {
                val list = ensureCustomScenarioItems()
                if (list.removeAll { it.id == event.id }) {
                    customScenarioItems.value = list
                }
            }
            DebtsCashFlowUiEvent.ResetScenarioToActuals -> {
                customScenarioItems.value = null
                customProjectedIncome.value = null
                customProjectedFrequency.value = null
            }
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

    private fun editDebtInternal(event: DebtsCashFlowUiEvent.EditDebt) {
        viewModelScope.launch {
            val existing = debtRepo.getDebtById(event.id) ?: uiState.value.debts.find { it.id == event.id }
            val updated = Debt(
                id = event.id,
                name = event.name.trim(),
                originalBalance = event.originalBalance,
                currentBalance = event.currentBalance,
                apr = event.aprPercent / 100.0,
                minimumPayment = event.minimumPayment,
                type = event.type,
                createdAtMillis = existing?.createdAtMillis ?: System.currentTimeMillis(),
                dueDayOfMonth = event.dueDayOfMonth.coerceIn(1, 31),
                isPaidThisMonth = existing?.isPaidThisMonth ?: false,
                lastPaidTimestampMillis = existing?.lastPaidTimestampMillis,
                nextDueDateEpochDay = existing?.nextDueDateEpochDay ?: 0L,
                lastSettledDateEpochDay = existing?.lastSettledDateEpochDay,
                isSynced = false
            )
            debtRepo.updateDebt(updated)
        }
    }

    private fun payDebtInternal(debt: Debt, paymentAmount: Double, targetDate: java.time.LocalDate? = null) {
        viewModelScope.launch {
            debtRepo.payDebt(debt.id, paymentAmount, targetDate = targetDate)
            val isExtra = paymentAmount > debt.minimumPayment
            val extraFormatted = String.format(Locale.US, "%.2f", paymentAmount - debt.minimumPayment)
            val note = if (isExtra) "Debt Payment ($${extraFormatted} extra)" else "Debt Minimum Payment"
            transactionRepo.insertTransaction(
                Transaction(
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
            )
        }
    }

    private fun editBillInternal(event: DebtsCashFlowUiEvent.EditBill) {
        viewModelScope.launch {
            val existing = billRepo.getAllBills().firstOrNull()?.find { it.id == event.id }
                ?: uiState.value.bills.find { it.id == event.id }
            val resolvedDueDay = if (event.nextDueDateEpochDay > 0L) {
                LocalDate.ofEpochDay(event.nextDueDateEpochDay).dayOfMonth
            } else {
                event.dueDayOfMonth.coerceIn(1, 31)
            }
            val scheduleChanged = existing == null ||
                existing.recurrence != event.recurrence ||
                existing.dueDayOfMonth != resolvedDueDay ||
                (event.nextDueDateEpochDay > 0L && existing.nextDueDateEpochDay != event.nextDueDateEpochDay)

            val resolvedNextDueEpoch = when {
                event.nextDueDateEpochDay > 0L -> event.nextDueDateEpochDay
                scheduleChanged -> 0L
                else -> existing.nextDueDateEpochDay
            }

            val updated = Bill(
                id = event.id,
                name = event.name.trim(),
                amount = maxOf(0.0, event.amount),
                dueDayOfMonth = resolvedDueDay,
                category = event.category,
                isAutoPay = event.isAutoPay,
                isPaidThisMonth = existing?.isPaidThisMonth ?: false,
                lastPaidTimestampMillis = existing?.lastPaidTimestampMillis,
                notes = event.notes?.trim()?.takeIf { it.isNotEmpty() },
                createdAtMillis = existing?.createdAtMillis ?: System.currentTimeMillis(),
                isSynced = false,
                recurrence = event.recurrence,
                nextDueDateEpochDay = resolvedNextDueEpoch,
                lastSettledDateEpochDay = if (scheduleChanged && event.nextDueDateEpochDay > 0L) null else existing?.lastSettledDateEpochDay
            )
            billRepo.updateBill(updated)
        }
    }

    private fun payBillInternal(
        bill: Bill,
        targetDate: LocalDate?,
        paymentAmount: Double?,
        updateRecurringAmount: Boolean
    ) {
        viewModelScope.launch {
            val txId = UUID.randomUUID().toString()
            val actualAmount = (paymentAmount ?: bill.amount).coerceAtLeast(0.01)
            val dueToSettle = targetDate ?: bill.getEffectiveNextDueDate()
            val billToSettle = if (updateRecurringAmount && kotlin.math.abs(actualAmount - bill.amount) > 0.005) {
                bill.copy(amount = actualAmount, isSynced = false).also { billRepo.updateBill(it) }
            } else {
                bill
            }
            billRepo.markBillPaidForCycle(
                bill = billToSettle,
                dueToSettle = dueToSettle,
                matchedTxId = txId,
                paymentAmount = actualAmount
            )
            val varianceNote = if (!updateRecurringAmount && kotlin.math.abs(actualAmount - bill.amount) > 0.01) {
                "Bill Payment: ${bill.name} (budgeted $${String.format(Locale.US, "%.2f", bill.amount)})"
            } else {
                "Bill Payment: ${bill.name}"
            }
            transactionRepo.insertTransaction(
                Transaction(
                    id = txId,
                    amount = actualAmount,
                    merchant = bill.name,
                    category = bill.category.ifEmpty { "Bills" },
                    type = TransactionType.DEBIT,
                    source = TransactionSource.MANUAL,
                    timestampMillis = System.currentTimeMillis(),
                    rawNotificationText = null,
                    notes = varianceNote,
                    isDiscretionary = false,
                    isSynced = false,
                    noReceiptNeeded = true,
                    linkedBillId = bill.id
                )
            )
        }
    }

    private fun buildDefaultScenarioItems(
        billList: List<Bill>,
        debtList: List<Debt>
    ): List<ProjectedScenarioItem> {
        val billItems = billList.map { bill ->
            val monthlyEq = bill.monthlyEquivalentAmount()
            ProjectedScenarioItem(
                id = "bill_${bill.id}",
                name = bill.name,
                originalAmount = monthlyEq,
                simulatedAmount = monthlyEq,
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
            val snap = uiState.value
            buildDefaultScenarioItems(snap.bills, snap.debts).toMutableList()
        }
    }

    private data class ObligationsGroupSnapshot(
        val bills: List<Bill>,
        val debts: List<Debt>,
        val occurrences: List<BillOccurrenceEntity>,
        val totalDebt: Double,
        val totalMonthlyBills: Double,
        val totalMonthlyDebtMinimums: Double,
        val totalMonthlyFixedNut: Double,
        val extraMonthlyPayoffBudget: Double,
        val selectedPayoffStrategy: PayoffStrategy,
        val multiDebtComparison: MultiDebtComparison
    )

    private data class PayGroupSnapshot(
        val paycheckConfig: PaycheckConfig,
        val currentCashBalance: Double,
        val wageConfig: WageConfig,
        val wageEstimate: WageEstimate,
        val baselineWageEstimate: WageEstimate,
        val travelCompensation: PayPeriodTravelCompensation,
        val travelExtraIncomeIncluded: Double,
        val travelSummary: TravelDashboardSummary,
        val spendingAlertConfig: SpendingAlertConfig,
        val timePunches: List<TimePunchEntity>,
        val shiftHistoryGroups: List<com.example.financehome.domain.WorkPeriodShiftHistoryGroup>,
        val activeShift: TimePunchEntity?,
        val todayWorkedHours: Double,
        val cycleWorkedHours: Double
    )
}
