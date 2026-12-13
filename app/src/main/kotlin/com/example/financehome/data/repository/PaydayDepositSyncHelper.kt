/**
 * ============================================================================
 * FILE: PaydayDepositSyncHelper.kt
 * ============================================================================
 * WHAT THIS FILE IS IN EVERYDAY TERMS:
 * Automatically posts your expected paycheck deposit on payday if no real bank
 * SMS or app notification already recorded it. That keeps your active checking
 * Balance, Safe-to-Spend, and End-of-Month Outlook accurate even if your bank
 * didn't send an alert on payday morning.
 *
 * HOW IT AVOIDS DOUBLE-COUNTING:
 * 1. Before adding anything, it calls `PaycheckCalculator.hasSettledDepositForPayDate`
 *    across a +-2 day window around payday to see if a direct-deposit notification
 *    or manual income entry already arrived.
 * 2. Each auto-added entry uses a deterministic ID (`auto_payday_<epochDay>`), so
 *    running this sync multiple times across screens or background workers never
 *    inserts duplicates.
 * 3. If a real bank SMS/notification deposit arrives later on payday,
 *    `FinanceNotificationListenerService` replaces the `auto_payday_` placeholder
 *    with the exact bank deposit automatically.
 * ============================================================================
 */
package com.example.financehome.data.repository

import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TransactionSource
import com.example.financehome.data.model.TransactionType
import com.example.financehome.domain.PaycheckCalculator
import com.example.financehome.domain.TravelCalculator
import com.example.financehome.domain.WageCalculator
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

object PaydayDepositSyncHelper {

    const val AUTO_PAYDAY_TX_PREFIX = "auto_payday_"
    const val PAYDAY_EPOCH_NOTE_TAG = "payday_epoch:"

    fun autoPaydayTxId(payDate: LocalDate): String = "$AUTO_PAYDAY_TX_PREFIX${payDate.toEpochDay()}"

