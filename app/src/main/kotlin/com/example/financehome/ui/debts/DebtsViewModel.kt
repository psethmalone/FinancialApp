/**
 * WHAT THIS FILE IS:
 * This is the shared "Brain" (ViewModel) that powers BOTH the **Cash Flow** screen and the
 * **Bills & Debt** screen (`DebtsScreen` + `DebtDetailScreen`). That is why `CashFlowViewModel`
 * at line 105 is literally an alias for `DebtsViewModel`—both tabs share the exact same live data
 * so paying a bill on one tab immediately updates your Safe-to-Spend cushion on the other!
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Listens to 8 repositories (`BillRepository`, `DebtRepository`, `WageRepository`,
 *   `TransactionRepository`, `TravelRepository`, `SpendingAlertRepository`,
 *   `UnrecognizedNotificationRepository`, and `SpendingAlertManager`) and merges their live
 *   streams using `combine(...)` into one `StateFlow<DebtsCashFlowUiState>`.
 * - Whenever you pay a bill or debt here, it updates BOTH the obligation side (`BillOccurrenceEntity`
 *   in `BillRepository` or balance/due-date in `DebtRepository`) AND inserts a linked expense
 *   `Transaction` in `TransactionRepository` (`linkedBillId` / `linkedDebtId`). That link is
 *   essential because `ObligationTransactionSyncHelper` uses it later if you delete or unlink
 *   that transaction—cleanly rolling back the `BillOccurrenceEntity` paid mark or restoring the
 *   debt balance in `DebtRepository`.
 *
 * SAFE TO EDIT vs. LEAVE ALONE:
 * - SAFE: Default label `"Hypothetical Expense"` or the 5000ms (`WhileSubscribed(5000)`) keep-alive
 *   grace window.
 * - LEAVE ALONE: The `combine(...)` stream wiring, `flowOn(Dispatchers.Default)` background
 *   threading, and the dual-write steps inside `payBillInternal` / `payDebtInternal`.
 */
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
import com.example.financehome.data.model.TravelWeekEntity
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
import com.example.financehome.domain.TravelPayConfig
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

/**
 * Results of simulating extra monthly payments on one single debt inside `DebtDetailScreen`.
 */
data class PayoffSimulation(
    val monthsToPayoff: Int,
    val payoffDateMillis: Long,
    val totalInterest: Double,
    val monthsSaved: Int,
    val interestSaved: Double,
    val amortizationRows: List<AmortizationRow>
)

/**
 * One row in the "What-If Projections" sandbox (either a real bill/debt or a temporary
 * hypothetical expense that can be toggled on/off or edited without changing saved database rows).
 */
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
    /** Difference between the simulated "What-If" amount and the real monthly amount. */
    val delta: Double get() = simulatedAmount - originalAmount
}

/**
 * Top-line totals calculated for the "What-If Projections" hero card (`ProjectedHeroCard`).
 */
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

/**
 * Typealias so `CashFlowScreen` can ask for `CashFlowViewModel` while actually sharing the exact
 * same `DebtsViewModel` class and live `StateFlow`.
 */
typealias CashFlowViewModel = DebtsViewModel

