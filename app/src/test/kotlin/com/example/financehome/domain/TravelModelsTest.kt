package com.example.financehome.domain

import com.example.financehome.data.model.RefundableExpenseEntity
import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TransactionSource
import com.example.financehome.data.model.TransactionType
import com.example.financehome.data.model.TravelInfoRecordEntity
import com.example.financehome.data.model.TravelWeekEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId

class TravelModelsTest {

    @Test
    fun calculateWeekBreakdown_handlesAllBonusModesAndOverride() {
        val perDayWeek = TravelWeekEntity(
            id = "w1",
            weekStartEpochDay = 20000L,
            weekLabel = "Mon – Sun",
            daysOut = 4,
            perDiemDailyRate = 65.0,
            weeklyBonusRate = 50.0,
            bonusMode = TravelBonusMode.PER_DAY_OUT.name,
            targetDaysForFullBonus = 5
        )
        val perDayResult = TravelCalculator.calculateWeekBreakdown(perDayWeek)
        assertEquals(260.0, perDayResult.perDiemTotal, 0.001)
        assertEquals(200.0, perDayResult.weeklyBonusTotal, 0.001)
        assertEquals(460.0, perDayResult.totalExtraIncome, 0.001)

        val proratedWeek = perDayWeek.copy(
            id = "w2",
            daysOut = 3,
            weeklyBonusRate = 500.0,
            bonusMode = TravelBonusMode.WEEKLY_PRORATED.name,
            targetDaysForFullBonus = 5
        )
        val proratedResult = TravelCalculator.calculateWeekBreakdown(proratedWeek)
        assertEquals(195.0, proratedResult.perDiemTotal, 0.001)
        assertEquals(300.0, proratedResult.weeklyBonusTotal, 0.001)

        val flatWeek = perDayWeek.copy(
            id = "w3",
            daysOut = 2,
            weeklyBonusRate = 400.0,
            bonusMode = TravelBonusMode.FLAT_WHEN_OUT.name
        )
        assertEquals(400.0, TravelCalculator.calculateWeekBreakdown(flatWeek).weeklyBonusTotal, 0.001)

        val zeroDaysFlat = flatWeek.copy(daysOut = 0)
        assertEquals(0.0, TravelCalculator.calculateWeekBreakdown(zeroDaysFlat).weeklyBonusTotal, 0.001)

        val overriddenWeek = proratedWeek.copy(bonusOverrideAmount = 725.0)
        val overriddenResult = TravelCalculator.calculateWeekBreakdown(overriddenWeek)
        assertEquals(725.0, overriddenResult.weeklyBonusTotal, 0.001)
        assertEquals(195.0 + 725.0, overriddenResult.totalExtraIncome, 0.001)
    }

    @Test
    fun summarize_combinesActiveWeeksAndExpenseStatuses() {
        val activeWeek = TravelWeekEntity(
            id = "w-active",
            weekStartEpochDay = 20000L,
            weekLabel = "Active Week",
            daysOut = 5,
            perDiemDailyRate = 60.0,
            weeklyBonusRate = 40.0,
            bonusMode = TravelBonusMode.PER_DAY_OUT.name,
            targetDaysForFullBonus = 5,
            isPaidOut = false
        )
        val paidWeek = activeWeek.copy(id = "w-paid", isPaidOut = true)

        val expenses = listOf(
            RefundableExpenseEntity("e1", "Delta", 420.0, "Flight", "Chicago", 1000L, RefundableStatus.PENDING),
            RefundableExpenseEntity("e2", "Marriott", 280.0, "Hotel", "Chicago", 1000L, RefundableStatus.SUBMITTED),
            RefundableExpenseEntity("e3", "National", 150.0, "Rental Car", "Austin", 1000L, RefundableStatus.REIMBURSED, reimbursedAmount = 150.0)
        )

        val summary = TravelCalculator.summarize(listOf(activeWeek, paidWeek), expenses)
        assertEquals(1, summary.activeWeeksCount)
        assertEquals(5, summary.activeDaysOutTotal)
        assertEquals(300.0, summary.activePerDiemIncome, 0.001)
        assertEquals(200.0, summary.activeBonusIncome, 0.001)
        assertEquals(500.0, summary.activeExtraIncomeTotal, 0.001)
        assertEquals(420.0, summary.pendingReimbursementTotal, 0.001)
        assertEquals(280.0, summary.submittedReimbursementTotal, 0.001)
        assertEquals(150.0, summary.reimbursedTotal, 0.001)
    }

