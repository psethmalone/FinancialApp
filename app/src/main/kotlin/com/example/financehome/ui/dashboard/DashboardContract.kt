/**
 * WHAT THIS FILE IS:
 * This is the "blueprint" (Contract) for the Home Dashboard screen. In Android's MVVM
 * (Model-View-ViewModel) pattern, a contract file defines two exact things:
 *   1. Every single number, label, and list shown on screen (`DashboardUiState`).
 *   2. Every single button tap, toggle, search, or swipe the user can do (`DashboardUiEvent`).
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - `DashboardViewModel` listens to all of the app's live data sources (paycheck math,
 *   travel, wages, stock prices, bills, debts, transactions) and packs the answers into
 *   one `DashboardUiState` snapshot.
 * - `DashboardScreen` reads `DashboardUiState` to draw the screen and sends back a
 *   `DashboardUiEvent` whenever you tap something—without the screen needing to know
 *   how the database or math works underneath.
 *
 * SAFE TO EDIT VS. LEAVE ALONE:
 * - Leave the class names, property names, and `sealed interface` event names alone unless
 *   you also update `DashboardViewModel.kt` and `DashboardScreen.kt`, because both files
 *   depend on these exact names.
 * - You can read this file anytime as a plain index of everything the Home screen knows
 *   and can do.
 */
package com.example.financehome.ui.dashboard

import androidx.compose.runtime.Immutable
import com.example.financehome.data.local.CategoryTotal
import com.example.financehome.data.model.AppUpdateInfo
import com.example.financehome.data.model.Bill
import com.example.financehome.data.model.Debt
import com.example.financehome.data.model.DownloadState
import com.example.financehome.data.model.ReceiptItem
import com.example.financehome.data.model.TimePunchEntity
import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TravelInfoRecordEntity
import com.example.financehome.domain.AnalyticsEngine
import com.example.financehome.domain.AnalyticsPeriod
import com.example.financehome.domain.AnalyticsReport
import com.example.financehome.domain.HomeModuleType
import com.example.financehome.domain.LiveCashBufferState
import com.example.financehome.domain.OutlookStatusLevel
import com.example.financehome.domain.SafeToSpendStatus
import com.example.financehome.domain.SpendingAlertConfig
import com.example.financehome.domain.TravelDashboardSummary
import com.example.financehome.service.ParsedReceipt
import java.time.LocalDate
import java.time.YearMonth

/**
 * Holds everything the Home Time Clock tile needs to display your current shift and hours.
 * `@Immutable` tells Jetpack Compose (Android's UI toolkit) that once created, this object's
 * values never change unexpectedly—so Compose can skip redrawing the tile unless a value
 * actually changes.
 *
 * Fields:
 * - `activeShift`: The shift currently in progress (clocked in or on lunch), or `null` if off the clock.
 * - `latestShift`: Your most recent recorded shift (used to show "Last out" when clocked out).
 * - `todayWorkedHours` / `cycleWorkedHours`: Net hours worked today and across the current pay period.
 * - `week1Hours` / `week2Hours`: Scheduled weekly hours from Wage settings.
 * - `isWeeklySchedule`: `true` if paid weekly, `false` if biweekly/other.
 * - `currentWeekNumber`: Which week (1 or 2) of the current pay cycle today falls in.
 * - `workPeriodLabel`: Friendly date range text like "Dec 1–Dec 14".
 * - `overtimeHours`: Total overtime hours earned this cycle (punched or manually adjusted).
 * - `sickHours` / `holidayHours`: Total sick/vacation and holiday PTO hours this cycle.
 */
@Immutable
data class HomeTimeClockState(
    val activeShift: TimePunchEntity? = null,
    val latestShift: TimePunchEntity? = null,
    val todayWorkedHours: Double = 0.0,
    val cycleWorkedHours: Double = 0.0,
    val week1Hours: Double = 40.0,
    val week2Hours: Double = 40.0,
    val isWeeklySchedule: Boolean = false,
    val currentWeekNumber: Int = 1,
    val workPeriodLabel: String = "",
    val overtimeHours: Double = 0.0,
    val sickHours: Double = 0.0,
    val holidayHours: Double = 0.0
)

/**
 * The complete "state of the screen" snapshot for the Home Dashboard.
 * `DashboardViewModel` rebuilds this automatically whenever saved data changes, and
 * `DashboardScreen` + `BentoDashboardTiles` + `UnifiedMonthlyHeroCard` read from it
 * so the UI stays dumb, predictable, and always in sync.
 */
