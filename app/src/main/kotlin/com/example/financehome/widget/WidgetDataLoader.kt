/**
 * ============================================================================
 * FILE: WidgetDataLoader.kt
 * ============================================================================
 * WHAT THIS FILE IS IN EVERYDAY TERMS:
 * Think of this file as the "kitchen prep station" for all 6 home-screen widgets.
 * Because home-screen widgets live outside the main app, they can't directly
 * watch live app screens. Whenever a widget needs to draw or refresh itself,
 * it asks `WidgetDataLoader.loadSnapshot(...)` to gather every needed number
 * from phone storage in one clean package (`WidgetSnapshot`):
 *   - Live Cash Buffer & Month-End Balance Projection
 *   - Safe-to-Spend cushion & daily spending pace
 *   - Unpaid vs. paid bills for the current paycheck window
 *   - Up to 3 stock/ETF quotes + 5-year and 10-year wealth projections
 *   - Current Time Clock shift status and worked hours
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Defines `WidgetEntryPoint` (a Hilt bridge) so background classes outside
 *   normal UI screens (`FinanceWidgets`, `WidgetRenderer`, `DailySyncWorker`)
 *   can access our 8 repositories.
 * - Uses the exact same domain calculators as the main app (`PaycheckCalculator`,
 *   `WageCalculator`, `InvestmentProjector`, `DateRangeHelper`) so widgets never
 *   disagree with the numbers inside the app.
 *
 * WHAT IS SAFE FOR A BEGINNER TO EDIT VS. LEAVE ALONE:
 * - SAFE TO EDIT: The 3 default stock tickers if you have no holdings yet
 *   (`listOf("SPY", "VOO", "QQQ")`), the 7% assumed annual investment return
 *   (`0.07`), or the projection years (`5` and `10`).
 * - LEAVE ALONE: `WidgetEntryPoint` Hilt annotations, `withContext(Dispatchers.IO)`,
 *   the `async`/`awaitAll` parallel stock loader, and the `PaycheckCalculator`
 *   / `DateRangeHelper` math.
 * ============================================================================
 */
package com.example.financehome.widget

import android.content.Context
import com.example.financehome.data.model.ShiftStatus
import com.example.financehome.data.model.TransactionType
import com.example.financehome.data.model.isBillPaidForDate
import com.example.financehome.data.repository.BillRepository
import com.example.financehome.data.repository.DebtRepository
import com.example.financehome.data.repository.MarketDataRepository
import com.example.financehome.data.repository.PortfolioRepository
import com.example.financehome.data.repository.SpendingAlertRepository
import com.example.financehome.data.repository.TransactionRepository
import com.example.financehome.data.repository.TravelRepository
import com.example.financehome.data.repository.WageRepository
import com.example.financehome.domain.DateRangeHelper
import com.example.financehome.domain.InvestmentProjector
import com.example.financehome.domain.LiveCashBufferState
import com.example.financehome.domain.ObligationType
import com.example.financehome.domain.PayFrequency
import com.example.financehome.domain.PaycheckCalculator
import com.example.financehome.domain.SafeToSpendStatus
import com.example.financehome.domain.UpcomingObligationItem
import com.example.financehome.domain.WageCalculator
import com.example.financehome.domain.isInternalTransfer
import com.example.financehome.domain.isQualifiedSpending
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Hilt EntryPoint bridge that exposes our app-wide singleton repositories to
 * background components (widgets and WorkManager workers) that Android creates
 * outside normal Jetpack Compose screens.
 */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface WidgetEntryPoint {
    fun billRepository(): BillRepository
    fun debtRepository(): DebtRepository
    fun transactionRepository(): TransactionRepository
    fun wageRepository(): WageRepository
    fun spendingAlertRepository(): SpendingAlertRepository
    fun portfolioRepository(): PortfolioRepository
    fun marketDataRepository(): MarketDataRepository
    fun travelRepository(): TravelRepository
}

