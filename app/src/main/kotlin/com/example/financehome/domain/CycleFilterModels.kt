/**
 * PLAIN-ENGLISH OVERVIEW:
 * This file defines the filter modes and summary data for the Cash Flow / Cycle Breakdown view—
 * letting you switch between looking at your current "Pay Period", the "Calendar Month", or any
 * "Custom Range" of dates.
 *
 * WHY IT LIVES SEPARATELY FROM UI SCREENS ("MATH ENGINE"):
 * Defining these pure data structures in `domain` lets `PaycheckCalculator` assemble the numbers
 * and pass a clean, ready-to-render [CycleFinancialSummary] to the ViewModel and UI screens.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - `PaycheckCalculator.calculateCycleFinancialSummary` takes a [CycleFilterState] and returns a
 *   [CycleFinancialSummary] used by Cash Flow and Dashboard screens.
 *
 * SAFE VS. UNSAFE TO EDIT:
 * - SAFE: Changing the display `label` text on [CycleFilterMode] entries (e.g., `"Pay Period"`).
 * - LEAVE ALONE: Enum names (`PAY_PERIOD`, `CALENDAR_MONTH`, `CUSTOM_RANGE`) and data class fields.
 */
package com.example.financehome.domain

import com.example.financehome.data.model.Transaction
import java.time.LocalDate

/**
 * The three time-window choices available in the Cash Flow filter bar.
 */
enum class CycleFilterMode(val label: String) {
    PAY_PERIOD("Pay Period"),
    CALENDAR_MONTH("Calendar Month"),
    CUSTOM_RANGE("Custom Range")
}

/**
 * Holds which [mode] the user picked and, when [mode] is `CUSTOM_RANGE`, their chosen start/end dates.
 */
data class CycleFilterState(
    val mode: CycleFilterMode = CycleFilterMode.PAY_PERIOD,
    val customStartDate: LocalDate = LocalDate.now().minusDays(14),
    val customEndDate: LocalDate = LocalDate.now()
)

/**
 * Full breakdown of cash inflows, fixed bills vs. discretionary ("wants/everyday") spending,
 * work-reimbursable spending, and remaining Safe-to-Spend for the active filter window.
 *
 * @property mode Which filter mode produced this summary.
 * @property windowStartDate First date included in the summary window.
 * @property windowEndDate End date of the window (exclusive for Pay Period, inclusive for Month/Custom).
 * @property windowLabel Human-readable title like `"May 1 – May 15 (Pay Period)"`.
 * @property initialCushion Available starting cash cushion carried into this window.
 * @property expectedDeposit Paycheck income expected during this window.
 * @property fixedObligationsTotal Bills/debt reserve needed for this window.
 * @property fixedSpent Actual bill/fixed-obligation spending recorded in the window.
 * @property discretionarySpent Actual everyday/discretionary spending recorded in the window.
 * @property totalSpent Combined `fixedSpent + discretionarySpent` (excludes reimbursable work expenses).
 * @property remainingSafeToSpend `initialCushion + expectedDeposit - fixedObligationsTotal - discretionarySpent`.
 * @property dailyPace Remaining Safe-to-Spend divided by [daysRemaining].
 * @property daysRemaining Days left until [windowEndDate].
 * @property alertLevel Traffic-light status (`HEALTHY`, `LOW_WARNING`, or `DEFICIT_STOP`).
 * @property fixedTransactions Transactions classified as fixed obligations.
 * @property discretionaryTransactions Transactions classified as everyday discretionary spending.
 * @property upcomingObligationsInWindow Bills and debt minimums due inside this window.
 * @property reimbursableTransactions Work expenses flagged for reimbursement (kept separate from personal spend).
 * @property reimbursableTotal Sum of reimbursable debits in this window.
 */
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
    /** Total Safe-to-Spend pool available at the start of the window before discretionary spending. */
    val allocatedCushion: Double
        get() = maxOf(0.0, initialCushion + expectedDeposit - fixedObligationsTotal)

    companion object {
        /** Returns an all-zero placeholder summary used while initial data loads or on error fallback. */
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
