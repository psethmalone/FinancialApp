/**
 * WHAT THIS FILE IS:
 * This is the app's "Bills, Paycheck & Cash Cushion Manager" (a Repository). It sits between
 * phone storage (Room database + `SharedPreferences`) and the Home, Bills, Cash Flow, and
 * Debt screens. It manages recurring bills, individual due-date occurrences, merchant auto-match
 * rules, your paycheck schedule, debt payoff strategy preferences, and your live cash balance.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Talks to `BillDao`, `BillOccurrenceDao`, `MerchantBillRuleDao`, and `TransactionDao` in Room.
 * - Combines your saved anchor cash balance with all bank `transactions` using
 *   `CashBufferCalculator.calculateLiveBuffer` to broadcast a live `cashBufferState` `StateFlow`.
 * - Calls `WidgetUpdateHelper.refreshAllWidgets(context)` whenever bills are marked paid,
 *   paycheck settings change, or your live cash balance updates (debounced by 400 ms so fast
 *   edits don't spam the home-screen widget).
 * - Called by `ObligationTransactionSyncHelper` when a bank transaction is linked or unlinked
 *   from a bill, keeping `BillOccurrenceEntity` and `Bill` summary dates cleanly in sync.
 *
 * SAFE TO EDIT vs. LEAVE ALONE:
 * - SAFE: Default preference fallbacks in `loadPaycheckConfig()` (e.g. `1800f` typical take-home
 *   pay), `loadExtraPayoffBudget()` (`100f` / `$100`), and `loadEmergencyFundGoal()` (`5000f`).
 * - LEAVE ALONE: `syncBillSummaryAfterOccurrenceChange`, `unmarkOccurrencesForTransaction`, and
 *   `SharedPreferences` key names (`KEY_*`).
 */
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

/**
 * Singleton Repository managing recurring bills, per-due-date bill occurrences, merchant-to-bill
 * rules, paycheck schedule settings, debt payoff preferences, and the live cash buffer balance.
 */