/**
 * Snapshot of work-shift state needed to draw the Time Clock widget.
 */
data class TimeClockWidgetState(
    val status: ShiftStatus = ShiftStatus.CLOCKED_OUT,
    val activeTimestampMillis: Long? = null,
    val todayWorkedHours: Double = 0.0,
    val cycleWorkedHours: Double = 0.0,
    val week1Hours: Double = 40.0,
    val week2Hours: Double = 40.0,
    val payFrequencyLabel: String = "Bi-weekly",
    val isWeeklyFrequency: Boolean = false,
    val overtimeHours: Double = 0.0,
    val sickHours: Double = 0.0,
    val holidayHours: Double = 0.0
)

/**
 * Complete bundle of pre-calculated financial data passed to `WidgetRenderer`
 * so every home-screen widget can draw itself without doing any math or DB calls.
 */
data class WidgetSnapshot(
    val cashBuffer: LiveCashBufferState,
    val safeToSpend: SafeToSpendStatus,
    val projectedEndOfMonthBuffer: Double,
    val billsWindowLabel: String,
    val billsUnpaidTotal: Double,
    val billsItems: List<UpcomingObligationItem>,
    val stockQuotes: List<Pair<String, Double>>,
    val monthlySurplus: Double,
    val projected5Year: Double,
    val projected10Year: Double,
    val timeClock: TimeClockWidgetState = TimeClockWidgetState()
)

/**
 * Singleton helper that loads all widget data cleanly on a background I/O thread.
 */
object WidgetDataLoader {

