/**
 * PLAIN-ENGLISH OVERVIEW:
 * This file powers the Bills & Debts intelligence hub—figuring out for EVERY bill and debt:
 * - When is it due next?
 * - Is it Paid, Overdue, Due Today, Due Soon (within 5 days), or Upcoming?
 * - Is it due BEFORE your next paycheck arrives (`isDueBeforeNextPaycheck`)?
 * - What is your monthly "Fixed Nut" (total monthly bills + debt minimums), how much have you
 *   paid so far this month, and which debt is your #1 priority under Avalanche or Snowball?
 * - Plus a full payment history timeline combining bank transactions and manual "Mark Paid" taps!
 *
 * WHY IT LIVES SEPARATELY FROM UI SCREENS ("MATH ENGINE"):
 * Separating due-date and urgency rules from Jetpack Compose cards guarantees the Home
 * `BILLS_THIS_CHECK` card and the dedicated Bills & Debts screen never disagree on whether a
 * bill is paid or overdue.
 *
 * HOW IT CONNECTS TO THE REST OF THE APP:
 * - Calls `DebtCalculator.prioritizeActiveDebts(debts, strategy)` to rank debts 1, 2, 3...
 * - Reads `PaycheckBreakdown` (produced by `PaycheckCalculator`) for `currentPayDate`,
 *   `followingPayDate`, and `perPaycheckReserve`.
 * - Called by `BillsDebtsViewModel` and `DashboardViewModel` to populate bills/debt UI cards.
 *
 * SAFE VS. UNSAFE TO EDIT:
 * - SAFE: Adjusting the `daysUntilDue <= 5L` "Due Soon" threshold inside `urgencyFor` if you want
 *   earlier or later warnings.
 * - LEAVE ALONE: `DueUrgency` enum names, data class properties, and `BillRecurrence` date-stepping logic.
 */
package com.example.financehome.domain

import com.example.financehome.data.model.Bill
import com.example.financehome.data.model.BillOccurrenceEntity
import com.example.financehome.data.model.BillRecurrence
import com.example.financehome.data.model.Debt
import com.example.financehome.data.model.Transaction
import com.example.financehome.data.model.TransactionType
import com.example.financehome.data.model.isBillPaidForDate
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * Five-step urgency badge shown next to every bill and debt item.
 */
enum class DueUrgency {
    OVERDUE,
    DUE_TODAY,
    DUE_SOON,
    UPCOMING,
    PAID
}

/**
 * Computed status card data for a single recurring [bill] in the active cycle.
 */
data class BillCycleStatus(
    val bill: Bill,
    val displayDueDate: LocalDate,
    val actionTargetDate: LocalDate,
    val nextUpcomingDueDate: LocalDate,
    val lastSettledDate: LocalDate? = null,
    val isPaidThisCycle: Boolean,
    val daysUntilDue: Long,
    val urgency: DueUrgency,
    val isDueBeforeNextPaycheck: Boolean,
    val monthlyEquivalentAmount: Double,
    val perPaycheckShare: Double
)

/**
 * Computed status card data for a single [debt] account, including priority rank and monthly interest burn.
 */
data class DebtCycleStatus(
    val debt: Debt,
    val displayDueDate: LocalDate,
    val actionTargetDate: LocalDate,
    val isPaidThisCycle: Boolean,
    val isSettledInFull: Boolean,
    val daysUntilDue: Long,
    val urgency: DueUrgency,
    val isDueBeforeNextPaycheck: Boolean,
    val estimatedMonthlyInterest: Double,
    val payoffProgressFraction: Float,
    val payoffOrderRank: Int?,
    val isPriorityTarget: Boolean
)

/**
 * One entry in a bill's or debt's payment history log—either backed by a real bank/manual
 * `Transaction` or recorded via a "Mark Paid" occurrence tap (`isOccurrenceOnly = true`).
 */
data class ObligationPaymentRecord(
    val id: String,
    val amount: Double,
    val date: LocalDate,
    val timestampMillis: Long,
    val merchant: String,
    val notes: String?,
    val isOccurrenceOnly: Boolean = false
)

/** Alias so bill-specific callers can refer to [ObligationPaymentRecord] clearly. */
typealias BillPaymentRecord = ObligationPaymentRecord

/**
 * Top-level summary card metrics for the Bills & Debts screen (monthly fixed nut, paid progress,
 * items due before next payday, and total debt progress).
 */
