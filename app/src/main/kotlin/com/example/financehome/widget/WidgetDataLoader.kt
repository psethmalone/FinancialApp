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

data class TimeClockWidgetState(
    val status: ShiftStatus = ShiftStatus.CLOCKED_OUT,
    val activeTimestampMillis: Long? = null,
    val todayWorkedHours: Double = 0.0,
    val cycleWorkedHours: Double = 0.0,
    val week1Hours: Double = 40.0,
    val week2Hours: Double = 40.0,
    val payFrequencyLabel: String = "Bi-weekly",
    val isWeeklyFrequency: Boolean = false
)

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

object WidgetDataLoader {

    suspend fun loadSnapshot(
        context: Context,
        forceNetworkStockRefresh: Boolean = false
    ): WidgetSnapshot = withContext(Dispatchers.IO) {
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

        val bills = billRepo.getAllBills().first()
        val debts = debtRepo.getAllDebts().first()
        val occurrences = billRepo.allOccurrences.first()
        val allTxs = txRepo.getAllTransactions().first()
        val holdings = portfolioRepo.holdings.first()
        val cashBuffer = billRepo.getLiveCashBufferStateSync()

        val anchorPayDate = LocalDate.ofEpochDay(paycheckConfig.anchorPayDateEpochDay)
        val payPeriodRange = DateRangeHelper.getPayPeriodRange(
            anchorPayDate = anchorPayDate,
            frequency = paycheckConfig.frequency,
            currentDate = currentDate
        )
        val workPeriod = PaycheckCalculator.getActiveWorkPeriod(paycheckConfig, currentDate)
        val travelComp = travelRepo.getActivePayPeriodCompensationSync(
            cycleStartDate = workPeriod.startDate,
            cycleEndDate = workPeriod.endDate
        )

        val wageEst = WageCalculator.calculateEstimate(wageConfig, paycheckConfig.frequency)
        val baseWageEst = WageCalculator.calculateBaselineEstimate(wageConfig, paycheckConfig.frequency)
        val baseCurrentTakeHome = if (wageConfig.autoSyncPaycheckPlanner) wageEst.effectiveTakeHomePay else paycheckConfig.typicalTakeHomePay
        val currentTakeHome = baseCurrentTakeHome + travelComp.totalExtraIncome
        val baselineTakeHome = if (wageConfig.autoSyncPaycheckPlanner) baseWageEst.effectiveTakeHomePay else paycheckConfig.typicalTakeHomePay

        val bufferCushion = (cashBuffer.liveBalance - alertConfig.lowCushionThreshold).coerceAtLeast(0.0)
        val breakdown = PaycheckCalculator.calculateBreakdown(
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

        val tickers = holdings.map { it.ticker }.ifEmpty { listOf("SPY", "VOO", "QQQ") }.distinct().take(3)
        val priceLookupTickers = (tickers + holdings.filter { it.totalShares > 0.0 }.map { it.ticker }).distinct()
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
                week1Hours = wageConfig.week1Hours,
                week2Hours = wageConfig.week2Hours,
                payFrequencyLabel = paycheckConfig.frequency.displayName,
                isWeeklyFrequency = paycheckConfig.frequency == PayFrequency.WEEKLY
            )
        )
    }
}
