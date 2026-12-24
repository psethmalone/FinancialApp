/**
 * WHAT THIS FILE IS:
 * This is the "Work Travel, Per Diem & Reimbursements Manager" (a Repository). It tracks days
 * traveled on work trips, calculates per diem and weekly travel bonuses, tracks reimbursable
 * work expenses (hotels, flights, meals) linked to bank transactions, and stores travel-info
 * cards (confirmation codes, ticket numbers, yard numbers).
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Reads and writes `TravelWeekEntity`, `RefundableExpenseEntity`, and `TravelInfoRecordEntity`
 *   in Room via `TravelDao`, and keeps reimbursable bank charges synced via `TransactionDao`.
 * - Calls `TravelCalculator` (`summarize`, `calculatePayPeriodCompensation`) and
 *   `PaycheckCalculator` (`defaultTravelWeekStart`, `getActiveWorkPeriod`) to compute extra
 *   travel income for the current pay period.
 * - Loads and saves default travel pay settings in `SharedPreferences` (`"finance_travel_prefs"`):
 *   daily per diem (`45f` = $45/day), weekly travel bonus (`100f` = $100), CAT support weekly
 *   bonus (`250f` = $250), and target days for full bonus (`7`).
 * - `DataBackupManager` exports and restores these travel tables and preferences.
 *
 * SAFE TO EDIT vs. LEAVE ALONE:
 * - SAFE: Default travel rates in `loadPayConfig()` (`45f`, `100f`, `250f`, `7`) and default
 *   labels like `"Work Trip"` / `"Work Travel"`.
 * - LEAVE ALONE: `syncTransactionReimbursableFlag` and `updateRefundableStatus` linking logic
 *   between `Transaction` and `RefundableExpenseEntity`, and `KEY_*` preference keys.
 */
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
import com.example.financehome.domain.PayPeriodTravelCompensation
import com.example.financehome.domain.PaycheckCalculator
import com.example.financehome.domain.PaycheckConfig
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Singleton Repository coordinating travel weeks, per diem/bonus configuration, reimbursable
 * expenses synced with bank transactions, and travel confirmation records.
 */
