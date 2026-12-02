package com.example.financehome.ui.travel

import androidx.compose.runtime.Immutable
import com.example.financehome.data.model.RefundableExpenseEntity
import com.example.financehome.data.model.TravelInfoRecordEntity
import com.example.financehome.data.model.TravelWeekEntity
import com.example.financehome.domain.TravelBonusMode
import com.example.financehome.domain.TravelDashboardSummary
import com.example.financehome.domain.TravelInfoType
import com.example.financehome.domain.TravelPayConfig
import com.example.financehome.domain.TravelWeekBreakdown
import java.time.LocalDate

@Immutable
data class TravelUiState(
    val travelPayConfig: TravelPayConfig = TravelPayConfig(),
    val summary: TravelDashboardSummary = TravelDashboardSummary(),
    val weekBreakdowns: List<TravelWeekBreakdown> = emptyList(),
    val refundableExpenses: List<RefundableExpenseEntity> = emptyList(),
    val infoSearchQuery: String = "",
    val selectedInfoType: TravelInfoType? = null,
    val filteredInfoRecords: List<TravelInfoRecordEntity> = emptyList()
)

sealed interface TravelUiEvent {
    data class UpdateInfoSearchQuery(val query: String) : TravelUiEvent
    data class SelectInfoType(val type: TravelInfoType?) : TravelUiEvent
    data class UpdateDefaultConfig(
        val dailyPerDiemRate: Double,
        val weeklyBonusRate: Double,
        val bonusMode: TravelBonusMode,
        val targetDaysForFullBonus: Int,
        val includeActiveInPaycheck: Boolean
    ) : TravelUiEvent
    data class SaveTravelWeek(
        val id: String? = null,
        val weekStartDate: LocalDate,
        val daysOut: Int,
        val perDiemDailyRate: Double,
        val weeklyBonusRate: Double,
        val bonusMode: TravelBonusMode,
        val targetDaysForFullBonus: Int,
        val bonusOverrideAmount: Double? = null,
        val isIncludedInPaycheck: Boolean = true,
        val isPaidOut: Boolean = false,
        val notes: String? = null
    ) : TravelUiEvent
    data class AdjustWeekDaysOut(val week: TravelWeekEntity, val delta: Int) : TravelUiEvent
    data class ToggleWeekPaidOut(val week: TravelWeekEntity) : TravelUiEvent
    data class ToggleWeekIncludedInPaycheck(val week: TravelWeekEntity) : TravelUiEvent
    data class DeleteTravelWeek(val week: TravelWeekEntity) : TravelUiEvent
    data class AddRefundableExpense(
        val merchant: String,
        val amount: Double,
        val category: String,
        val tripName: String,
        val notes: String?,
        val alsoLogBankTransaction: Boolean
    ) : TravelUiEvent
    data class UpdateRefundableStatus(
        val expense: RefundableExpenseEntity,
        val newStatus: String,
        val alsoLogReimbursementCredit: Boolean = false
    ) : TravelUiEvent
    data class DeleteRefundableExpense(val expense: RefundableExpenseEntity) : TravelUiEvent
    data class SaveTravelInfoRecord(
        val id: String? = null,
        val recordType: TravelInfoType,
        val title: String,
        val providerName: String,
        val confirmationCode: String,
        val ticketNumber: String,
        val travelDateText: String,
        val secondaryDetails: String,
        val notes: String? = null,
        val isPinned: Boolean = false
    ) : TravelUiEvent
    data class ToggleTravelInfoPinned(val record: TravelInfoRecordEntity) : TravelUiEvent
    data class DeleteTravelInfo(val record: TravelInfoRecordEntity) : TravelUiEvent
}