data class ObligationsSummaryInsights(
    val totalMonthlyBillsNormalized: Double = 0.0,
    val totalMonthlyDebtMinimums: Double = 0.0,
    val totalMonthlyFixedNut: Double = 0.0,
    val thisMonthObligationsTotal: Double = 0.0,
    val thisMonthPaidTotal: Double = 0.0,
    val thisMonthRemainingTotal: Double = 0.0,
    val thisMonthPaidFraction: Float = 0f,
    val paidCountThisMonth: Int = 0,
    val totalCountThisMonth: Int = 0,
    val perPaycheckReserve: Double = 0.0,
    val nextPaydayDate: LocalDate = LocalDate.now(),
    val dueBeforeNextPaycheckCount: Int = 0,
    val dueBeforeNextPaycheckTotal: Double = 0.0,
    val overdueCount: Int = 0,
    val dueSoonCount: Int = 0,
    val totalOriginalDebt: Double = 0.0,
    val totalCurrentDebt: Double = 0.0,
    val totalMonthlyInterestBurn: Double = 0.0,
    val overallDebtPayoffFraction: Float = 0f
)

/**
 * Pure calculator that evaluates bills, debts, urgency badges, monthly progress, and payment history.
 */
object ObligationInsightsCalculator {

    /**
     * Converts paid status + days remaining into a [DueUrgency] badge (`DUE_SOON` = 1 to 5 days out).
     */
    private fun urgencyFor(isPaid: Boolean, daysUntilDue: Long): DueUrgency {
        return when {
            isPaid -> DueUrgency.PAID
            daysUntilDue < 0L -> DueUrgency.OVERDUE
            daysUntilDue == 0L -> DueUrgency.DUE_TODAY
            daysUntilDue <= 5L -> DueUrgency.DUE_SOON
            else -> DueUrgency.UPCOMING
        }
    }

    /**
     * Picks the next upcoming payday boundary after [currentDate] from [breakdown] so we know
     * which unpaid bills/debts must be paid before the next paycheck arrives.
     */
    fun resolveUpcomingPaydayBoundary(
        breakdown: PaycheckBreakdown,
        currentDate: LocalDate = LocalDate.now()
    ): LocalDate {
        return if (breakdown.currentPayDate.isAfter(currentDate)) {
            breakdown.currentPayDate
        } else {
            breakdown.followingPayDate
        }
    }

