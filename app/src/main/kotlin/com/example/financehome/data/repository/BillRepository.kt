package com.example.financehome.data.repository

import android.content.Context
import android.content.SharedPreferences
import com.example.financehome.data.local.BillDao
import com.example.financehome.data.local.BillOccurrenceDao
import com.example.financehome.data.local.MerchantBillRuleDao
import com.example.financehome.data.local.TransactionDao
import com.example.financehome.data.model.Bill
import com.example.financehome.data.model.BillOccurrenceEntity
import com.example.financehome.data.model.BillRecurrence
import com.example.financehome.data.model.MerchantBillRuleEntity
import com.example.financehome.domain.CashBufferCalculator
import com.example.financehome.domain.CashBufferSnapshot
import com.example.financehome.domain.LiveCashBufferState
import com.example.financehome.domain.MerchantNormalizer
import com.example.financehome.domain.PayFrequency
import com.example.financehome.domain.PaycheckConfig
import com.example.financehome.domain.PayoffStrategy
import com.example.financehome.widget.WidgetUpdateHelper
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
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
        private const val KEY_WORK_PERIOD_ANCHOR = "pay_work_period_anchor_epoch"
        private const val KEY_CURRENT_CASH_BALANCE = "current_cash_balance"
        private const val KEY_CASH_BALANCE_ANCHOR_TIMESTAMP = "cash_balance_anchor_timestamp"
        private const val KEY_PAYOFF_STRATEGY = "debt_payoff_strategy"
        private const val KEY_EXTRA_PAYOFF_BUDGET = "debt_extra_payoff_budget"
        private const val KEY_EMERGENCY_FUND_GOAL = "emergency_fund_goal"
    }

    private val _paycheckConfig = MutableStateFlow(loadPaycheckConfig())
    val paycheckConfig = _paycheckConfig.asStateFlow()

    private val _preferredPayoffStrategy = MutableStateFlow(loadPayoffStrategy())
    val preferredPayoffStrategy = _preferredPayoffStrategy.asStateFlow()

    private val _extraPayoffBudget = MutableStateFlow(loadExtraPayoffBudget())
    val extraPayoffBudget = _extraPayoffBudget.asStateFlow()

    private val _emergencyFundGoal = MutableStateFlow(loadEmergencyFundGoal())
    val emergencyFundGoal = _emergencyFundGoal.asStateFlow()

    private val _cashBufferSnapshot = MutableStateFlow(loadCashBufferSnapshot())

    val cashBufferState: StateFlow<LiveCashBufferState> =
        combine(_cashBufferSnapshot, transactionDao.getAllTransactions()) { snapshot, txs ->
            CashBufferCalculator.calculateLiveBuffer(snapshot, txs)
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

    init {
        @OptIn(FlowPreview::class)
        repoScope.launch {
            cashBufferState
                .drop(1)
                .distinctUntilChanged()
                .debounce(400L)
                .collect {
                    WidgetUpdateHelper.refreshAllWidgets(context)
                }
        }
    }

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
        notes: String? = null,
        recurrence: BillRecurrence = BillRecurrence.MONTHLY,
        nextDueDateEpochDay: Long = 0L
    ) {
        val resolvedDueDay = if (nextDueDateEpochDay > 0L) {
            LocalDate.ofEpochDay(nextDueDateEpochDay).dayOfMonth
        } else {
            dueDayOfMonth.coerceIn(1, 31)
        }
        val bill = Bill(
            id = UUID.randomUUID().toString(),
            name = name,
            amount = amount,
            dueDayOfMonth = resolvedDueDay,
            category = category,
            isAutoPay = isAutoPay,
            isPaidThisMonth = false,
            notes = notes?.takeIf { it.isNotBlank() },
            createdAtMillis = System.currentTimeMillis(),
            recurrence = recurrence,
            nextDueDateEpochDay = nextDueDateEpochDay
        )
        billDao.insertBill(bill)
    }

    suspend fun updateBill(bill: Bill) = billDao.updateBill(bill)

    suspend fun deleteBill(bill: Bill) = billDao.deleteBill(bill)

    suspend fun getAllBillsSync(): List<Bill> = billDao.getAllBills().first()

    /**
     * Unmarks any bill occurrences settled by [tx] (by exact matchedTransactionId or nearest
     * paid occurrence on linkedBillId) so deleting/unlinking a transaction restores due status.
     */
    suspend fun unmarkOccurrencesForTransaction(
        tx: com.example.financehome.data.model.Transaction,
        currentDate: LocalDate = LocalDate.now()
    ) {
        val matched = billOccurrenceDao.getOccurrencesByTransactionId(tx.id)
        if (matched.isNotEmpty()) {
            matched.forEach { occ ->
                val bill = billDao.getBillById(occ.billId) ?: return@forEach
                unmarkBillPaid(bill, LocalDate.ofEpochDay(occ.dueDateEpochDay), currentDate = currentDate)
            }
            return
        }
        val linkedBillId = tx.linkedBillId ?: return
        val bill = billDao.getBillById(linkedBillId) ?: return
        val txDate = java.time.Instant.ofEpochMilli(tx.timestampMillis)
            .atZone(java.time.ZoneId.systemDefault())
            .toLocalDate()
        val nearestPaid = billOccurrenceDao.getPaidOccurrencesForBill(linkedBillId)
            .minByOrNull { abs(ChronoUnit.DAYS.between(txDate, LocalDate.ofEpochDay(it.dueDateEpochDay))) }
            ?.takeIf { abs(ChronoUnit.DAYS.between(txDate, LocalDate.ofEpochDay(it.dueDateEpochDay))) <= 10L }
        if (nearestPaid != null) {
            unmarkBillPaid(bill, LocalDate.ofEpochDay(nearestPaid.dueDateEpochDay), currentDate = currentDate)
        } else {
            val settled = bill.lastSettledDateEpochDay?.let { LocalDate.ofEpochDay(it) }
            if (settled != null && abs(ChronoUnit.DAYS.between(txDate, settled)) <= 10L) {
                unmarkBillPaid(bill, settled, currentDate = currentDate)
            }
        }
    }

    /**
     * Explicitly marks a single bill occurrence for [targetDate] as paid (idempotently updating
     * [matchedTxId] if already paid, never accidentally unmarking it).
     */
    suspend fun markOccurrencePaid(
        bill: Bill,
        targetDate: LocalDate,
        matchedTxId: String? = null,
        currentDate: LocalDate = LocalDate.now(),
        paymentAmount: Double = bill.amount
    ): BillOccurrenceEntity {
        val existing = billOccurrenceDao.getOccurrence(bill.id, targetDate.toEpochDay())
        val occurrence = BillOccurrenceEntity(
            billId = bill.id,
            dueDateEpochDay = targetDate.toEpochDay(),
            isPaid = true,
            paidDateEpochDay = existing?.paidDateEpochDay ?: currentDate.toEpochDay(),
            matchedTransactionId = matchedTxId ?: existing?.matchedTransactionId,
            amount = paymentAmount
        )
        billOccurrenceDao.upsertOccurrence(occurrence)
        syncBillSummaryAfterOccurrenceChange(bill, targetDate, isPaid = true, currentDate = currentDate)
        WidgetUpdateHelper.refreshAllWidgets(context)
        return occurrence
    }

    /**
     * Toggles the paid status of a single bill occurrence for [targetDate].
     * Marks ONLY that single occurrence as paid/unpaid without cascading onto unrelated months.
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
            matchedTransactionId = if (willBePaid) (matchedTxId ?: existing?.matchedTransactionId) else null,
            amount = bill.amount
        )
        billOccurrenceDao.upsertOccurrence(occurrence)
        syncBillSummaryAfterOccurrenceChange(bill, targetDate, isPaid = willBePaid, currentDate = currentDate)
        WidgetUpdateHelper.refreshAllWidgets(context)
    }

    private suspend fun syncBillSummaryAfterOccurrenceChange(
        bill: Bill,
        targetDate: LocalDate,
        isPaid: Boolean,
        currentDate: LocalDate
    ) {
        val allOccs = billOccurrenceDao.getOccurrencesForBill(bill.id).first()
        val paidEpochs = allOccs.filter { it.isPaid }.map { it.dueDateEpochDay }.toSet()
        val currentMonthDates = bill.getDueDatesInMonth(currentDate.year, currentDate.monthValue)
        val currentCycleDue = currentMonthDates.minByOrNull { abs(ChronoUnit.DAYS.between(currentDate, it)) }
            ?: bill.getEffectiveNextDueDate(currentDate)
        val effectiveCurrentNext = bill.getEffectiveNextDueDate(currentDate)

        if (isPaid) {
            // Only advance nextDueDateEpochDay past paid dates starting from the current next due date,
            // so paying an arbitrary far-future month does not falsely skip intermediate unpaid cycles.
            var nextUnpaid = if (!targetDate.isAfter(effectiveCurrentNext)) {
                bill.advanceDueDate(targetDate)
            } else {
                effectiveCurrentNext
            }
            var guard = 0
            while (paidEpochs.contains(nextUnpaid.toEpochDay()) && guard < 12) {
                nextUnpaid = bill.advanceDueDate(nextUnpaid)
                guard++
            }
            val latestSettled = paidEpochs.maxOrNull() ?: targetDate.toEpochDay()
            val isPaidThisCycle = paidEpochs.contains(currentCycleDue.toEpochDay()) ||
                (targetDate.year == currentDate.year && targetDate.monthValue == currentDate.monthValue && targetDate == currentCycleDue)
            billDao.updateSettlement(
                id = bill.id,
                nextDueDateEpochDay = nextUnpaid.toEpochDay(),
                lastSettledDateEpochDay = latestSettled,
                isPaid = isPaidThisCycle,
                timestamp = System.currentTimeMillis()
            )
        } else {
            val remainingSettled = paidEpochs.maxOrNull()
            val restoredNextDue = if (bill.nextDueDateEpochDay <= 0L || targetDate.isBefore(effectiveCurrentNext)) {
                targetDate
            } else {
                effectiveCurrentNext
            }
            val isPaidThisCycle = currentMonthDates.any { paidEpochs.contains(it.toEpochDay()) }
            billDao.updateSettlement(
                id = bill.id,
                nextDueDateEpochDay = restoredNextDue.toEpochDay(),
                lastSettledDateEpochDay = remainingSettled,
                isPaid = isPaidThisCycle,
                timestamp = remainingSettled?.let { System.currentTimeMillis() }
            )
        }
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

    suspend fun findMatchingRule(merchant: String): MerchantBillRuleEntity? {
        val normalized = MerchantNormalizer.normalize(merchant)
        if (normalized.isEmpty()) return null
        val rules = merchantBillRuleDao.getAllRulesList()
        return rules.firstOrNull { it.normalizedMerchant == normalized }
            ?: rules.firstOrNull { normalized.contains(it.normalizedMerchant) || it.normalizedMerchant.contains(normalized) }
    }

    /**
     * Matches an incoming transaction against saved merchant rules and marks ONLY the nearest
     * matching bill occurrence as paid (supporting MONTHLY, BI_WEEKLY, WEEKLY, and YEARLY recurrences).
     */
    suspend fun matchAndSettleOccurrence(
        merchant: String,
        txAmount: Double,
        txDate: LocalDate,
        txId: String
    ): Pair<Bill, BillOccurrenceEntity>? {
        val rule = findMatchingRule(merchant) ?: return null
        if (rule.isDebt) return null
        val bill = billDao.getBillById(rule.billId) ?: return null

        val windowDays = when (bill.recurrence) {
            BillRecurrence.WEEKLY -> 4L
            BillRecurrence.BI_WEEKLY -> 7L
            BillRecurrence.MONTHLY, BillRecurrence.YEARLY -> 10L
        }
        val baseYm = YearMonth.from(txDate)
        val candidates = listOf(baseYm.minusMonths(1), baseYm, baseYm.plusMonths(1))
            .flatMap { ym -> bill.getDueDatesInMonth(ym.year, ym.monthValue) }
            .distinct()
            .filter { abs(ChronoUnit.DAYS.between(txDate, it)) <= windowDays }

        if (candidates.isEmpty()) return null
        val existingForBill = billOccurrenceDao.getOccurrencesForBill(bill.id).first()
            .associateBy { it.dueDateEpochDay }

        // Prefer nearest UNPAID occurrence within window
        val targetDue = candidates
            .filter { d -> existingForBill[d.toEpochDay()]?.isPaid != true }
            .minByOrNull { abs(ChronoUnit.DAYS.between(txDate, it)) }
            ?: return null

        val occurrence = markOccurrencePaid(
            bill = bill,
            targetDate = targetDue,
            matchedTxId = txId,
            currentDate = txDate,
            paymentAmount = txAmount
        )
        return Pair(bill, occurrence)
    }

    suspend fun markBillPaidForCycle(
        bill: Bill,
        dueToSettle: LocalDate = bill.getEffectiveNextDueDate(),
        currentDate: LocalDate = LocalDate.now(),
        matchedTxId: String? = null,
        paymentAmount: Double = bill.amount
    ) {
        markOccurrencePaid(
            bill = bill,
            targetDate = dueToSettle,
            matchedTxId = matchedTxId,
            currentDate = currentDate,
            paymentAmount = paymentAmount
        )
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

        val occurrence = BillOccurrenceEntity(
            billId = bill.id,
            dueDateEpochDay = restoredDue.toEpochDay(),
            isPaid = false,
            paidDateEpochDay = null,
            matchedTransactionId = null,
            amount = bill.amount
        )
        billOccurrenceDao.upsertOccurrence(occurrence)
        syncBillSummaryAfterOccurrenceChange(bill, restoredDue, isPaid = false, currentDate = currentDate)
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
            .putLong(KEY_WORK_PERIOD_ANCHOR, config.anchorWorkPeriodStartEpochDay ?: Long.MIN_VALUE)
            .apply()
        _paycheckConfig.value = config
        WidgetUpdateHelper.refreshAllWidgets(context)
    }

    fun updatePayoffStrategy(strategy: PayoffStrategy) {
        prefs.edit().putString(KEY_PAYOFF_STRATEGY, strategy.name).apply()
        _preferredPayoffStrategy.value = strategy
    }

    fun updateExtraPayoffBudget(amount: Double) {
        val safe = maxOf(0.0, amount)
        prefs.edit().putFloat(KEY_EXTRA_PAYOFF_BUDGET, safe.toFloat()).apply()
        _extraPayoffBudget.value = safe
    }

    fun updateEmergencyFundGoal(goal: Double) {
        val safe = maxOf(0.0, goal)
        prefs.edit().putFloat(KEY_EMERGENCY_FUND_GOAL, safe.toFloat()).apply()
        _emergencyFundGoal.value = safe
    }

    fun resetPayoffPrefsToDefaults() {
        prefs.edit()
            .remove(KEY_PAYOFF_STRATEGY)
            .remove(KEY_EXTRA_PAYOFF_BUDGET)
            .apply()
        _preferredPayoffStrategy.value = PayoffStrategy.AVALANCHE
        _extraPayoffBudget.value = 100.0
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
        val workAnchorRaw = prefs.getLong(KEY_WORK_PERIOD_ANCHOR, Long.MIN_VALUE)
        val workAnchor = if (workAnchorRaw != Long.MIN_VALUE) workAnchorRaw else null

        return PaycheckConfig(
            frequency = freq,
            typicalTakeHomePay = takeHome,
            anchorPayDateEpochDay = anchorPayEpoch,
            anchorWorkPeriodStartEpochDay = workAnchor
        )
    }

    private fun loadPayoffStrategy(): PayoffStrategy {
        val raw = prefs.getString(KEY_PAYOFF_STRATEGY, PayoffStrategy.AVALANCHE.name)
        return try {
            PayoffStrategy.valueOf(raw ?: PayoffStrategy.AVALANCHE.name)
        } catch (_: Exception) {
            PayoffStrategy.AVALANCHE
        }
    }

    private fun loadExtraPayoffBudget(): Double {
        return prefs.getFloat(KEY_EXTRA_PAYOFF_BUDGET, 100f).toDouble().coerceAtLeast(0.0)
    }

    private fun loadEmergencyFundGoal(): Double {
        return prefs.getFloat(KEY_EMERGENCY_FUND_GOAL, 5000f).toDouble().coerceAtLeast(0.0)
    }
}