@Singleton
class TravelRepository @Inject constructor(
    private val travelDao: TravelDao,
    private val transactionDao: TransactionDao,
    @param:ApplicationContext private val context: Context
) {
    // Key-value storage file on the phone for per diem and travel bonus rates.
    private val prefs: SharedPreferences =
        context.getSharedPreferences("finance_travel_prefs", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_PER_DIEM_RATE = "per_diem_daily_rate"
        private const val KEY_WEEKLY_BONUS_RATE = "weekly_bonus_rate"
        private const val KEY_CAT_BONUS_RATE = "cat_support_weekly_bonus"
        private const val KEY_BONUS_MODE = "weekly_bonus_mode"
        private const val KEY_TARGET_DAYS = "target_days_full_bonus"
        private const val KEY_INCLUDE_IN_PAYCHECK = "include_active_travel_in_paycheck"
    }

    // Live StateFlow of travel pay settings, initialized immediately from SharedPreferences.
    private val _travelPayConfig = MutableStateFlow(loadPayConfig())
    val travelPayConfig: StateFlow<TravelPayConfig> = _travelPayConfig.asStateFlow()

    // Live Room database streams for travel weeks, reimbursable expenses, confirmation records, and bank transactions.
    val travelWeeks: Flow<List<TravelWeekEntity>> = travelDao.getAllTravelWeeks()
    val refundableExpenses: Flow<List<RefundableExpenseEntity>> = travelDao.getAllRefundableExpenses()
    val travelInfoRecords: Flow<List<TravelInfoRecordEntity>> = travelDao.getAllTravelInfoRecords()
    val reimbursableTransactions: Flow<List<Transaction>> = transactionDao.getReimbursableTransactions()
    val unlinkedReimbursableTransactions: Flow<List<Transaction>> = transactionDao.getUnlinkedReimbursableTransactions()
    val allTransactions: Flow<List<Transaction>> = transactionDao.getAllTransactions()

    /** Live dashboard summary combining travel weeks and pending/submitted reimbursements via `TravelCalculator`. */
    val summary: Flow<TravelDashboardSummary> =
        combine(travelWeeks, refundableExpenses) { weeks, expenses ->
            TravelCalculator.summarize(weeks, expenses)
        }

    /** Same live summary as [summary], also factoring in [paycheckConfigFlow] pay-period dates. */
    fun observeSummary(paycheckConfigFlow: Flow<PaycheckConfig>): Flow<TravelDashboardSummary> =
        combine(travelWeeks, refundableExpenses, paycheckConfigFlow) { weeks, expenses, payConfig ->
            TravelCalculator.summarize(weeks, expenses, payConfig)
        }

    /** Live calculation of extra pay-period income from active travel weeks via `TravelCalculator`. */
    val activeIncludedTravelCompensation: Flow<PayPeriodTravelCompensation> =
        combine(travelWeeks, travelPayConfig) { weeks, cfg ->
            TravelCalculator.calculatePayPeriodCompensation(weeks, cfg)
        }

    /** Live travel compensation filtered to a specific pay cycle ([cycleStartDate]..[cycleEndDate]). */
    fun observePayPeriodCompensation(
        cycleStartDate: LocalDate?,
        cycleEndDate: LocalDate?
    ): Flow<PayPeriodTravelCompensation> =
        combine(travelWeeks, travelPayConfig) { weeks, cfg ->
            TravelCalculator.calculatePayPeriodCompensation(
                weeks = weeks,
                config = cfg,
                cycleStartDate = cycleStartDate,
                cycleEndDate = cycleEndDate
            )
        }

    /** One-shot (`suspend`) travel compensation calculation used when building paycheck projections. */
    suspend fun getActivePayPeriodCompensationSync(
        cycleStartDate: LocalDate? = null,
        cycleEndDate: LocalDate? = null
    ): PayPeriodTravelCompensation {
        val weeks = travelWeeks.first()
        val cfg = travelPayConfig.value
        return TravelCalculator.calculatePayPeriodCompensation(
            weeks = weeks,
            config = cfg,
            cycleStartDate = cycleStartDate,
            cycleEndDate = cycleEndDate
        )
    }

    /** Live stream of just the extra dollar income (`totalExtraIncome`) from included travel weeks. */
    val activeIncludedTravelExtraIncome: Flow<Double> =
        activeIncludedTravelCompensation.map { it.totalExtraIncome }

    /**
     * Loads travel pay defaults from `SharedPreferences`: `$45/day` per diem, `$100` weekly bonus,
     * `$250` CAT support weekly bonus, `WEEKLY_PRORATED` bonus mode, `7` target days, and
     * `true` for including travel income in the paycheck planner.
     */
    private fun loadPayConfig(): TravelPayConfig {
        val perDiem = prefs.getFloat(KEY_PER_DIEM_RATE, 45f).toDouble()
        val businessBonus = prefs.getFloat(KEY_WEEKLY_BONUS_RATE, 100f).toDouble()
        val catBonus = prefs.getFloat(KEY_CAT_BONUS_RATE, 250f).toDouble()
        val mode = TravelBonusMode.fromString(prefs.getString(KEY_BONUS_MODE, TravelBonusMode.WEEKLY_PRORATED.name))
        val targetDays = prefs.getInt(KEY_TARGET_DAYS, 7).coerceIn(1, 7)
        val includeInPay = prefs.getBoolean(KEY_INCLUDE_IN_PAYCHECK, true)
        return TravelPayConfig(
            dailyPerDiemRate = perDiem,
            weeklyBonusRate = businessBonus,
            bonusMode = mode,
            targetDaysForFullBonus = targetDays,
            includeActiveTravelIncomeInPaycheck = includeInPay,
            catSupportWeeklyBonus = catBonus
        )
    }

    /** Saves updated per diem and bonus rules to `SharedPreferences` and updates `travelPayConfig`. */
    fun updateTravelPayConfig(config: TravelPayConfig) {
        prefs.edit()
            .putFloat(KEY_PER_DIEM_RATE, maxOf(0.0, config.dailyPerDiemRate).toFloat())
            .putFloat(KEY_WEEKLY_BONUS_RATE, maxOf(0.0, config.weeklyBonusRate).toFloat())
            .putFloat(KEY_CAT_BONUS_RATE, maxOf(0.0, config.catSupportWeeklyBonus).toFloat())
            .putString(KEY_BONUS_MODE, config.bonusMode.name)
            .putInt(KEY_TARGET_DAYS, config.targetDaysForFullBonus.coerceIn(1, 7))
            .putBoolean(KEY_INCLUDE_IN_PAYCHECK, config.includeActiveTravelIncomeInPaycheck)
            .apply()
        _travelPayConfig.value = config
    }

    /** Clears saved travel rate preferences and resets `travelPayConfig` back to defaults. */
    fun resetPrefsToDefaults() {
        prefs.edit().clear().apply()
        _travelPayConfig.value = TravelPayConfig()
    }

    /**
     * Creates or updates a [TravelWeekEntity] row in Room. Uses `PaycheckCalculator` to align
     * the week start date and parent pay period when [paycheckConfig] is provided.
     */
    suspend fun saveTravelWeek(
        id: String? = null,
        weekStartDate: LocalDate? = null,
        daysOut: Int,
        perDiemDailyRate: Double = _travelPayConfig.value.dailyPerDiemRate,
        weeklyBonusRate: Double = _travelPayConfig.value.weeklyBonusRate,
        bonusMode: TravelBonusMode = _travelPayConfig.value.bonusMode,
        targetDaysForFullBonus: Int = _travelPayConfig.value.targetDaysForFullBonus,
        bonusOverrideAmount: Double? = null,
        isIncludedInPaycheck: Boolean = true,
        isPaidOut: Boolean = false,
        notes: String? = null,
        paycheckConfig: PaycheckConfig? = null,
        isCatSupport: Boolean = false,
        autoIncrementDays: Boolean = false,
        tripStartDate: LocalDate? = null
    ) {
        val today = LocalDate.now()
        val resolvedStartDate = weekStartDate ?: paycheckConfig?.let {
            PaycheckCalculator.defaultTravelWeekStart(it, today)
        } ?: today.with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY))
        val resolvedPeriodStartEpoch = paycheckConfig?.let {
            PaycheckCalculator.getActiveWorkPeriod(it, resolvedStartDate).startDate.toEpochDay()
        }
        val effectiveTripStart = if (autoIncrementDays) {
            tripStartDate ?: if (!today.isBefore(resolvedStartDate) && !today.isAfter(resolvedStartDate.plusDays(6))) {
                today
            } else {
                resolvedStartDate
            }
        } else {
            tripStartDate
        }
        val dtf = DateTimeFormatter.ofPattern("MMM d", Locale.US)
        val endOfWeek = resolvedStartDate.plusDays(6)
        val label = "${resolvedStartDate.format(dtf)} – ${endOfWeek.format(dtf)}"

        val draftEntity = TravelWeekEntity(
            id = id ?: UUID.randomUUID().toString(),
            weekStartEpochDay = resolvedStartDate.toEpochDay(),
            weekLabel = label,
            daysOut = daysOut.coerceIn(0, 7),
            perDiemDailyRate = maxOf(0.0, perDiemDailyRate),
            weeklyBonusRate = maxOf(0.0, weeklyBonusRate),
            bonusMode = bonusMode.name,
            targetDaysForFullBonus = targetDaysForFullBonus.coerceIn(1, 7),
            bonusOverrideAmount = bonusOverrideAmount?.let { maxOf(0.0, it) },
            isIncludedInPaycheck = isIncludedInPaycheck,
            isPaidOut = isPaidOut,
            notes = notes?.takeIf { it.isNotBlank() },
            payPeriodStartEpochDay = resolvedPeriodStartEpoch,
            isCatSupport = isCatSupport,
            autoIncrementDays = autoIncrementDays && !isPaidOut,
            tripStartEpochDay = effectiveTripStart?.toEpochDay()
        )
        val initialDays = if (draftEntity.autoIncrementDays) {
            TravelCalculator.resolveEffectiveDaysOut(draftEntity, today)
        } else {
            draftEntity.daysOut
        }
        travelDao.upsertTravelWeek(draftEntity.copy(daysOut = initialDays))
    }

    /** Manually sets `daysOut` (clamped `0..7`) and pauses auto-increment so manual counts stick. */
    suspend fun updateWeekDaysOut(week: TravelWeekEntity, newDaysOut: Int) {
        travelDao.upsertTravelWeek(
            week.copy(
                daysOut = newDaysOut.coerceIn(0, 7),
                autoIncrementDays = false
            )
        )
    }

    /** Enables or pauses daily `+1` auto-incrementing on [week], preserving today's day count smoothly. */
    suspend fun toggleWeekAutoIncrement(
        week: TravelWeekEntity,
        currentDate: LocalDate = LocalDate.now()
    ) {
        if (week.isPaidOut) return
        val currentEffective = TravelCalculator.resolveEffectiveDaysOut(week, currentDate)
        if (week.autoIncrementDays) {
            travelDao.upsertTravelWeek(
                week.copy(
                    daysOut = currentEffective,
                    autoIncrementDays = false
                )
            )
        } else {
            // Back-calculate Day 1 so enabling auto keeps today's count (minimum 1) and adds +1 tomorrow.
            val dayCount = maxOf(1, currentEffective)
            val newTripStart = currentDate.minusDays((dayCount - 1).toLong())
            travelDao.upsertTravelWeek(
                week.copy(
                    daysOut = dayCount.coerceIn(1, 7),
                    autoIncrementDays = true,
                    tripStartEpochDay = newTripStart.toEpochDay()
                )
            )
        }
    }

    /** Switches a week between standard travel bonus and CAT-support bonus rate. */
    suspend fun toggleWeekCatSupport(week: TravelWeekEntity) {
        val nextCat = !week.isCatSupport
        val cfg = _travelPayConfig.value
        travelDao.upsertTravelWeek(
            week.copy(
                isCatSupport = nextCat,
                weeklyBonusRate = cfg.bonusRateFor(nextCat),
                bonusOverrideAmount = null
            )
        )
    }

    /** Marks a travel week paid out (freezing its auto-incremented days out) or reopens it. */
    suspend fun toggleWeekPaidOut(week: TravelWeekEntity) {
        val nextPaid = !week.isPaidOut
        val frozenDays = if (nextPaid) TravelCalculator.resolveEffectiveDaysOut(week) else week.daysOut
        travelDao.upsertTravelWeek(
            week.copy(
                isPaidOut = nextPaid,
                daysOut = frozenDays,
                autoIncrementDays = if (nextPaid) false else week.autoIncrementDays
            )
        )
    }

    /** Toggles whether [week] counts toward the active paycheck planner's projected income. */
    suspend fun toggleWeekIncludedInPaycheck(week: TravelWeekEntity) {
        travelDao.upsertTravelWeek(week.copy(isIncludedInPaycheck = !week.isIncludedInPaycheck))
    }

    /** Permanently deletes a [TravelWeekEntity] row from Room. */
    suspend fun deleteTravelWeek(week: TravelWeekEntity) {
        travelDao.deleteTravelWeek(week)
    }

    /**
     * Records a new reimbursable work expense (hotel, flight, meal) and optionally creates a
     * matching non-discretionary `Transaction` in `transactionDao` linked to it.
     */
    suspend fun addRefundableExpense(
        merchant: String,
        amount: Double,
        category: String = "Work Travel",
        tripName: String = "Work Trip",
        expenseDateMillis: Long = System.currentTimeMillis(),
        notes: String? = null,
        alsoLogBankTransaction: Boolean = true,
        receiptImageUri: String? = null,
        yardNumber: String? = null,
        confirmationCode: String? = null,
        ticketNumber: String? = null
    ): RefundableExpenseEntity {
        val cleanYard = yardNumber?.trim()?.ifEmpty { null }
        val cleanConf = confirmationCode?.trim()?.ifEmpty { null }
        val cleanTicket = ticketNumber?.trim()?.ifEmpty { null }
        val expenseId = UUID.randomUUID().toString()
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
                    notes = listOfNotNull(
                        "Work Expense ($tripName)",
                        cleanYard?.let { "Yard #$it" },
                        cleanConf?.let { "Conf $it" },
                        cleanTicket?.let { "Ticket $it" },
                        notes?.takeIf { it.isNotBlank() }
                    ).joinToString(" • "),
                    isDiscretionary = false,
                    isSynced = false,
                    receiptImageUri = receiptImageUri,
                    noReceiptNeeded = false,
                    isReimbursable = true,
                    reimbursementStatus = RefundableStatus.PENDING,
                    linkedTravelExpenseId = expenseId,
                    yardNumber = cleanYard
                )
            )
        }
        val entity = RefundableExpenseEntity(
            id = expenseId,
            merchant = merchant.trim(),
            amount = maxOf(0.0, amount),
            category = category,
            tripName = tripName.ifBlank { "Work Trip" },
            expenseDateMillis = expenseDateMillis,
            status = RefundableStatus.PENDING,
            linkedTransactionId = txId,
            notes = notes?.takeIf { it.isNotBlank() },
            receiptImageUri = receiptImageUri,
            yardNumber = cleanYard,
            confirmationCode = cleanConf,
            ticketNumber = cleanTicket
        )
        travelDao.upsertRefundableExpense(entity)
        return entity
    }

    /** Looks up one reimbursable expense by its [id]. */
    suspend fun getRefundableById(id: String): RefundableExpenseEntity? = travelDao.getRefundableById(id)

    /**
     * Keeps a bank [transaction] and its paired `RefundableExpenseEntity` in sync when the user
     * toggles "Reimbursable" ON or OFF (creates/updates the expense when ON, deletes it when OFF).
     */
    suspend fun syncTransactionReimbursableFlag(
        transaction: Transaction,
        isReimbursable: Boolean,
        tripName: String = "Work Trip",
        targetStatus: String = if (isReimbursable) {
            transaction.reimbursementStatus.takeIf { it != RefundableStatus.NONE } ?: RefundableStatus.PENDING
        } else {
            RefundableStatus.NONE
        },
        yardNumber: String? = null
    ) {
        val existing = transaction.linkedTravelExpenseId?.let { travelDao.getRefundableById(it) }
            ?: travelDao.getRefundableByTransactionId(transaction.id)

        if (isReimbursable) {
            val expenseId = existing?.id ?: UUID.randomUUID().toString()
            val resolvedStatus = existing?.status ?: targetStatus.takeIf { it != RefundableStatus.NONE } ?: RefundableStatus.PENDING
            val mergedReceiptUri = existing?.receiptImageUri ?: transaction.receiptImageUri
            val mergedYard = yardNumber?.trim()?.ifEmpty { null }
                ?: existing?.yardNumber
                ?: transaction.yardNumber
            val updatedTx = transaction.copy(
                isReimbursable = true,
                reimbursementStatus = resolvedStatus,
                linkedTravelExpenseId = expenseId,
                isDiscretionary = false,
                receiptImageUri = mergedReceiptUri,
                yardNumber = mergedYard
            )
            transactionDao.updateTransaction(updatedTx)

            travelDao.upsertRefundableExpense(
                existing?.copy(
                    status = resolvedStatus,
                    linkedTransactionId = transaction.id,
                    receiptImageUri = mergedReceiptUri,
                    yardNumber = mergedYard
                ) ?: RefundableExpenseEntity(
                    id = expenseId,
                    merchant = transaction.merchant,
                    amount = transaction.amount,
                    category = transaction.category,
                    tripName = tripName,
                    expenseDateMillis = transaction.timestampMillis,
                    status = resolvedStatus,
                    linkedTransactionId = transaction.id,
                    notes = transaction.notes,
                    receiptImageUri = mergedReceiptUri,
                    yardNumber = mergedYard
                )
            )
        } else {
            transactionDao.updateTransaction(
                transaction.copy(
                    isReimbursable = false,
                    reimbursementStatus = RefundableStatus.NONE,
                    linkedTravelExpenseId = null
                )
            )
            if (existing != null) {
                travelDao.deleteRefundableExpense(existing)
            }
        }
    }

    /**
     * Updates the Deployment / Trip Name and Yard Number on a reimbursable bank [transaction] and its
     * paired `RefundableExpenseEntity`, ensuring both stay linked and synced with the Travel Vault.
     * Re-fetches the latest row from Room first so debounced saves never overwrite a freshly
     * attached receipt URI or category chip change.
     */
    suspend fun updateTransactionTravelMetadata(
        transaction: Transaction,
        tripName: String,
        yardNumber: String?
    ) {
        val latestTx = transactionDao.getTransactionById(transaction.id) ?: transaction
        val existing = latestTx.linkedTravelExpenseId?.let { travelDao.getRefundableById(it) }
            ?: travelDao.getRefundableByTransactionId(latestTx.id)
        val expenseId = existing?.id ?: UUID.randomUUID().toString()
        val resolvedStatus = existing?.status
            ?: latestTx.reimbursementStatus.takeIf { it != RefundableStatus.NONE }
            ?: RefundableStatus.PENDING
        val cleanTrip = tripName.trim().ifBlank {
            existing?.tripName?.takeIf { it.isNotBlank() } ?: "Work Trip"
        }
        val cleanYard = yardNumber?.trim()?.ifEmpty { null }
        val mergedReceiptUri = latestTx.receiptImageUri ?: existing?.receiptImageUri

        transactionDao.updateTransaction(
            latestTx.copy(
                isReimbursable = true,
                reimbursementStatus = resolvedStatus,
                linkedTravelExpenseId = expenseId,
                isDiscretionary = false,
                receiptImageUri = mergedReceiptUri,
                yardNumber = cleanYard
            )
        )

        travelDao.upsertRefundableExpense(
            existing?.copy(
                merchant = latestTx.merchant,
                amount = latestTx.amount,
                category = latestTx.category,
                tripName = cleanTrip,
                yardNumber = cleanYard,
                status = resolvedStatus,
                linkedTransactionId = latestTx.id,
                notes = latestTx.notes,
                receiptImageUri = mergedReceiptUri
            ) ?: RefundableExpenseEntity(
                id = expenseId,
                merchant = latestTx.merchant,
                amount = latestTx.amount,
                category = latestTx.category,
                tripName = cleanTrip,
                expenseDateMillis = latestTx.timestampMillis,
                status = resolvedStatus,
                linkedTransactionId = latestTx.id,
                notes = latestTx.notes,
                receiptImageUri = mergedReceiptUri,
                yardNumber = cleanYard
            )
        )
    }

    /**
     * Updates a transaction's reimbursement status (`NONE`, `PENDING`, `SUBMITTED`, or
     * `REIMBURSED`), creating a `RefundableExpenseEntity` if needed and optionally logging a
     * reimbursement `CREDIT` transaction when paid back.
     */
    suspend fun setTransactionReimbursementStatus(
        transaction: Transaction,
        newStatus: String,
        tripName: String = "Work Trip",
        alsoLogReimbursementCredit: Boolean = false,
        yardNumber: String? = transaction.yardNumber
    ) {
        if (newStatus == RefundableStatus.NONE) {
            syncTransactionReimbursableFlag(transaction, isReimbursable = false)
            return
        }
        val cleanTrip = tripName.trim().ifBlank { "Work Trip" }
        val cleanYard = yardNumber?.trim()?.ifBlank { null } ?: transaction.yardNumber
        val existing = transaction.linkedTravelExpenseId?.let { travelDao.getRefundableById(it) }
            ?: travelDao.getRefundableByTransactionId(transaction.id)
        if (existing == null) {
            val createdId = UUID.randomUUID().toString()
            val now = System.currentTimeMillis()
            val newExpense = RefundableExpenseEntity(
                id = createdId,
                merchant = transaction.merchant,
                amount = transaction.amount,
                category = transaction.category,
                tripName = cleanTrip,
                expenseDateMillis = transaction.timestampMillis,
                status = newStatus,
                reimbursedAmount = if (newStatus == RefundableStatus.REIMBURSED) transaction.amount else 0.0,
                reimbursedDateMillis = if (newStatus == RefundableStatus.REIMBURSED) now else null,
                linkedTransactionId = transaction.id,
                notes = transaction.notes,
                receiptImageUri = transaction.receiptImageUri,
                yardNumber = cleanYard
            )
            travelDao.upsertRefundableExpense(newExpense)
            transactionDao.updateTransaction(
                transaction.copy(
                    isReimbursable = true,
                    reimbursementStatus = newStatus,
                    linkedTravelExpenseId = createdId,
                    isDiscretionary = false,
                    yardNumber = cleanYard
                )
            )
            if (newStatus == RefundableStatus.REIMBURSED && alsoLogReimbursementCredit && transaction.amount > 0.0) {
                insertReimbursementCredit(newExpense, transaction.amount, now)
            }
        } else {
            updateRefundableStatus(
                expense = existing,
                newStatus = newStatus,
                reimbursedAmount = existing.amount,
                alsoLogReimbursementCredit = alsoLogReimbursementCredit
            )
        }
    }

    /** Links an existing bank [transaction] to an already-entered [expenseId], merging receipt/yard metadata. */
    suspend fun linkTransactionToExpense(expenseId: String, transaction: Transaction) {
        val expense = travelDao.getRefundableById(expenseId) ?: return
        val mergedReceipt = transaction.receiptImageUri ?: expense.receiptImageUri
        val syncedStatus = expense.status
        val mergedYard = expense.yardNumber ?: transaction.yardNumber
        travelDao.upsertRefundableExpense(
            expense.copy(
                linkedTransactionId = transaction.id,
                receiptImageUri = mergedReceipt,
                yardNumber = mergedYard
            )
        )
        transactionDao.updateTransaction(
            transaction.copy(
                isReimbursable = true,
                reimbursementStatus = syncedStatus,
                linkedTravelExpenseId = expense.id,
                isDiscretionary = false,
                receiptImageUri = mergedReceipt,
                yardNumber = mergedYard
            )
        )
    }

    /** Creates a new bank `DEBIT` transaction in `transactionDao` backed by an existing [expense]. */
    suspend fun createLinkedBankTransactionForExpense(expense: RefundableExpenseEntity): Transaction {
        val txId = UUID.randomUUID().toString()
        val tx = Transaction(
            id = txId,
            amount = expense.amount,
            merchant = expense.merchant,
            category = expense.category,
            type = TransactionType.DEBIT,
            source = TransactionSource.MANUAL,
            timestampMillis = expense.expenseDateMillis,
            rawNotificationText = null,
            notes = listOfNotNull(
                "Work Expense (${expense.tripName})",
                expense.yardNumber?.let { "Yard #$it" },
                expense.notes?.takeIf { it.isNotBlank() }
            ).joinToString(" • "),
            isDiscretionary = false,
            isSynced = false,
            receiptImageUri = expense.receiptImageUri,
            noReceiptNeeded = false,
            isReimbursable = true,
            reimbursementStatus = expense.status,
            linkedTravelExpenseId = expense.id,
            yardNumber = expense.yardNumber
        )
        transactionDao.insertTransaction(tx)
        travelDao.upsertRefundableExpense(expense.copy(linkedTransactionId = txId))
        return tx
    }

    /** Saves edits to a [RefundableExpenseEntity] and mirrors merchant/amount/date changes to its linked bank transaction. */
    suspend fun updateRefundableExpenseDetails(
        expense: RefundableExpenseEntity,
        tripName: String,
        yardNumber: String?,
        notes: String?,
        confirmationCode: String? = expense.confirmationCode,
        ticketNumber: String? = expense.ticketNumber,
        merchant: String = expense.merchant,
        amount: Double = expense.amount,
        category: String = expense.category,
        expenseDateMillis: Long = expense.expenseDateMillis
    ) {
        val cleanMerchant = merchant.trim().ifBlank { expense.merchant }
        val cleanAmount = maxOf(0.0, amount)
        val cleanCategory = category.trim().ifBlank { expense.category }
        val cleanTrip = tripName.trim().ifBlank { "Work Trip" }
        val cleanYard = yardNumber?.trim()?.ifEmpty { null }
        val cleanNotes = notes?.trim()?.ifEmpty { null }
        val cleanConf = confirmationCode?.trim()?.ifEmpty { null }
        val cleanTicket = ticketNumber?.trim()?.ifEmpty { null }
        travelDao.upsertRefundableExpense(
            expense.copy(
                merchant = cleanMerchant,
                amount = cleanAmount,
                category = cleanCategory,
                expenseDateMillis = expenseDateMillis,
                tripName = cleanTrip,
                yardNumber = cleanYard,
                notes = cleanNotes,
                confirmationCode = cleanConf,
                ticketNumber = cleanTicket,
                reimbursedAmount = if (expense.status == RefundableStatus.REIMBURSED) cleanAmount else expense.reimbursedAmount
            )
        )
        expense.linkedTransactionId?.let { linkedTxId ->
            transactionDao.getTransactionById(linkedTxId)?.let { tx ->
                transactionDao.updateTransaction(
                    tx.copy(
                        merchant = cleanMerchant,
                        amount = cleanAmount,
                        category = cleanCategory,
                        timestampMillis = expenseDateMillis,
                        yardNumber = cleanYard,
                        notes = if (cleanNotes != expense.notes) cleanNotes else tx.notes
                    )
                )
            }
        }
    }

    /** Saves edits to a bank transaction and mirrors those edits onto any linked travel expense. */
    suspend fun updateTransactionWithTravelSync(updatedTransaction: Transaction) {
        transactionDao.updateTransaction(updatedTransaction)
        val existingExpense = updatedTransaction.linkedTravelExpenseId?.let { travelDao.getRefundableById(it) }
            ?: travelDao.getRefundableByTransactionId(updatedTransaction.id)
        if (existingExpense != null) {
            travelDao.upsertRefundableExpense(
                existingExpense.copy(
                    merchant = updatedTransaction.merchant,
                    amount = updatedTransaction.amount,
                    category = updatedTransaction.category,
                    expenseDateMillis = updatedTransaction.timestampMillis,
                    yardNumber = updatedTransaction.yardNumber,
                    notes = updatedTransaction.notes,
                    reimbursedAmount = if (existingExpense.status == RefundableStatus.REIMBURSED) {
                        updatedTransaction.amount
                    } else {
                        existingExpense.reimbursedAmount
                    }
                )
            )
        }
    }

    /** Attaches or clears a receipt photo URI on an expense and its linked bank transaction. */
    suspend fun updateExpenseReceiptUri(
        expenseId: String,
        uriString: String?,
        hasItemizedReceipt: Boolean? = null
    ) {
        travelDao.updateReceiptImageUri(expenseId, uriString)
        val expense = travelDao.getRefundableById(expenseId) ?: return
        val linkedTxId = expense.linkedTransactionId ?: return
        val tx = transactionDao.getTransactionById(linkedTxId) ?: return
        transactionDao.updateTransaction(
            tx.copy(
                receiptImageUri = uriString,
                hasItemizedReceipt = hasItemizedReceipt ?: tx.hasItemizedReceipt
            )
        )
    }

    /** Moves [expense] to [newStatus] (`PENDING`/`SUBMITTED`/`REIMBURSED`), updates its linked transaction, and optionally inserts a `CREDIT`. */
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
        expense.linkedTransactionId?.let { linkedTxId ->
            val linkedTx = transactionDao.getTransactionById(linkedTxId)
            if (linkedTx != null) {
                transactionDao.updateReimbursementTracking(
                    id = linkedTx.id,
                    isReimbursable = true,
                    reimbursementStatus = newStatus,
                    linkedTravelExpenseId = expense.id,
                    isDiscretionary = false
                )
            }
        }
        if (newStatus == RefundableStatus.REIMBURSED && alsoLogReimbursementCredit && reimbursedAmount > 0.0) {
            insertReimbursementCredit(expense, reimbursedAmount, now)
        }
    }

    /** Bulk-advances all matching expenses on [tripName] (or all trips if `null`) to [newStatus]. */
    suspend fun batchUpdateTripReimbursementStatus(
        tripName: String?,
        newStatus: String,
        alsoLogReimbursementCredit: Boolean = false
    ): Int {
        val all = travelDao.getAllRefundableExpensesList()
        val normalizedTrip = tripName?.trim()
        val targets = all.filter { expense ->
            val matchesTrip = normalizedTrip == null ||
                expense.tripName.trim().equals(normalizedTrip, ignoreCase = true)
            val matchesTransition = when (newStatus) {
                RefundableStatus.SUBMITTED -> expense.status == RefundableStatus.PENDING
                RefundableStatus.REIMBURSED -> RefundableStatus.isOutstanding(expense.status)
                else -> expense.status != newStatus
            }
            matchesTrip && matchesTransition
        }
        targets.forEach { expense ->
            updateRefundableStatus(
                expense = expense,
                newStatus = newStatus,
                reimbursedAmount = expense.amount,
                alsoLogReimbursementCredit = alsoLogReimbursementCredit
            )
        }
        return targets.size
    }

    /** Inserts a positive `CREDIT` transaction representing an employer reimbursement payout (deduplicated per expense). */
    private suspend fun insertReimbursementCredit(
        expense: RefundableExpenseEntity,
        reimbursedAmount: Double,
        nowMillis: Long
    ) {
        val alreadyCredited = transactionDao.getAllTransactions().first().any { tx ->
            tx.type == TransactionType.CREDIT &&
                tx.linkedTravelExpenseId == expense.id
        }
        if (alreadyCredited) return

        transactionDao.insertTransaction(
            Transaction(
                id = UUID.randomUUID().toString(),
                amount = reimbursedAmount,
                merchant = "Work Reimbursement: ${expense.merchant}",
                category = "Reimbursement",
                type = TransactionType.CREDIT,
                source = TransactionSource.MANUAL,
                timestampMillis = nowMillis,
                rawNotificationText = null,
                notes = "Reimbursed for ${expense.tripName}",
                isDiscretionary = false,
                isSynced = false,
                noReceiptNeeded = true,
                isReimbursable = false,
                reimbursementStatus = RefundableStatus.REIMBURSED,
                linkedTravelExpenseId = expense.id,
                yardNumber = expense.yardNumber
            )
        )
    }

    /** Deletes [expense] from Room and clears any reimbursement link pointing to it on its bank transaction. */
    suspend fun deleteRefundableExpense(expense: RefundableExpenseEntity) {
        expense.linkedTransactionId?.let { txId ->
            val tx = transactionDao.getTransactionById(txId)
            if (tx != null && tx.linkedTravelExpenseId == expense.id) {
                transactionDao.updateReimbursementTracking(
                    id = tx.id,
                    isReimbursable = false,
                    reimbursementStatus = RefundableStatus.NONE,
                    linkedTravelExpenseId = null,
                    isDiscretionary = tx.isDiscretionary
                )
            }
        }
        travelDao.deleteRefundableExpense(expense)
    }

    /** Saves or updates a travel info card (flight confirmation, hotel booking, yard number, etc.). */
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
        isPinned: Boolean = false,
        tripName: String? = null,
        yardNumber: String? = null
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
                isPinned = isPinned,
                tripName = tripName?.trim()?.ifEmpty { null },
                yardNumber = yardNumber?.trim()?.ifEmpty { null }
            )
        )
    }

    /** Pins or unpins a travel info card at the top of the Travel Info list. */
    suspend fun toggleTravelInfoPinned(record: TravelInfoRecordEntity) {
        travelDao.upsertTravelInfo(record.copy(isPinned = !record.isPinned))
    }

    /** Permanently deletes a travel info card [record]. */
    suspend fun deleteTravelInfo(record: TravelInfoRecordEntity) {
        travelDao.deleteTravelInfo(record)
    }
}
