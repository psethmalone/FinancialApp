package com.example.financehome.domain

import com.example.financehome.data.model.RefundableExpenseEntity
import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TransactionSource
import com.example.financehome.data.model.TransactionType
import com.example.financehome.data.model.TravelWeekEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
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
}