    /**
     * Evaluates one [bill]'s paid/unpaid status, due date, urgency badge, and per-paycheck reserve share.
     *
     * Handles Monthly, Weekly/Bi-Weekly, and Yearly recurrences differently using saved
     * [occurrences] (from Room's `bill_occurrences` table) plus fallback flags on the [Bill] itself.
     * Calls [urgencyFor] to compute the final [DueUrgency] badge.
     */
    fun evaluateBillStatus(
        bill: Bill,
        occurrences: List<BillOccurrenceEntity>,
        nextPaydayBoundary: LocalDate,
        paychecksPerYear: Double,
        currentDate: LocalDate = LocalDate.now()
    ): BillCycleStatus {
        val billOccs = occurrences.filter { it.billId == bill.id }
        val paidOccDates = billOccs.filter { it.isPaid }.map { LocalDate.ofEpochDay(it.dueDateEpochDay) }.toSet()
        val latestSettled = listOfNotNull(
            bill.lastSettledDateEpochDay?.let { LocalDate.ofEpochDay(it) },
            paidOccDates.maxOrNull()
        ).maxOrNull()

        // Clamp dueDayOfMonth to the length of the current month (e.g., 31st -> Feb 28/29).
        val thisMonthDue = currentDate.withDayOfMonth(minOf(bill.dueDayOfMonth.coerceIn(1, 31), currentDate.lengthOfMonth()))
        val effectiveNext = bill.getEffectiveNextDueDate(currentDate)

        var displayDue: LocalDate
        var actionTarget: LocalDate
        var nextUpcoming: LocalDate
        var isPaidCycle: Boolean

        when (bill.recurrence) {
            BillRecurrence.MONTHLY -> {
                val paidThisMonth = billOccs.isBillPaidForDate(bill.id, thisMonthDue)
                    ?: bill.isPaidForDate(thisMonthDue, currentDate)

                if (paidThisMonth) {
                    isPaidCycle = true
                    displayDue = thisMonthDue
                    actionTarget = latestSettled?.takeIf { YearMonth.from(it) == YearMonth.from(currentDate) } ?: thisMonthDue
                    nextUpcoming = if (effectiveNext.isAfter(thisMonthDue)) effectiveNext else bill.advanceDueDate(thisMonthDue)
                } else {
                    isPaidCycle = false
                    val candidateDue = if (bill.nextDueDateEpochDay > 0L && effectiveNext.isBefore(thisMonthDue) && !paidOccDates.contains(effectiveNext)) {
                        effectiveNext
                    } else {
                        thisMonthDue
                    }
                    displayDue = candidateDue
                    actionTarget = candidateDue
                    nextUpcoming = candidateDue
                }
            }

            BillRecurrence.WEEKLY, BillRecurrence.BI_WEEKLY -> {
                val baseYm = YearMonth.from(currentDate)
                val stepDays = if (bill.recurrence == BillRecurrence.WEEKLY) 7L else 14L
                val searchWindowStart = currentDate.minusDays(stepDays - 1)
                val scheduledCandidates = listOf(baseYm.minusMonths(1), baseYm, baseYm.plusMonths(1))
                    .flatMap { ym -> bill.getDueDatesInMonth(ym.year, ym.monthValue) }
                    .distinct()
                    .sorted()

                var nextUnpaid = if (bill.nextDueDateEpochDay > 0L) {
                    effectiveNext
                } else {
                    scheduledCandidates.firstOrNull { !it.isBefore(searchWindowStart) && !paidOccDates.contains(it) }
                        ?: effectiveNext
                }
                // Step forward past any already-paid occurrences (up to 12 cycles guard).
                var guard = 0
                while (paidOccDates.contains(nextUnpaid) && guard < 12) {
                    nextUnpaid = bill.advanceDueDate(nextUnpaid)
                    guard++
                }

                // Weekly/bi-weekly bills advance straight to the next scheduled cycle once paid
                // so the upcoming charge before next payday remains visible.
                isPaidCycle = false
                displayDue = nextUnpaid
                actionTarget = nextUnpaid
                nextUpcoming = nextUnpaid
            }

            BillRecurrence.YEARLY -> {
                val dueThisYear = if (bill.nextDueDateEpochDay > 0L) {
                    effectiveNext
                } else {
                    val anchorMonth = latestSettled?.monthValue ?: thisMonthDue.monthValue
                    val ym = YearMonth.of(currentDate.year, anchorMonth)
                    ym.atDay(minOf(bill.dueDayOfMonth.coerceIn(1, 31), ym.lengthOfMonth()))
                }
                val settledThisYear = latestSettled != null && latestSettled.year == currentDate.year &&
                    (paidOccDates.contains(latestSettled) || bill.isPaidThisMonth)

                if (settledThisYear && effectiveNext.year > currentDate.year) {
                    isPaidCycle = true
                    displayDue = latestSettled
                    actionTarget = latestSettled
                    nextUpcoming = effectiveNext
                } else {
                    isPaidCycle = false
                    displayDue = dueThisYear
                    actionTarget = dueThisYear
                    nextUpcoming = dueThisYear
                }
            }
        }

        val daysUntilDue = ChronoUnit.DAYS.between(currentDate, displayDue)
        val urgency = urgencyFor(isPaidCycle, daysUntilDue)
        val isDueBeforePaycheck = !isPaidCycle && displayDue.isBefore(nextPaydayBoundary)
        val monthlyEq = bill.monthlyEquivalentAmount()
        // Spread annual bill cost evenly across all paychecks in a year.
        val perPaycheck = if (paychecksPerYear > 0.0) (monthlyEq * 12.0) / paychecksPerYear else 0.0

        return BillCycleStatus(
            bill = bill,
            displayDueDate = displayDue,
            actionTargetDate = actionTarget,
            nextUpcomingDueDate = nextUpcoming,
            lastSettledDate = latestSettled,
            isPaidThisCycle = isPaidCycle,
            daysUntilDue = daysUntilDue,
            urgency = urgency,
            isDueBeforeNextPaycheck = isDueBeforePaycheck,
            monthlyEquivalentAmount = monthlyEq,
            perPaycheckShare = perPaycheck
        )
    }