@Immutable
data class DashboardUiState(
    // Cash balance & customizable Home module order
    val currentCashBalance: Double = 0.0,
    val cashBufferState: LiveCashBufferState = LiveCashBufferState(),
    val homeModules: List<HomeModuleType> = HomeModuleType.defaultOrder(),
    // Paycheck Safe-to-Spend status & multi-month hero outlook
    val safeToSpendStatus: SafeToSpendStatus = SafeToSpendStatus.empty(),
    val monthlyOutlook: DashboardMonthlyOutlook = DashboardMonthlyOutlook(
        selectedYearMonth = YearMonth.now(),
        monthOffset = 0,
        currentAvailableBalance = 0.0,
        expectedInflows = 0.0,
        remainingBills = 0.0,
        projectedEndOfMonthBalance = 0.0,
        statusLevel = OutlookStatusLevel.ON_TRACK,
        bufferCoverageRatio = 1.0f,
        chronologicalEvents = emptyList(),
        immediateNextEvent = null
    ),
    // Bills due this paycheck, stock watchlist, long-term projections, work travel & time clock
    val billsThisCheck: BillsThisCheckState = BillsThisCheckState(),
    val stockWatchlistState: StockWatchlistState = StockWatchlistState(),
    val projectedValuesState: ProjectedValuesState = ProjectedValuesState(),
    val travelSummary: TravelDashboardSummary = TravelDashboardSummary(),
    val pinnedTravelInfos: List<TravelInfoRecordEntity> = emptyList(),
    val timeClockState: HomeTimeClockState = HomeTimeClockState(),
    val spendingAlertConfig: SpendingAlertConfig = SpendingAlertConfig(),
    // Full lists of bills, debts, transactions, and active search/category filters
    val bills: List<Bill> = emptyList(),
    val debts: List<Debt> = emptyList(),
    val searchQuery: String = "",
    val selectedCategory: String? = null,
    val allTransactions: List<Transaction> = emptyList(),
    val filteredTransactions: List<Transaction> = emptyList(),
    val uncategorizedCount: Int = 0,
    val recentTransactions: List<Transaction> = emptyList(),
    val categoryTotals: List<CategoryTotal> = emptyList(),
    val monthlySpendTotal: Double = 0.0,
    val totalDebt: Double = 0.0,
    // Receipt alert strip & Analytics sub-view state
    val showMissingReceiptsBanner: Boolean = true,
    val transactionsMissingReceipts: List<Transaction> = emptyList(),
    val selectedPeriod: AnalyticsPeriod = AnalyticsPeriod.THIS_MONTH,
    val analyticsReport: AnalyticsReport = AnalyticsEngine.generateReport(emptyList(), AnalyticsPeriod.THIS_MONTH),
    val isScanningReceipt: Boolean = false,
    // Travel work trips, yard numbers, and linked trip names for inline work-reimbursement editing
    val availableTripNames: List<String> = emptyList(),
    val availableYardNumbers: List<String> = emptyList(),
    val tripNameByTransactionId: Map<String, String> = emptyMap(),
    // In-app update banner & download progress state
    val availableUpdate: AppUpdateInfo? = null,
    val downloadState: DownloadState = DownloadState.Idle,
    val showUpdateDialog: Boolean = false
)

/**
 * A closed checklist (`sealed interface`) of every user action the Home screen can trigger.
 * Because it is "sealed", Kotlin guarantees `DashboardViewModel.onEvent(...)` handles every
 * single item below—nothing can be forgotten.
 * (`data class` = action carrying extra details like which bill was tapped;
 *  `data object` = simple action with no extra details, like "Reset Modules".)
 */
