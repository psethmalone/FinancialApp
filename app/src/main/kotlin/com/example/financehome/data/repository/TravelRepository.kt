package com.example.financehome.data.repository

import android.content.Context
import android.content.SharedPreferences
import com.example.financehome.data.local.TransactionDao
import com.example.financehome.data.local.TravelDao
import com.example.financehome.data.model.RefundableExpenseEntity
import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TransactionSource
import com.example.financehome.data.model.TransactionType
import com.example.financehome.data.model.TravelInfoRecordEntity
import com.example.financehome.data.model.TravelWeekEntity
import com.example.financehome.domain.RefundableStatus
import com.example.financehome.domain.TravelBonusMode
import com.example.financehome.domain.TravelCalculator
import com.example.financehome.domain.TravelDashboardSummary
import com.example.financehome.domain.TravelInfoType
import com.example.financehome.domain.TravelPayConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TravelRepository @Inject constructor(
    private val travelDao: TravelDao,
    private val transactionDao: TransactionDao,
    @param:ApplicationContext private val context: Context
) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("finance_travel_prefs", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_PER_DIEM_RATE = "per_diem_daily_rate"
        private const val KEY_WEEKLY_BONUS_RATE = "weekly_bonus_rate"
        private const val KEY_BONUS_MODE = "weekly_bonus_mode"
        private const val KEY_TARGET_DAYS = "target_days_full_bonus"
        private const val KEY_INCLUDE_IN_PAYCHECK = "include_active_travel_in_paycheck"
    }

    private val _travelPayConfig = MutableStateFlow(loadPayConfig())
    val travelPayConfig: StateFlow<TravelPayConfig> = _travelPayConfig.asStateFlow()

    val travelWeeks: Flow<List<TravelWeekEntity>> = travelDao.getAllTravelWeeks()
    val refundableExpenses: Flow<List<RefundableExpenseEntity>> = travelDao.getAllRefundableExpenses()
    val travelInfoRecords: Flow<List<TravelInfoRecordEntity>> = travelDao.getAllTravelInfoRecords()

    val summary: Flow<TravelDashboardSummary> =
        combine(travelWeeks, refundableExpenses) { weeks, expenses ->
            TravelCalculator.summarize(weeks, expenses)
        }

    val activeIncludedTravelExtraIncome: Flow<Double> =
        combine(travelWeeks, travelPayConfig) { weeks, cfg ->
            if (!cfg.includeActiveTravelIncomeInPaycheck) {
                0.0
            } else {
                weeks.filter { !it.isPaidOut && it.isIncludedInPaycheck }
                    .sumOf { TravelCalculator.calculateWeekBreakdown(it).totalExtraIncome }
            }
        }

    private fun loadPayConfig(): TravelPayConfig {
        val perDiem = prefs.getFloat(KEY_PER_DIEM_RATE, 60f).toDouble()
        val bonus = prefs.getFloat(KEY_WEEKLY_BONUS_RATE, 50f).toDouble()
        val mode = TravelBonusMode.fromString(prefs.getString(KEY_BONUS_MODE, TravelBonusMode.PER_DAY_OUT.name))
        val targetDays = prefs.getInt(KEY_TARGET_DAYS, 5).coerceIn(1, 7)
        val includeInPay = prefs.getBoolean(KEY_INCLUDE_IN_PAYCHECK, true)
        return TravelPayConfig(
            dailyPerDiemRate = perDiem,
            weeklyBonusRate = bonus,
            bonusMode = mode,
            targetDaysForFullBonus = targetDays,
            includeActiveTravelIncomeInPaycheck = includeInPay
        )
    }

    fun updateTravelPayConfig(config: TravelPayConfig) {
        prefs.edit()
            .putFloat(KEY_PER_DIEM_RATE, maxOf(0.0, config.dailyPerDiemRate).toFloat())
            .putFloat(KEY_WEEKLY_BONUS_RATE, maxOf(0.0, config.weeklyBonusRate).toFloat())
            .putString(KEY_BONUS_MODE, config.bonusMode.name)
            .putInt(KEY_TARGET_DAYS, config.targetDaysForFullBonus.coerceIn(1, 7))
            .putBoolean(KEY_INCLUDE_IN_PAYCHECK, config.includeActiveTravelIncomeInPaycheck)
            .apply()
        _travelPayConfig.value = config
    }

    fun resetPrefsToDefaults() {
        prefs.edit().clear().apply()
        _travelPayConfig.value = TravelPayConfig()
    }

    suspend fun saveTravelWeek(
        id: String? = null,
        weekStartDate: LocalDate = LocalDate.now().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)),
        daysOut: Int,
        perDiemDailyRate: Double = _travelPayConfig.value.dailyPerDiemRate,
        weeklyBonusRate: Double = _travelPayConfig.value.weeklyBonusRate,
        bonusMode: TravelBonusMode = _travelPayConfig.value.bonusMode,
        targetDaysForFullBonus: Int = _travelPayConfig.value.targetDaysForFullBonus,
        bonusOverrideAmount: Double? = null,
        isIncludedInPaycheck: Boolean = true,
        isPaidOut: Boolean = false,
        notes: String? = null
    ) {
        val dtf = DateTimeFormatter.ofPattern("MMM d", Locale.US)
        val endOfWeek = weekStartDate.plusDays(6)
        val label = "${weekStartDate.format(dtf)} – ${endOfWeek.format(dtf)}"

        val entity = TravelWeekEntity(
            id = id ?: UUID.randomUUID().toString(),
            weekStartEpochDay = weekStartDate.toEpochDay(),
            weekLabel = label,
            daysOut = daysOut.coerceIn(0, 7),
            perDiemDailyRate = maxOf(0.0, perDiemDailyRate),
            weeklyBonusRate = maxOf(0.0, weeklyBonusRate),
            bonusMode = bonusMode.name,
            targetDaysForFullBonus = targetDaysForFullBonus.coerceIn(1, 7),
            bonusOverrideAmount = bonusOverrideAmount?.let { maxOf(0.0, it) },
            isIncludedInPaycheck = isIncludedInPaycheck,
            isPaidOut = isPaidOut,
            notes = notes?.takeIf { it.isNotBlank() }
        )
        travelDao.upsertTravelWeek(entity)
    }

    suspend fun updateWeekDaysOut(week: TravelWeekEntity, newDaysOut: Int) {
        travelDao.upsertTravelWeek(week.copy(daysOut = newDaysOut.coerceIn(0, 7)))
    }

    suspend fun toggleWeekPaidOut(week: TravelWeekEntity) {
        travelDao.upsertTravelWeek(week.copy(isPaidOut = !week.isPaidOut))
    }

    suspend fun toggleWeekIncludedInPaycheck(week: TravelWeekEntity) {
        travelDao.upsertTravelWeek(week.copy(isIncludedInPaycheck = !week.isIncludedInPaycheck))
    }

    suspend fun deleteTravelWeek(week: TravelWeekEntity) {
        travelDao.deleteTravelWeek(week)
    }

    suspend fun addRefundableExpense(
        merchant: String,
        amount: Double,
        category: String = "Work Travel",
        tripName: String = "Work Trip",
        expenseDateMillis: Long = System.currentTimeMillis(),
        notes: String? = null,
        alsoLogBankTransaction: Boolean = true
    ) {
        val txId = if (alsoLogBankTransaction) UUID.randomUUID().toString() else null
        if (txId != null) {
            transactionDao.insertTransaction(
                Transaction(
                    id = txId,
                    amount = amount,
                    merchant = merchant.trim(),
                    category = category,
                    type = TransactionType.DEBIT,
                    source = TransactionSource.MANUAL,
                    timestampMillis = expenseDateMillis,
                    rawNotificationText = null,
                    notes = listOfNotNull("Work Expense ($tripName)", notes?.takeIf { it.isNotBlank() }).joinToString(" • "),
                    isDiscretionary = false,
                    isSynced = false,
                    noReceiptNeeded = false,
                    isReimbursable = true
                )
            )
        }
        travelDao.upsertRefundableExpense(
            RefundableExpenseEntity(
                id = UUID.randomUUID().toString(),
                merchant = merchant.trim(),
                amount = maxOf(0.0, amount),
                category = category,
                tripName = tripName.ifBlank { "Work Trip" },
                expenseDateMillis = expenseDateMillis,
                status = RefundableStatus.PENDING,
                linkedTransactionId = txId,
                notes = notes?.takeIf { it.isNotBlank() }
            )
        )
    }

    suspend fun syncTransactionReimbursableFlag(
        transaction: Transaction,
        isReimbursable: Boolean,
        tripName: String = "Work Trip"
    ) {
        val updatedTx = transaction.copy(
            isReimbursable = isReimbursable,
            isDiscretionary = if (isReimbursable) false else transaction.isDiscretionary
        )
        transactionDao.updateTransaction(updatedTx)

        val existing = travelDao.getRefundableByTransactionId(transaction.id)
        if (isReimbursable && existing == null) {
            travelDao.upsertRefundableExpense(
                RefundableExpenseEntity(
                    id = UUID.randomUUID().toString(),
                    merchant = transaction.merchant,
                    amount = transaction.amount,
                    category = transaction.category,
                    tripName = tripName,
                    expenseDateMillis = transaction.timestampMillis,
                    status = RefundableStatus.PENDING,
                    linkedTransactionId = transaction.id,
                    notes = transaction.notes
                )
            )
        } else if (!isReimbursable && existing != null) {
            travelDao.deleteRefundableExpense(existing)
        }
    }

    suspend fun updateRefundableStatus(
        expense: RefundableExpenseEntity,
        newStatus: String,
        reimbursedAmount: Double = expense.amount,
        alsoLogReimbursementCredit: Boolean = false
    ) {
        val now = System.currentTimeMillis()
        travelDao.upsertRefundableExpense(
            expense.copy(
                status = newStatus,
                reimbursedAmount = if (newStatus == RefundableStatus.REIMBURSED) reimbursedAmount else 0.0,
                reimbursedDateMillis = if (newStatus == RefundableStatus.REIMBURSED) now else null
            )
        )
        if (newStatus == RefundableStatus.REIMBURSED && alsoLogReimbursementCredit && reimbursedAmount > 0.0) {
            transactionDao.insertTransaction(
                Transaction(
                    id = UUID.randomUUID().toString(),
                    amount = reimbursedAmount,
                    merchant = "Work Reimbursement: ${expense.merchant}",
                    category = "Reimbursement",
                    type = TransactionType.CREDIT,
                    source = TransactionSource.MANUAL,
                    timestampMillis = now,
                    rawNotificationText = null,
                    notes = "Reimbursed for ${expense.tripName}",
                    isDiscretionary = false,
                    isSynced = false,
                    noReceiptNeeded = true,
                    isReimbursable = false
                )
            )
        }
    }

    suspend fun deleteRefundableExpense(expense: RefundableExpenseEntity) {
        travelDao.deleteRefundableExpense(expense)
    }

    suspend fun saveTravelInfoRecord(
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
        travelDao.upsertTravelInfo(
            TravelInfoRecordEntity(
                id = id ?: UUID.randomUUID().toString(),
                recordType = recordType.name,
                title = title.trim().ifBlank { providerName.trim().ifBlank { recordType.label } },
                providerName = providerName.trim(),
                confirmationCode = confirmationCode.trim(),
                ticketNumber = ticketNumber.trim(),
                travelDateText = travelDateText.trim(),
                secondaryDetails = secondaryDetails.trim(),
                notes = notes?.takeIf { it.isNotBlank() },
                isPinned = isPinned
            )
        )
    }

    suspend fun toggleTravelInfoPinned(record: TravelInfoRecordEntity) {
        travelDao.upsertTravelInfo(record.copy(isPinned = !record.isPinned))
    }

    suspend fun deleteTravelInfo(record: TravelInfoRecordEntity) {
        travelDao.deleteTravelInfo(record)
    }
}