    /**
     * Evaluates a single [debt] account's monthly payment status, estimated monthly interest burn
     * (`balance * apr / 12`), payoff progress bar fraction, and priority rank from [priorityRankMap].
     */
    fun evaluateDebtStatus(
        debt: Debt,
        priorityRankMap: Map<String, Int>,
        nextPaydayBoundary: LocalDate,
        currentDate: LocalDate = LocalDate.now()
    ): DebtCycleStatus {
        val isSettledInFull = debt.currentBalance <= 0.01
        val thisMonthDue = currentDate.withDayOfMonth(minOf(debt.dueDayOfMonth.coerceIn(1, 31), currentDate.lengthOfMonth()))
        val isPaid = isSettledInFull || debt.isPaidForDate(thisMonthDue, currentDate)
        val displayDue = if (isPaid) {
            thisMonthDue
        } else {
            val effectiveNext = debt.getEffectiveNextDueDate(currentDate)
            if (debt.nextDueDateEpochDay > 0L && effectiveNext.isBefore(thisMonthDue)) effectiveNext else thisMonthDue
        }
        val daysUntilDue = ChronoUnit.DAYS.between(currentDate, displayDue)
        val urgency = urgencyFor(isPaid, daysUntilDue)
        val isDueBeforePaycheck = !isPaid && !isSettledInFull && displayDue.isBefore(nextPaydayBoundary)
        val monthlyInterest = if (debt.currentBalance > 0.0) debt.currentBalance * debt.apr / 12.0 else 0.0
        val progress = when {
            isSettledInFull -> 1f
            debt.originalBalance > 0.01 -> ((debt.originalBalance - debt.currentBalance) / debt.originalBalance).coerceIn(0.0, 1.0).toFloat()
            else -> 0f
        }
        val rank = priorityRankMap[debt.id]

        return DebtCycleStatus(
            debt = debt,
            displayDueDate = displayDue,
            actionTargetDate = thisMonthDue,
            isPaidThisCycle = isPaid,
            isSettledInFull = isSettledInFull,
            daysUntilDue = daysUntilDue,
            urgency = urgency,
            isDueBeforeNextPaycheck = isDueBeforePaycheck,
            estimatedMonthlyInterest = monthlyInterest,
            payoffProgressFraction = progress,
            payoffOrderRank = rank,
            isPriorityTarget = rank == 1
        )
    }