sealed interface DashboardUiEvent {
    // Home Bento grid customization (adding, hiding, and reordering tiles)
    data class AddHomeModule(val type: HomeModuleType) : DashboardUiEvent
    data class RemoveHomeModule(val type: HomeModuleType) : DashboardUiEvent
    data class MoveHomeModuleUp(val type: HomeModuleType) : DashboardUiEvent
    data class MoveHomeModuleDown(val type: HomeModuleType) : DashboardUiEvent
    data class MoveHomeModule(val fromIndex: Int, val toIndex: Int) : DashboardUiEvent
    data object ResetHomeModules : DashboardUiEvent
    // Cash balance reconciliation & switching months on the Hero card
    data class UpdateCurrentCashBalance(val balance: Double) : DashboardUiEvent
    data class SelectMonthOffset(val offset: Int) : DashboardUiEvent
    // Marking bills paid or making debt payments
    data class ToggleBillPaid(val bill: Bill, val targetDate: LocalDate? = null) : DashboardUiEvent
    data class ToggleDebtPaid(val debt: Debt, val targetDate: LocalDate? = null) : DashboardUiEvent
    data class PayDebt(
        val debt: Debt,
        val paymentAmount: Double,
        val targetDate: LocalDate? = null,
        val feeAmount: Double = 0.0
    ) : DashboardUiEvent
    // Analytics view toggle, spending alerts & chart period filter
    data class SetAnalyticsActive(val active: Boolean) : DashboardUiEvent
    data class UpdateSpendingAlertConfig(val config: SpendingAlertConfig) : DashboardUiEvent
    data object SendTestSpendingAlert : DashboardUiEvent
    data class SetAnalyticsPeriod(val period: AnalyticsPeriod) : DashboardUiEvent
    // Stock prices & watchlist management
    data class RefreshStockPrices(val forceRefresh: Boolean = true) : DashboardUiEvent
    data class AddWatchlistTicker(val ticker: String) : DashboardUiEvent
    data class RemoveWatchlistTicker(val ticker: String) : DashboardUiEvent
    // App self-update dialog & APK download actions
    data object OpenUpdateDialog : DashboardUiEvent
    data object DismissUpdateDialog : DashboardUiEvent
    data object DismissUpdateBanner : DashboardUiEvent
    data class StartDownload(val downloadUrl: String) : DashboardUiEvent
    data object CancelUpdateDownload : DashboardUiEvent
    // Transaction search, category filtering & editing
    data class UpdateSearchQuery(val query: String) : DashboardUiEvent
    data class SelectCategory(val category: String?) : DashboardUiEvent
    data class UpdateTransactionCategory(val transaction: Transaction, val newCategory: String) : DashboardUiEvent
    data class UpdateTransactionDetails(val transaction: Transaction) : DashboardUiEvent
    data class ToggleDiscretionary(val transaction: Transaction, val isDiscretionary: Boolean) : DashboardUiEvent
    data class ToggleReimbursable(val transaction: Transaction, val isReimbursable: Boolean) : DashboardUiEvent
    data class SetReimbursementStatus(val transaction: Transaction, val newStatus: String) : DashboardUiEvent
    data class UpdateTransactionTravelMetadata(
        val transaction: Transaction,
        val tripName: String,
        val yardNumber: String?
    ) : DashboardUiEvent
    data class DeleteTransaction(val transaction: Transaction) : DashboardUiEvent
    // Receipt scanning, itemized receipt editing & missing-receipt alert dismissal
    data class DismissMissingReceiptsBanner(val markAllAsNoReceipt: Boolean = false) : DashboardUiEvent
    data class MarkNoReceiptNeeded(val transactionId: String, val noReceipt: Boolean = true) : DashboardUiEvent
    data class AttachReceipt(
        val transactionId: String,
        val imageUriString: String,
        val onDone: ((Result<ParsedReceipt>) -> Unit)? = null
    ) : DashboardUiEvent
    data class AddReceiptItem(val item: ReceiptItem) : DashboardUiEvent
    data class UpdateReceiptItem(val item: ReceiptItem) : DashboardUiEvent
    data class DeleteReceiptItem(val item: ReceiptItem) : DashboardUiEvent
    data class RemoveReceipt(val transactionId: String) : DashboardUiEvent
    // Linking/unlinking a bank transaction to a scheduled bill or debt
    data class LinkTransactionToBill(val transactionId: String, val billId: String, val feeAmount: Double = 0.0) : DashboardUiEvent
    data class LinkTransactionToDebt(val transactionId: String, val debtId: String, val amount: Double, val feeAmount: Double = 0.0) : DashboardUiEvent
    data class UnlinkTransactionObligation(val transactionId: String) : DashboardUiEvent
    // Quick Time Clock shift punches (Punch In -> Lunch -> Return -> Clock Out) & update check
    data object AdvanceShiftPunch : DashboardUiEvent
    data object ResetActiveShift : DashboardUiEvent
    data object CheckUpdatesIfDue : DashboardUiEvent
}