@Singleton
class BillRepository @Inject constructor(
    private val billDao: BillDao,
    private val billOccurrenceDao: BillOccurrenceDao,
    private val merchantBillRuleDao: MerchantBillRuleDao,
    private val transactionDao: TransactionDao,
    @ApplicationContext private val context: Context
) {
    // Phone key-value notepad storing paycheck config, cash buffer anchor, payoff goal, and emergency fund goal.
    private val prefs: SharedPreferences =
        context.getSharedPreferences("finance_paycheck_prefs", Context.MODE_PRIVATE)

    // Background coroutine scope for keeping live StateFlows and widget refreshes running safely.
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
        private const val KEY_LAST_AUTO_PAYDAY_CHECKED_EPOCH = "last_auto_payday_checked_epoch"
        private const val KEY_INCLUDED_BACKDATED_TX_IDS = "cash_balance_included_backdated_tx_ids"
    }

    // Live StateFlows initialized from SharedPreferences so screens see saved settings immediately.
    private val _paycheckConfig = MutableStateFlow(loadPaycheckConfig())
    val paycheckConfig = _paycheckConfig.asStateFlow()

    private val _preferredPayoffStrategy = MutableStateFlow(loadPayoffStrategy())
    val preferredPayoffStrategy = _preferredPayoffStrategy.asStateFlow()

    private val _extraPayoffBudget = MutableStateFlow(loadExtraPayoffBudget())
    val extraPayoffBudget = _extraPayoffBudget.asStateFlow()

    private val _emergencyFundGoal = MutableStateFlow(loadEmergencyFundGoal())
    val emergencyFundGoal = _emergencyFundGoal.asStateFlow()

    private val _cashBufferSnapshot = MutableStateFlow(loadCashBufferSnapshot())
    private val _includedBackdatedTxIds = MutableStateFlow(loadIncludedBackdatedTxIds())

    /**
     * Live stream of your current cash balance (`LiveCashBufferState`): automatically combines
     * the last reconciled bank balance (`_cashBufferSnapshot`), opted-in backdated manual entries,
     * and newer transactions from `transactionDao` using `CashBufferCalculator.calculateLiveBuffer`.
     */
    val cashBufferState: StateFlow<LiveCashBufferState> =
        combine(
            _cashBufferSnapshot,
            _includedBackdatedTxIds,
            transactionDao.getAllTransactions()
        ) { snapshot, includedIds, txs ->
            CashBufferCalculator.calculateLiveBuffer(
                snapshot = snapshot,
                transactions = txs,
                includedBackdatedTxIds = includedIds
            )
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
        // Watch cashBufferState in the background and refresh Android home-screen widgets
        // whenever the live balance changes (waiting 400ms after rapid changes settle).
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

    /** Convenience StateFlow emitting just the live dollar balance (`Double`). */
    val currentCashBalance: StateFlow<Double> =
        cashBufferState
            .map { it.liveBalance }
            .stateIn(
                scope = repoScope,
                started = SharingStarted.Eagerly,
                initialValue = _cashBufferSnapshot.value.anchorBalance
            )

    /** One-shot (`suspend`) calculation of the current cash buffer for widgets or background workers. */
    suspend fun getLiveCashBufferStateSync(): LiveCashBufferState {
        val snapshot = loadCashBufferSnapshot()
        val includedIds = loadIncludedBackdatedTxIds()
        val txs = transactionDao.getAllTransactions().first()
        return CashBufferCalculator.calculateLiveBuffer(
            snapshot = snapshot,
            transactions = txs,
            includedBackdatedTxIds = includedIds
        )
    }

    /** Live stream of all recurring bills from Room. */
    fun getAllBills(): Flow<List<Bill>> = billDao.getAllBills()

    /** Live stream of every per-due-date bill occurrence row (paid/unpaid history). */
    val allOccurrences: Flow<List<BillOccurrenceEntity>> = billOccurrenceDao.getAllOccurrences()

    /** Live stream of due-date occurrences for one specific [billId]. */
    suspend fun getOccurrencesForBill(billId: String): Flow<List<BillOccurrenceEntity>> =
        billOccurrenceDao.getOccurrencesForBill(billId)

    /** Returns the single [BillOccurrenceEntity] for [billId] on [targetDate], or `null` if none exists. */
    suspend fun getOccurrence(billId: String, targetDate: LocalDate): BillOccurrenceEntity? =
        billOccurrenceDao.getOccurrence(billId, targetDate.toEpochDay())

    /** Creates a new recurring [Bill] and inserts it into Room via `billDao.insertBill`. */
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

    /** Saves edits to an existing [bill] row. */
    suspend fun updateBill(bill: Bill) = billDao.updateBill(bill)

    /** Permanently deletes [bill] from Room. */
    suspend fun deleteBill(bill: Bill) = billDao.deleteBill(bill)

    /** One-shot (`suspend`) list of all bills (used by `ObligationTransactionSyncHelper`). */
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

    /**
     * Recomputes the parent [Bill]'s summary fields (`nextDueDateEpochDay`, `lastSettledDateEpochDay`,
     * `isPaidThisMonth`) after any single occurrence changes, so Home/Bills cards stay accurate.
     */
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

    /** Convenience toggle for the bill's next due date (or [targetDate] if supplied). */
    suspend fun toggleBillPaid(bill: Bill, targetDate: LocalDate? = null, currentDate: LocalDate = LocalDate.now()) {
        val dueToToggle = targetDate ?: bill.getEffectiveNextDueDate(currentDate)
        toggleOccurrencePaid(bill, dueToToggle, currentDate = currentDate)
    }

    /** Saves a rule remembering that [normalizedMerchant] pays [billId] (or a debt if [isDebt] is true). */
    suspend fun saveMerchantRule(normalizedMerchant: String, billId: String, isDebt: Boolean = false) {
        merchantBillRuleDao.upsertRule(
            MerchantBillRuleEntity(
                normalizedMerchant = normalizedMerchant,
                billId = billId,
                isDebt = isDebt
            )
        )
    }

    /** Live stream of all saved merchant-to-bill/debt auto-match rules. */
    fun getAllMerchantRules(): Flow<List<MerchantBillRuleEntity>> = merchantBillRuleDao.getAllRules()

    /** Normalizes [merchant] via `MerchantNormalizer` and looks for an exact or substring rule match. */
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

    /**
     * Saves a new paycheck schedule ([PaycheckConfig]) to `SharedPreferences`, pushes it to
     * `paycheckConfig`, and calls `WidgetUpdateHelper.refreshAllWidgets` so home-screen widgets
     * update their payday countdown right away.
     */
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

    /** Saves the user's preferred debt payoff strategy (`AVALANCHE` or `SNOWBALL`). */
    fun updatePayoffStrategy(strategy: PayoffStrategy) {
        prefs.edit().putString(KEY_PAYOFF_STRATEGY, strategy.name).apply()
        _preferredPayoffStrategy.value = strategy
    }

    /** Saves how much extra monthly money (`>= 0.0`) the user plans to put toward debt payoff. */
    fun updateExtraPayoffBudget(amount: Double) {
        val safe = maxOf(0.0, amount)
        prefs.edit().putFloat(KEY_EXTRA_PAYOFF_BUDGET, safe.toFloat()).apply()
        _extraPayoffBudget.value = safe
    }

    /** Saves the emergency fund savings target (`>= 0.0`). */
    fun updateEmergencyFundGoal(goal: Double) {
        val safe = maxOf(0.0, goal)
        prefs.edit().putFloat(KEY_EMERGENCY_FUND_GOAL, safe.toFloat()).apply()
        _emergencyFundGoal.value = safe
    }

    /** Resets debt payoff strategy back to `AVALANCHE` and extra payoff budget back to `$100.0`. */
    fun resetPayoffPrefsToDefaults() {
        prefs.edit()
            .remove(KEY_PAYOFF_STRATEGY)
            .remove(KEY_EXTRA_PAYOFF_BUDGET)
            .apply()
        _preferredPayoffStrategy.value = PayoffStrategy.AVALANCHE
        _extraPayoffBudget.value = 100.0
    }

    /**
     * Records a reconciled bank cash balance ([balance]) as of [anchorTimestampMillis].
     * Future debits/credits after this timestamp automatically adjust `cashBufferState`.
     */
    /** Returns `true` once the user (or onboarding) has explicitly configured a payday schedule. */
    fun hasConfiguredPaycheckSchedule(): Boolean = prefs.contains(KEY_NEXT_PAY_DATE)

    /** Returns the last calendar epoch day checked for automatic payday deposits, or `null` if never checked. */
    fun getLastAutoPaydayCheckedEpoch(): Long? =
        if (prefs.contains(KEY_LAST_AUTO_PAYDAY_CHECKED_EPOCH)) {
            prefs.getLong(KEY_LAST_AUTO_PAYDAY_CHECKED_EPOCH, 0L)
        } else {
            null
        }

    /** Records that automatic payday deposit verification ran through [epochDay]. */
    fun setLastAutoPaydayCheckedEpoch(epochDay: Long) {
        prefs.edit().putLong(KEY_LAST_AUTO_PAYDAY_CHECKED_EPOCH, epochDay).apply()
    }

    /** Updates the live checking balance anchor (user manual balance reconciliation). */
    fun updateCurrentCashBalance(balance: Double, anchorTimestampMillis: Long = System.currentTimeMillis()) {
        prefs.edit()
            .putFloat(KEY_CURRENT_CASH_BALANCE, balance.toFloat())
            .putLong(KEY_CASH_BALANCE_ANCHOR_TIMESTAMP, anchorTimestampMillis)
            .remove(KEY_INCLUDED_BACKDATED_TX_IDS)
            .apply()
        _includedBackdatedTxIds.value = emptySet()
        _cashBufferSnapshot.value = CashBufferSnapshot(
            anchorBalance = balance,
            anchorTimestampMillis = anchorTimestampMillis
        )
    }

    /** Explicitly includes a backdated manual transaction [txId] inside the live Bank Balance calculation. */
    fun addBalanceIncludedTransactionId(txId: String) {
        if (txId.isBlank()) return
        val updated = _includedBackdatedTxIds.value + txId
        _includedBackdatedTxIds.value = updated
        prefs.edit().putStringSet(KEY_INCLUDED_BACKDATED_TX_IDS, updated.toSet()).apply()
    }

    /** Removes [txId] from the backdated Bank Balance opt-in set (e.g., when that transaction is deleted). */
    fun removeBalanceIncludedTransactionId(txId: String) {
        if (txId !in _includedBackdatedTxIds.value) return
        val updated = _includedBackdatedTxIds.value - txId
        _includedBackdatedTxIds.value = updated
        prefs.edit().putStringSet(KEY_INCLUDED_BACKDATED_TX_IDS, updated.toSet()).apply()
    }

    private fun loadIncludedBackdatedTxIds(): Set<String> =
        prefs.getStringSet(KEY_INCLUDED_BACKDATED_TX_IDS, emptySet())?.toSet() ?: emptySet()

    /** Loads the saved cash balance anchor and timestamp from `SharedPreferences` (default `$0`). */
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

    /**
     * Loads saved paycheck defaults from `SharedPreferences`: defaults to `BI_WEEKLY`,
     * `$1800` take-home pay, and today's date if nothing has been saved yet.
     */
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

    /** Loads the saved debt payoff strategy, defaulting to `AVALANCHE` (highest APR first). */
    private fun loadPayoffStrategy(): PayoffStrategy {
        val raw = prefs.getString(KEY_PAYOFF_STRATEGY, PayoffStrategy.AVALANCHE.name)
        return try {
            PayoffStrategy.valueOf(raw ?: PayoffStrategy.AVALANCHE.name)
        } catch (_: Exception) {
            PayoffStrategy.AVALANCHE
        }
    }

    /** Loads the saved extra monthly debt payment budget, defaulting to `$100`. */
    private fun loadExtraPayoffBudget(): Double {
        return prefs.getFloat(KEY_EXTRA_PAYOFF_BUDGET, 100f).toDouble().coerceAtLeast(0.0)
    }

    /** Loads the saved emergency fund goal, defaulting to `$5000`. */
    private fun loadEmergencyFundGoal(): Double {
        return prefs.getFloat(KEY_EMERGENCY_FUND_GOAL, 5000f).toDouble().coerceAtLeast(0.0)
    }
}
