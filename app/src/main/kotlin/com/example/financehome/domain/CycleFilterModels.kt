package com.example.financehome.domain

import com.example.financehome.data.model.Transaction
import java.time.LocalDate

enum class CycleFilterMode(val label: String) {
    PAY_PERIOD("Pay Period"),
    CALENDAR_MONTH("Calendar Month"),
    CUSTOM_RANGE("Custom Range")
}

data class CycleFilterState(
    val mode: CycleFilterMode = CycleFilterMode.PAY_PERIOD,
    val customStartDate: LocalDate = LocalDate.now().minusDays(14),
    val customEndDate: LocalDate = LocalDate.now()
)

data class CycleFinancialSummary(
    val mode: CycleFilterMode,
    val windowStartDate: LocalDate,
    val windowEndDate: LocalDate,
    val windowLabel: String,
    val initialCushion: Double,
    val expectedDeposit: Double,
    val fixedObligationsTotal: Double,
    val fixedSpent: Double,
    val discretionarySpent: Double,
    val totalSpent: Double,
    val remainingSafeToSpend: Double,
    val dailyPace: Double,
    val daysRemaining: Long,
    val alertLevel: SafeToSpendAlertLevel,
    val fixedTransactions: List<Transaction>,
    val discretionaryTransactions: List<Transaction>,
    val upcomingObligationsInWindow: List<UpcomingObligationItem>,
    val reimbursableTransactions: List<Transaction> = emptyList(),
    val reimbursableTotal: Double = 0.0
) {
    val allocatedCushion: Double
        get() = maxOf(0.0, initialCushion + expectedDeposit - fixedObligationsTotal)

    companion object {
        fun empty(): CycleFinancialSummary = CycleFinancialSummary(
            mode = CycleFilterMode.PAY_PERIOD,
            windowStartDate = LocalDate.now(),
            windowEndDate = LocalDate.now().plusDays(14),
            windowLabel = "",
            initialCushion = 0.0,
            expectedDeposit = 0.0,
            fixedObligationsTotal = 0.0,
            fixedSpent = 0.0,
            discretionarySpent = 0.0,
            totalSpent = 0.0,
            remainingSafeToSpend = 0.0,
            dailyPace = 0.0,
            daysRemaining = 0L,
            alertLevel = SafeToSpendAlertLevel.HEALTHY,
            fixedTransactions = emptyList(),
            discretionaryTransactions = emptyList(),
            upcomingObligationsInWindow = emptyList()
        )
    }
}