    @Test
    fun reimbursableTransactions_areExcludedFromPersonalDiscretionaryAndQualifiedSpending() {
        val workFlight = Transaction(
            id = "tx-work",
            amount = 450.0,
            merchant = "United Airlines",
            category = "Travel",
            type = TransactionType.DEBIT,
            source = TransactionSource.MANUAL,
            timestampMillis = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(),
            rawNotificationText = null,
            notes = "Work trip",
            isDiscretionary = false,
            isReimbursable = true
        )
        val coffee = workFlight.copy(
            id = "tx-coffee",
            amount = 7.50,
            merchant = "Coffee Shop",
            category = "Dining",
            isDiscretionary = true,
            isReimbursable = false
        )

        assertTrue(workFlight.isWorkReimbursable())
        assertFalse(workFlight.isQualifiedSpending())
        assertTrue(coffee.isQualifiedSpending())

        val breakdown = PaycheckCalculator.calculateBreakdown(
            bills = emptyList(),
            debts = emptyList(),
            config = PaycheckConfig(typicalTakeHomePay = 2500.0),
            currentDate = LocalDate.now()
        )
        val summary = PaycheckCalculator.calculateCycleFinancialSummary(
            filterState = CycleFilterState(mode = CycleFilterMode.CALENDAR_MONTH),
            paycheckConfig = PaycheckConfig(typicalTakeHomePay = 2500.0),
            breakdown = breakdown,
            alertConfig = SpendingAlertConfig(),
            bills = emptyList(),
            debts = emptyList(),
            transactions = listOf(workFlight, coffee),
            paidOccurrenceTxIds = emptySet(),
            currentDate = LocalDate.now()
        )

        assertEquals(7.50, summary.discretionarySpent, 0.001)
        assertEquals(450.0, summary.reimbursableTotal, 0.001)
        assertEquals(1, summary.reimbursableTransactions.size)
        assertEquals("tx-work", summary.reimbursableTransactions.first().id)
    }

    @Test
    fun payPeriodTravelCompensation_combinesPerDiemAndBonusIntoPaycheckBreakdown() {
        val cycleStart = LocalDate.of(2026, 3, 6)
        val cycleEnd = LocalDate.of(2026, 3, 20)
        val activeWeek1 = TravelWeekEntity(
            id = "tw1",
            weekStartEpochDay = LocalDate.of(2026, 3, 8).toEpochDay(),
            weekLabel = "Mar 8 – Mar 14",
            daysOut = 5,
            perDiemDailyRate = 60.0, // 300.0
            weeklyBonusRate = 50.0,
            bonusMode = TravelBonusMode.PER_DAY_OUT.name, // 250.0
            targetDaysForFullBonus = 5,
            isPaidOut = false,
            isIncludedInPaycheck = true,
            payPeriodStartEpochDay = cycleStart.toEpochDay()
        )
        val paidOutWeek = activeWeek1.copy(
            id = "tw-paid",
            isPaidOut = true
        )
        val nextCycleWeek = activeWeek1.copy(
            id = "tw-next",
            weekStartEpochDay = LocalDate.of(2026, 3, 22).toEpochDay(),
            payPeriodStartEpochDay = cycleEnd.toEpochDay()
        )

        val comp = TravelCalculator.calculatePayPeriodCompensation(
            weeks = listOf(activeWeek1, paidOutWeek, nextCycleWeek),
            config = TravelPayConfig(includeActiveTravelIncomeInPaycheck = true),
            cycleStartDate = cycleStart,
            cycleEndDate = cycleEnd
        )

        assertEquals(300.0, comp.perDiemTotal, 0.001)
        assertEquals(250.0, comp.bonusTotal, 0.001)
        assertEquals(550.0, comp.totalExtraIncome, 0.001)
        assertEquals(5, comp.activeDaysOut)
        assertEquals(1, comp.matchedWeeksCount)

        val wageCfg = WageConfig(
            hourlyWage = 25.0,
            estimatedDeductionPercent = 20.0,
            week1Hours = 42.0, // 40*25 + 2*37.5 = 1075
            week2Hours = 40.0, // 1000
            week1HolidayHours = 8.0 // 8*37.5 = 300
        )
        val wageEst = WageCalculator.calculateEstimate(wageCfg, PayFrequency.BI_WEEKLY)
        // wage gross = 2375.0, net = 1900.0
        val breakdown = PaycheckCalculator.calculateBreakdown(
            bills = emptyList(),
            debts = emptyList(),
            config = PaycheckConfig(
                frequency = PayFrequency.BI_WEEKLY,
                typicalTakeHomePay = 1800.0,
                anchorPayDateEpochDay = cycleStart.toEpochDay()
            ),
            currentDate = LocalDate.of(2026, 3, 10),
            currentTakeHomePay = wageEst.effectiveTakeHomePay + comp.totalExtraIncome,
            baselineTakeHomePay = 1600.0,
            wageEstimate = wageEst,
            travelCompensation = comp
        )

        assertEquals(1375.0, breakdown.week1GrossPay, 0.01)
        assertEquals(1000.0, breakdown.week2GrossPay, 0.01)
        assertEquals(8.0, breakdown.holidayHoursTotal, 0.01)
        assertEquals(300.0, breakdown.holidayPayTotal, 0.01)
        assertEquals(300.0, breakdown.travelPerDiemTotal, 0.01)
        assertEquals(250.0, breakdown.travelBonusTotal, 0.01)
        assertEquals(550.0, breakdown.travelCompensationTotal, 0.01)
        // combinedAnticipatedPayout = regular + OT + holiday + per diem + bonus = 2375 + 550 = 2925
        assertEquals(2925.0, breakdown.combinedAnticipatedPayout, 0.01)
    }