    /**
     * Master entry point that computes all [BillCycleStatus] items, [DebtCycleStatus] items, and
     * [ObligationsSummaryInsights] totals in one coordinated pass.
     *
     * WHY IT CALLS OTHER HELPERS:
     * 1. [resolveUpcomingPaydayBoundary] finds the next payday cutoff from [paycheckBreakdown].
     * 2. [evaluateBillStatus] and [billSortComparator] evaluate & sort bills (unpaid & earliest first).
     * 3. [DebtCalculator.prioritizeActiveDebts] ranks debts according to Avalanche or Snowball [strategy]
     *    before [evaluateDebtStatus] builds each debt's card data.
     */
    fun computeAllInsights(
        bills: List<Bill>,
        debts: List<Debt>,
        occurrences: List<BillOccurrenceEntity>,
        paycheckConfig: PaycheckConfig,
        paycheckBreakdown: PaycheckBreakdown,
        strategy: PayoffStrategy,
        currentDate: LocalDate = LocalDate.now()
    ): Triple<List<BillCycleStatus>, List<DebtCycleStatus>, ObligationsSummaryInsights> {
        val nextPaydayBoundary = resolveUpcomingPaydayBoundary(paycheckBreakdown, currentDate)
        val paychecksPerYear = paycheckConfig.frequency.paychecksPerYear

        val billStatuses = bills.map { bill ->
            evaluateBillStatus(bill, occurrences, nextPaydayBoundary, paychecksPerYear, currentDate)
        }.sortedWith(billSortComparator())

        // Rank active debts (1 = top target) using the user's chosen Snowball or Avalanche strategy.
        val prioritizedIds = DebtCalculator.prioritizeActiveDebts(debts, strategy)
            .mapIndexed { idx, d -> d.id to (idx + 1) }
            .toMap()

        val debtStatuses = debts.map { debt ->
            evaluateDebtStatus(debt, prioritizedIds, nextPaydayBoundary, currentDate)
        }.sortedWith(debtSortComparator())

        // This month's scheduled progress (matches MonthlyGlimpse logic across all recurrences)
        val year = currentDate.year
        val month = currentDate.monthValue
        val daysInMonth = YearMonth.of(year, month).lengthOfMonth()

        var monthTotal = 0.0
        var monthPaid = 0.0
        var monthTotalItems = 0
        var monthPaidItems = 0

        for (bill in bills) {
            val dueDates = bill.getDueDatesInMonth(year, month)
            for (d in dueDates) {
                val occ = occurrences.firstOrNull { it.billId == bill.id && it.dueDateEpochDay == d.toEpochDay() }
                val paid = occ?.isPaid ?: bill.isPaidForDate(d, currentDate)
                val amt = if (paid && occ != null && occ.amount > 0.0) occ.amount else bill.amount
                monthTotal += amt
                monthTotalItems++
                if (paid) {
                    monthPaid += amt
                    monthPaidItems++
                }
            }
        }

        for (debt in debts) {
            if (debt.currentBalance <= 0.01 || debt.minimumPayment <= 0.0) continue
            val d = LocalDate.of(year, month, minOf(debt.dueDayOfMonth.coerceIn(1, 31), daysInMonth))
            val paid = debt.isPaidForDate(d, currentDate)
            monthTotal += debt.minimumPayment
            monthTotalItems++
            if (paid) {
                monthPaid += debt.minimumPayment
                monthPaidItems++
            }
        }

        val monthRemaining = (monthTotal - monthPaid).coerceAtLeast(0.0)
        val monthFraction = if (monthTotal > 0.01) (monthPaid / monthTotal).coerceIn(0.0, 1.0).toFloat() else 0f

        val normalizedBills = bills.sumOf { it.monthlyEquivalentAmount() }
        val activeDebtMins = debts.filter { it.currentBalance > 0.01 }.sumOf { it.minimumPayment }
        val fixedNut = normalizedBills + activeDebtMins

        val unpaidBeforePaydayBills = billStatuses.filter { it.isDueBeforeNextPaycheck }
        val unpaidBeforePaydayDebts = debtStatuses.filter { it.isDueBeforeNextPaycheck }
        val dueBeforePaydayCount = unpaidBeforePaydayBills.size + unpaidBeforePaydayDebts.size
        val dueBeforePaydayTotal = unpaidBeforePaydayBills.sumOf { it.bill.amount } + unpaidBeforePaydayDebts.sumOf { it.debt.minimumPayment }

        val overdueCount = billStatuses.count { it.urgency == DueUrgency.OVERDUE } +
            debtStatuses.count { it.urgency == DueUrgency.OVERDUE }
        val dueSoonCount = billStatuses.count { it.urgency == DueUrgency.DUE_TODAY || it.urgency == DueUrgency.DUE_SOON } +
            debtStatuses.count { it.urgency == DueUrgency.DUE_TODAY || it.urgency == DueUrgency.DUE_SOON }

        val totalCurrentDebt = debts.sumOf { it.currentBalance }
        val totalOriginalDebt = debts.sumOf { maxOf(it.originalBalance, it.currentBalance) }
        val overallDebtProgress = if (totalOriginalDebt > 0.01) {
            ((totalOriginalDebt - totalCurrentDebt) / totalOriginalDebt).coerceIn(0.0, 1.0).toFloat()
        } else 0f
        val totalMonthlyInterest = debtStatuses.sumOf { it.estimatedMonthlyInterest }

        val summary = ObligationsSummaryInsights(
            totalMonthlyBillsNormalized = normalizedBills,
            totalMonthlyDebtMinimums = activeDebtMins,
            totalMonthlyFixedNut = fixedNut,
            thisMonthObligationsTotal = monthTotal,
            thisMonthPaidTotal = monthPaid,
            thisMonthRemainingTotal = monthRemaining,
            thisMonthPaidFraction = monthFraction,
            paidCountThisMonth = monthPaidItems,
            totalCountThisMonth = monthTotalItems,
            perPaycheckReserve = paycheckBreakdown.perPaycheckReserve,
            nextPaydayDate = nextPaydayBoundary,
            dueBeforeNextPaycheckCount = dueBeforePaydayCount,
            dueBeforeNextPaycheckTotal = dueBeforePaydayTotal,
            overdueCount = overdueCount,
            dueSoonCount = dueSoonCount,
            totalOriginalDebt = totalOriginalDebt,
            totalCurrentDebt = totalCurrentDebt,
            totalMonthlyInterestBurn = totalMonthlyInterest,
            overallDebtPayoffFraction = overallDebtProgress
        )

        return Triple(billStatuses, debtStatuses, summary)
    }