    /**
     * Checks whether any due payday(s) up through [currentDate] are missing a matching income
     * deposit transaction and inserts expected paycheck deposit rows as needed.
     *
     * Returns the list of newly created auto-deposit [Transaction] rows (empty if none were due
     * or all were already recorded).
     */
    suspend fun syncDuePaydayDeposits(
        billRepo: BillRepository,
        wageRepo: WageRepository,
        travelRepo: TravelRepository,
        transactionRepo: TransactionRepository,
        currentDate: LocalDate = LocalDate.now(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): List<Transaction> {
        if (!billRepo.hasConfiguredPaycheckSchedule()) return emptyList()

        val paycheckConfig = billRepo.paycheckConfig.value
        val wageConfig = wageRepo.wageConfig.value
        val travelPayConfig = travelRepo.travelPayConfig.value
        val cashSnapshot = billRepo.cashBufferState.value
        val allPunches = wageRepo.allTimePunches.first()
        val allTravelWeeks = travelRepo.travelWeeks.first()
        val existingTxs = transactionRepo.getAllTransactions().first().toMutableList()

        val todayEpoch = currentDate.toEpochDay()
        val lastChecked = billRepo.getLastAutoPaydayCheckedEpoch()
        val windowStartEpoch = if (lastChecked == null) {
            // First run on an existing install: only inspect today (do not backfill older paydays).
            todayEpoch
        } else {
            maxOf(lastChecked + 1L, todayEpoch - 31L)
        }
        if (windowStartEpoch > todayEpoch) return emptyList()

        val anchorPayDate = LocalDate.ofEpochDay(paycheckConfig.anchorPayDateEpochDay)
        val candidateMonths = listOf(
            YearMonth.from(LocalDate.ofEpochDay(windowStartEpoch)).minusMonths(1),
            YearMonth.from(LocalDate.ofEpochDay(windowStartEpoch)),
            YearMonth.from(currentDate),
            YearMonth.from(currentDate).plusMonths(1)
        ).distinct()

        val duePayEntries = candidateMonths
            .flatMap { ym ->
                PaycheckCalculator.getPayDateEntriesForMonth(
                    year = ym.year,
                    month = ym.monthValue,
                    anchorPayDate = anchorPayDate,
                    frequency = paycheckConfig.frequency
                )
            }
            .distinctBy { it.second }
            .filter { (_, effectivePayDate) ->
                effectivePayDate.toEpochDay() in windowStartEpoch..todayEpoch
            }
            .sortedBy { it.second }

        val inserted = mutableListOf<Transaction>()
        val activeWorkPeriod = PaycheckCalculator.getActiveWorkPeriod(paycheckConfig, currentDate)

        for ((nominalPayDate, effectivePayDate) in duePayEntries) {
            // Skip any payday that happened at or before the user's manual bank balance reconciliation.
            val payDayEndMillis = effectivePayDate.plusDays(1)
                .atStartOfDay(zoneId)
                .toInstant()
                .toEpochMilli() - 1L
            if (cashSnapshot.anchorTimestampMillis > 0L && payDayEndMillis <= cashSnapshot.anchorTimestampMillis) {
                continue
            }

            val workPeriod = PaycheckCalculator.getWorkPeriodForPayDate(
                config = paycheckConfig,
                nominalPayDate = nominalPayDate,
                effectivePayDate = effectivePayDate
            )
            val isActiveWorkPeriod = workPeriod.startDate == activeWorkPeriod.startDate &&
                workPeriod.endDate == activeWorkPeriod.endDate

            val expectedWages = if (wageConfig.autoSyncPaycheckPlanner) {
                WageCalculator.calculateProjectedPeriodEstimate(
                    period = workPeriod,
                    allPunches = allPunches,
                    wageConfig = wageConfig,
                    frequency = paycheckConfig.frequency,
                    allowVerifiedPay = true,
                    allowManualHolidayOverrides = isActiveWorkPeriod
                ).effectiveTakeHomePay
            } else {
                paycheckConfig.typicalTakeHomePay
            }
            val expectedTravel = TravelCalculator.calculatePayPeriodCompensation(
                weeks = allTravelWeeks,
                config = travelPayConfig,
                cycleStartDate = workPeriod.startDate,
                cycleEndDate = workPeriod.endDate,
                includePaidOut = true,
                currentDate = effectivePayDate
            ).totalExtraIncome
            val expectedDeposit = expectedWages + expectedTravel
            if (expectedDeposit <= 0.01) continue

            if (PaycheckCalculator.hasSettledDepositForPayDate(effectivePayDate, expectedDeposit, existingTxs, zoneId)) {
                continue
            }

            val baseTimestamp = if (effectivePayDate == currentDate) {
                System.currentTimeMillis()
            } else {
                effectivePayDate.atTime(9, 0).atZone(zoneId).toInstant().toEpochMilli()
            }
            // Guarantee timestamp stays strictly after any earlier anchor so liveBalance includes this deposit.
            val effectiveTimestamp = if (cashSnapshot.anchorTimestampMillis > 0L) {
                maxOf(baseTimestamp, cashSnapshot.anchorTimestampMillis + 1_000L)
            } else {
                baseTimestamp
            }

            val depositTx = Transaction(
                id = autoPaydayTxId(effectivePayDate),
                amount = expectedDeposit,
                merchant = "Paycheck Deposit",
                category = "Income",
                type = TransactionType.CREDIT,
                source = TransactionSource.MANUAL,
                timestampMillis = effectiveTimestamp,
                rawNotificationText = null,
                notes = "Auto-added expected payday deposit ($PAYDAY_EPOCH_NOTE_TAG${effectivePayDate.toEpochDay()})",
                isDiscretionary = false,
                isSynced = false,
                noReceiptNeeded = true
            )
            transactionRepo.insertTransaction(depositTx)
            existingTxs.add(depositTx)
            inserted.add(depositTx)
        }

        billRepo.setLastAutoPaydayCheckedEpoch(todayEpoch)
        return inserted
    }
}