    @Test
    fun defaultTravelWeekStart_alignsToWorkPayScheduleInsteadOfMonday() {
        // Payday Friday Mar 20, bi-weekly Sun-Sat work schedule starting Sun Mar 8 -> Mar 8..Mar 21
        val anchorPayDate = LocalDate.of(2026, 3, 27)
        val sunSatStart = PaycheckCalculator.suggestWorkPeriodStart(
            anchorPayDate = anchorPayDate,
            frequency = PayFrequency.BI_WEEKLY,
            weekEndDay = DayOfWeek.SATURDAY
        )
        assertEquals(DayOfWeek.SUNDAY, sunSatStart.dayOfWeek)

        val config = PaycheckConfig(
            frequency = PayFrequency.BI_WEEKLY,
            anchorPayDateEpochDay = anchorPayDate.toEpochDay(),
            anchorWorkPeriodStartEpochDay = sunSatStart.toEpochDay()
        )
        val wednesdayWeek1 = sunSatStart.plusDays(3)
        val thursdayWeek2 = sunSatStart.plusDays(11)

        assertEquals(sunSatStart, PaycheckCalculator.defaultTravelWeekStart(config, wednesdayWeek1))
        assertEquals(sunSatStart.plusDays(7), PaycheckCalculator.defaultTravelWeekStart(config, thursdayWeek2))
    }

    @Test
    fun partitionWeeksByPayPeriod_movesEndedPeriodsToHistoryAndExcludesFromActive() {
        val period1Start = LocalDate.of(2026, 11, 22) // Sun Nov 22 - Sat Dec 5
        val period2Start = LocalDate.of(2026, 12, 6)  // Sun Dec 6 - Sat Dec 19
        val config = PaycheckConfig(
            frequency = PayFrequency.BI_WEEKLY,
            anchorPayDateEpochDay = LocalDate.of(2026, 12, 25).toEpochDay(),
            anchorWorkPeriodStartEpochDay = period1Start.toEpochDay()
        )

        val endedPeriodWeek = TravelWeekEntity(
            id = "w-ended",
            weekStartEpochDay = period1Start.plusDays(7).toEpochDay(),
            weekLabel = "Nov 29 – Dec 5",
            daysOut = 5,
            perDiemDailyRate = 60.0,
            weeklyBonusRate = 50.0,
            bonusMode = TravelBonusMode.PER_DAY_OUT.name,
            targetDaysForFullBonus = 5,
            isPaidOut = false
        )
        val activePeriodWeek = TravelWeekEntity(
            id = "w-active",
            weekStartEpochDay = period2Start.toEpochDay(),
            weekLabel = "Dec 6 – Dec 12",
            daysOut = 4,
            perDiemDailyRate = 60.0,
            weeklyBonusRate = 50.0,
            bonusMode = TravelBonusMode.PER_DAY_OUT.name,
            targetDaysForFullBonus = 5,
            isPaidOut = false
        )

        // Evaluated on Dec 8 (inside Period 2): Period 1 has ended and must move to History automatically
        val today = LocalDate.of(2026, 12, 8)
        val partition = TravelCalculator.partitionWeeksByPayPeriod(
            weeks = listOf(endedPeriodWeek, activePeriodWeek),
            paycheckConfig = config,
            currentDate = today
        )
        assertEquals(1, partition.activeWeeks.size)
        assertEquals("w-active", partition.activeWeeks.first().week.id)
        assertEquals(440.0, partition.activeCombinedTotal, 0.001)
        assertEquals(1, partition.historyGroups.size)
        assertEquals(period1Start.toEpochDay(), partition.historyGroups.first().periodStartEpochDay)
        assertEquals(550.0, partition.historyGroups.first().combinedTotal, 0.001)
        assertFalse(partition.historyGroups.first().isAllPaidOut)

        val summary = TravelCalculator.summarize(
            weeks = listOf(endedPeriodWeek, activePeriodWeek),
            expenses = emptyList(),
            paycheckConfig = config,
            currentDate = today
        )
        assertEquals(1, summary.activeWeeksCount)
        assertEquals(440.0, summary.activeExtraIncomeTotal, 0.001)
    }

