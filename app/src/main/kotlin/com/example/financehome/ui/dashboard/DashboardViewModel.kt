/**
 * WHAT THIS FILE IS:
 * This is the "brain" (ViewModel) of the Home Dashboard screen. In MVVM, the ViewModel sits
 * between your saved data (repositories + calculators) and the visual screen (`DashboardScreen`).
 * It never draws pixels itself; instead, it crunches numbers in the background and hands the
 * screen a single, ready-to-draw `DashboardUiState` snapshot.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Reads live data streams (`Flow`) from:
 *   - `BillRepository` (checking balance, paycheck schedule, bills, paid occurrences)
 *   - `DebtRepository` (debts & payments)
 *   - `WageRepository` (hourly/salary settings & time clock punches)
 *   - `TravelRepository` (work travel weeks, per diem, bonuses, refundable expenses, pinned vault codes)
 *   - `TransactionRepository` & `ReceiptRepository` (card purchases, categories, scanned receipts)
 *   - `PortfolioRepository` & `MarketDataRepository` (stock holdings & live quotes)
 *   - `HomeModulesRepository`, `SpendingAlertRepository`, `AppUpdateRepository`
 * - Feeds those inputs into domain calculators (`PaycheckCalculator`, `WageCalculator`,
 *   `TravelCalculator`, `InvestmentProjector`, `CashBufferCalculator`, `AnalyticsEngine`).
 * - Publishes the combined result via `uiState: StateFlow<DashboardUiState>`, which pushes live
 *   updates to `DashboardScreen` whenever any database row or setting changes.
 * - Receives button taps via `onEvent(DashboardUiEvent)` from `DashboardScreen`.
 *
 * SAFE TO EDIT VS. LEAVE ALONE:
 * - Safe for beginners to tweak carefully: `UPDATE_CHECK_THROTTLE_MILLIS` (how often updates check),
 *   the default watchlist tickers `listOf("SPY", "VOO", "QQQ")`, or the `0.07` (7%) investment rate.
 * - Leave alone: `@HiltViewModel` / `@Inject constructor(...)` (Android's dependency wiring),
 *   `combine(...)` streams, `Dispatchers.IO` / `Dispatchers.Default` background threading, and
 *   the snapshot data classes unless you also update `DashboardContract.kt` and the UI files.
 */
package com.example.financehome.ui.dashboard

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.financehome.data.local.CategoryTotal
import com.example.financehome.data.model.AppUpdateInfo
import com.example.financehome.data.model.Bill
import com.example.financehome.data.model.Debt
import com.example.financehome.data.model.DownloadState
import com.example.financehome.data.model.PortfolioHolding
import com.example.financehome.data.model.ReceiptItem
import com.example.financehome.data.model.RefundableExpenseEntity
import com.example.financehome.data.model.ShiftStatus
import com.example.financehome.data.model.TimePunchEntity
import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TransactionSource
import com.example.financehome.data.model.TransactionType
import com.example.financehome.data.model.TravelInfoRecordEntity
import com.example.financehome.data.model.TravelWeekEntity
import com.example.financehome.data.model.isBillPaidForDate
import com.example.financehome.data.repository.AppUpdateRepository
import com.example.financehome.data.repository.BillRepository
import com.example.financehome.data.repository.DebtRepository
import com.example.financehome.data.repository.HomeModulesRepository
import com.example.financehome.data.repository.MarketDataRepository
import com.example.financehome.data.repository.ObligationTransactionSyncHelper
import com.example.financehome.data.repository.PortfolioRepository
import com.example.financehome.data.repository.ReceiptRepository
import com.example.financehome.data.repository.SpendingAlertRepository
import com.example.financehome.data.repository.TransactionRepository
import com.example.financehome.data.repository.TravelRepository
import com.example.financehome.data.repository.WageRepository
import com.example.financehome.domain.AnalyticsEngine
import com.example.financehome.domain.AnalyticsPeriod
import com.example.financehome.domain.AnalyticsReport
import com.example.financehome.domain.HomeModuleType
import com.example.financehome.domain.InvestmentProjector
import com.example.financehome.domain.MonthlyEventItem
import com.example.financehome.domain.MonthlyIncomeBreakdown
import com.example.financehome.domain.MonthlyPayCycleBreakdown
import com.example.financehome.domain.ObligationType
import com.example.financehome.domain.OutlookStatusLevel
import com.example.financehome.domain.PayFrequency
import com.example.financehome.domain.PayPeriodTravelCompensation
import com.example.financehome.domain.PaycheckCalculator
import com.example.financehome.domain.PaycheckConfig
import com.example.financehome.domain.SafeToSpendStatus
import com.example.financehome.domain.SpendingAlertConfig
import com.example.financehome.domain.TravelCalculator
import com.example.financehome.domain.TravelDashboardSummary
import com.example.financehome.domain.TravelPayConfig
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.util.Locale
import java.util.UUID
import com.example.financehome.domain.UpcomingObligationItem
import com.example.financehome.domain.WageCalculator
import com.example.financehome.domain.WageConfig
import com.example.financehome.domain.isInternalTransfer
import com.example.financehome.domain.isQualifiedSpending
import com.example.financehome.service.ParsedReceipt
import com.example.financehome.service.SpendingAlertManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import javax.inject.Inject

/**
 * ViewModel for the Home Dashboard.
 * `@HiltViewModel` + `@Inject constructor(...)` tells Android's Hilt system to automatically
 * supply all the repositories and managers listed below when the screen opens.
 */
