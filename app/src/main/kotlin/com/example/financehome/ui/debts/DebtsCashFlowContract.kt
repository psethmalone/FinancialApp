/**
 * WHAT THIS FILE IS:
 * This file is the "Menu & Order Slip" shared by the Cash Flow screen, the Bills & Debt screen,
 * and `DebtsViewModel`. It defines two things:
 * 1. `DebtsCashFlowUiState`: one big snapshot of every number, bill, debt, paycheck estimate,
 *    and "What-If" projection currently shown on screen.
 * 2. `DebtsCashFlowUiEvent`: the list of every button tap or action the user can send to the
 *    ViewModel (like paying a bill, changing hours worked, or switching debt payoff strategies).
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - `DebtsViewModel` builds and emits `DebtsCashFlowUiState` via a live `StateFlow`, and handles
 *   every `DebtsCashFlowUiEvent` inside `onEvent(...)`.
 * - Both `CashFlowScreen` and `DebtsScreen` (plus `DebtDetailScreen`) read from this single
 *   contract so both tabs always agree on balances, due dates, and Safe-to-Spend numbers.
 *
 * SAFE TO EDIT vs. LEAVE ALONE:
 * - SAFE: Default starting numbers inside `DebtsCashFlowUiState` (such as `extraMonthlyPayoffBudget = 100.0`)
 *   or default `dueDayOfMonth = 15` if you want different initial defaults.
 * - LEAVE ALONE: Field names, class names, and `@Immutable` annotations—screens and the ViewModel
 *   depend on these exact names to compile and update efficiently.
 */
package com.example.financehome.ui.debts

import androidx.compose.runtime.Immutable
import com.example.financehome.data.model.Bill
import com.example.financehome.data.model.BillOccurrenceEntity
import com.example.financehome.data.model.BillRecurrence
import com.example.financehome.data.model.Debt
import com.example.financehome.data.model.DebtType
import com.example.financehome.data.model.TimePunchEntity
import com.example.financehome.data.model.TransactionType
import com.example.financehome.data.model.TravelWeekEntity
import com.example.financehome.data.model.UnrecognizedNotification
import com.example.financehome.domain.BillCycleStatus
import com.example.financehome.domain.BillPaymentRecord
import com.example.financehome.domain.CycleFilterMode
import com.example.financehome.domain.CycleFilterState
import com.example.financehome.domain.CycleFinancialSummary
import com.example.financehome.domain.DebtCalculator
import com.example.financehome.domain.DebtCycleStatus
import com.example.financehome.domain.MultiDebtComparison
import com.example.financehome.domain.ObligationPaymentRecord
import com.example.financehome.domain.ObligationType
import com.example.financehome.domain.ObligationsSummaryInsights
import com.example.financehome.domain.PayFrequency
import com.example.financehome.domain.PayPeriodTravelCompensation
import com.example.financehome.domain.PaycheckBreakdown
import com.example.financehome.domain.PaycheckCalculator
import com.example.financehome.domain.PaycheckConfig
import com.example.financehome.domain.PayoffStrategy
import com.example.financehome.domain.SafeToSpendStatus
import com.example.financehome.domain.SpendingAlertConfig
import com.example.financehome.domain.TravelDashboardSummary
import com.example.financehome.domain.TravelPayConfig
import com.example.financehome.domain.WageCalculator
import com.example.financehome.domain.WageConfig
import com.example.financehome.domain.WageEstimate
import com.example.financehome.domain.WorkPayPeriod
import com.example.financehome.domain.WorkPeriodShiftHistoryGroup
import java.time.LocalDate

/**
 * A single read-only ("immutable") snapshot holding everything the Cash Flow and Bills & Debt
 * screens need to draw at any moment.
 *
 * `@Immutable` tells Jetpack Compose that the values inside will never change behind its back,
 * which helps Android skip unnecessary screen redraws and keep scrolling smooth.
 */