    @Test
    fun filterReceiptedVaultExpenses_returnsOnlyGasAirfareLaundryWithReceiptsForDeployment() {
        val vaultRecord = TravelInfoRecordEntity(
            id = "vault-1",
            recordType = TravelInfoType.FLIGHT.name,
            title = "ORD to DFW",
            providerName = "American Airlines",
            confirmationCode = "AA1122",
            ticketNumber = "001999",
            travelDateText = "Dec 7",
            secondaryDetails = "Seat 12A",
            tripName = "Dallas Yard Deployment",
            yardNumber = "412"
        )

        val matchingGasWithReceipt = RefundableExpenseEntity(
            id = "exp-gas",
            merchant = "Shell",
            amount = 54.0,
            category = "Gas & Fuel",
            tripName = "Dallas Yard Deployment",
            expenseDateMillis = 1000L,
            status = RefundableStatus.PENDING,
            receiptImageUri = "file:///receipt_gas.jpg",
            yardNumber = "412"
        )
        val matchingAirfareWithLinkedTxReceipt = RefundableExpenseEntity(
            id = "exp-air",
            merchant = "American Airlines",
            amount = 380.0,
            category = "Airfare",
            tripName = "Dallas Yard Deployment",
            expenseDateMillis = 2000L,
            status = RefundableStatus.SUBMITTED,
            linkedTransactionId = "tx-air",
            yardNumber = null
        )
        val matchingLaundryByYardOnly = RefundableExpenseEntity(
            id = "exp-laundry",
            merchant = "Cleaners Express",
            amount = 24.0,
            category = "Laundry",
            tripName = "Work Trip",
            expenseDateMillis = 3000L,
            status = RefundableStatus.PENDING,
            receiptImageUri = "file:///receipt_laundry.jpg",
            yardNumber = "412"
        )
        val gasWithoutReceipt = matchingGasWithReceipt.copy(
            id = "exp-gas-no-receipt",
            receiptImageUri = null
        )
        val hotelWithReceiptExcludedCategory = RefundableExpenseEntity(
            id = "exp-hotel",
            merchant = "Marriott",
            amount = 290.0,
            category = "Hotel",
            tripName = "Dallas Yard Deployment",
            expenseDateMillis = 4000L,
            status = RefundableStatus.PENDING,
            receiptImageUri = "file:///receipt_hotel.jpg",
            yardNumber = "412"
        )
        val differentDeploymentGas = matchingGasWithReceipt.copy(
            id = "exp-other-trip",
            tripName = "Chicago Conf",
            yardNumber = "999"
        )

        val linkedTx = Transaction(
            id = "tx-air",
            amount = 380.0,
            merchant = "American Airlines",
            category = "Airfare",
            type = TransactionType.DEBIT,
            source = TransactionSource.MANUAL,
            timestampMillis = 2000L,
            rawNotificationText = null,
            notes = null,
            isDiscretionary = false,
            receiptImageUri = "file:///tx_receipt_air.jpg",
            noReceiptNeeded = false
        )

        val result = TravelCalculator.filterReceiptedVaultExpenses(
            record = vaultRecord,
            expenses = listOf(
                matchingGasWithReceipt,
                matchingAirfareWithLinkedTxReceipt,
                matchingLaundryByYardOnly,
                gasWithoutReceipt,
                hotelWithReceiptExcludedCategory,
                differentDeploymentGas
            ),
            linkedTransactionsByExpenseId = mapOf("exp-air" to linkedTx)
        )

        assertEquals(setOf("exp-gas", "exp-air", "exp-laundry"), result.map { it.id }.toSet())
        assertTrue(result.none { it.id == "exp-gas-no-receipt" })
        assertTrue(result.none { it.id == "exp-hotel" })
        assertTrue(result.none { it.id == "exp-other-trip" })
    }

