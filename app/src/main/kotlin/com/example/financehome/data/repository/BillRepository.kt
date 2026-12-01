package com.example.financehome.data.repository

import android.content.Context
import android.content.SharedPreferences
import com.example.financehome.data.local.BillDao
import com.example.financehome.data.local.BillOccurrenceDao
import com.example.financehome.data.local.MerchantBillRuleDao
import com.example.financehome.data.local.TransactionDao
import com.example.financehome.data.model.Bill
import com.example.financehome.data.model.BillOccurrenceEntity
import com.example.financehome.data.model.MerchantBillRuleEntity
import com.example.financehome.domain.CashBufferCalculator
import com.example.financehome.domain.CashBufferSnapshot
import com.example.financehome.domain.LiveCashBufferState
import com.example.financehome.domain.MerchantNormalizer
import com.example.financehome.domain.PayFrequency
import com.example.financehome.domain.PaycheckConfig
import com.example.financehome.widget.WidgetUpdateHelper
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

@Singleton
class BillRepository @Inject constructor(
    private val billDao: BillDao,
    private val billOccurrenceDao: BillOccurrenceDao,
    private val merchantBillRuleDao: MerchantBillRuleDao,
    private val transactionDao: TransactionDao,
    @ApplicationContext private val context: Context
) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("finance_paycheck_prefs", Context.MODE_PRIVATE)

    private val repoExceptionHandler = CoroutineExceptionHandler { _, _ -> }
    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.Default + repoExceptionHandler)

    companion object {
        private const val KEY_FREQUENCY = "pay_frequency"
        private const val KEY_TAKE_HOME = "pay_take_home"
        private const val KEY_NEXT_PAY_DATE = "pay_next_date"
        private const val KEY_CURRENT_CASH_BALANCE = "current_cash_balance"
        private const val KEY_CASH_BALANCE_ANCHOR_TIMESTAMP = "cash_balance_anchor_timestamp"
    }

    private val _paycheckConfig = MutableStateFlow(loadPaycheckConfig())
    val paycheckConfig = _paycheckConfig.asStateFlow()

    private val _cashBufferSnapshot = MutableStateFlow(loadCashBufferSnapshot())

    val cashBufferState: StateFlow<LiveCashBufferState> =
        combine(_cashBufferSnapshot, transactionDao.getAllTransactions()) { snapshot, txs ->
            CashBufferCalculator.calculateLiveBuffer(snapshot, txs)
        }.onEach {
            WidgetUpdateHelper.refreshAllWidgets(context)
        }.catch {
            val snap = _cashBufferSnapshot.value
            emit(LiveCashBufferState(anchorBalance = snap.anchorBalance, anchorTimestampMillis = snap.anchorTimestampMillis, liveBalance = snap.anchorBalance))
        }.stateIn(
            scope = repoScope,
            started = SharingStarted.Eagerly,
            initialValue = LiveCashBufferState(
                anchorBalance = _cashBufferSnapshot.value.anchorBalance,
                anchorTimestampMillis = _cashBufferSnapshot.value.anchorTimestampMillis,
                liveBalance = _cashBufferSnapshot.value.anchorBalance
            )
        )

    val currentCashBalance: StateFlow<Double> =
        cashBufferState
            .map { it.liveBalance }
            .stateIn(
                scope = repoScope,
                started = SharingStarted.Eagerly,
                initialValue = _cashBufferSnapshot.value.anchorBalance
            )

    suspend fun getLiveCashBufferStateSync(): LiveCashBufferState {
        val snapshot = loadCashBufferSnapshot()
        val txs = transactionDao.getAllTransactions().first()
        return CashBufferCalculator.calculateLiveBuffer(snapshot, txs)
    }

    fun getAllBills(): Flow<List<Bill>> = billDao.getAllBills()

    val allOccurrences: Flow<List<BillOccurrenceEntity>> = billOccurrenceDao.getAllOccurrences()

    suspend fun getOccurrencesForBill(billId: String): Flow<List<BillOccurrenceEntity>> =
        billOccurrenceDao.getOccurrencesForBill(billId)

    suspend fun addBill(
        name: String,
        amount: Double,
        dueDayOfMonth: Int,
        category: String,
        isAutoPay: Boolean = false,
        notes: String? = null
    ) {
        val bill = Bill(
            id = UUID.randomUUID().toString(),
            name = name,
            amount = amount,
            dueDayOfMonth = dueDayOfMonth.coerceIn(1, 31),
            category = category,
            isAutoPay = isAutoPay,
            isPaidThisMonth = false,
            notes = notes,
            createdAtMillis = System.currentTimeMillis()
        )
        billDao.insertBill(bill)
    }

    suspend fun updateBill(bill: Bill) = billDao.updateBill(bill)

    suspend fun deleteBill(bill: Bill) = billDao.deleteBill(bill)

    /**
     * Toggles the paid status of a single bill occurrence for [targetDate].
     * Marks ONLY that single occurrence as paid/unpaid, keeping subsequent cycles projected as unpaid.
     */
    suspend fun toggleOccurrencePaid(
        bill: Bill,
        targetDate: LocalDate,
        matchedTxId: String? = null,
        currentDate: LocalDate = LocalDate.now()
    ) {
        val existing = billOccurrenceDao.getOccurrence(bill.id, targetDate.toEpochDay())
        val willBePaid = !(existing?.isPaid ?: false)
        val occurrence = BillOccurrenceEntity(
            billId = bill.id,
            dueDateEpochDay = targetDate.toEpochDay(),
            isPaid = willBePaid,
            paidDateEpochDay = if (willBePaid) currentDate.toEpochDay() else null,
            matchedTransactionId = if (willBePaid) matchedTxId else null,
            amount = bill.amount
        )
        billOccurrenceDao.upsertOccurrence(occurrence)

        val currentMonthDue = try {
            currentDate.withDayOfMonth(minOf(bill.dueDayOfMonth, currentDate.lengthOfMonth()))
        } catch (_: Exception) {
            currentDate
        }

        if (willBePaid) {
            val nextDue = bill.advanceDueDate(targetDate)
            val isPaidThisMonth = (targetDate.year == currentDate.year && targetDate.monthValue == currentDate.monthValue)
                    || !nextDue.isBefore(currentMonthDue)
            billDao.updateSettlement(
                id = bill.id,
                nextDueDateEpochDay = nextDue.toEpochDay(),
                lastSettledDateEpochDay = targetDate.toEpochDay(),
                isPaid = isPaidThisMonth,
                timestamp = System.currentTimeMillis()
            )
        } else {
            val isPaidThisMonth = if (targetDate.year == currentDate.year && targetDate.monthValue == currentDate.monthValue) false else bill.isPaidThisMonth
            billDao.updateSettlement(
                id = bill.id,
                nextDueDateEpochDay = targetDate.toEpochDay(),
                lastSettledDateEpochDay = null,
                isPaid = isPaidThisMonth,
                timestamp = null
            )
        }
        WidgetUpdateHelper.refreshAllWidgets(context)
    }

    suspend fun toggleBillPaid(bill: Bill, targetDate: LocalDate? = null, currentDate: LocalDate = LocalDate.now()) {
        val dueToToggle = targetDate ?: bill.getEffectiveNextDueDate(currentDate)
        toggleOccurrencePaid(bill, dueToToggle, currentDate = currentDate)
    }

    suspend fun saveMerchantRule(normalizedMerchant: String, billId: String, isDebt: Boolean = false) {
        merchantBillRuleDao.upsertRule(
            MerchantBillRuleEntity(
                normalizedMerchant = normalizedMerchant,
                billId = billId,
                isDebt = isDebt
            )
        )
    }

    fun getAllMerchantRules(): Flow<List<MerchantBillRuleEntity>> = merchantBillRuleDao.getAllRules()

    /**
     * Matches an incoming transaction against saved merchant rules and marks the nearest
     * unpaid bill occurrence (within +-10 days) as paid.
     */
    suspend fun matchAndSettleOccurrence(
        merchant: String,
        txAmount: Double,
        txDate: LocalDate,
        txId: String
    ): Pair<Bill, BillOccurrenceEntity>? {
        val normalized = MerchantNormalizer.normalize(merchant)
        val rules = merchantBillRuleDao.getAllRulesList()
        val rule = rules.firstOrNull { it.normalizedMerchant == normalized }
            ?: rules.firstOrNull { normalized.contains(it.normalizedMerchant) || it.normalizedMerchant.contains(normalized) }
            ?: return null

        if (rule.isDebt) return null
        val bill = billDao.getBillById(rule.billId) ?: return null

        // Look for candidate due dates in previous, current, and next month
        val candidateMonths = listOf(
            YearMonth.from(txDate).minusMonths(1),
            YearMonth.from(txDate),
            YearMonth.from(txDate).plusMonths(1)
        )
        val candidateDueDates = candidateMonths.map { ym ->
            ym.atDay(minOf(bill.dueDayOfMonth, ym.lengthOfMonth()))
        }

        val nearestDueDate = candidateDueDates
            .map { date -> Pair(date, abs(ChronoUnit.DAYS.between(txDate, date))) }
            .filter { it.second <= 10L }
            .minByOrNull { it.second }
            ?.first ?: return null

        val existingOcc = billOccurrenceDao.getOccurrence(bill.id, nearestDueDate.toEpochDay())
        if (existingOcc == null || !existingOcc.isPaid) {
            val occurrence = BillOccurrenceEntity(
                billId = bill.id,
                dueDateEpochDay = nearestDueDate.toEpochDay(),
                isPaid = true,
                paidDateEpochDay = txDate.toEpochDay(),
                matchedTransactionId = txId,
                amount = txAmount
            )
            billOccurrenceDao.upsertOccurrence(occurrence)
            if (nearestDueDate.year == txDate.year && nearestDueDate.monthValue == txDate.monthValue) {
                billDao.markPaid(bill.id, true, System.currentTimeMillis())
            }
            return Pair(bill, occurrence)
        }

        return null
    }

    suspend fun markBillPaidForCycle(
        bill: Bill,
        dueToSettle: LocalDate = bill.getEffectiveNextDueDate(),
        currentDate: LocalDate = LocalDate.now(),
        matchedTxId: String? = null
    ) {
        val nextDue = bill.advanceDueDate(dueToSettle)
        val timestamp = System.currentTimeMillis()
        val currentMonthDue = try {
            currentDate.withDayOfMonth(minOf(bill.dueDayOfMonth, currentDate.lengthOfMonth()))
        } catch (_: Exception) {
            currentDate
        }
        val isPaidThisMonth = (dueToSettle.year == currentDate.year && dueToSettle.monthValue == currentDate.monthValue)
                || !nextDue.isBefore(currentMonthDue)
        billDao.updateSettlement(
            id = bill.id,
            nextDueDateEpochDay = nextDue.toEpochDay(),
            lastSettledDateEpochDay = dueToSettle.toEpochDay(),
            isPaid = isPaidThisMonth,
            timestamp = timestamp
        )

        // Keep occurrence table in atomic sync
        val occurrence = BillOccurrenceEntity(
            billId = bill.id,
            dueDateEpochDay = dueToSettle.toEpochDay(),
            isPaid = true,
            paidDateEpochDay = currentDate.toEpochDay(),
            matchedTransactionId = matchedTxId,
            amount = bill.amount
        )
        billOccurrenceDao.upsertOccurrence(occurrence)
    }

    suspend fun unmarkBillPaid(
        bill: Bill,
        dueToUnsettle: LocalDate? = null,
        currentDate: LocalDate = LocalDate.now()
    ) {
        val currentNext = bill.getEffectiveNextDueDate(currentDate)
        val restoredDue = dueToUnsettle
            ?: bill.lastSettledDateEpochDay?.let { LocalDate.ofEpochDay(it) }
            ?: bill.rollbackDueDate(currentNext)
        val isThisCurrentMonth = restoredDue.year == currentDate.year && restoredDue.monthValue == currentDate.monthValue
        val isStillPaidThisMonth = if (isThisCurrentMonth) false else bill.isPaidThisMonth
        billDao.updateSettlement(
            id = bill.id,
            nextDueDateEpochDay = restoredDue.toEpochDay(),
            lastSettledDateEpochDay = null,
            isPaid = isStillPaidThisMonth,
            timestamp = null
        )

        // Keep occurrence table in atomic sync
        val occurrence = BillOccurrenceEntity(
            billId = bill.id,
            dueDateEpochDay = restoredDue.toEpochDay(),
            isPaid = false,
            paidDateEpochDay = null,
            matchedTransactionId = null,
            amount = bill.amount
        )
        billOccurrenceDao.upsertOccurrence(occurrence)
    }

    suspend fun markBillPaid(billId: String, isPaid: Boolean = true, targetDate: LocalDate? = null, currentDate: LocalDate = LocalDate.now()) {
        val bill = billDao.getBillById(billId) ?: return
        if (isPaid) {
            markBillPaidForCycle(bill, targetDate ?: bill.getEffectiveNextDueDate(currentDate), currentDate)
        } else {
            unmarkBillPaid(bill, targetDate, currentDate)
        }
    }

    fun updatePaycheckConfig(config: PaycheckConfig) {
        prefs.edit()
            .putString(KEY_FREQUENCY, config.frequency.name)
            .putFloat(KEY_TAKE_HOME, config.typicalTakeHomePay.toFloat())
            .putLong(KEY_NEXT_PAY_DATE, config.anchorPayDateEpochDay)
            .apply()
        _paycheckConfig.value = config
        WidgetUpdateHelper.refreshAllWidgets(context)
    }

    fun updateCurrentCashBalance(balance: Double, anchorTimestampMillis: Long = System.currentTimeMillis()) {
        prefs.edit()
            .putFloat(KEY_CURRENT_CASH_BALANCE, balance.toFloat())
            .putLong(KEY_CASH_BALANCE_ANCHOR_TIMESTAMP, anchorTimestampMillis)
            .apply()
        _cashBufferSnapshot.value = CashBufferSnapshot(
            anchorBalance = balance,
            anchorTimestampMillis = anchorTimestampMillis
        )
    }

    private fun loadCashBufferSnapshot(): CashBufferSnapshot {
        val anchorBalance = prefs.getFloat(KEY_CURRENT_CASH_BALANCE, 0f).toDouble()
        val anchorTimestamp = if (prefs.contains(KEY_CASH_BALANCE_ANCHOR_TIMESTAMP)) {
            prefs.getLong(KEY_CASH_BALANCE_ANCHOR_TIMESTAMP, 0L)
        } else if (prefs.contains(KEY_CURRENT_CASH_BALANCE)) {
            // Migrate existing reconciled balance so historical transactions prior to this update
            // aren't retroactively deducted, while all future transactions update the buffer.
            val now = System.currentTimeMillis()
            prefs.edit().putLong(KEY_CASH_BALANCE_ANCHOR_TIMESTAMP, now).apply()
            now
        } else {
            0L
        }
        return CashBufferSnapshot(anchorBalance = anchorBalance, anchorTimestampMillis = anchorTimestamp)
    }

    private fun loadPaycheckConfig(): PaycheckConfig {
        val freqStr = prefs.getString(KEY_FREQUENCY, PayFrequency.BI_WEEKLY.name)
        val freq = try {
            PayFrequency.valueOf(freqStr ?: PayFrequency.BI_WEEKLY.name)
        } catch (_: Exception) {
            PayFrequency.BI_WEEKLY
        }
        val takeHome = prefs.getFloat(KEY_TAKE_HOME, 1800f).toDouble()
        val anchorPayEpoch = prefs.getLong(KEY_NEXT_PAY_DATE, LocalDate.now().toEpochDay())

        return PaycheckConfig(
            frequency = freq,
            typicalTakeHomePay = takeHome,
            anchorPayDateEpochDay = anchorPayEpoch
        )
    }
}