@Immutable
data class DebtsCashFlowUiState(
    // Debt accounts, totals, and Snowball vs. Avalanche payoff optimizer comparison
    val debts: List<Debt> = emptyList(),
    val totalDebt: Double = 0.0,
    val extraMonthlyPayoffBudget: Double = 100.0,
    val selectedPayoffStrategy: PayoffStrategy = PayoffStrategy.AVALANCHE,
    val multiDebtComparison: MultiDebtComparison = DebtCalculator.compareMultiDebtPayoff(emptyList(), 100.0),
    // Recurring bills, per-due-date occurrence rows, computed status badges, and payment histories
    val bills: List<Bill> = emptyList(),
    val occurrences: List<BillOccurrenceEntity> = emptyList(),
    val billStatuses: List<BillCycleStatus> = emptyList(),
    val debtStatuses: List<DebtCycleStatus> = emptyList(),
    val obligationsSummary: ObligationsSummaryInsights = ObligationsSummaryInsights(),
    val billPaymentHistory: Map<String, List<BillPaymentRecord>> = emptyMap(),
    val debtPaymentHistory: Map<String, List<ObligationPaymentRecord>> = emptyMap(),
    val totalMonthlyBills: Double = 0.0,
    val totalMonthlyDebtMinimums: Double = 0.0,
    val totalMonthlyFixedNut: Double = 0.0,
    // Paycheck schedule, hourly wage/time-clock estimates, and Safe-to-Spend math
    val paycheckConfig: PaycheckConfig = PaycheckConfig(),
    val wageConfig: WageConfig = WageConfig(),
    val wageEstimate: WageEstimate = WageCalculator.calculateEstimate(WageConfig()),
    val baselineWageEstimate: WageEstimate = WageCalculator.calculateBaselineEstimate(WageConfig()),
    val paycheckBreakdown: PaycheckBreakdown = PaycheckCalculator.calculateBreakdown(emptyList(), emptyList(), PaycheckConfig()),
    val spendingAlertConfig: SpendingAlertConfig = SpendingAlertConfig(),
    val safeToSpendStatus: SafeToSpendStatus = SafeToSpendStatus.empty(),
    val cycleFilterState: CycleFilterState = CycleFilterState(),
    val cycleFinancialSummary: CycleFinancialSummary = CycleFinancialSummary.empty(),
    // Travel work compensation and time-punch shift history for Cash Flow
    val travelSummary: TravelDashboardSummary = TravelDashboardSummary(),
    val travelCompensation: PayPeriodTravelCompensation = PayPeriodTravelCompensation(),
    val travelExtraIncomeIncluded: Double = 0.0,
    val travelWeeks: List<TravelWeekEntity> = emptyList(),
    val travelPayConfig: TravelPayConfig = TravelPayConfig(),
    val timePunches: List<TimePunchEntity> = emptyList(),
    val shiftHistoryGroups: List<WorkPeriodShiftHistoryGroup> = emptyList(),
    val activeShift: TimePunchEntity? = null,
    val todayWorkedHours: Double = 0.0,
    val cycleWorkedHours: Double = 0.0,
    val week1ClockedHours: Double = 0.0,
    val week2ClockedHours: Double = 0.0,
    // Unrecognized bank notifications waiting for review on Cash Flow
    val unrecognizedNotifications: List<UnrecognizedNotification> = emptyList(),
    val unresolvedNotificationCount: Int = 0,
    // "What-If Projections" sandbox items and summary totals
    val projectedScenarioItems: List<ProjectedScenarioItem> = emptyList(),
    val projectedSummary: ProjectedSummary = ProjectedSummary(
        totalProjectedMonthlyNeed = 0.0,
        totalActualMonthlyNeed = 0.0,
        monthlyNeedDelta = 0.0,
        projectedIncomePerPaycheck = 0.0,
        payFrequency = PayFrequency.BI_WEEKLY,
        neededPerPaycheck = 0.0,
        savingsPerPaycheck = 0.0,
        projectedMonthlySavings = 0.0,
        projectedAnnualSavings = 0.0,
        isSurplus = true,
        deficitPerPaycheck = 0.0,
        fixedNutPercentageOfIncome = 0.0,
        enabledItemsCount = 0,
        totalItemsCount = 0,
        isCustomized = false
    )
)