    @Test
    fun dailyGrowthAndCatSupport_computes90Of315PerDiemAnd100Vs250Bonus() {
        val defaultCfg = TravelPayConfig()
        assertEquals(45.0, defaultCfg.dailyPerDiemRate, 0.001)
        assertEquals(100.0, defaultCfg.businessSupportWeeklyBonus, 0.001)
        assertEquals(250.0, defaultCfg.catSupportWeeklyBonus, 0.001)
        assertEquals(7, defaultCfg.targetDaysForFullBonus)

        val businessWeek = TravelWeekEntity(
            id = "w-biz",
            weekStartEpochDay = 20000L,
            weekLabel = "Dec 6 – Dec 12",
            daysOut = 2,
            perDiemDailyRate = defaultCfg.dailyPerDiemRate,
            weeklyBonusRate = defaultCfg.businessSupportWeeklyBonus,
            bonusMode = defaultCfg.bonusMode.name,
            targetDaysForFullBonus = defaultCfg.targetDaysForFullBonus,
            isCatSupport = false
        )
        val bizResult = TravelCalculator.calculateWeekBreakdown(businessWeek)
        assertEquals(90.0, bizResult.perDiemTotal, 0.001)
        assertEquals(315.0, bizResult.perDiemMaxForWeek, 0.001)
        assertEquals(200.0 / 7.0, bizResult.weeklyBonusTotal, 0.01)
        assertEquals(100.0, bizResult.weeklyBonusMaxForWeek, 0.001)

        val catWeek = businessWeek.copy(
            id = "w-cat",
            isCatSupport = true,
            weeklyBonusRate = defaultCfg.catSupportWeeklyBonus
        )
        val catResult = TravelCalculator.calculateWeekBreakdown(catWeek)
        assertEquals(90.0, catResult.perDiemTotal, 0.001)
        assertEquals(315.0, catResult.perDiemMaxForWeek, 0.001)
        assertEquals(500.0 / 7.0, catResult.weeklyBonusTotal, 0.01)
        assertEquals(250.0, catResult.weeklyBonusMaxForWeek, 0.001)
    }

    @Test
    fun filterReceiptedVaultExpenses_matchesHotelOnHotelVaultRecordAndKeepsFlightStrict() {
        val hotelRecord = TravelInfoRecordEntity(
            id = "vault-hotel",
            recordType = TravelInfoType.HOTEL.name,
            title = "Marriott Downtown",
            providerName = "Marriott",
            confirmationCode = "MAR88",
            ticketNumber = "",
            travelDateText = "Dec 7-10",
            secondaryDetails = "King Room",
            tripName = "Chicago Conf",
            yardNumber = "901"
        )
        val receiptedHotel = RefundableExpenseEntity(
            id = "e-hotel",
            merchant = "Marriott",
            amount = 420.0,
            category = "Hotel",
            tripName = "Chicago Conf",
            expenseDateMillis = 1000L,
            status = RefundableStatus.PENDING,
            receiptImageUri = "file:///hotel.jpg",
            yardNumber = "901"
        )
        val matched = TravelCalculator.filterReceiptedVaultExpenses(hotelRecord, listOf(receiptedHotel))
        assertEquals(listOf("e-hotel"), matched.map { it.id })
    }

