package com.example.financehome.ui.travel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.financehome.data.model.RefundableExpenseEntity
import com.example.financehome.data.model.TravelInfoRecordEntity
import com.example.financehome.data.model.TravelWeekEntity
import com.example.financehome.data.repository.TravelRepository
import com.example.financehome.domain.TravelBonusMode
import com.example.financehome.domain.TravelCalculator
import com.example.financehome.domain.TravelDashboardSummary
import com.example.financehome.domain.TravelInfoType
import com.example.financehome.domain.TravelPayConfig
import com.example.financehome.domain.TravelWeekBreakdown
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

@HiltViewModel
class TravelViewModel @Inject constructor(
    private val travelRepo: TravelRepository
) : ViewModel() {

    val travelPayConfig: StateFlow<TravelPayConfig> = travelRepo.travelPayConfig

    val summary: StateFlow<TravelDashboardSummary> =
        travelRepo.summary
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = TravelDashboardSummary()
            )

    val weekBreakdowns: StateFlow<List<TravelWeekBreakdown>> =
        travelRepo.travelWeeks
            .map { weeks -> weeks.map { TravelCalculator.calculateWeekBreakdown(it) } }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = emptyList()
            )

    val refundableExpenses: StateFlow<List<RefundableExpenseEntity>> =
        travelRepo.refundableExpenses
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = emptyList()
            )

    val infoSearchQuery = MutableStateFlow("")
    val selectedInfoType = MutableStateFlow<TravelInfoType?>(null)

    val filteredInfoRecords: StateFlow<List<TravelInfoRecordEntity>> =
        combine(travelRepo.travelInfoRecords, infoSearchQuery, selectedInfoType) { records, query, typeFilter ->
            val trimmed = query.trim()
            records.filter { rec ->
                val matchesType = typeFilter == null || TravelInfoType.fromString(rec.recordType) == typeFilter
                val matchesQuery = trimmed.isBlank() ||
                    rec.title.contains(trimmed, ignoreCase = true) ||
                    rec.providerName.contains(trimmed, ignoreCase = true) ||
                    rec.confirmationCode.contains(trimmed, ignoreCase = true) ||
                    rec.ticketNumber.contains(trimmed, ignoreCase = true) ||
                    rec.travelDateText.contains(trimmed, ignoreCase = true) ||
                    rec.secondaryDetails.contains(trimmed, ignoreCase = true) ||
                    (rec.notes?.contains(trimmed, ignoreCase = true) == true)
                matchesType && matchesQuery
            }
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    fun setInfoSearchQuery(query: String) {
        infoSearchQuery.value = query
    }

    fun setSelectedInfoType(type: TravelInfoType?) {
        selectedInfoType.value = type
    }

    fun updateDefaultConfig(
        dailyPerDiemRate: Double,
        weeklyBonusRate: Double,
        bonusMode: TravelBonusMode,
        targetDaysForFullBonus: Int,
        includeActiveInPaycheck: Boolean
    ) {
        travelRepo.updateTravelPayConfig(
            TravelPayConfig(
                dailyPerDiemRate = maxOf(0.0, dailyPerDiemRate),
                weeklyBonusRate = maxOf(0.0, weeklyBonusRate),
                bonusMode = bonusMode,
                targetDaysForFullBonus = targetDaysForFullBonus.coerceIn(1, 7),
                includeActiveTravelIncomeInPaycheck = includeActiveInPaycheck
            )
        )
    }

    fun saveTravelWeek(
        id: String? = null,
        weekStartDate: LocalDate,
        daysOut: Int,
        perDiemDailyRate: Double,
        weeklyBonusRate: Double,
        bonusMode: TravelBonusMode,
        targetDaysForFullBonus: Int,
        bonusOverrideAmount: Double? = null,
        isIncludedInPaycheck: Boolean = true,
        isPaidOut: Boolean = false,
        notes: String? = null
    ) {
        viewModelScope.launch {
            travelRepo.saveTravelWeek(
                id = id,
                weekStartDate = weekStartDate,
                daysOut = daysOut,
                perDiemDailyRate = perDiemDailyRate,
                weeklyBonusRate = weeklyBonusRate,
                bonusMode = bonusMode,
                targetDaysForFullBonus = targetDaysForFullBonus,
                bonusOverrideAmount = bonusOverrideAmount,
                isIncludedInPaycheck = isIncludedInPaycheck,
                isPaidOut = isPaidOut,
                notes = notes
            )
        }
    }

    fun adjustWeekDaysOut(week: TravelWeekEntity, delta: Int) {
        viewModelScope.launch {
            travelRepo.updateWeekDaysOut(week, (week.daysOut + delta).coerceIn(0, 7))
        }
    }

    fun toggleWeekPaidOut(week: TravelWeekEntity) {
        viewModelScope.launch {
            travelRepo.toggleWeekPaidOut(week)
        }
    }

    fun toggleWeekIncludedInPaycheck(week: TravelWeekEntity) {
        viewModelScope.launch {
            travelRepo.toggleWeekIncludedInPaycheck(week)
        }
    }

    fun deleteTravelWeek(week: TravelWeekEntity) {
        viewModelScope.launch {
            travelRepo.deleteTravelWeek(week)
        }
    }

    fun addRefundableExpense(
        merchant: String,
        amount: Double,
        category: String,
        tripName: String,
        notes: String?,
        alsoLogBankTransaction: Boolean
    ) {
        viewModelScope.launch {
            travelRepo.addRefundableExpense(
                merchant = merchant,
                amount = amount,
                category = category,
                tripName = tripName,
                notes = notes,
                alsoLogBankTransaction = alsoLogBankTransaction
            )
        }
    }

    fun updateRefundableStatus(
        expense: RefundableExpenseEntity,
        newStatus: String,
        alsoLogReimbursementCredit: Boolean = false
    ) {
        viewModelScope.launch {
            travelRepo.updateRefundableStatus(
                expense = expense,
                newStatus = newStatus,
                reimbursedAmount = expense.amount,
                alsoLogReimbursementCredit = alsoLogReimbursementCredit
            )
        }
    }

    fun deleteRefundableExpense(expense: RefundableExpenseEntity) {
        viewModelScope.launch {
            travelRepo.deleteRefundableExpense(expense)
        }
    }

    fun saveTravelInfoRecord(
        id: String? = null,
        recordType: TravelInfoType,
        title: String,
        providerName: String,
        confirmationCode: String,
        ticketNumber: String,
        travelDateText: String,
        secondaryDetails: String,
        notes: String? = null,
        isPinned: Boolean = false
    ) {
        viewModelScope.launch {
            travelRepo.saveTravelInfoRecord(
                id = id,
                recordType = recordType,
                title = title,
                providerName = providerName,
                confirmationCode = confirmationCode,
                ticketNumber = ticketNumber,
                travelDateText = travelDateText,
                secondaryDetails = secondaryDetails,
                notes = notes,
                isPinned = isPinned
            )
        }
    }

    fun toggleTravelInfoPinned(record: TravelInfoRecordEntity) {
        viewModelScope.launch {
            travelRepo.toggleTravelInfoPinned(record)
        }
    }

    fun deleteTravelInfo(record: TravelInfoRecordEntity) {
        viewModelScope.launch {
            travelRepo.deleteTravelInfo(record)
        }
    }
}
