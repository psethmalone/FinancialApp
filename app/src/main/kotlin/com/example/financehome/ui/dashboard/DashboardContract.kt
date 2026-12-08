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
import com.example.financehome.domain.HomeViewMode
import com.example.financehome.domain.LiveCashBufferState
import com.example.financehome.domain.OutlookStatusLevel
import com.example.financehome.domain.SafeToSpendStatus
import com.example.financehome.domain.SpendingAlertConfig
import com.example.financehome.domain.TravelDashboardSummary
import com.example.financehome.service.ParsedReceipt
import java.time.LocalDate
import java.time.YearMonth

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
    val workPeriodLabel: String = ""
)

@Immutable
data class DashboardUiState(
    val currentCashBalance: Double = 0.0,
    val cashBufferState: LiveCashBufferState = LiveCashBufferState(),
    val homeModules: List<HomeModuleType> = HomeModuleType.defaultOrder(),
    val homeViewMode: HomeViewMode = HomeViewMode.DAILY,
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
    val billsThisCheck: BillsThisCheckState = BillsThisCheckState(),
    val stockWatchlistState: StockWatchlistState = StockWatchlistState(),
    val projectedValuesState: ProjectedValuesState = ProjectedValuesState(),
    val travelSummary: TravelDashboardSummary = TravelDashboardSummary(),
    val pinnedTravelInfos: List<TravelInfoRecordEntity> = emptyList(),
    val timeClockState: HomeTimeClockState = HomeTimeClockState(),
    val spendingAlertConfig: SpendingAlertConfig = SpendingAlertConfig(),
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
    val showMissingReceiptsBanner: Boolean = true,
    val transactionsMissingReceipts: List<Transaction> = emptyList(),
    val netPosition: Double = 0.0,
    val selectedPeriod: AnalyticsPeriod = AnalyticsPeriod.THIS_MONTH,
    val analyticsReport: AnalyticsReport = AnalyticsEngine.generateReport(emptyList(), AnalyticsPeriod.THIS_MONTH),
    val isScanningReceipt: Boolean = false,
    val availableUpdate: AppUpdateInfo? = null,
    val downloadState: DownloadState = DownloadState.Idle,
    val showUpdateDialog: Boolean = false
)

sealed interface DashboardUiEvent {
    data class AddHomeModule(val type: HomeModuleType) : DashboardUiEvent
    data class RemoveHomeModule(val type: HomeModuleType) : DashboardUiEvent
    data class MoveHomeModuleUp(val type: HomeModuleType) : DashboardUiEvent
    data class MoveHomeModuleDown(val type: HomeModuleType) : DashboardUiEvent
    data class MoveHomeModule(val fromIndex: Int, val toIndex: Int) : DashboardUiEvent
    data object ResetHomeModules : DashboardUiEvent
    data class SetHomeViewMode(val mode: HomeViewMode) : DashboardUiEvent
    data class UpdateCurrentCashBalance(val balance: Double) : DashboardUiEvent
    data class SelectMonthOffset(val offset: Int) : DashboardUiEvent
    data class ToggleBillPaid(val bill: Bill, val targetDate: LocalDate? = null) : DashboardUiEvent
    data class ToggleDebtPaid(val debt: Debt, val targetDate: LocalDate? = null) : DashboardUiEvent
    data class UpdateSpendingAlertConfig(val config: SpendingAlertConfig) : DashboardUiEvent
    data object SendTestSpendingAlert : DashboardUiEvent
    data class SetAnalyticsPeriod(val period: AnalyticsPeriod) : DashboardUiEvent
    data class RefreshStockPrices(val forceRefresh: Boolean = true) : DashboardUiEvent
    data class AddWatchlistTicker(val ticker: String) : DashboardUiEvent
    data class RemoveWatchlistTicker(val ticker: String) : DashboardUiEvent
    data object OpenUpdateDialog : DashboardUiEvent
    data object DismissUpdateDialog : DashboardUiEvent
    data object DismissUpdateBanner : DashboardUiEvent
    data class StartDownload(val downloadUrl: String) : DashboardUiEvent
    data class UpdateSearchQuery(val query: String) : DashboardUiEvent
    data class SelectCategory(val category: String?) : DashboardUiEvent
    data class UpdateTransactionCategory(val transaction: Transaction, val newCategory: String) : DashboardUiEvent
    data class UpdateTransactionDetails(val transaction: Transaction) : DashboardUiEvent
    data class ToggleDiscretionary(val transaction: Transaction, val isDiscretionary: Boolean) : DashboardUiEvent
    data class ToggleReimbursable(val transaction: Transaction, val isReimbursable: Boolean) : DashboardUiEvent
    data class SetReimbursementStatus(val transaction: Transaction, val newStatus: String) : DashboardUiEvent
    data class DeleteTransaction(val transaction: Transaction) : DashboardUiEvent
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
    data class LinkTransactionToBill(val transactionId: String, val billId: String) : DashboardUiEvent
    data class LinkTransactionToDebt(val transactionId: String, val debtId: String, val amount: Double) : DashboardUiEvent
    data class UnlinkTransactionObligation(val transactionId: String) : DashboardUiEvent
    data object AdvanceShiftPunch : DashboardUiEvent
    data object ResetActiveShift : DashboardUiEvent
    data object CheckUpdatesIfDue : DashboardUiEvent
}