    @Test
    fun autoIncrementDays_startsAtOneAndGrowsDailyForBothPerDiemAndBonus() {
        val startDate = LocalDate.of(2026, 6, 1)
        val week = TravelWeekEntity(
            id = "w-auto",
            weekStartEpochDay = startDate.toEpochDay(),
            weekLabel = "Jun 1 – Jun 7",
            daysOut = 1,
            perDiemDailyRate = 45.0,
            weeklyBonusRate = 100.0,
            bonusMode = TravelBonusMode.WEEKLY_PRORATED.name,
            targetDaysForFullBonus = 7,
            autoIncrementDays = true,
            tripStartEpochDay = startDate.toEpochDay()
        )

        // Day before trip starts -> 0 days out.
        val beforeStart = TravelCalculator.calculateWeekBreakdown(week, currentDate = startDate.minusDays(1))
        assertEquals(0, beforeStart.clampedDaysOut)
        assertEquals(0.0, beforeStart.perDiemTotal, 0.001)
        assertEquals(0.0, beforeStart.weeklyBonusTotal, 0.001)

        // Day 1 -> starts at 1 day out for both per diem ($45) and bonus ($100/7).
        val day1 = TravelCalculator.calculateWeekBreakdown(week, currentDate = startDate)
        assertEquals(1, day1.clampedDaysOut)
        assertEquals(45.0, day1.perDiemTotal, 0.001)
        assertEquals(100.0 / 7.0, day1.weeklyBonusTotal, 0.01)

        // Day 2 -> increases to 2 days out ($90 per diem, 2/7 weekly bonus).
        val day2 = TravelCalculator.calculateWeekBreakdown(week, currentDate = startDate.plusDays(1))
        assertEquals(2, day2.clampedDaysOut)
        assertEquals(90.0, day2.perDiemTotal, 0.001)
        assertEquals(200.0 / 7.0, day2.weeklyBonusTotal, 0.01)

        // Day 7 and beyond -> caps cleanly at 7 days out ($315 per diem, full $100 bonus).
        val day7 = TravelCalculator.calculateWeekBreakdown(week, currentDate = startDate.plusDays(6))
        assertEquals(7, day7.clampedDaysOut)
        assertEquals(315.0, day7.perDiemTotal, 0.001)
        assertEquals(100.0, day7.weeklyBonusTotal, 0.001)

        val day10 = TravelCalculator.calculateWeekBreakdown(week, currentDate = startDate.plusDays(9))
        assertEquals(7, day10.clampedDaysOut)

        // Marking Paid Out freezes daysOut at the saved snapshot instead of growing further.
        val paidOutWeek = week.copy(daysOut = 4, isPaidOut = true)
        val paidOutBreakdown = TravelCalculator.calculateWeekBreakdown(paidOutWeek, currentDate = startDate.plusDays(6))
        assertEquals(4, paidOutBreakdown.clampedDaysOut)
        assertEquals(180.0, paidOutBreakdown.perDiemTotal, 0.001)
        assertEquals(400.0 / 7.0, paidOutBreakdown.weeklyBonusTotal, 0.01)
    }

    @Test
    fun payPeriodTravelCompensation_keepsPerDiemTaxFreeWhileTaxingBonus() {
        val comp = PayPeriodTravelCompensation(
            perDiemTotal = 315.0,
            bonusTotal = 250.0,
            activeDaysOut = 7,
            matchedWeeksCount = 1
        )
        // Gross total preserves full Per Diem + full Bonus
        assertEquals(565.0, comp.totalExtraIncome, 0.001)

        // 0% deduction: both Per Diem and Bonus pass through 100%
        assertEquals(0.0, comp.estimatedBonusDeductions(0.0), 0.001)
        assertEquals(250.0, comp.netBonusTotal(0.0), 0.001)
        assertEquals(565.0, comp.netTakeHomeExtra(0.0), 0.001)

        // 18% deduction: Per Diem ($315) is untouched; Bonus ($250) withholds $45 -> $205 net bonus -> $520 net total
        assertEquals(45.0, comp.estimatedBonusDeductions(18.0), 0.001)
        assertEquals(205.0, comp.netBonusTotal(18.0), 0.001)
        assertEquals(520.0, comp.netTakeHomeExtra(18.0), 0.001)

        // 25% deduction: Per Diem ($315) is untouched; Bonus ($250) withholds $62.50 -> $187.50 net -> $502.50 net total
        assertEquals(62.50, comp.estimatedBonusDeductions(25.0), 0.001)
        assertEquals(187.50, comp.netBonusTotal(25.0), 0.001)
        assertEquals(502.50, comp.netTakeHomeExtra(25.0), 0.001)
    }
}
