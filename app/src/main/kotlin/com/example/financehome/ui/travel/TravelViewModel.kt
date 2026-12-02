package com.example.financehome.ui.travel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.financehome.data.repository.TravelRepository
import com.example.financehome.domain.TravelCalculator
import com.example.financehome.domain.TravelInfoType
import com.example.financehome.domain.TravelPayConfig
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class TravelViewModel @Inject constructor(
    private val travelRepo: TravelRepository
) : ViewModel() {

    private val infoSearchQuery = MutableStateFlow("")
    private val selectedInfoType = MutableStateFlow<TravelInfoType?>(null)

    private val recordsFilterFlow = combine(
        travelRepo.travelInfoRecords,
        infoSearchQuery,
        selectedInfoType
    ) { records, query, typeFilter ->
        val trimmed = query.trim()
        val filtered = records.filter { rec ->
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
        Triple(query, typeFilter, filtered)
    }

    val uiState: StateFlow<TravelUiState> =
        combine(
            travelRepo.travelPayConfig,
            travelRepo.summary,
            travelRepo.travelWeeks,
            travelRepo.refundableExpenses,
            recordsFilterFlow
        ) { config, summary, weeks, expenses, recordState ->
            TravelUiState(
                travelPayConfig = config,
                summary = summary,
                weekBreakdowns = weeks.map { TravelCalculator.calculateWeekBreakdown(it) },
                refundableExpenses = expenses,
                infoSearchQuery = recordState.first,
                selectedInfoType = recordState.second,
                filteredInfoRecords = recordState.third
            )
        }
            .flowOn(Dispatchers.Default)
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = TravelUiState()
            )

    fun onEvent(event: TravelUiEvent) {
        when (event) {
            is TravelUiEvent.UpdateInfoSearchQuery -> infoSearchQuery.value = event.query
            is TravelUiEvent.SelectInfoType -> selectedInfoType.value = event.type
            is TravelUiEvent.UpdateDefaultConfig -> {
                travelRepo.updateTravelPayConfig(
                    TravelPayConfig(
                        dailyPerDiemRate = maxOf(0.0, event.dailyPerDiemRate),
                        weeklyBonusRate = maxOf(0.0, event.weeklyBonusRate),
                        bonusMode = event.bonusMode,
                        targetDaysForFullBonus = event.targetDaysForFullBonus.coerceIn(1, 7),
                        includeActiveTravelIncomeInPaycheck = event.includeActiveInPaycheck
                    )
                )
            }
            is TravelUiEvent.SaveTravelWeek -> viewModelScope.launch {
                travelRepo.saveTravelWeek(
                    id = event.id,
                    weekStartDate = event.weekStartDate,
                    daysOut = event.daysOut,
                    perDiemDailyRate = event.perDiemDailyRate,
                    weeklyBonusRate = event.weeklyBonusRate,
                    bonusMode = event.bonusMode,
                    targetDaysForFullBonus = event.targetDaysForFullBonus,
                    bonusOverrideAmount = event.bonusOverrideAmount,
                    isIncludedInPaycheck = event.isIncludedInPaycheck,
                    isPaidOut = event.isPaidOut,
                    notes = event.notes
                )
            }
            is TravelUiEvent.AdjustWeekDaysOut -> viewModelScope.launch {
                travelRepo.updateWeekDaysOut(event.week, (event.week.daysOut + event.delta).coerceIn(0, 7))
            }
            is TravelUiEvent.ToggleWeekPaidOut -> viewModelScope.launch {
                travelRepo.toggleWeekPaidOut(event.week)
            }
            is TravelUiEvent.ToggleWeekIncludedInPaycheck -> viewModelScope.launch {
                travelRepo.toggleWeekIncludedInPaycheck(event.week)
            }
            is TravelUiEvent.DeleteTravelWeek -> viewModelScope.launch {
                travelRepo.deleteTravelWeek(event.week)
            }
            is TravelUiEvent.AddRefundableExpense -> viewModelScope.launch {
                travelRepo.addRefundableExpense(
                    merchant = event.merchant,
                    amount = event.amount,
                    category = event.category,
                    tripName = event.tripName,
                    notes = event.notes,
                    alsoLogBankTransaction = event.alsoLogBankTransaction
                )
            }
            is TravelUiEvent.UpdateRefundableStatus -> viewModelScope.launch {
                travelRepo.updateRefundableStatus(
                    expense = event.expense,
                    newStatus = event.newStatus,
                    reimbursedAmount = event.expense.amount,
                    alsoLogReimbursementCredit = event.alsoLogReimbursementCredit
                )
            }
            is TravelUiEvent.DeleteRefundableExpense -> viewModelScope.launch {
                travelRepo.deleteRefundableExpense(event.expense)
            }
            is TravelUiEvent.SaveTravelInfoRecord -> viewModelScope.launch {
                travelRepo.saveTravelInfoRecord(
                    id = event.id,
                    recordType = event.recordType,
                    title = event.title,
                    providerName = event.providerName,
                    confirmationCode = event.confirmationCode,
                    ticketNumber = event.ticketNumber,
                    travelDateText = event.travelDateText,
                    secondaryDetails = event.secondaryDetails,
                    notes = event.notes,
                    isPinned = event.isPinned
                )
            }
            is TravelUiEvent.ToggleTravelInfoPinned -> viewModelScope.launch {
                travelRepo.toggleTravelInfoPinned(event.record)
            }
            is TravelUiEvent.DeleteTravelInfo -> viewModelScope.launch {
                travelRepo.deleteTravelInfo(event.record)
            }
        }
    }
}