@HiltViewModel
class DashboardViewModel @Inject constructor(
    private val transactionRepo: TransactionRepository,
    private val debtRepo: DebtRepository,
    private val appUpdateRepo: AppUpdateRepository,
    private val receiptRepo: ReceiptRepository,
    private val billRepo: BillRepository,
    private val wageRepo: WageRepository,
    private val spendingAlertRepo: SpendingAlertRepository,
    private val spendingAlertManager: SpendingAlertManager,
    private val homeModulesRepo: HomeModulesRepository,
    private val portfolioRepo: PortfolioRepository,
    private val marketDataRepo: MarketDataRepository,
    private val travelRepo: TravelRepository
) : ViewModel() {

    // Temporary UI state holders (`MutableStateFlow` = a live box whose value can change over time).
    // Whenever any of these change, `uiState` automatically recalculates and updates the screen.
    private val isScanningReceipt = MutableStateFlow(false)
    private val availableUpdate = MutableStateFlow<AppUpdateInfo?>(null)
    private val downloadState = MutableStateFlow<DownloadState>(DownloadState.Idle)
    private val showUpdateDialog = MutableStateFlow(false)
    private val selectedMonthOffset = MutableStateFlow(0)
    private val selectedPeriod = MutableStateFlow(AnalyticsPeriod.THIS_MONTH)
    private val livePrices = MutableStateFlow<Map<String, Double>>(emptyMap())
    private val isRefreshingStocks = MutableStateFlow(false)
    private val lastStockRefreshMillis = MutableStateFlow(0L)
    private val searchQuery = MutableStateFlow("")
    private val selectedCategory = MutableStateFlow<String?>(null)
    private val showMissingReceiptsBanner = MutableStateFlow(true)
    private val isAnalyticsActive = MutableStateFlow(false)
    private var dismissedUpdateVersion: String? = null
    private var isCheckingUpdates: Boolean = false
    private var lastUpdateAttemptMillis: Long = 0L
    private var updateDownloadJob: kotlinx.coroutines.Job? = null

    companion object {
        // Wait at least 15 minutes (in milliseconds) between automatic GitHub update checks.
        private const val UPDATE_CHECK_THROTTLE_MILLIS = 15 * 60 * 1000L
    }

    // Group 1 of live flows: Paycheck rules, Wage settings & punches, Alert thresholds,
    // Checking balance, and Work Travel compensation. We combine them into one `PayCoreSnapshot`
    // because Kotlin's `combine` works cleanest when related streams are bundled together.
    private val payCoreFlow = combine(
        billRepo.paycheckConfig,
        combine(wageRepo.wageConfig, wageRepo.allTimePunches) { wCfg, punches -> wCfg to punches },
        spendingAlertRepo.config,
        billRepo.currentCashBalance,
        combine(travelRepo.travelWeeks, travelRepo.travelPayConfig, travelRepo.refundableExpenses) { weeks, cfg, expenses ->
            Triple(weeks, cfg, expenses)
        }
    ) { pConfig, wagePair, alertCfg, cashBal, travelTriple ->
        val (wConfig, punches) = wagePair
        val (travelWeeks, travelPayConfig, refundableExpenses) = travelTriple
        // Figure out the active pay cycle dates so TravelCalculator knows which travel weeks apply.
        val workPeriod = PaycheckCalculator.getActiveWorkPeriod(pConfig)
        val travelComp = TravelCalculator.calculatePayPeriodCompensation(
            weeks = travelWeeks,
            config = travelPayConfig,
            cycleStartDate = workPeriod.startDate,
            cycleEndDate = workPeriod.endDate
        )
        PayCoreSnapshot(
            paycheckConfig = pConfig,
            wageConfig = wConfig,
            spendingAlertConfig = alertCfg,
            currentCashBalance = cashBal,
            travelCompensation = travelComp,
            timePunches = punches,
            travelWeeks = travelWeeks,
            travelPayConfig = travelPayConfig,
            refundableExpenses = refundableExpenses
        )
    }

    // Group 2 of live flows: Bills, Debts, Bill paid occurrences, and Bank/Manual Transactions.
    private val obligationsAndTxFlow = combine(
        billRepo.getAllBills(),
        debtRepo.getAllDebts(),
        billRepo.allOccurrences,
        transactionRepo.getAllTransactions()
    ) { bills, debts, occurrences, txs ->
        ObligationsTxSnapshot(bills, debts, occurrences, txs)
    }

    // Group 3 of live flows: Portfolio holdings + live stock prices -> StockWatchlistState.
    private val stockMarketFlow = combine(
        portfolioRepo.holdings,
        livePrices,
        isRefreshingStocks,
        lastStockRefreshMillis
    ) { holdings, priceMap, refreshing, lastUpdated ->
        // If the user has not added any stocks yet, show 3 popular market ETFs as a starter watchlist.
        val targetTickers = if (holdings.isNotEmpty()) {
            holdings
        } else {
            listOf("SPY", "VOO", "QQQ").map { PortfolioHolding(it, 0.0, 0.0, 0.0) }
        }
        val quotes = targetTickers.map { h ->
            // Prefer live fetched price, then cached/fallback price, then user's average buy price.
            val price = priceMap[h.ticker] ?: MarketDataRepository.FALLBACK_PRICES[h.ticker] ?: h.averageBuyPrice
            val marketVal = h.totalShares * price
            val gainLoss = marketVal - h.totalCostBasis
            val gainLossPct = if (h.totalCostBasis > 0.0) (gainLoss / h.totalCostBasis) * 100.0 else 0.0
            HomeStockQuote(
                ticker = h.ticker,
                price = price,
                sharesOwned = h.totalShares,
                marketValue = marketVal,
                gainLoss = gainLoss,
                gainLossPercent = gainLossPct
            )
        }
        val totalVal = quotes.sumOf { it.marketValue }
        val totalCost = targetTickers.sumOf { it.totalCostBasis }
        val totalGain = totalVal - totalCost
        val totalGainPct = if (totalCost > 0.0) (totalGain / totalCost) * 100.0 else 0.0
        StockWatchlistState(
            quotes = quotes,
            totalPortfolioValue = totalVal,
            totalPortfolioGainLoss = totalGain,
            totalPortfolioGainPercent = totalGainPct,
            hasHoldingsWithShares = targetTickers.any { it.totalShares > 0.0 },
            isRefreshing = refreshing,
            lastUpdatedMillis = lastUpdated
        )
    }

    // Group 4 of live flows: User-controlled filters & toggles on the Home screen.
    private val controlsFlow = combine<Any?, ControlsSnapshot>(
        selectedMonthOffset,
        selectedPeriod,
        searchQuery,
        selectedCategory,
        showMissingReceiptsBanner,
        isAnalyticsActive
    ) { args ->
        ControlsSnapshot(
            monthOffset = args[0] as Int,
            selectedPeriod = args[1] as AnalyticsPeriod,
            searchQuery = args[2] as String,
            selectedCategory = args[3] as String?,
            showMissingReceiptsBanner = args[4] as Boolean,
            isAnalyticsActive = args[5] as Boolean
        )
    }

    // Group 5 of live flows: Receipt OCR spinner and app update banner/dialog state.
    private val updatesFlow = combine(
        isScanningReceipt,
        availableUpdate,
        downloadState,
        showUpdateDialog
    ) { scanning, update, dl, showDlg ->
        UpdateBannerSnapshot(scanning, update, dl, showDlg)
    }

    // Group 6 of live flows: Live cash buffer, customizable Home module list, Travel summary,
    // pinned travel vault records, uncategorized count, category totals, and missing receipts.
    private val travelAndMetaFlow = combine(
        billRepo.cashBufferState,
        homeModulesRepo.activeModules,
        travelRepo.observeSummary(billRepo.paycheckConfig),
        travelRepo.travelInfoRecords,
        transactionRepo.getUncategorizedTransactions(),
        transactionRepo.getSpendingTotalByCategory(),
        transactionRepo.getTransactionsMissingReceipts(limit = 6)
    ) { args ->
        val buffer = args[0] as com.example.financehome.domain.LiveCashBufferState
        @Suppress("UNCHECKED_CAST")
        val modules = args[1] as List<HomeModuleType>
        val travelSum = args[2] as TravelDashboardSummary
        @Suppress("UNCHECKED_CAST")
        val infoRecords = args[3] as List<TravelInfoRecordEntity>
        @Suppress("UNCHECKED_CAST")
        val uncategorized = args[4] as List<Transaction>
        @Suppress("UNCHECKED_CAST")
        val catTotals = args[5] as List<CategoryTotal>
        @Suppress("UNCHECKED_CAST")
        val missingReceipts = args[6] as List<Transaction>

        TravelMetaSnapshot(
            cashBufferState = buffer,
            homeModules = modules,
            travelSummary = travelSum,
            // Show pinned travel records first; if none are pinned, fall back to the first 3 records.
            pinnedTravelInfos = infoRecords.filter { it.isPinned }.ifEmpty { infoRecords.take(3) },
            allTravelInfoRecords = infoRecords,
            uncategorizedCount = uncategorized.size,
            categoryTotals = catTotals,
            transactionsMissingReceipts = missingReceipts
        )
    }

    /**
     * The single live stream (`StateFlow`) observed by `DashboardScreen`.
     * `combine(...)` merges all 6 snapshot groups above whenever ANY source changes, runs all
     * paycheck, safe-to-spend, outlook, projection, and time-clock math on a background worker
     * thread (`Dispatchers.Default`), and keeps the latest `DashboardUiState` ready for the UI.
     */
    val uiState: StateFlow<DashboardUiState> =
        combine(
            payCoreFlow,
            obligationsAndTxFlow,
            stockMarketFlow,
            controlsFlow,
            updatesFlow,
            travelAndMetaFlow
        ) { args ->
            val payCore = args[0] as PayCoreSnapshot
            val obTx = args[1] as ObligationsTxSnapshot
            val stocks = args[2] as StockWatchlistState
            val ctrl = args[3] as ControlsSnapshot
            val upd = args[4] as UpdateBannerSnapshot
            val meta = args[5] as TravelMetaSnapshot

            val currentDate = LocalDate.now()
            val pConfig = payCore.paycheckConfig
            val wConfig = payCore.wageConfig
            val nowMillis = System.currentTimeMillis()
            val activeWorkPeriod = PaycheckCalculator.getActiveWorkPeriod(pConfig, currentDate)
            val isArrears = pConfig.anchorWorkPeriodStartEpochDay != null
            val allowActiveVerified = !isArrears || !currentDate.isBefore(activeWorkPeriod.endDate.minusDays(2))

            // 1. Wage & Paycheck Take-Home Math (unified single estimator):
            // `wageEst` assumes 40h/week unless punches inside this active work period pass 40h;
            // `baseWageEst` uses normal scheduled hours for future months.
            val activeCheck = PaycheckCalculator.estimatePaycheckForWorkPeriod(
                workPeriod = activeWorkPeriod,
                paycheckConfig = pConfig,
                wageConfig = wConfig,
                timePunches = payCore.timePunches,
                travelWeeks = payCore.travelWeeks,
                travelPayConfig = payCore.travelPayConfig,
                allowVerifiedPay = allowActiveVerified,
                allowManualHolidayOverrides = true,
                includePaidOutTravel = false,
                currentDate = currentDate,
                computeNetWorkedMillis = { wageRepo.computeNetWorkedMillis(it, nowMillis) }
            )
            val wageEst = activeCheck.wageEstimate
            val baseWageEst = WageCalculator.calculateBaselineEstimate(wConfig, pConfig.frequency)

            val currentTakeHome = activeCheck.totalExpectedDeposit
            val baselineTakeHome = if (wConfig.autoSyncPaycheckPlanner) baseWageEst.effectiveTakeHomePay else pConfig.typicalTakeHomePay

            // 2. Paycheck Breakdown & Safe-to-Spend Math:
            // Cash cushion = checking balance minus the user's "low cushion" safety floor (never below $0).
            val bufferCushion = (payCore.currentCashBalance - payCore.spendingAlertConfig.lowCushionThreshold)
                .coerceAtLeast(0.0)
            val rawBreakdown = PaycheckCalculator.calculateBreakdown(
                bills = obTx.bills,
                debts = obTx.debts,
                config = pConfig,
                currentDate = currentDate,
                currentTakeHomePay = currentTakeHome,
                baselineTakeHomePay = baselineTakeHome,
                isCurrentPeriodOvertime = wageEst.overtimeHours > 0.0,
                currentPeriodOvertimeHours = wageEst.overtimeHours,
                availableCashBuffer = bufferCushion,
                occurrences = obTx.occurrences,
                wageEstimate = if (wConfig.autoSyncPaycheckPlanner) wageEst else null,
                travelCompensation = payCore.travelCompensation
            )
            val fundedCheck = PaycheckCalculator.resolveCurrentFundedCheck(
                bills = obTx.bills,
                debts = obTx.debts,
                paycheckConfig = pConfig,
                wageConfig = wConfig,
                timePunches = payCore.timePunches,
                travelWeeks = payCore.travelWeeks,
                travelPayConfig = payCore.travelPayConfig,
                occurrences = obTx.occurrences,
                currentDate = currentDate,
                computeNetWorkedMillis = { wageRepo.computeNetWorkedMillis(it, nowMillis) }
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

            // Find the start/end timestamps of the current check-to-check cycle so we only count
            // spending inside this paycheck window.
            val anchorPayDate = LocalDate.ofEpochDay(pConfig.anchorPayDateEpochDay)
            val payPeriodRange = com.example.financehome.domain.DateRangeHelper.getPayPeriodRange(
                anchorPayDate = anchorPayDate,
                frequency = pConfig.frequency,
                currentDate = currentDate
            )
            val cycleStartMs = payPeriodRange.startDate.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val cycleEndMs = payPeriodRange.endDate.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            // Exclude transactions already linked to fixed bills/debts so they aren't subtracted twice
            // (bills are already reserved inside `breakdown`).
            val paidOccurrenceTxIds = obTx.occurrences.mapNotNull { it.matchedTransactionId }.toSet()
            val debtsById = obTx.debts.associateBy { it.id }
            val cycleTxs = obTx.transactions.filter { it.timestampMillis in cycleStartMs until cycleEndMs }
            val discretionaryTxs = cycleTxs.filter { tx ->
                !PaycheckCalculator.isFixedObligationTransaction(tx, obTx.bills, obTx.debts, paidOccurrenceTxIds)
            }
            val debits = discretionaryTxs.filter { it.isQualifiedSpending(debtsById) }.sumOf { it.amount }
            val credits = discretionaryTxs.filter { it.type == TransactionType.CREDIT && !it.isInternalTransfer() }.sumOf { it.amount }
            val safeToSpend = PaycheckCalculator.calculateSafeToSpendStatus(
                breakdown = spendingBreakdown,
                config = pConfig,
                spentThisCycle = maxOf(0.0, debits - credits),
                alertConfig = payCore.spendingAlertConfig,
                currentDate = currentDate,
                cycleStartDate = payPeriodRange.startDate,
                nextPayDate = payPeriodRange.endDate,
                currentCashBalance = payCore.currentCashBalance,
                unpaidCycleObligations = spendingBreakdown.unpaidWindowObligationsTotal,
                availableBufferCushion = bufferCushion
            )

            // 3. Multi-Month Hero Outlook & Income Breakdown:
            // Computes expected paychecks, travel per diem/bonuses, refunds, bills, and debts
            // for whichever month (`ctrl.monthOffset`: 0 = this month, 1 = next month, ...) is selected.
            val paidEpochDays = obTx.occurrences.filter { it.isPaid }.map { it.dueDateEpochDay }.toSet()
            val monthlyIncomeProvider: (YearMonth) -> MonthlyIncomeBreakdown = { targetYm ->
                PaycheckCalculator.calculateMonthlyIncomeBreakdown(
                    yearMonth = targetYm,
                    paycheckConfig = pConfig,
                    wageConfig = wConfig,
                    activeWageEstimate = wageEst,
                    baselineWageEstimate = baseWageEst,
                    timePunches = payCore.timePunches,
                    travelWeeks = payCore.travelWeeks,
                    travelPayConfig = payCore.travelPayConfig,
                    refundableExpenses = payCore.refundableExpenses,
                    transactions = obTx.transactions,
                    currentDate = currentDate
                )
            }
            val outlookResult = PaycheckCalculator.calculateMultiMonthOutlook(
                currentBalance = payCore.currentCashBalance,
                bills = obTx.bills,
                debts = obTx.debts,
                config = pConfig,
                takeHomePay = currentTakeHome,
                targetMonthOffset = ctrl.monthOffset,
                currentDate = currentDate,
                occurrences = obTx.occurrences,
                paidOccurrenceEpochDays = paidEpochDays,
                lowBufferThreshold = payCore.spendingAlertConfig.lowCushionThreshold,
                futureTakeHomePay = baselineTakeHome,
                monthlyIncomeProvider = monthlyIncomeProvider
            )
            val anchorDate = if (pConfig.anchorPayDateEpochDay > 0L) {
                LocalDate.ofEpochDay(pConfig.anchorPayDateEpochDay)
            } else {
                currentDate
            }
            val monthlyGlimpse = PaycheckCalculator.calculateMonthlyGlimpse(
                year = outlookResult.targetYearMonth.year,
                month = outlookResult.targetYearMonth.monthValue,
                bills = obTx.bills,
                debts = obTx.debts,
                config = pConfig,
                anchorPayDate = anchorDate,
                currentTakeHomePay = currentTakeHome,
                currentDate = currentDate,
                occurrences = obTx.occurrences
            )
            val selectedIncome = outlookResult.monthlyIncomeBreakdown
                ?: monthlyIncomeProvider(outlookResult.targetYearMonth)
            val remainingDebtsInOutlook = outlookResult.chronologicalEvents
                .filter { !it.isPaid && it.originalDebt != null }
                .sumOf { it.amount }
            val perCheckBuffer = if (spendingBreakdown.fundedFromTakeHomePay != null) {
                spendingBreakdown.perPaycheckSafeToSpend
            } else {
                breakdown.perPaycheckSafeToSpend
            }
            val monthlyOutlook = DashboardMonthlyOutlook(
                selectedYearMonth = outlookResult.targetYearMonth,
                monthOffset = outlookResult.monthOffset,
                currentAvailableBalance = outlookResult.startingBalance,
                expectedInflows = outlookResult.expectedInflows,
                remainingBills = outlookResult.remainingBills,
                projectedEndOfMonthBalance = outlookResult.projectedEndOfMonthBuffer,
                statusLevel = outlookResult.statusLevel,
                bufferCoverageRatio = outlookResult.bufferCoverageRatio,
                chronologicalEvents = outlookResult.chronologicalEvents,
                immediateNextEvent = outlookResult.immediateNextEvent,
                payDaysCount = selectedIncome.payCycles.size,
                estimatedMonthlyIncome = selectedIncome.totalEstimatedIncome,
                estimatedBasePaychecksIncome = selectedIncome.totalWages,
                estimatedPerDiemIncome = selectedIncome.totalTravelPerDiem,
                estimatedTravelBonusIncome = selectedIncome.totalTravelBonus,
                estimatedRefundsIncome = selectedIncome.totalRefunds,
                settledRefundsIncome = selectedIncome.settledRefunds,
                pendingRefundsIncome = selectedIncome.pendingRefunds,
                refundSourceLabels = selectedIncome.refundSourceLabels,
                settledPaychecksIncome = selectedIncome.settledPaychecksIncome,
                payCycles = selectedIncome.payCycles,
                totalMonthlyBills = monthlyGlimpse.totalBills,
                totalMonthlyDebts = monthlyGlimpse.totalDebts,
                unpaidMonthlyBills = monthlyGlimpse.unpaidBills,
                unpaidMonthlyDebts = monthlyGlimpse.unpaidDebts,
                totalObligations = monthlyGlimpse.totalObligations,
                remainingDebts = remainingDebtsInOutlook,
                paycheckBufferRemaining = safeToSpend.remainingSafeToSpend,
                basePaycheckBuffer = perCheckBuffer,
                safeToSpendAlertLevel = safeToSpend.alertLevel,
                daysUntilPay = safeToSpend.daysUntilPay
            )

            // 4. Bills This Paycheck Sync:
            // Double-check each bill against recorded `occurrences` so tapping "Mark Paid"
            // updates the badge immediately and accurately for that specific due date.
            val syncedItems = breakdown.obligationsDueInPeriod.map { item ->
                if (item.type == ObligationType.BILL) {
                    val occPaid = obTx.occurrences.isBillPaidForDate(item.id, item.dueDate)
                    if (occPaid != null) item.copy(isPaid = occPaid) else item
                } else {
                    item
                }
            }
            val billsThisCheck = BillsThisCheckState(
                payDate = breakdown.currentPayDate,
                followingPayDate = breakdown.followingPayDate,
                obligations = syncedItems,
                totalDue = syncedItems.sumOf { it.amount },
                unpaidTotal = syncedItems.filter { !it.isPaid }.sumOf { it.amount },
                paidCount = syncedItems.count { it.isPaid },
                totalCount = syncedItems.size,
                takeHomePay = breakdown.currentTakeHomePay
            )

            // 5. Long-Term Wealth Projections:
            // Converts per-paycheck surplus into a monthly figure and projects 1, 5, and 10 years
            // of compound growth (at an assumed 7% annual return) on top of current stocks.
            val monthlySurplus = (breakdown.perPaycheckSafeToSpend * pConfig.frequency.paychecksPerYear) / 12.0
            val investableMonthly = maxOf(0.0, monthlySurplus)
            val portfolioBase = stocks.totalPortfolioValue
            val projectedValues = ProjectedValuesState(
                projectedEndOfMonthBuffer = monthlyOutlook.projectedEndOfMonthBalance,
                projectedMonthlySurplus = monthlySurplus,
                projectedAnnualSurplus = monthlySurplus * 12.0,
                projected1YearWealth = InvestmentProjector.futureValue(portfolioBase, 0.07, 1) + InvestmentProjector.dcaFutureValue(investableMonthly, 0.07, 1),
                projected5YearWealth = InvestmentProjector.futureValue(portfolioBase, 0.07, 5) + InvestmentProjector.dcaFutureValue(investableMonthly, 0.07, 5),
                projected10YearWealth = InvestmentProjector.futureValue(portfolioBase, 0.07, 10) + InvestmentProjector.dcaFutureValue(investableMonthly, 0.07, 10),
                assumedRatePercent = 7.0
            )

            // 6. Monthly Spend & Category Totals:
            // Sums this calendar month's spending transactions PLUS any bills marked paid manually
            // that do not yet have a matching bank transaction (so paid bills aren't missed).
            val startYm = YearMonth.of(currentDate.year, currentDate.monthValue)
            val startMs = startYm.atDay(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val nextMonthStartMs = startYm.plusMonths(1).atDay(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            val monthTxs = obTx.transactions.filter {
                it.isQualifiedSpending(debtsById) && it.timestampMillis in startMs until nextMonthStartMs
            }
            val txIds = monthTxs.map { it.id }.toSet()
            val linkedBillIds = monthTxs.mapNotNull { it.linkedBillId }.toSet()
            val billsMap = obTx.bills.associateBy { it.id }
            val monthStartEpoch = startYm.atDay(1).toEpochDay()
            val monthEndEpoch = startYm.atEndOfMonth().toEpochDay()
            val unlinkedPaidBillSpend = obTx.occurrences.filter {
                it.isPaid && it.dueDateEpochDay in monthStartEpoch..monthEndEpoch
            }.filter { occ ->
                val hasMatchingTx = occ.matchedTransactionId != null && txIds.contains(occ.matchedTransactionId)
                val isLinkedViaTx = linkedBillIds.contains(occ.billId)
                !hasMatchingTx && !isLinkedViaTx
            }.sumOf { occ ->
                if (occ.amount > 0.0) occ.amount else (billsMap[occ.billId]?.amount ?: 0.0)
            }
            val monthlySpendTotal = monthTxs.sumOf { it.amount } + unlinkedPaidBillSpend
            val qualifiedCategoryTotals = monthTxs
                .groupBy { it.category }
                .map { (category, list) -> CategoryTotal(category = category, total = list.sumOf { it.amount }) }
                .sortedByDescending { it.total }

            val totalDebt = obTx.debts.sumOf { it.currentBalance }

            // 7. Search & Category Filter for Recent Activity:
            val filteredTxs = obTx.transactions.filter { item ->
                val matchesQuery = ctrl.searchQuery.isBlank() ||
                    item.merchant.contains(ctrl.searchQuery, ignoreCase = true) ||
                    item.category.contains(ctrl.searchQuery, ignoreCase = true) ||
                    (item.notes != null && item.notes.contains(ctrl.searchQuery, ignoreCase = true))
                val matchesCategory = ctrl.selectedCategory == null || item.category.equals(ctrl.selectedCategory, ignoreCase = true)
                matchesQuery && matchesCategory
            }

            // Enrich the live cash buffer with month-end bills/income so the user sees whether
            // current cash covers the rest of the month above their minimum threshold.
            val updatedCashBuffer = com.example.financehome.domain.CashBufferCalculator.withMonthEndThreshold(
                state = meta.cashBufferState,
                pendingMonthEndObligations = monthlyOutlook.remainingBills,
                remainingExpectedIncome = monthlyOutlook.expectedInflows,
                minimumThreshold = payCore.spendingAlertConfig.lowCushionThreshold
            )

            // 8. Work Time Clock Summary:
            // Sums net milliseconds worked today and in the active pay period, converting ms -> hours
            // (1 hour = 3,600,000 ms) rounded to 2 decimal places.
            val activeShift = payCore.timePunches.firstOrNull { ShiftStatus.fromString(it.status) != ShiftStatus.CLOCKED_OUT }
            val latestShift = payCore.timePunches.firstOrNull()
            val todayEpoch = currentDate.toEpochDay()
            val todayHours = (payCore.timePunches
                .filter { it.shiftDateEpochDay == todayEpoch }
                .sumOf { wageRepo.computeNetWorkedMillis(it, nowMillis) } / 3_600_000.0 * 100.0)
                .let { kotlin.math.round(it) / 100.0 }
            val workPeriod = PaycheckCalculator.getActiveWorkPeriod(pConfig, currentDate)
            val cycleStartEpoch = workPeriod.startDate.toEpochDay()
            val cycleEndEpoch = workPeriod.endDate.toEpochDay()
            val activePeriodPunches = payCore.timePunches.filter { it.shiftDateEpochDay in cycleStartEpoch until cycleEndEpoch }
            val cycleHours = (activePeriodPunches
                .sumOf { wageRepo.computeNetWorkedMillis(it, nowMillis) } / 3_600_000.0 * 100.0)
                .let { kotlin.math.round(it) / 100.0 }
            val activePeriodSummary = WageCalculator.summarizePeriodPunches(
                period = workPeriod,
                periodPunches = activePeriodPunches,
                wageConfig = wConfig,
                isWeekly = pConfig.frequency == PayFrequency.WEEKLY,
                computeNetWorkedMillis = { wageRepo.computeNetWorkedMillis(it, nowMillis) }
            )
            val activeClockEstimate = WageCalculator.calculateProjectedPeriodEstimate(
                period = workPeriod,
                allPunches = payCore.timePunches,
                wageConfig = wConfig,
                frequency = pConfig.frequency,
                allowVerifiedPay = false,
                allowManualHolidayOverrides = true,
                computeNetWorkedMillis = { wageRepo.computeNetWorkedMillis(it, nowMillis) }
            )
            val periodFmt = java.time.format.DateTimeFormatter.ofPattern("MMM d", java.util.Locale.US)
            val timeClockState = HomeTimeClockState(
                activeShift = activeShift,
                latestShift = latestShift,
                todayWorkedHours = todayHours,
                cycleWorkedHours = cycleHours,
                week1Hours = activePeriodSummary.week1Hours,
                week2Hours = activePeriodSummary.week2Hours,
                isWeeklySchedule = pConfig.frequency == PayFrequency.WEEKLY,
                currentWeekNumber = workPeriod.weekNumberFor(currentDate) ?: 1,
                workPeriodLabel = "${workPeriod.startDate.format(periodFmt)}–${workPeriod.inclusiveEndDate.format(periodFmt)}",
                overtimeHours = activeClockEstimate.overtimeHours,
                sickHours = activeClockEstimate.sickHours,
                holidayHours = activeClockEstimate.holidayHours
            )

            // Build unique lists of trips and yards so tapping a Home transaction offers the same quick-pick options
            // as adding a transaction manually.
            val availableTripNames = (payCore.refundableExpenses.map { it.tripName.trim() } +
                meta.allTravelInfoRecords.mapNotNull { it.tripName?.trim() })
                .filter { it.isNotBlank() }
                .distinct()
            val availableYardNumbers = (payCore.refundableExpenses.mapNotNull { it.yardNumber?.trim() } +
                meta.allTravelInfoRecords.mapNotNull { it.yardNumber?.trim() })
                .filter { it.isNotBlank() }
                .distinct()
            val tripNameByExpenseId = payCore.refundableExpenses.associateBy({ it.id }, { it.tripName })
            val tripNameByTransactionId = buildMap<String, String> {
                payCore.refundableExpenses.forEach { exp ->
                    exp.linkedTransactionId?.let { txId -> put(txId, exp.tripName) }
                }
                obTx.transactions.forEach { tx ->
                    tx.linkedTravelExpenseId?.let { expId ->
                        tripNameByExpenseId[expId]?.let { putIfAbsent(tx.id, it) }
                    }
                }
            }

            // Pack every calculated value into one immutable `DashboardUiState` for the UI.
            DashboardUiState(
                currentCashBalance = payCore.currentCashBalance,
                cashBufferState = updatedCashBuffer,
                homeModules = meta.homeModules,
                safeToSpendStatus = safeToSpend,
                monthlyOutlook = monthlyOutlook,
                billsThisCheck = billsThisCheck,
                stockWatchlistState = stocks,
                projectedValuesState = projectedValues,
                travelSummary = meta.travelSummary,
                pinnedTravelInfos = meta.pinnedTravelInfos,
                timeClockState = timeClockState,
                spendingAlertConfig = payCore.spendingAlertConfig,
                bills = obTx.bills,
                debts = obTx.debts,
                searchQuery = ctrl.searchQuery,
                selectedCategory = ctrl.selectedCategory,
                allTransactions = obTx.transactions,
                filteredTransactions = filteredTxs,
                uncategorizedCount = meta.uncategorizedCount,
                recentTransactions = obTx.transactions.take(5),
                categoryTotals = qualifiedCategoryTotals,
                monthlySpendTotal = monthlySpendTotal,
                totalDebt = totalDebt,
                showMissingReceiptsBanner = ctrl.showMissingReceiptsBanner,
                transactionsMissingReceipts = meta.transactionsMissingReceipts,
                selectedPeriod = ctrl.selectedPeriod,
                // Only compute full Analytics charts when the user actually opens the Charts view.
                analyticsReport = if (ctrl.isAnalyticsActive) {
                    AnalyticsEngine.generateReport(obTx.transactions, ctrl.selectedPeriod, debts = obTx.debts)
                } else {
                    AnalyticsEngine.generateReport(emptyList(), ctrl.selectedPeriod, debts = obTx.debts)
                },
                isScanningReceipt = upd.isScanningReceipt,
                availableTripNames = availableTripNames,
                availableYardNumbers = availableYardNumbers,
                tripNameByTransactionId = tripNameByTransactionId,
                availableUpdate = upd.availableUpdate,
                downloadState = upd.downloadState,
                showUpdateDialog = upd.showUpdateDialog
            )
        }
            // Run all the math above on a background CPU thread pool (`Dispatchers.Default`)
            // so the UI never freezes or drops frames.
            .flowOn(Dispatchers.Default)
            // Keep the stream alive while the screen is visible (+5 seconds grace period on rotation).
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = DashboardUiState()
            )

    /**
     * Single entry point for every button tap, toggle, and dialog action from `DashboardScreen`.
     * Database writes and network calls run inside `viewModelScope.launch { ... }` so they work
     * in the background without ever freezing the screen.
     */
    fun onEvent(event: DashboardUiEvent) {
        when (event) {
            // Customize which Bento tiles appear on Home and in what order
            is DashboardUiEvent.AddHomeModule -> homeModulesRepo.addModule(event.type)
            is DashboardUiEvent.RemoveHomeModule -> homeModulesRepo.removeModule(event.type)
            is DashboardUiEvent.MoveHomeModuleUp -> homeModulesRepo.moveModuleUp(event.type)
            is DashboardUiEvent.MoveHomeModuleDown -> homeModulesRepo.moveModuleDown(event.type)
            is DashboardUiEvent.MoveHomeModule -> homeModulesRepo.moveModule(event.fromIndex, event.toIndex)
            DashboardUiEvent.ResetHomeModules -> homeModulesRepo.resetToDefaults()
            // Reconcile checking balance or switch which month the Hero card displays
            is DashboardUiEvent.UpdateCurrentCashBalance -> billRepo.updateCurrentCashBalance(event.balance)
            is DashboardUiEvent.SelectMonthOffset -> selectedMonthOffset.value = event.offset.coerceAtLeast(0)
            // Mark bills/debts paid (syncing quick-marked bill payments into the transaction ledger so Balance updates)
            is DashboardUiEvent.ToggleBillPaid -> viewModelScope.launch {
                com.example.financehome.data.repository.ObligationTransactionSyncHelper.toggleBillPaidWithLedger(
                    bill = event.bill,
                    targetDate = event.targetDate,
                    billRepo = billRepo,
                    transactionRepo = transactionRepo
                )
            }
            is DashboardUiEvent.ToggleDebtPaid -> viewModelScope.launch {
                com.example.financehome.data.repository.ObligationTransactionSyncHelper.toggleDebtPaidWithLedger(
                    debt = event.debt,
                    targetDate = event.targetDate,
                    debtRepo = debtRepo,
                    transactionRepo = transactionRepo
                )
            }
            is DashboardUiEvent.PayDebt -> viewModelScope.launch {
                val cleanAmt = event.paymentAmount.coerceAtLeast(0.0)
                if (cleanAmt > 0.0) {
                    debtRepo.payDebt(event.debt.id, cleanAmt, targetDate = event.targetDate)
                    // Also insert a debit transaction linked to this debt so Recent Activity & Cash Flow reflect it.
                    val isExtra = cleanAmt > event.debt.minimumPayment
                    val extraStr = String.format(Locale.US, "%.2f", cleanAmt - event.debt.minimumPayment)
                    val note = if (isExtra) "Debt Payment (\$$extraStr extra)" else "Debt Minimum Payment"
                    val nowMillis = System.currentTimeMillis()
                    transactionRepo.insertTransaction(
                        Transaction(
                            id = UUID.randomUUID().toString(),
                            amount = cleanAmt,
                            merchant = "${event.debt.name} Payment",
                            category = "Debts",
                            type = TransactionType.DEBIT,
                            source = TransactionSource.MANUAL,
                            timestampMillis = nowMillis,
                            rawNotificationText = null,
                            notes = note,
                            isDiscretionary = false,
                            isSynced = false,
                            noReceiptNeeded = true,
                            linkedDebtId = event.debt.id
                        )
                    )
                    com.example.financehome.data.repository.ObligationTransactionSyncHelper.insertPaymentFeeTransaction(
                        transactionRepo = transactionRepo,
                        obligationName = event.debt.name,
                        principalAmount = cleanAmt,
                        feeAmount = event.feeAmount,
                        timestampMillis = nowMillis
                    )
                }
            }
            // Analytics view & spending alert preferences
            is DashboardUiEvent.SetAnalyticsActive -> isAnalyticsActive.value = event.active
            is DashboardUiEvent.UpdateSpendingAlertConfig -> spendingAlertRepo.updateConfig(event.config)
            DashboardUiEvent.SendTestSpendingAlert -> spendingAlertManager.sendTestAlert()
            is DashboardUiEvent.SetAnalyticsPeriod -> selectedPeriod.value = event.period
            // Stock watchlist refresh, add ticker (fetches live quote immediately), or remove ticker
            is DashboardUiEvent.RefreshStockPrices -> refreshStockPricesInternal(event.forceRefresh)
            is DashboardUiEvent.AddWatchlistTicker -> {
                val clean = event.ticker.trim().uppercase()
                if (clean.isNotBlank()) {
                    viewModelScope.launch {
                        portfolioRepo.addWatchlistTicker(clean)
                        // Switch to IO thread for network lookup, then store the price if valid.
                        val price = withContext(Dispatchers.IO) { marketDataRepo.getCurrentPrice(clean, forceRefresh = true) }
                        if (price != null && price > 0.0) {
                            livePrices.value = livePrices.value + (clean to price)
                            lastStockRefreshMillis.value = System.currentTimeMillis()
                        }
                    }
                }
            }
            is DashboardUiEvent.RemoveWatchlistTicker -> viewModelScope.launch {
                val h = (portfolioRepo.holdings.firstOrNull() ?: emptyList()).firstOrNull { it.ticker == event.ticker }
                if (h != null && h.totalShares <= 0.0) {
                    portfolioRepo.deleteHoldingByTicker(event.ticker)
                }
            }
            // In-app update dialog & APK download
            DashboardUiEvent.OpenUpdateDialog -> {
                val update = availableUpdate.value
                val cached = appUpdateRepo.getCachedApk(update?.versionName)
                if (cached != null) downloadState.value = DownloadState.Success(cached)
                showUpdateDialog.value = true
            }
            DashboardUiEvent.DismissUpdateDialog -> showUpdateDialog.value = false
            DashboardUiEvent.DismissUpdateBanner -> {
                dismissedUpdateVersion = availableUpdate.value?.versionName ?: dismissedUpdateVersion
                availableUpdate.value = null
            }
            DashboardUiEvent.CheckUpdatesIfDue -> checkUpdatesIfDueInternal(forceOnStartup = false)
            is DashboardUiEvent.StartDownload -> {
                updateDownloadJob?.cancel()
                updateDownloadJob = viewModelScope.launch {
                    appUpdateRepo.downloadApk(event.downloadUrl).collect { state -> downloadState.value = state }
                }
            }
            DashboardUiEvent.CancelUpdateDownload -> {
                updateDownloadJob?.cancel()
                updateDownloadJob = null
                downloadState.value = DownloadState.Idle
                appUpdateRepo.clearCachedApk()
            }
            // Transaction search, category chip toggle, editing, and travel reimbursement syncing
            is DashboardUiEvent.UpdateSearchQuery -> searchQuery.value = event.query
            is DashboardUiEvent.SelectCategory -> {
                // Tapping the already-selected category chip clears the filter.
                selectedCategory.value = if (selectedCategory.value == event.category) null else event.category
            }
            is DashboardUiEvent.UpdateTransactionCategory -> viewModelScope.launch {
                val updated = event.transaction.copy(category = event.newCategory)
                travelRepo.updateTransactionWithTravelSync(updated)
            }
            is DashboardUiEvent.UpdateTransactionDetails -> viewModelScope.launch {
                travelRepo.updateTransactionWithTravelSync(event.transaction)
            }
            is DashboardUiEvent.ToggleDiscretionary -> viewModelScope.launch {
                transactionRepo.updateTransaction(event.transaction.copy(isDiscretionary = event.isDiscretionary))
            }
            is DashboardUiEvent.ToggleReimbursable -> viewModelScope.launch {
                travelRepo.syncTransactionReimbursableFlag(event.transaction, event.isReimbursable)
            }
            is DashboardUiEvent.SetReimbursementStatus -> viewModelScope.launch {
                travelRepo.setTransactionReimbursementStatus(
                    transaction = event.transaction,
                    newStatus = event.newStatus,
                    alsoLogReimbursementCredit = (event.newStatus == com.example.financehome.domain.RefundableStatus.REIMBURSED)
                )
            }
            is DashboardUiEvent.UpdateTransactionTravelMetadata -> viewModelScope.launch {
                travelRepo.updateTransactionTravelMetadata(
                    transaction = event.transaction,
                    tripName = event.tripName,
                    yardNumber = event.yardNumber
                )
            }
            is DashboardUiEvent.DeleteTransaction -> viewModelScope.launch {
                // Roll back any bill/debt paid mark that was tied to this transaction before deleting.
                ObligationTransactionSyncHelper.deleteTransactionAndRollback(
                    transaction = event.transaction,
                    transactionRepo = transactionRepo,
                    billRepo = billRepo,
                    debtRepo = debtRepo
                )
            }
            // Missing receipts banner & OCR receipt scanning / line-item editing
            is DashboardUiEvent.DismissMissingReceiptsBanner -> {
                showMissingReceiptsBanner.value = false
                if (event.markAllAsNoReceipt) {
                    viewModelScope.launch { transactionRepo.markAllMissingAsNoReceipt() }
                }
            }
            is DashboardUiEvent.MarkNoReceiptNeeded -> viewModelScope.launch {
                transactionRepo.markNoReceiptNeeded(event.transactionId, event.noReceipt)
            }
            is DashboardUiEvent.AttachReceipt -> viewModelScope.launch {
                isScanningReceipt.value = true
                try {
                    val parsed = receiptRepo.processAndAttachReceipt(event.imageUriString, event.transactionId)
                    // If this purchase is linked to a refundable work-travel expense, mirror the receipt there too.
                    val linkedExpenseId = transactionRepo.getTransactionById(event.transactionId)?.linkedTravelExpenseId
                    if (linkedExpenseId != null) {
                        travelRepo.updateExpenseReceiptUri(
                            expenseId = linkedExpenseId,
                            uriString = event.imageUriString,
                            hasItemizedReceipt = parsed.items.isNotEmpty()
                        )
                    }
                    event.onDone?.invoke(Result.success(parsed))
                } catch (e: Exception) {
                    event.onDone?.invoke(Result.failure(e))
                } finally {
                    isScanningReceipt.value = false
                }
            }
            is DashboardUiEvent.AddReceiptItem -> viewModelScope.launch { receiptRepo.addReceiptItem(event.item) }
            is DashboardUiEvent.UpdateReceiptItem -> viewModelScope.launch { receiptRepo.updateReceiptItem(event.item) }
            is DashboardUiEvent.DeleteReceiptItem -> viewModelScope.launch { receiptRepo.deleteReceiptItem(event.item) }
            is DashboardUiEvent.RemoveReceipt -> viewModelScope.launch {
                val linkedExpenseId = transactionRepo.getTransactionById(event.transactionId)?.linkedTravelExpenseId
                receiptRepo.removeReceipt(event.transactionId)
                if (linkedExpenseId != null) {
                    travelRepo.updateExpenseReceiptUri(linkedExpenseId, null, hasItemizedReceipt = false)
                }
            }
            // Link or unlink a bank transaction to a scheduled bill/debt (keeps paid status in sync)
            is DashboardUiEvent.LinkTransactionToBill -> viewModelScope.launch {
                ObligationTransactionSyncHelper.linkTransactionToBill(
                    transactionId = event.transactionId,
                    billId = event.billId,
                    transactionRepo = transactionRepo,
                    billRepo = billRepo,
                    feeAmount = event.feeAmount
                )
            }
            is DashboardUiEvent.LinkTransactionToDebt -> viewModelScope.launch {
                ObligationTransactionSyncHelper.linkTransactionToDebt(
                    transactionId = event.transactionId,
                    debtId = event.debtId,
                    amount = event.amount,
                    transactionRepo = transactionRepo,
                    billRepo = billRepo,
                    debtRepo = debtRepo,
                    feeAmount = event.feeAmount
                )
            }
            is DashboardUiEvent.UnlinkTransactionObligation -> viewModelScope.launch {
                ObligationTransactionSyncHelper.unlinkTransactionObligation(
                    transactionId = event.transactionId,
                    transactionRepo = transactionRepo,
                    billRepo = billRepo,
                    debtRepo = debtRepo
                )
            }
            // Work Time Clock quick punch (advances Clock In -> Lunch -> Return -> Clock Out)
            DashboardUiEvent.AdvanceShiftPunch -> viewModelScope.launch {
                wageRepo.advanceShiftPunch(billRepo.paycheckConfig.value)
            }
            DashboardUiEvent.ResetActiveShift -> viewModelScope.launch {
                wageRepo.resetActiveShift()
            }
        }
    }

    /** Streams itemized receipt rows for a single transaction so the detail sheet stays live. */
    fun getReceiptItems(transactionId: String): Flow<List<ReceiptItem>> =
        receiptRepo.getReceiptItems(transactionId)

    /** Creates a temporary file + content URI so the Android camera can save a receipt photo. */
    fun createReceiptCaptureFile(): Pair<File, Uri> =
        receiptRepo.createReceiptCaptureFile()

    /**
     * Copies a photo picked from the gallery into the app's private storage (`suspend` means
     * it runs safely in the background without blocking the UI thread).
     */
    suspend fun savePickedImageToInternalStorage(uri: Uri): String =
        receiptRepo.savePickedImageToInternalStorage(uri)

    /**
     * Fetches stock/ETF prices for all holdings (or SPY/VOO/QQQ if empty).
     * First shows cached prices immediately so tiles aren't blank, then fetches live quotes in parallel.
     */
    private fun refreshStockPricesInternal(forceRefresh: Boolean = true) {
        viewModelScope.launch {
            isRefreshingStocks.value = true
            try {
                val tickers = (portfolioRepo.holdings.firstOrNull() ?: emptyList())
                    .map { it.ticker }
                    .ifEmpty { listOf("SPY", "VOO", "QQQ") }
                // Step 1: Load quick cached/fallback prices on a disk/network thread (`Dispatchers.IO`).
                val cachedMap = withContext(Dispatchers.IO) {
                    val map = mutableMapOf<String, Double>()
                    for (t in tickers.distinct()) {
                        val cached = marketDataRepo.getCachedOrFallbackPrice(t)
                        if (cached != null && cached > 0.0) map[t] = cached
                    }
                    map
                }
                if (cachedMap.isNotEmpty() && livePrices.value.isEmpty()) {
                    livePrices.value = cachedMap
                }

                // Step 2: Fetch fresh prices for every ticker at the same time (`async` + `awaitAll`).
                val updated = withContext(Dispatchers.IO) {
                    coroutineScope {
                        tickers.distinct()
                            .map { t ->
                                async {
                                    t to marketDataRepo.getCurrentPrice(t, forceRefresh = forceRefresh)
                                }
                            }
                            .awaitAll()
                            .mapNotNull { (ticker, price) ->
                                price?.takeIf { it > 0.0 }?.let { ticker to it }
                            }
                            .toMap()
                    }
                }
                if (updated.isNotEmpty()) {
                    livePrices.value = livePrices.value + updated
                    lastStockRefreshMillis.value = System.currentTimeMillis()
                }
            } catch (_: Exception) {
            } finally {
                isRefreshingStocks.value = false
            }
        }
    }

    /** Watches for newly added stock tickers and automatically fetches their prices once. */
    private fun observeNewHoldingsForPrices() {
        viewModelScope.launch {
            portfolioRepo.holdings.collect { holdings ->
                val missingTickers = holdings
                    .map { it.ticker.uppercase().trim() }
                    .distinct()
                    .filter { it.isNotBlank() && !livePrices.value.containsKey(it) }
                if (missingTickers.isNotEmpty()) {
                    val fetched = withContext(Dispatchers.IO) {
                        val map = mutableMapOf<String, Double>()
                        for (t in missingTickers) {
                            val p = marketDataRepo.getCurrentPrice(t, forceRefresh = false)
                            if (p != null && p > 0.0) map[t] = p
                        }
                        map
                    }
                    if (fetched.isNotEmpty()) {
                        livePrices.value = livePrices.value + fetched
                        lastStockRefreshMillis.value = System.currentTimeMillis()
                    }
                }
            }
        }
    }

    /**
     * Checks GitHub Releases for a newer app version, respecting the 15-minute cooldown
     * unless `forceOnStartup` is true.
     */
    private fun checkUpdatesIfDueInternal(forceOnStartup: Boolean) {
        if (!appUpdateRepo.isAutoCheckEnabled() || isCheckingUpdates) return
        val now = System.currentTimeMillis()
        if (!forceOnStartup) {
            val lastCheck = maxOf(lastUpdateAttemptMillis, appUpdateRepo.getLastCheckTime())
            if (lastCheck > 0L && (now - lastCheck) < UPDATE_CHECK_THROTTLE_MILLIS) {
                return
            }
        }
        isCheckingUpdates = true
        lastUpdateAttemptMillis = now
        viewModelScope.launch {
            try {
                val result = appUpdateRepo.checkForUpdate()
                result.onSuccess { info ->
                    if (info != null && info.isNewer) {
                        if (info.versionName != dismissedUpdateVersion) {
                            availableUpdate.value = info
                        }
                    } else {
                        availableUpdate.value = null
                    }
                }
            } finally {
                isCheckingUpdates = false
            }
        }
    }

    // Runs once when the Home ViewModel is first created: checks updates, loads stock quotes,
    // and starts watching for any new tickers added on the Invest tab.
    init {
        checkUpdatesIfDueInternal(forceOnStartup = true)
        refreshStockPricesInternal(forceRefresh = true)
        observeNewHoldingsForPrices()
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

    // Internal helper bundles used only inside this file to pass grouped flow outputs cleanly
    // into the final `combine(...)` block above.
    private data class PayCoreSnapshot(
        val paycheckConfig: PaycheckConfig,
        val wageConfig: WageConfig,
        val spendingAlertConfig: SpendingAlertConfig,
        val currentCashBalance: Double,
        val travelCompensation: PayPeriodTravelCompensation,
        val timePunches: List<TimePunchEntity>,
        val travelWeeks: List<TravelWeekEntity>,
        val travelPayConfig: TravelPayConfig,
        val refundableExpenses: List<RefundableExpenseEntity>
    ) {
        val travelExtra: Double get() = travelCompensation.totalExtraIncome
    }

    private data class ObligationsTxSnapshot(
        val bills: List<Bill>,
        val debts: List<Debt>,
        val occurrences: List<com.example.financehome.data.model.BillOccurrenceEntity>,
        val transactions: List<Transaction>
    )

    private data class ControlsSnapshot(
        val monthOffset: Int,
        val selectedPeriod: AnalyticsPeriod,
        val searchQuery: String,
        val selectedCategory: String?,
        val showMissingReceiptsBanner: Boolean,
        val isAnalyticsActive: Boolean
    )

    private data class UpdateBannerSnapshot(
        val isScanningReceipt: Boolean,
        val availableUpdate: AppUpdateInfo?,
        val downloadState: DownloadState,
        val showUpdateDialog: Boolean
    )

    private data class TravelMetaSnapshot(
        val cashBufferState: com.example.financehome.domain.LiveCashBufferState,
        val homeModules: List<HomeModuleType>,
        val travelSummary: TravelDashboardSummary,
        val pinnedTravelInfos: List<TravelInfoRecordEntity>,
        val allTravelInfoRecords: List<TravelInfoRecordEntity>,
        val uncategorizedCount: Int,
        val categoryTotals: List<CategoryTotal>,
        val transactionsMissingReceipts: List<Transaction>
    )
}

/**
 * Ready-to-display data for `UnifiedMonthlyHeroCard` and its `MonthlyScheduleSheet` popup:
 * starting balance, projected month-end buffer, income breakdown (wages, per diem, bonuses,
 * refunds), monthly bill/debt totals, and the chronological list of events for the chosen month.
 */
@androidx.compose.runtime.Immutable
data class DashboardMonthlyOutlook(
    val selectedYearMonth: YearMonth = YearMonth.now(),
    val monthOffset: Int = 0,
    val currentAvailableBalance: Double = 0.0,
    val expectedInflows: Double = 0.0,
    val remainingBills: Double = 0.0,
    val projectedEndOfMonthBalance: Double = 0.0,
    val statusLevel: OutlookStatusLevel = OutlookStatusLevel.ON_TRACK,
    val bufferCoverageRatio: Float = 1.0f,
    val chronologicalEvents: List<MonthlyEventItem> = emptyList(),
    val immediateNextEvent: MonthlyEventItem? = null,
    val payDaysCount: Int = 0,
    val estimatedMonthlyIncome: Double = 0.0,
    val estimatedBasePaychecksIncome: Double = 0.0,
    val estimatedPerDiemIncome: Double = 0.0,
    val estimatedTravelBonusIncome: Double = 0.0,
    val estimatedRefundsIncome: Double = 0.0,
    val settledRefundsIncome: Double = 0.0,
    val pendingRefundsIncome: Double = 0.0,
    val settledPaychecksIncome: Double = 0.0,
    val payCycles: List<MonthlyPayCycleBreakdown> = emptyList(),
    val totalMonthlyBills: Double = 0.0,
    val totalMonthlyDebts: Double = 0.0,
    val unpaidMonthlyBills: Double = 0.0,
    val unpaidMonthlyDebts: Double = 0.0,
    val totalObligations: Double = 0.0,
    val remainingDebts: Double = 0.0,
    val paycheckBufferRemaining: Double = 0.0,
    val basePaycheckBuffer: Double = 0.0,
    val safeToSpendAlertLevel: com.example.financehome.domain.SafeToSpendAlertLevel =
        com.example.financehome.domain.SafeToSpendAlertLevel.HEALTHY,
    val daysUntilPay: Long = 0L,
    val refundSourceLabels: List<String> = emptyList()
)

/** Summary of bills and debt minimums due between the current payday and the following payday. */
@androidx.compose.runtime.Immutable
data class BillsThisCheckState(
    val payDate: LocalDate = LocalDate.now(),
    val followingPayDate: LocalDate = LocalDate.now().plusDays(14),
    val obligations: List<UpcomingObligationItem> = emptyList(),
    val totalDue: Double = 0.0,
    val unpaidTotal: Double = 0.0,
    val paidCount: Int = 0,
    val totalCount: Int = 0,
    val takeHomePay: Double = 0.0
)

/** One stock or ETF row shown in the Stocks Bento tile or Stock Watchlist card. */
@androidx.compose.runtime.Immutable
data class HomeStockQuote(
    val ticker: String,
    val price: Double,
    val sharesOwned: Double = 0.0,
    val marketValue: Double = 0.0,
    val gainLoss: Double = 0.0,
    val gainLossPercent: Double = 0.0
)

/** Entire watchlist & portfolio gain/loss snapshot for the Home Stocks tile. */
@androidx.compose.runtime.Immutable
data class StockWatchlistState(
    val quotes: List<HomeStockQuote> = emptyList(),
    val totalPortfolioValue: Double = 0.0,
    val totalPortfolioGainLoss: Double = 0.0,
    val totalPortfolioGainPercent: Double = 0.0,
    val hasHoldingsWithShares: Boolean = false,
    val isRefreshing: Boolean = false,
    val lastUpdatedMillis: Long = 0L
)

/** 1-, 5-, and 10-year compound wealth projections assuming `assumedRatePercent` annual return. */
@androidx.compose.runtime.Immutable
data class ProjectedValuesState(
    val projectedEndOfMonthBuffer: Double = 0.0,
    val projectedMonthlySurplus: Double = 0.0,
    val projectedAnnualSurplus: Double = 0.0,
    val projected1YearWealth: Double = 0.0,
    val projected5YearWealth: Double = 0.0,
    val projected10YearWealth: Double = 0.0,
    val assumedRatePercent: Double = 7.0
)