/**
 * Every user action ("event") that the Cash Flow or Bills & Debt screens can send to
 * `DebtsViewModel.onEvent(...)`.
 *
 * A `sealed interface` acts like a closed checklist: Kotlin knows all possible event types at
 * compile time so `when (event)` in `DebtsViewModel` can never accidentally forget one.
 */
sealed interface DebtsCashFlowUiEvent {
    // Debt payoff optimizer controls
    data class SetExtraMonthlyPayoffBudget(val amount: Double) : DebtsCashFlowUiEvent
    data class SetPayoffStrategy(val strategy: PayoffStrategy) : DebtsCashFlowUiEvent
    // Debt CRUD (Add, Update, Delete, Edit) and payment / paid-toggle actions
    data class AddDebt(
        val name: String,
        val balance: Double,
        val aprPercent: Double,
        val minimumPayment: Double,
        val type: DebtType,
        val dueDayOfMonth: Int = 15
    ) : DebtsCashFlowUiEvent
    data class UpdateDebt(val debt: Debt) : DebtsCashFlowUiEvent
    data class DeleteDebt(val debt: Debt) : DebtsCashFlowUiEvent
    data class ToggleDebtPaid(val debt: Debt, val targetDate: LocalDate? = null) : DebtsCashFlowUiEvent
    data class EditDebt(
        val id: String,
        val name: String,
        val currentBalance: Double,
        val originalBalance: Double,
        val aprPercent: Double,
        val minimumPayment: Double,
        val dueDayOfMonth: Int,
        val type: DebtType
    ) : DebtsCashFlowUiEvent
    data class PayDebt(
        val debt: Debt,
        val paymentAmount: Double,
        val targetDate: LocalDate? = null,
        val feeAmount: Double = 0.0
    ) : DebtsCashFlowUiEvent
    // Recurring bill CRUD and payment / paid-toggle actions
    data class AddBill(
        val name: String,
        val amount: Double,
        val dueDayOfMonth: Int,
        val category: String,
        val isAutoPay: Boolean = false,
        val notes: String? = null,
        val recurrence: BillRecurrence = BillRecurrence.MONTHLY,
        val nextDueDateEpochDay: Long = 0L
    ) : DebtsCashFlowUiEvent
    data class EditBill(
        val id: String,
        val name: String,
        val amount: Double,
        val dueDayOfMonth: Int,
        val category: String,
        val isAutoPay: Boolean,
        val notes: String?,
        val recurrence: BillRecurrence,
        val nextDueDateEpochDay: Long = 0L
    ) : DebtsCashFlowUiEvent
    data class UpdateBill(val bill: Bill) : DebtsCashFlowUiEvent
    data class DeleteBill(val bill: Bill) : DebtsCashFlowUiEvent
    data class ToggleBillPaid(val bill: Bill, val targetDate: LocalDate? = null) : DebtsCashFlowUiEvent
    data class PayBill(
        val bill: Bill,
        val targetDate: LocalDate? = null,
        val paymentAmount: Double? = null,
        val updateRecurringAmount: Boolean = false,
        val feeAmount: Double = 0.0
    ) : DebtsCashFlowUiEvent
    // Paycheck schedule, hourly wage, holiday pay, and shift time-clock events (Cash Flow screen)
    data class UpdatePaycheckConfig(val config: PaycheckConfig) : DebtsCashFlowUiEvent
    data class UpdateWageConfig(val config: WageConfig) : DebtsCashFlowUiEvent
    data class SetHours(val week1: Double, val week2: Double) : DebtsCashFlowUiEvent
    data class AdjustWeek1Hours(val delta: Double) : DebtsCashFlowUiEvent
    data class AdjustWeek2Hours(val delta: Double) : DebtsCashFlowUiEvent
    data class SetWeekHoursDirect(val weekNumber: Int, val workedHours: Double) : DebtsCashFlowUiEvent
    data class SetWeekHolidayInputs(
        val weekNumber: Int,
        val holidayHours: Double,
        val holidayBonusAmount: Double = 0.0
    ) : DebtsCashFlowUiEvent
    /** Updates Holiday Hours and Sick/Vacation Hours together for Week 1 or Week 2. */
    data class SetWeekPtoInputs(
        val weekNumber: Int,
        val holidayHours: Double,
        val sickHours: Double
    ) : DebtsCashFlowUiEvent
    data object AdvanceShiftPunch : DebtsCashFlowUiEvent
    data class SaveManualShiftPunch(val punch: TimePunchEntity) : DebtsCashFlowUiEvent
    data class DeleteShiftPunch(val punch: TimePunchEntity) : DebtsCashFlowUiEvent
    data class SavePreviousPayPeriodHours(
        val period: WorkPayPeriod,
        val week1Hours: Double,
        val week2Hours: Double?,
        val notes: String? = null,
        val week1HolidayHours: Double = 0.0,
        val week1HolidayPayAmount: Double = 0.0,
        val week1SickHours: Double = 0.0,
        val week1SickPayAmount: Double = 0.0,
        val week2HolidayHours: Double = 0.0,
        val week2HolidayPayAmount: Double = 0.0,
        val week2SickHours: Double = 0.0,
        val week2SickPayAmount: Double = 0.0
    ) : DebtsCashFlowUiEvent
    data object ResetActiveShift : DebtsCashFlowUiEvent
    data class VerifyPaycheck(val actualAmount: Double) : DebtsCashFlowUiEvent
    data object ResetPayPeriodHours : DebtsCashFlowUiEvent
    // Cycle date filter, unrecognized notifications, and low-cushion alert settings
    data class SetCycleFilterMode(val mode: CycleFilterMode) : DebtsCashFlowUiEvent
    data class SetCustomCycleRange(val start: LocalDate, val end: LocalDate) : DebtsCashFlowUiEvent
    data class ResolveUnrecognizedNotification(val id: String) : DebtsCashFlowUiEvent
    data object ResolveAllUnrecognizedNotifications : DebtsCashFlowUiEvent
    data class DeleteUnrecognizedNotification(val id: String) : DebtsCashFlowUiEvent
    data class LogUnrecognizedAsTransaction(
        val notificationId: String,
        val amount: Double,
        val merchant: String,
        val category: String,
        val isDiscretionary: Boolean,
        val notes: String? = null,
        val type: TransactionType = TransactionType.DEBIT
    ) : DebtsCashFlowUiEvent
    data class CreateRuleFromUnrecognized(
        val merchantKeyword: String,
        val category: String,
        val isDiscretionary: Boolean,
        val notificationId: String? = null
    ) : DebtsCashFlowUiEvent
    data class UpdateSpendingAlertConfig(val config: SpendingAlertConfig) : DebtsCashFlowUiEvent
    data object SendTestSpendingAlert : DebtsCashFlowUiEvent
    // "What-If" projections sandbox events (changes stay temporary in memory, never overwrite saved bills)
    data class UpdateProjectedIncome(val newIncome: Double) : DebtsCashFlowUiEvent
    data class UpdateProjectedFrequency(val frequency: PayFrequency) : DebtsCashFlowUiEvent
    data class UpdateScenarioItemAmount(val id: String, val newAmount: Double) : DebtsCashFlowUiEvent
    data class ToggleScenarioItemEnabled(val id: String) : DebtsCashFlowUiEvent
    data class AddHypotheticalItem(
        val name: String,
        val amount: Double,
        val type: ObligationType,
        val dueDay: Int = 1
    ) : DebtsCashFlowUiEvent
    data class RemoveHypotheticalItem(val id: String) : DebtsCashFlowUiEvent
    data object ResetScenarioToActuals : DebtsCashFlowUiEvent
}