    /**
     * Reads saved data from all repositories, runs paycheck/investment/time-clock
     * math, and returns a single `WidgetSnapshot`.
     *
     * Marked `suspend` and wrapped in `withContext(Dispatchers.IO)` so heavy database
     * queries and optional stock API calls never freeze the device.
     *
     * @param forceNetworkStockRefresh When true, fetches fresh stock quotes from the
     *        network; when false, reads fast cached quotes from Room storage.
     */
    suspend fun loadSnapshot(
        context: Context,
        forceNetworkStockRefresh: Boolean = false
    ): WidgetSnapshot = withContext(Dispatchers.IO) {
        // Connect to Hilt repositories via WidgetEntryPoint
        val entry = EntryPointAccessors.fromApplication(
            context.applicationContext,
            WidgetEntryPoint::class.java
        )

        val billRepo = entry.billRepository()
        val debtRepo = entry.debtRepository()
        val txRepo = entry.transactionRepository()
        val wageRepo = entry.wageRepository()
        val alertRepo = entry.spendingAlertRepository()
        val portfolioRepo = entry.portfolioRepository()
        val marketRepo = entry.marketDataRepository()
        val travelRepo = entry.travelRepository()

        val currentDate = LocalDate.now()
        val nowMillis = System.currentTimeMillis()
        val paycheckConfig = billRepo.paycheckConfig.value
        val wageConfig = wageRepo.wageConfig.value
        val alertConfig = alertRepo.config.value

        // `.first()` grabs the current list from each Room Flow snapshot
        val bills = billRepo.getAllBills().first()
        val debts = debtRepo.getAllDebts().first()
        val occurrences = billRepo.allOccurrences.first()
        val allTxs = txRepo.getAllTransactions().first()
        val holdings = portfolioRepo.holdings.first()
        val cashBuffer = billRepo.getLiveCashBufferStateSync()

        // Determine the active paycheck date window and use the unified paycheck estimator
        val anchorPayDate = LocalDate.ofEpochDay(paycheckConfig.anchorPayDateEpochDay)
        val payPeriodRange = DateRangeHelper.getPayPeriodRange(
            anchorPayDate = anchorPayDate,
            frequency = paycheckConfig.frequency,
            currentDate = currentDate
        )
        val workPeriod = PaycheckCalculator.getActiveWorkPeriod(paycheckConfig, currentDate)
        val allPunches = wageRepo.allTimePunches.first()
        val allTravelWeeks = travelRepo.travelWeeks.first()
        val travelPayConfig = travelRepo.travelPayConfig.value
        val isArrears = paycheckConfig.anchorWorkPeriodStartEpochDay != null
        val allowActiveVerified = !isArrears || !currentDate.isBefore(workPeriod.endDate.minusDays(2))
        val activeCheck = PaycheckCalculator.estimatePaycheckForWorkPeriod(
            workPeriod = workPeriod,
            paycheckConfig = paycheckConfig,
            wageConfig = wageConfig,
            timePunches = allPunches,
            travelWeeks = allTravelWeeks,
            travelPayConfig = travelPayConfig,
            allowVerifiedPay = allowActiveVerified,
            allowManualHolidayOverrides = true,
            includePaidOutTravel = false,
            currentDate = currentDate,
            computeNetWorkedMillis = { wageRepo.computeNetWorkedMillis(it, nowMillis) }
        )

        val wageEst = activeCheck.wageEstimate
        val travelComp = activeCheck.travelCompensation
        val baseWageEst = WageCalculator.calculateBaselineEstimate(wageConfig, paycheckConfig.frequency)
        val currentTakeHome = activeCheck.totalExpectedDeposit
        val baselineTakeHome = if (wageConfig.autoSyncPaycheckPlanner) baseWageEst.effectiveTakeHomePay else paycheckConfig.typicalTakeHomePay

        // Subtract protected low-cushion threshold so alerts/widgets only count usable buffer cash
        val bufferCushion = (cashBuffer.liveBalance - alertConfig.lowCushionThreshold).coerceAtLeast(0.0)
        val rawBreakdown = PaycheckCalculator.calculateBreakdown(
            bills = bills,
            debts = debts,
            config = paycheckConfig,
            currentDate = currentDate,
            currentTakeHomePay = currentTakeHome,
            baselineTakeHomePay = baselineTakeHome,
            isCurrentPeriodOvertime = wageEst.overtimeHours > 0.0,
            currentPeriodOvertimeHours = wageEst.overtimeHours,
            availableCashBuffer = bufferCushion,
            occurrences = occurrences,
            wageEstimate = if (wageConfig.autoSyncPaycheckPlanner) wageEst else null,
            travelCompensation = travelComp
        )
        val fundedCheck = PaycheckCalculator.resolveCurrentFundedCheck(
            bills = bills,
            debts = debts,
            paycheckConfig = paycheckConfig,
            wageConfig = wageConfig,
            timePunches = allPunches,
            travelWeeks = allTravelWeeks,
            travelPayConfig = travelPayConfig,
            occurrences = occurrences,
            currentDate = currentDate,
            computeNetWorkedMillis = { wageRepo.computeNetWorkedMillis(it, nowMillis) }
        )
        val fundedObligations = fundedCheck.obligationsInSpendingCycle
        val breakdown = if (fundedCheck.fundedTakeHomePay != null) {
            val fundedSafe = fundedCheck.fundedTakeHomePay - rawBreakdown.perPaycheckReserve
            rawBreakdown.copy(
                fundedFromPayDate = fundedCheck.fundedPayDate,
                fundedFromTakeHomePay = fundedCheck.fundedTakeHomePay,
                fundedFromTravelExtra = fundedCheck.fundedTravelExtra,
                obligationsDueInPeriod = fundedObligations,
                windowObligationsTotal = fundedObligations.sumOf { it.amount },
                unpaidWindowObligationsTotal = fundedObligations.filter { !it.isPaid }.sumOf { it.amount },
                currentTakeHomePay = fundedCheck.fundedTakeHomePay,
                currentSafeToSpend = fundedSafe,
                perPaycheckSafeToSpend = fundedSafe
            )
        } else {
            rawBreakdown
        }

        // Filter transactions to the current pay cycle and exclude fixed bills/debts/rent
        val paidOccurrenceTxIds = occurrences.mapNotNull { it.matchedTransactionId }.toSet()
        val cycleTxs = allTxs.filter { payPeriodRange.containsMillis(it.timestampMillis) }
        val discretionaryTxs = cycleTxs.filter { tx ->
            !PaycheckCalculator.isFixedObligationTransaction(
                transaction = tx,
                bills = bills,
                debts = debts,
                paidOccurrenceTxIds = paidOccurrenceTxIds
            )
        }
        // Net discretionary spending = debits minus non-transfer refunds/credits (never below $0)
        val debits = discretionaryTxs.filter { it.isQualifiedSpending() }.sumOf { it.amount }
        val credits = discretionaryTxs.filter { it.type == TransactionType.CREDIT && !it.isInternalTransfer() }.sumOf { it.amount }
        val spentThisCycle = maxOf(0.0, debits - credits)

        val safeStatus = PaycheckCalculator.calculateSafeToSpendStatus(
            breakdown = breakdown,
            config = paycheckConfig,
            spentThisCycle = spentThisCycle,
            alertConfig = alertConfig,
            currentDate = currentDate,
            cycleStartDate = payPeriodRange.startDate,
            nextPayDate = payPeriodRange.endDate,
            currentCashBalance = cashBuffer.liveBalance,
            availableBufferCushion = bufferCushion
        )

        // Calculate projected end-of-month bank balance
        val paidEpochDays = occurrences.filter { it.isPaid }.map { it.dueDateEpochDay }.toSet()
        val outlook = PaycheckCalculator.calculateMultiMonthOutlook(
            currentBalance = cashBuffer.liveBalance,
            bills = bills,
            debts = debts,
            config = paycheckConfig,
            takeHomePay = currentTakeHome,
            targetMonthOffset = 0,
            currentDate = currentDate,
            occurrences = occurrences,
            paidOccurrenceEpochDays = paidEpochDays,
            lowBufferThreshold = alertConfig.lowCushionThreshold
        )

        // Sync each bill's paid flag against recorded BillOccurrence rows for accurate widget checkmarks
        val syncedObligations = breakdown.obligationsDueInPeriod.map { item ->
            if (item.type == ObligationType.BILL) {
                val occPaid = occurrences.isBillPaidForDate(item.id, item.dueDate)
                if (occPaid != null) item.copy(isPaid = occPaid) else item
            } else {
                item
            }
        }
        val unpaidBillsTotal = syncedObligations.filter { !it.isPaid }.sumOf { it.amount }
        val dtf = DateTimeFormatter.ofPattern("MMM d", Locale.US)
        val billsWindow = "${breakdown.currentPayDate.format(dtf)} – ${breakdown.followingPayDate.format(dtf)}"

        // Pick up to 3 display tickers (or default ETFs), plus any tickers you actively own
        val tickers = holdings.map { it.ticker }.ifEmpty { listOf("SPY", "VOO", "QQQ") }.distinct().take(3)
        val priceLookupTickers = (tickers + holdings.filter { it.totalShares > 0.0 }.map { it.ticker }).distinct()
        // `async` + `awaitAll()` fetches all ticker prices at the same time in parallel
        val fetchedPriceMap = coroutineScope {
            priceLookupTickers.map { t ->
                async {
                    val p = if (forceNetworkStockRefresh) {
                        marketRepo.getCurrentPrice(t, forceRefresh = true)
                    } else {
                        marketRepo.getCachedOrFallbackPrice(t)
                    }
                    t to p
                }
            }.awaitAll().toMap()
        }
        val quotes = tickers.map { t ->
            t to (fetchedPriceMap[t] ?: 0.0)
        }

        // Value existing portfolio and project 5-year & 10-year compound growth at 7% annual return
        val portfolioValue = holdings.filter { it.totalShares > 0.0 }.sumOf { h ->
            val p = fetchedPriceMap[h.ticker] ?: h.averageBuyPrice
            h.totalShares * p
        }
        val monthlySurplus = (breakdown.perPaycheckSafeToSpend * paycheckConfig.frequency.paychecksPerYear) / 12.0
        val investMonthly = maxOf(0.0, monthlySurplus)
        val proj5Y = InvestmentProjector.futureValue(portfolioValue, 0.07, 5) +
            InvestmentProjector.dcaFutureValue(investMonthly, 0.07, 5)
        val proj10Y = InvestmentProjector.futureValue(portfolioValue, 0.07, 10) +
            InvestmentProjector.dcaFutureValue(investMonthly, 0.07, 10)

        // Load Time Clock shift status, last punch timestamp, and today/cycle hours
        val activeShift = wageRepo.getActiveShiftSync()
        val latestShift = wageRepo.getLatestShiftSync()
        val shiftStatus = ShiftStatus.fromString(activeShift?.status)
        val activeTs = when (shiftStatus) {
            ShiftStatus.WORKING -> activeShift?.clockInTime
            ShiftStatus.ON_LUNCH -> activeShift?.lunchOutTime
            ShiftStatus.POST_LUNCH -> activeShift?.lunchInTime
            ShiftStatus.CLOCKED_OUT ->
                latestShift?.takeIf { it.shiftDateEpochDay == currentDate.toEpochDay() }?.clockOutTime
                    ?: latestShift?.clockOutTime
                    ?: latestShift?.clockInTime
        }
        val todayHours = wageRepo.getTodayWorkedHoursSync(currentDate, nowMillis)
        val cycleHours = wageRepo.getCycleWorkedHoursSync(paycheckConfig, currentDate, nowMillis)
        val cycleStartEpoch = workPeriod.startDate.toEpochDay()
        val cycleEndEpoch = workPeriod.endDate.toEpochDay()
        val activePeriodSummary = WageCalculator.summarizePeriodPunches(
            period = workPeriod,
            periodPunches = allPunches.filter { it.shiftDateEpochDay in cycleStartEpoch until cycleEndEpoch },
            wageConfig = wageConfig,
            isWeekly = paycheckConfig.frequency == PayFrequency.WEEKLY,
            computeNetWorkedMillis = { wageRepo.computeNetWorkedMillis(it, nowMillis) }
        )
        val projectedClockEst = WageCalculator.calculateProjectedPeriodEstimate(
            period = workPeriod,
            allPunches = allPunches,
            wageConfig = wageConfig,
            frequency = paycheckConfig.frequency,
            allowVerifiedPay = false,
            allowManualHolidayOverrides = true,
            computeNetWorkedMillis = { wageRepo.computeNetWorkedMillis(it, nowMillis) }
        )

        WidgetSnapshot(
            cashBuffer = cashBuffer,
            safeToSpend = safeStatus,
            projectedEndOfMonthBuffer = outlook.projectedEndOfMonthBuffer,
            billsWindowLabel = billsWindow,
            billsUnpaidTotal = unpaidBillsTotal,
            billsItems = syncedObligations,
            stockQuotes = quotes,
            monthlySurplus = monthlySurplus,
            projected5Year = proj5Y,
            projected10Year = proj10Y,
            timeClock = TimeClockWidgetState(
                status = shiftStatus,
                activeTimestampMillis = activeTs,
                todayWorkedHours = todayHours,
                cycleWorkedHours = cycleHours,
                week1Hours = activePeriodSummary.week1Hours,
                week2Hours = activePeriodSummary.week2Hours,
                payFrequencyLabel = paycheckConfig.frequency.displayName,
                isWeeklyFrequency = paycheckConfig.frequency == PayFrequency.WEEKLY,
                overtimeHours = projectedClockEst.overtimeHours,
                sickHours = projectedClockEst.sickHours,
                holidayHours = projectedClockEst.holidayHours
            )
        )
    }
}