    /**
     * Builds a map of `billId -> payment history` (newest first), merging actual linked debit
     * [transactions] with any manual "Mark Paid" [occurrences] that don't have a linked transaction.
     */
    fun buildBillPaymentHistory(
        bills: List<Bill>,
        occurrences: List<BillOccurrenceEntity>,
        transactions: List<Transaction>
    ): Map<String, List<BillPaymentRecord>> {
        val zone = ZoneId.systemDefault()
        val occByTxId = occurrences
            .filter { !it.matchedTransactionId.isNullOrBlank() }
            .associateBy { it.matchedTransactionId!! }
        val occsByBillId = occurrences.groupBy { it.billId }

        return bills.associate { bill ->
            val billOccs = occsByBillId[bill.id].orEmpty()
            val linkedTxIdsFromOcc = billOccs.mapNotNull { it.matchedTransactionId }.toSet()

            // Real debit transactions linked directly to this bill or matched via an occurrence.
            val txRecords = transactions
                .filter { tx ->
                    tx.type == TransactionType.DEBIT &&
                        (tx.linkedBillId == bill.id || linkedTxIdsFromOcc.contains(tx.id))
                }
                .map { tx ->
                    val txDate = Instant.ofEpochMilli(tx.timestampMillis).atZone(zone).toLocalDate()
                    val matchingOcc = occByTxId[tx.id]
                    BillPaymentRecord(
                        id = "tx_${tx.id}",
                        amount = tx.amount,
                        date = matchingOcc?.paidDateEpochDay?.let { LocalDate.ofEpochDay(it) } ?: txDate,
                        timestampMillis = tx.timestampMillis,
                        merchant = tx.merchant,
                        notes = tx.notes,
                        isOccurrenceOnly = false
                    )
                }

            // Include manual "Mark Paid" taps that have no backing bank transaction so history isn't missing.
            val txRecordIds = transactions.map { it.id }.toSet()
            val unmatchedOccRecords = billOccs
                .filter { occ ->
                    occ.isPaid && (occ.matchedTransactionId.isNullOrBlank() || !txRecordIds.contains(occ.matchedTransactionId))
                }
                .map { occ ->
                    val settledDate = LocalDate.ofEpochDay(occ.paidDateEpochDay ?: occ.dueDateEpochDay)
                    val millis = settledDate.atStartOfDay(zone).toInstant().toEpochMilli()
                    BillPaymentRecord(
                        id = "occ_${bill.id}_${occ.dueDateEpochDay}",
                        amount = if (occ.amount > 0.0) occ.amount else bill.amount,
                        date = settledDate,
                        timestampMillis = millis,
                        merchant = bill.name,
                        notes = "Marked paid for cycle",
                        isOccurrenceOnly = true
                    )
                }

            val combined = (txRecords + unmatchedOccRecords)
                .sortedByDescending { it.timestampMillis }

            bill.id to combined
        }
    }

    /**
     * Builds a map of `debtId -> payment history` (newest first) from debit [transactions]
     * linked to each debt via `linkedDebtId`.
     */
    fun buildDebtPaymentHistory(
        debts: List<Debt>,
        transactions: List<Transaction>
    ): Map<String, List<ObligationPaymentRecord>> {
        val zone = ZoneId.systemDefault()
        val debtIds = debts.map { it.id }.toSet()
        val byDebtId = transactions
            .filter { tx -> tx.type == TransactionType.DEBIT && !tx.linkedDebtId.isNullOrBlank() && debtIds.contains(tx.linkedDebtId) }
            .groupBy { it.linkedDebtId!! }

        return debts.associate { debt ->
            val records = byDebtId[debt.id].orEmpty()
                .map { tx ->
                    val txDate = Instant.ofEpochMilli(tx.timestampMillis).atZone(zone).toLocalDate()
                    ObligationPaymentRecord(
                        id = "tx_${tx.id}",
                        amount = tx.amount,
                        date = txDate,
                        timestampMillis = tx.timestampMillis,
                        merchant = tx.merchant,
                        notes = tx.notes,
                        isOccurrenceOnly = false
                    )
                }
                .sortedByDescending { it.timestampMillis }
            debt.id to records
        }
    }

    /** Sorts unpaid bills first, then by earliest due date, then alphabetically by name. */
    private fun billSortComparator(): Comparator<BillCycleStatus> {
        return compareBy<BillCycleStatus>(
            { if (it.isPaidThisCycle) 1 else 0 },
            { it.displayDueDate },
            { it.bill.name.lowercase() }
        )
    }

    /** Sorts active unpaid debts first, then paid-this-cycle debts, then settled-in-full debts last. */
    private fun debtSortComparator(): Comparator<DebtCycleStatus> {
        return compareBy<DebtCycleStatus>(
            { if (it.isSettledInFull) 2 else if (it.isPaidThisCycle) 1 else 0 },
            { it.displayDueDate },
            { it.debt.name.lowercase() }
        )
    }
}