/**
 * Hilt-injected ViewModel (`@HiltViewModel`) that merges live database streams into one
 * `uiState` and processes all user events for Cash Flow, Bills & Debt, and Debt Detail screens.
 */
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

    // Temporary in-memory UI controls (MutableStateFlow lets the screen tweak filters or
    // What-If scenarios immediately without writing unfinished edits to the phone's database).
    private val cycleFilterState = MutableStateFlow(CycleFilterState())
    private val customScenarioItems = MutableStateFlow<List<ProjectedScenarioItem>?>(null)
    private val customProjectedIncome = MutableStateFlow<Double?>(null)
    private val customProjectedFrequency = MutableStateFlow<PayFrequency?>(null)

    init {
        viewModelScope.launch {
            billRepo.paycheckConfig.collect { pConfig ->
                wageRepo.ensurePeriodRollover(pConfig)
                com.example.financehome.data.repository.PaydayDepositSyncHelper.syncDuePaydayDeposits(
                    billRepo = billRepo,
                    wageRepo = wageRepo,
                    travelRepo = travelRepo,
                    transactionRepo = transactionRepo
                )
            }
        }
    }

    /**
     * Stream Group 1: Combines all saved bills, debts, per-cycle `BillOccurrenceEntity` records,
     * extra payoff budget, and preferred strategy (Snowball vs. Avalanche).
     *
     * Whenever any bill, debt, or occurrence changes in Room, this block automatically recalculates
     * monthly totals and asks `DebtCalculator.compareMultiDebtPayoff` for fresh payoff projections.
     */
    private val obligationsGroupFlow = combine(
        billRepo.getAllBills(),
        debtRepo.getAllDebts(),
        billRepo.allOccurrences,
        billRepo.extraPayoffBudget,
        billRepo.preferredPayoffStrategy
    ) { bills, debts, occurrences, extraBudget, payoffStrategy ->
        val totalDebt = debts.sumOf { it.currentBalance }
        // Normalize weekly/bi-weekly/yearly bills into a monthly equivalent so totals compare fairly.
        val totalMonthlyBills = bills.sumOf { it.monthlyEquivalentAmount() }
        // Only count minimum payments for debts that still have a balance > 1 cent.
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

    /**
     * Stream Group 2: Combines paycheck schedule, live checking balance, hourly wage/time-clock
     * punches, travel pay weeks, and spending alert settings.
     *
     * Notice how nested `combine(...)` pairs keep Kotlin's `combine` argument count tidy (max 5
     * direct flows) while reacting instantaneously to any clock-in/out punch or wage edit.
     */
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
        // Determine the active pay period dates so shift hours and travel stipends match this paycheck.
        val workPeriod = PaycheckCalculator.getActiveWorkPeriod(pConfig, currentDate)
        val travelComp = TravelCalculator.calculatePayPeriodCompensation(
            weeks = travelPair.first,
            config = travelPair.second,
            cycleStartDate = workPeriod.startDate,
            cycleEndDate = workPeriod.endDate
        )
        // Find any shift punch where the user has not clocked out yet.
        val activeShift = punches.firstOrNull { ShiftStatus.fromString(it.status) != ShiftStatus.CLOCKED_OUT }
        val todayEpoch = currentDate.toEpochDay()
        // Convert milliseconds worked into decimal hours rounded to 2 decimal places (3,600,000 ms = 1 hr).
        val todayWorkedHours = (punches.filter { it.shiftDateEpochDay == todayEpoch }
            .sumOf { wageRepo.computeNetWorkedMillis(it, nowMillis) } / 3_600_000.0 * 100.0).roundToInt() / 100.0
        val cycleStartEpoch = workPeriod.startDate.toEpochDay()
        val cycleEndEpoch = workPeriod.endDate.toEpochDay()
        val activePeriodPunches = punches.filter { it.shiftDateEpochDay in cycleStartEpoch until cycleEndEpoch }
        val cycleWorkedHours = (activePeriodPunches
            .sumOf { wageRepo.computeNetWorkedMillis(it, nowMillis) } / 3_600_000.0 * 100.0).roundToInt() / 100.0
        val activePeriodSummary = WageCalculator.summarizePeriodPunches(
            period = workPeriod,
            periodPunches = activePeriodPunches,
            wageConfig = wConfig,
            isWeekly = pConfig.frequency == PayFrequency.WEEKLY,
            computeNetWorkedMillis = { wageRepo.computeNetWorkedMillis(it, nowMillis) }
        )
        val shiftHistoryGroups = WageCalculator.partitionPunchesByPayPeriod(
            punches = punches,
            paycheckConfig = pConfig,
            wageConfig = wConfig,
            currentDate = currentDate,
            computeNetWorkedMillis = { wageRepo.computeNetWorkedMillis(it, nowMillis) }
        )
        val isArrears = pConfig.anchorWorkPeriodStartEpochDay != null
        val allowActiveVerified = !isArrears || !currentDate.isBefore(workPeriod.endDate.minusDays(2))
        val activeCheck = PaycheckCalculator.estimatePaycheckForWorkPeriod(
            workPeriod = workPeriod,
            paycheckConfig = pConfig,
            wageConfig = wConfig,
            timePunches = punches,
            travelWeeks = travelPair.first,
            travelPayConfig = travelPair.second,
            allowVerifiedPay = allowActiveVerified,
            allowManualHolidayOverrides = true,
            includePaidOutTravel = false,
            currentDate = currentDate,
            computeNetWorkedMillis = { wageRepo.computeNetWorkedMillis(it, nowMillis) }
        )
        PayGroupSnapshot(
            paycheckConfig = pConfig,
            currentCashBalance = cashBalance,
            wageConfig = wConfig,
            wageEstimate = activeCheck.wageEstimate,
            baselineWageEstimate = WageCalculator.calculateBaselineEstimate(wConfig, pConfig.frequency),
            travelCompensation = activeCheck.travelCompensation,
            // Per Diem is 100% tax-free; Weekly Travel Bonuses are taxed (and $0 extra if verified bank deposit).
            travelExtraIncomeIncluded = activeCheck.netTravelExtra,
            travelSummary = travelSum,
            travelWeeks = travelPair.first,
            travelPayConfig = travelPair.second,
            spendingAlertConfig = alertCfg,
            timePunches = punches,
            shiftHistoryGroups = shiftHistoryGroups,
            activeShift = activeShift,
            todayWorkedHours = todayWorkedHours,
            cycleWorkedHours = cycleWorkedHours,
            week1ClockedHours = activePeriodSummary.week1Hours,
            week2ClockedHours = activePeriodSummary.week2Hours
        )
    }

    /** Stream Group 3: Pairs unresolved bank notifications with their unread badge count. */
    private val notificationsGroupFlow = combine(
        unrecognizedNotificationRepo.unresolvedNotifications,
        unrecognizedNotificationRepo.unresolvedCount
    ) { list, count ->
        list to count
    }

    /** Stream Group 4: Bundles temporary "What-If" sandbox overrides (items, income, frequency). */
    private val scenarioControlsFlow = combine(
        customScenarioItems,
        customProjectedIncome,
        customProjectedFrequency
    ) { items, income, freq ->
        Triple(items, income, freq)
    }

    /**
     * Master reactive `StateFlow` observed by both `CashFlowScreen` and `DebtsScreen`.
     *
     * Every time ANY upstream database table or filter changes, `combine(...)` merges all 6 groups
     * on a background thread (`flowOn(Dispatchers.Default)`) so heavy math never stutters scrolling,
     * and `stateIn(..., WhileSubscribed(5000), ...)` keeps the latest snapshot warm for 5 seconds
     * across screen rotations before pausing background work.
     */
    val uiState: StateFlow<DebtsCashFlowUiState> =
        combine(
            obligationsGroupFlow,
            payGroupFlow,
            transactionRepo.getAllTransactions(),
            cycleFilterState,
            notificationsGroupFlow,
            scenarioControlsFlow
        ) { args ->
            // Unpack the 6 combined stream snapshots in the exact order listed above.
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

            // Use the live hourly wage calculation if auto-sync is enabled; otherwise fall back to typical pay.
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

            // Cash above the user's low-cushion safety threshold can help cover upcoming bills.
            val bufferCushion = (pay.currentCashBalance - pay.spendingAlertConfig.lowCushionThreshold)
                .coerceAtLeast(0.0)
            // Compute upcoming check breakdown + resolve which paycheck actually funded the current
            // spending window (Dec 10–Dec 23 funded by Nov 22–Dec 5 check when paid in arrears).
            val rawBreakdown = PaycheckCalculator.calculateBreakdown(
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
            val fundedCheck = PaycheckCalculator.resolveCurrentFundedCheck(
                bills = ob.bills,
                debts = ob.debts,
                paycheckConfig = pConfig,
                wageConfig = wConfig,
                timePunches = pay.timePunches,
                travelWeeks = pay.travelWeeks,
                travelPayConfig = pay.travelPayConfig,
                occurrences = ob.occurrences,
                currentDate = currentDate
            )
            val fundedObligations = fundedCheck.obligationsInSpendingCycle
            val breakdown = rawBreakdown.copy(
                fundedFromPayDate = fundedCheck.fundedPayDate,
                fundedFromTakeHomePay = fundedCheck.fundedTakeHomePay,
                fundedFromTravelExtra = fundedCheck.fundedTravelExtra,
                activeWorkPeriodStart = fundedCheck.activeWorkPeriod.startDate,
                activeWorkPeriodInclusiveEnd = fundedCheck.activeWorkPeriod.inclusiveEndDate,
                obligationsDueInPeriod = if (fundedCheck.fundedTakeHomePay != null) fundedObligations else rawBreakdown.obligationsDueInPeriod,
                windowObligationsTotal = if (fundedCheck.fundedTakeHomePay != null) fundedObligations.sumOf { it.amount } else rawBreakdown.windowObligationsTotal,
                unpaidWindowObligationsTotal = if (fundedCheck.fundedTakeHomePay != null) fundedObligations.filter { !it.isPaid }.sumOf { it.amount } else rawBreakdown.unpaidWindowObligationsTotal
            )
            // When paid in arrears, Safe-to-Spend & Cycle Bills use the paycheck that already landed
            // (fundedFromTakeHomePay) and obligations due before the upcoming check arrives.
            val spendingBreakdown = if (fundedCheck.fundedTakeHomePay != null) {
                val fundedSafe = fundedCheck.fundedTakeHomePay - breakdown.perPaycheckReserve
                breakdown.copy(
                    currentTakeHomePay = fundedCheck.fundedTakeHomePay,
                    currentSafeToSpend = fundedSafe,
                    perPaycheckSafeToSpend = fundedSafe
                )
            } else {
                breakdown
            }

            // Filter transactions to the current check-to-check cycle, excluding fixed bill/debt payments
            // so bills aren't double-counted against discretionary Safe-to-Spend money.
            val anchorPayDate = LocalDate.ofEpochDay(pConfig.anchorPayDateEpochDay)
            val payPeriodRange = DateRangeHelper.getPayPeriodRange(
                anchorPayDate = anchorPayDate,
                frequency = pConfig.frequency,
                currentDate = currentDate
            )
            val cycleStartMs = payPeriodRange.startDate.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val cycleEndMs = payPeriodRange.endDate.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val paidOccurrenceTxIds = ob.occurrences.mapNotNull { it.matchedTransactionId }.toSet()
            val debtsById = ob.debts.associateBy { it.id }

            val cycleTxs = allTxs.filter { it.timestampMillis in cycleStartMs until cycleEndMs }
            val discretionaryTxs = cycleTxs.filter { tx ->
                !PaycheckCalculator.isFixedObligationTransaction(tx, ob.bills, ob.debts, paidOccurrenceTxIds)
            }
            val debits = discretionaryTxs.filter { it.isQualifiedSpending(debtsById) }.sumOf { it.amount }
            val credits = discretionaryTxs.filter { it.type == TransactionType.CREDIT && !it.isInternalTransfer() }.sumOf { it.amount }
            val spentThisCycle = maxOf(0.0, debits - credits)

            val safeToSpend = PaycheckCalculator.calculateSafeToSpendStatus(
                breakdown = spendingBreakdown,
                config = pConfig,
                spentThisCycle = spentThisCycle,
                alertConfig = pay.spendingAlertConfig,
                currentDate = currentDate,
                cycleStartDate = payPeriodRange.startDate,
                nextPayDate = payPeriodRange.endDate,
                currentCashBalance = pay.currentCashBalance,
                unpaidCycleObligations = spendingBreakdown.unpaidWindowObligationsTotal,
                availableBufferCushion = bufferCushion
            )

            val cycleSummary = PaycheckCalculator.calculateCycleFinancialSummary(
                filterState = filterState,
                paycheckConfig = pConfig,
                breakdown = spendingBreakdown,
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

            // Build the "What-If" projection summary using custom overrides if present, or live actuals otherwise.
            val scenarioItems = scenCtrl.first ?: buildDefaultScenarioItems(ob.bills, ob.debts)
            val activeIncome = scenCtrl.second ?: baseCurrentTakeHome
            val activeFreq = scenCtrl.third ?: pConfig.frequency
            val enabledItems = scenarioItems.filter { it.isEnabled }
            val totalProjectedMonthlyNeed = enabledItems.sumOf { it.simulatedAmount }
            val totalActualMonthlyNeed = ob.totalMonthlyFixedNut
            // Convert monthly need into per-paycheck need: (monthly * 12 months) / paychecksPerYear.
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

            // Compute per-bill and per-debt cycle badges (Overdue, Due Today, #1 Priority, Before Payday)
            // plus linked transaction histories shown in BillDetailBottomSheet and DebtDetailScreen.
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
                travelWeeks = pay.travelWeeks,
                travelPayConfig = pay.travelPayConfig,
                timePunches = pay.timePunches,
                shiftHistoryGroups = pay.shiftHistoryGroups,
                activeShift = pay.activeShift,
                todayWorkedHours = pay.todayWorkedHours,
                cycleWorkedHours = pay.cycleWorkedHours,
                week1ClockedHours = pay.week1ClockedHours,
                week2ClockedHours = pay.week2ClockedHours,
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

    /**
     * Single entry point for every button tap or user change coming from Cash Flow, Bills & Debt,
     * or Debt Detail screens. Database work runs inside `viewModelScope.launch { ... }` so it
     * happens in the background without freezing the screen.
     */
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
                    // Convert user-entered percentage (e.g. 21.99) to decimal fraction (0.2199).
                    apr = event.aprPercent / 100.0,
                    minimumPayment = event.minimumPayment,
                    type = event.type,
                    dueDayOfMonth = event.dueDayOfMonth
                )
            }
            is DebtsCashFlowUiEvent.UpdateDebt -> viewModelScope.launch { debtRepo.updateDebt(event.debt) }
            is DebtsCashFlowUiEvent.DeleteDebt -> viewModelScope.launch { debtRepo.deleteDebt(event.debt) }
            // Quick-toggle marks/unmarks the cycle status AND syncs a linked ledger debit so Bank Balance stays accurate.
            is DebtsCashFlowUiEvent.ToggleDebtPaid -> viewModelScope.launch {
                com.example.financehome.data.repository.ObligationTransactionSyncHelper.toggleDebtPaidWithLedger(
                    debt = event.debt,
                    targetDate = event.targetDate,
                    debtRepo = debtRepo,
                    transactionRepo = transactionRepo
                )
            }
            is DebtsCashFlowUiEvent.EditDebt -> editDebtInternal(event)
            is DebtsCashFlowUiEvent.PayDebt -> payDebtInternal(event.debt, event.paymentAmount, event.targetDate, event.feeAmount)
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
            // Quick-toggle updates the BillOccurrenceEntity AND syncs a linked ledger debit so Balance stays accurate.
            is DebtsCashFlowUiEvent.ToggleBillPaid -> viewModelScope.launch {
                com.example.financehome.data.repository.ObligationTransactionSyncHelper.toggleBillPaidWithLedger(
                    bill = event.bill,
                    targetDate = event.targetDate,
                    billRepo = billRepo,
                    transactionRepo = transactionRepo
                )
            }
            is DebtsCashFlowUiEvent.PayBill -> payBillInternal(
                bill = event.bill,
                targetDate = event.targetDate,
                paymentAmount = event.paymentAmount,
                updateRecurringAmount = event.updateRecurringAmount,
                feeAmount = event.feeAmount
            )
            is DebtsCashFlowUiEvent.UpdatePaycheckConfig -> {
                val previous = billRepo.paycheckConfig.value
                billRepo.updatePaycheckConfig(event.config)
                // Re-align wage snapshots if the user changed their pay frequency or payday anchor.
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
            is DebtsCashFlowUiEvent.SetWeekPtoInputs -> {
                wageRepo.setWeekPtoInputs(
                    weekNumber = event.weekNumber,
                    holidayHours = event.holidayHours,
                    sickHours = event.sickHours
                )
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
            is DebtsCashFlowUiEvent.VerifyPaycheck -> viewModelScope.launch {
                wageRepo.verifyPaycheck(event.actualAmount)
                if (event.actualAmount > 0.01) {
                    val pConfig = billRepo.paycheckConfig.value
                    val anchorPayDate = LocalDate.ofEpochDay(pConfig.anchorPayDateEpochDay)
                    val payDate = com.example.financehome.domain.DateRangeHelper
                        .getPayPeriodRange(anchorPayDate, pConfig.frequency, LocalDate.now())
                        .startDate
                    val zone = java.time.ZoneId.systemDefault()
                    val windowStartMs = payDate.minusDays(3).atStartOfDay(zone).toInstant().toEpochMilli()
                    val windowEndMs = payDate.plusDays(4).atStartOfDay(zone).toInstant().toEpochMilli() - 1L
                    val nearbyTxs = transactionRepo.getTransactionsByDateRange(windowStartMs, windowEndMs).firstOrNull().orEmpty()

                    // Remove any auto-payday or previous verified placeholder in the payday window so we never double-count.
                    val placeholders = nearbyTxs.filter { existing ->
                        existing.id.startsWith(com.example.financehome.data.repository.PaydayDepositSyncHelper.AUTO_PAYDAY_TX_PREFIX) ||
                            existing.notes?.contains(com.example.financehome.data.repository.PaydayDepositSyncHelper.PAYDAY_EPOCH_NOTE_TAG) == true
                    }
                    placeholders.forEach { transactionRepo.deleteTransaction(it) }

                    val hasMatchingBankDeposit = nearbyTxs.any { existing ->
                        existing !in placeholders &&
                            existing.type == TransactionType.CREDIT &&
                            kotlin.math.abs(existing.amount - event.actualAmount) <= 1.0 &&
                            (existing.source == TransactionSource.NOTIFICATION || existing.category.equals("Income", ignoreCase = true))
                    }
                    if (!hasMatchingBankDeposit) {
                        val anchorMs = billRepo.cashBufferState.value.anchorTimestampMillis
                        val depositTs = maxOf(System.currentTimeMillis(), anchorMs + 1_000L)
                        transactionRepo.insertTransaction(
                            Transaction(
                                id = com.example.financehome.data.repository.PaydayDepositSyncHelper.autoPaydayTxId(payDate),
                                amount = event.actualAmount,
                                merchant = "Verified Paycheck Deposit",
                                category = "Income",
                                type = TransactionType.CREDIT,
                                source = TransactionSource.MANUAL,
                                timestampMillis = depositTs,
                                rawNotificationText = null,
                                notes = "Verified payday deposit (${com.example.financehome.data.repository.PaydayDepositSyncHelper.PAYDAY_EPOCH_NOTE_TAG}${payDate.toEpochDay()})",
                                isDiscretionary = false,
                                isSynced = false,
                                noReceiptNeeded = true
                            )
                        )
                    }
                }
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
            DebtsCashFlowUiEvent.ResolveAllUnrecognizedNotifications -> viewModelScope.launch {
                unrecognizedNotificationRepo.markAllResolved()
            }
            is DebtsCashFlowUiEvent.DeleteUnrecognizedNotification -> viewModelScope.launch {
                unrecognizedNotificationRepo.delete(event.id)
            }
            is DebtsCashFlowUiEvent.LogUnrecognizedAsTransaction -> viewModelScope.launch {
                transactionRepo.addManualTransaction(
                    amount = event.amount,
                    merchant = event.merchant,
                    category = event.category,
                    type = event.type,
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
            // What-If sandbox mutations: all update local MutableStateFlows only (never touch Room).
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

    /**
     * Simulates paying off a single [debt] when adding [extraMonthlyPayment] every month.
     *
     * Calls `DebtCalculator` helpers for timeline months, target payoff date, total interest,
     * time/interest saved vs. paying only minimums, and the full month-by-month amortization table.
     */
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
            // Double.MAX_VALUE signals the payment doesn't cover monthly interest; pass -1 so UI shows "Never".
            monthsToPayoff = if (months == Double.MAX_VALUE) -1 else months.roundToInt(),
            payoffDateMillis = payoffDate,
            totalInterest = if (totalInterest == Double.MAX_VALUE) 0.0 else totalInterest,
            monthsSaved = monthsSaved,
            interestSaved = interestSaved,
            amortizationRows = schedule
        )
    }

    /**
     * Updates an existing debt's details while preserving its creation time and cycle settlement
     * metadata (`isPaidThisMonth`, `nextDueDateEpochDay`, `lastSettledDateEpochDay`).
     */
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

    /**
     * Records an actual debt payment of [paymentAmount] in TWO places so all screens stay in sync:
     * 1. Calls `debtRepo.payDebt` to subtract the payment from `currentBalance` and mark this cycle paid.
     * 2. Inserts a linked `Transaction` (`linkedDebtId = debt.id`) in `transactionRepo` so it shows
     *    up in Cash Flow, Payment History, and deducts from live cash balance. If the user later
     *    deletes or unlinks that transaction, `ObligationTransactionSyncHelper` uses `linkedDebtId`
     *    to call `debtRepo.revertDebtPayment` and cleanly restore the balance!
     */
    private fun payDebtInternal(
        debt: Debt,
        paymentAmount: Double,
        targetDate: java.time.LocalDate? = null,
        feeAmount: Double = 0.0
    ) {
        viewModelScope.launch {
            debtRepo.payDebt(debt.id, paymentAmount, targetDate = targetDate)
            val isExtra = paymentAmount > debt.minimumPayment
            val extraFormatted = String.format(Locale.US, "%.2f", paymentAmount - debt.minimumPayment)
            val note = if (isExtra) "Debt Payment ($${extraFormatted} extra)" else "Debt Minimum Payment"
            val nowMillis = System.currentTimeMillis()
            transactionRepo.insertTransaction(
                Transaction(
                    id = UUID.randomUUID().toString(),
                    amount = paymentAmount,
                    merchant = "${debt.name} Payment",
                    category = "Debts",
                    type = TransactionType.DEBIT,
                    source = TransactionSource.MANUAL,
                    timestampMillis = nowMillis,
                    rawNotificationText = null,
                    notes = note,
                    isDiscretionary = false,
                    isSynced = false,
                    noReceiptNeeded = true,
                    linkedDebtId = debt.id
                )
            )
            com.example.financehome.data.repository.ObligationTransactionSyncHelper.insertPaymentFeeTransaction(
                transactionRepo = transactionRepo,
                obligationName = debt.name,
                principalAmount = paymentAmount,
                feeAmount = feeAmount,
                timestampMillis = nowMillis
            )
        }
    }

    /**
     * Saves edits to a recurring bill while safely recalculating `nextDueDateEpochDay` only if
     * the user changed the cadence or due day, so existing cycle settlements aren't accidentally lost.
     */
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

    /**
     * Records a bill payment in TWO linked places:
     * 1. Calls `billRepo.markBillPaidForCycle`, which writes a `BillOccurrenceEntity` row stamped
     *    with `matchedTransactionId = txId` and advances the bill's next due date.
     * 2. Inserts a `Transaction` with `id = txId` and `linkedBillId = bill.id` into `transactionRepo`.
     *
     * Because both rows point to each other (`matchedTransactionId` and `linkedBillId`), Cash Flow
     * won't double-count the bill against discretionary Safe-to-Spend, `BillDetailBottomSheet` can
     * show payment variance history, and `ObligationTransactionSyncHelper` can cleanly unmark that
     * `BillOccurrenceEntity` if the user ever deletes or unlinks the transaction later.
     */
    private fun payBillInternal(
        bill: Bill,
        targetDate: LocalDate?,
        paymentAmount: Double?,
        updateRecurringAmount: Boolean,
        feeAmount: Double = 0.0
    ) {
        viewModelScope.launch {
            val txId = UUID.randomUUID().toString()
            val actualAmount = (paymentAmount ?: bill.amount).coerceAtLeast(0.01)
            val dueToSettle = targetDate ?: bill.getEffectiveNextDueDate()
            // Optionally update the recurring bill's default amount when the user checks "Update default amount".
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
            // Note the original budgeted amount when the user paid a different amount (e.g. utility swing).
            val varianceNote = if (!updateRecurringAmount && kotlin.math.abs(actualAmount - bill.amount) > 0.01) {
                "Bill Payment: ${bill.name} (budgeted $${String.format(Locale.US, "%.2f", bill.amount)})"
            } else {
                "Bill Payment: ${bill.name}"
            }
            val nowMillis = System.currentTimeMillis()
            transactionRepo.insertTransaction(
                Transaction(
                    id = txId,
                    amount = actualAmount,
                    merchant = bill.name,
                    category = bill.category.ifEmpty { "Bills" },
                    type = TransactionType.DEBIT,
                    source = TransactionSource.MANUAL,
                    timestampMillis = nowMillis,
                    rawNotificationText = null,
                    notes = varianceNote,
                    isDiscretionary = false,
                    isSynced = false,
                    noReceiptNeeded = true,
                    linkedBillId = bill.id
                )
            )
            com.example.financehome.data.repository.ObligationTransactionSyncHelper.insertPaymentFeeTransaction(
                transactionRepo = transactionRepo,
                obligationName = bill.name,
                principalAmount = actualAmount,
                feeAmount = feeAmount,
                timestampMillis = nowMillis
            )
        }
    }

    /**
     * Converts the user's real bills (normalized to monthly amounts) and debt minimum payments
     * into starting items for the "What-If Projections" sandbox, sorted by due day then name.
     */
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

    /**
     * Returns a mutable copy of the current What-If scenario list, seeding it from actual bills
     * and debts on the user's very first tweak.
     */
    private fun ensureCustomScenarioItems(): MutableList<ProjectedScenarioItem> {
        val current = customScenarioItems.value
        return if (current != null) {
            current.toMutableList()
        } else {
            val snap = uiState.value
            buildDefaultScenarioItems(snap.bills, snap.debts).toMutableList()
        }
    }

    /** Internal bundle of data produced by `obligationsGroupFlow` before the final `combine(...)`. */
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

    /** Internal bundle of data produced by `payGroupFlow` before the final `combine(...)`. */
    private data class PayGroupSnapshot(
        val paycheckConfig: PaycheckConfig,
        val currentCashBalance: Double,
        val wageConfig: WageConfig,
        val wageEstimate: WageEstimate,
        val baselineWageEstimate: WageEstimate,
        val travelCompensation: PayPeriodTravelCompensation,
        val travelExtraIncomeIncluded: Double,
        val travelSummary: TravelDashboardSummary,
        val travelWeeks: List<TravelWeekEntity>,
        val travelPayConfig: TravelPayConfig,
        val spendingAlertConfig: SpendingAlertConfig,
        val timePunches: List<TimePunchEntity>,
        val shiftHistoryGroups: List<com.example.financehome.domain.WorkPeriodShiftHistoryGroup>,
        val activeShift: TimePunchEntity?,
        val todayWorkedHours: Double,
        val cycleWorkedHours: Double,
        val week1ClockedHours: Double = 0.0,
        val week2ClockedHours: Double = 0.0
    )
}
